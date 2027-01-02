package net.aoba.utils.path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Gets to a block and mines it. It plans a route that may walk, climb, drop, dig through,
 * bridge and pillar up, so a block behind stone or high on a wall can still be reached.
 * Never digs next to water or lava, or through chests.
 */
public final class Walker {
	public enum Status {
		WORKING, DONE, FAILED
	}

	private static final Minecraft MC = Minecraft.getInstance();
	private static final int LIMIT = 6000, STUCK = 80;
	private static final double REACH = 4.3;
	/** When only walking, try to end up this close, so there is a clear view of the spot. */
	private static final double CLOSE = 2.8;
	private double reach = REACH;

	private record Node(BlockPos pos, Node from, double cost, double score) {
	}

	private final List<BlockPos> path = new ArrayList<>();
	private BlockPos target, breaking, start;
	private int index, stuck, replans;
	private boolean keys;
	/** Only walk: break, bridge and pillar nothing. */
	private boolean gentle;
	/** When only walking: the side of the target to end up on, or null for any. */
	private Direction side;

	/** Walks to where pos is in reach, changing nothing in the world. DONE once there. */
	public void approach(BlockPos pos, Direction from) {
		stop();
		side = from;
		gentle = true;
		reach = CLOSE;
		target = pos.immutable();
		replans = 0;
		plan();
	}

	public void mine(BlockPos pos) {
		stop();
		gentle = false;
		reach = REACH;
		target = pos.immutable();
		replans = 0;
		plan();
	}

	public void stop() {
		if (keys && MC.options != null) {
			MC.options.keyUp.setDown(false);
			MC.options.keyJump.setDown(false);
			MC.options.keyShift.setDown(false);
		}
		keys = false;
		if (breaking != null && MC.gameMode != null)
			MC.gameMode.stopDestroyBlock();
		breaking = null;
		target = null;
		path.clear();
	}

	private static BlockState at(BlockPos pos) {
		return MC.level.getBlockState(pos);
	}

	private static boolean open(BlockPos pos) {
		return at(pos).getCollisionShape(MC.level, pos).isEmpty() && at(pos).getFluidState().isEmpty();
	}

	private static boolean floor(BlockPos pos) {
		return !at(pos).getCollisionShape(MC.level, pos).isEmpty() && at(pos).getFluidState().isEmpty();
	}

	/** Breakable without flooding anything or wrecking a container. */
	public static boolean diggable(BlockPos pos) {
		BlockState state = at(pos);
		if (state.isAir() || state.getDestroySpeed(MC.level, pos) < 0 || state.hasBlockEntity()
				|| !state.getFluidState().isEmpty())
			return false;
		for (Direction side : Direction.values())
			if (side != Direction.DOWN && !MC.level.getFluidState(pos.relative(side)).isEmpty())
				return false;
		return true;
	}

	/** The cost of making this spot empty: 0 if it is, -1 if it cannot be. */
	private double clear(BlockPos pos) {
		if (open(pos))
			return 0;
		return !gentle && diggable(pos) ? 2 + Math.min(20, at(pos).getDestroySpeed(MC.level, pos)) : -1;
	}

	public static int buildingSlot() {
		for (int i = 0; i < 9; i++) {
			ItemStack stack = MC.player.getInventory().getItem(i);
			if (stack.is(Items.COBBLESTONE) || stack.is(Items.COBBLED_DEEPSLATE) || stack.is(Items.NETHERRACK)
					|| stack.is(Items.DIRT) || stack.is(Items.STONE) || stack.is(Items.DEEPSLATE))
				return i;
		}
		return -1;
	}

	/** Near enough to work on the target from standing here. */
	private boolean reaches(BlockPos feet) {
		Vec3 eye = Vec3.atBottomCenterOf(feet).add(0, 1.62, 0);
		return eye.distanceTo(Vec3.atCenterOf(target)) <= reach && !feet.below().equals(target)
				&& (!gentle || !feet.equals(target) && !feet.above().equals(target) && onSide(feet) && inView(eye));
	}

	private boolean onSide(BlockPos feet) {
		if (side == null)
			return true;
		int x = feet.getX() - target.getX(), z = feet.getZ() - target.getZ();
		int along = x * side.getStepX() + z * side.getStepZ();
		return along > 0 && along >= Math.abs(x * side.getStepZ() + z * side.getStepX());
	}

	/** Whether anything that could be clicked to work on the target shows from these eyes. */
	private boolean inView(Vec3 eye) {
		if (!at(target).canBeReplaced() && sees(eye, Vec3.atCenterOf(target), target))
			return true;
		for (Direction side : Direction.values()) {
			BlockPos next = target.relative(side);
			if (at(next).canBeReplaced())
				continue;
			// The face of that neighbour turned toward the target, seen from its front.
			Vec3 face = Vec3.atCenterOf(target).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
			Vec3 off = eye.subtract(face);
			if (off.x * side.getStepX() + off.y * side.getStepY() + off.z * side.getStepZ() < 0 && sees(eye, face, next))
				return true;
		}
		return false;
	}

	private static boolean sees(Vec3 eye, Vec3 point, BlockPos block) {
		BlockHitResult ray = MC.level.clip(new ClipContext(eye, eye.add(point.subtract(eye).scale(1.02)),
				ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, MC.player));
		return ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(block);
	}

	private void plan() {
		path.clear();
		index = stuck = 0;
		start = MC.player.blockPosition();
		boolean blocks = !gentle && buildingSlot() >= 0;
		PriorityQueue<Node> queue = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));
		Map<BlockPos, Double> best = new HashMap<>();
		queue.add(new Node(start, null, 0, 0));
		best.put(start, 0d);
		int seen = 0;
		while (!queue.isEmpty() && seen++ < LIMIT) {
			Node node = queue.poll();
			if (reaches(node.pos)) {
				for (Node n = node; n.from != null; n = n.from)
					path.add(n.pos);
				Collections.reverse(path);
				return;
			}
			BlockPos p = node.pos;
			for (Direction d : Direction.Plane.HORIZONTAL) {
				BlockPos q = p.relative(d);
				// Level.
				double a = clear(q), b = clear(q.above());
				if (a >= 0 && b >= 0) {
					if (floor(q.below()))
						add(queue, best, node, q, 1 + a + b);
					else if (blocks && open(q.below()))
						add(queue, best, node, q, 5 + a + b);
				}
				// Up one.
				double head = clear(p.above(2)), c = clear(q.above(2));
				if (floor(q) && b >= 0 && c >= 0 && head >= 0)
					add(queue, best, node, q.above(), 2 + b + c + head);
				// Down, up to three.
				if (a >= 0 && b >= 0 && !floor(q.below())) {
					BlockPos down = q.below();
					for (int k = 1; k <= 3 && clear(down) >= 0; k++, down = down.below())
						if (floor(down.below())) {
							add(queue, best, node, down, 1 + k + a + b + clear(down));
							break;
						}
				} else if (a >= 0 && b >= 0) {
					// A step down through solid ground.
					double under = clear(q.below());
					if (under > 0 && floor(q.below(2)))
						add(queue, best, node, q.below(), 2 + a + b + under);
				}
			}
			double under = clear(p.below());
			if (under > 0 && floor(p.below(2)))
				add(queue, best, node, p.below(), 2 + under);
			double up = clear(p.above(2));
			if (blocks && up >= 0)
				add(queue, best, node, p.above(), 6 + up);
		}
		// Nowhere close by will do, so settle for anywhere in reach.
		if (gentle && reach < REACH) {
			reach = REACH;
			plan();
		}
	}

	private void add(PriorityQueue<Node> queue, Map<BlockPos, Double> best, Node from, BlockPos to, double step) {
		double cost = from.cost + step;
		Double old = best.get(to);
		if (old != null && old <= cost)
			return;
		best.put(to, cost);
		// Height costs far more than distance, so a high block pulls towards building up.
		double flat = Math.hypot(to.getX() - target.getX(), to.getZ() - target.getZ());
		double left = Math.max(0, flat - 3) + Math.max(0, target.getY() - to.getY() - 4) * 6
				+ Math.max(0, to.getY() - target.getY() - 2) * 2;
		queue.add(new Node(to, from, cost, cost + left * 1.2));
	}

	/** Breaks one block over as many ticks as it takes. */
	private void dig(BlockPos pos) {
		int best = -1;
		float speed = 1;
		BlockState state = at(pos);
		for (int i = 0; i < 9; i++) {
			float s = MC.player.getInventory().getItem(i).getDestroySpeed(state);
			if (s > speed) {
				speed = s;
				best = i;
			}
		}
		if (best >= 0)
			MC.player.getInventory().setSelectedSlot(best);
		look(Vec3.atCenterOf(pos));
		if (pos.equals(breaking))
			MC.gameMode.continueDestroyBlock(pos, Direction.UP);
		else {
			breaking = pos.immutable();
			MC.gameMode.startDestroyBlock(pos, Direction.UP);
		}
		MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(), false);
	}

	private static void look(Vec3 point) {
		Vec3 to = point.subtract(MC.player.getEyePosition());
		MC.player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
		MC.player.setXRot((float) Math.toDegrees(-Math.atan2(to.y, Math.hypot(to.x, to.z))));
	}

	private void place(BlockPos pos) {
		int slot = buildingSlot();
		if (slot < 0)
			return;
		MC.player.getInventory().setSelectedSlot(slot);
		net.aoba.utils.player.InteractionUtils.placeBlock(pos, InteractionHand.MAIN_HAND);
	}

	private void press(boolean forward, boolean jump) {
		MC.options.keyUp.setDown(forward);
		MC.options.keyJump.setDown(jump);
		if (!forward)
			MC.options.keyShift.setDown(false);
		keys = forward || jump;
	}

	public Status tick() {
		if (target == null || MC.player == null)
			return Status.DONE;
		if (breaking != null && open(breaking))
			breaking = null;
		if (!gentle && at(target).isAir()) {
			stop();
			return Status.DONE;
		}
		if (++stuck > STUCK * 4 || index < path.size() && stuck > STUCK && breaking == null) {
			if (++replans > 3) {
				stop();
				return Status.FAILED;
			}
			press(false, false);
			plan();
		}
		// In place: mine the target, or whatever is in front of it first.
		if (index >= path.size()) {
			press(false, false);
			if (!reaches(MC.player.blockPosition())) {
				if (++replans > 3) {
					stop();
					return Status.FAILED;
				}
				plan();
				return Status.WORKING;
			}
			if (gentle) {
				stop();
				return Status.DONE;
			}
			BlockHitResult ray = MC.level.clip(new ClipContext(MC.player.getEyePosition(), Vec3.atCenterOf(target),
					ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, MC.player));
			BlockPos hit = ray.getType() == HitResult.Type.BLOCK && diggable(ray.getBlockPos()) ? ray.getBlockPos()
					: target;
			dig(hit);
			return Status.WORKING;
		}

		BlockPos next = path.get(index);
		BlockPos feet = MC.player.blockPosition();
		// Measured from the step before, which stays true while we are in the air.
		BlockPos previous = index == 0 ? start : path.get(index - 1);
		boolean rising = next.getY() > previous.getY();
		// Clear the way first, top down, so nothing falls on the spot just cleared.
		List<BlockPos> room = new ArrayList<>();
		if (rising)
			room.add(previous.above(2));
		if (next.getY() < feet.getY())
			room.add(new BlockPos(next.getX(), feet.getY() + 1, next.getZ()));
		room.add(next.above());
		if (next.getY() < feet.getY())
			room.add(next.above(Math.max(0, feet.getY() - next.getY())));
		room.add(next);
		for (BlockPos pos : room)
			if (!open(pos)) {
				if (gentle || !diggable(pos)) {
					stuck = STUCK + 1;
					return Status.WORKING;
				}
				press(false, false);
				dig(pos);
				return Status.WORKING;
			}

		boolean pillar = next.getX() == previous.getX() && next.getZ() == previous.getZ() && rising;
		double dx = next.getX() + 0.5 - MC.player.getX(), dz = next.getZ() + 0.5 - MC.player.getZ();
		double flat = Math.hypot(dx, dz);
		if (pillar) {
			// Get to the middle of the block first, or we stand on the edge of the one beside it.
			if (flat > 0.25 && MC.player.onGround()) {
				MC.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
				MC.options.keyShift.setDown(true);
				press(true, false);
				return Status.WORKING;
			}
			MC.options.keyShift.setDown(false);
			press(false, true);
			MC.player.setXRot(90);
			if (MC.player.getY() > next.getY() - 1 + 1.05 && open(next.below()))
				place(next.below());
		} else {
			if (!floor(next.below()) && next.getY() == feet.getY() && open(next.below()) && buildingSlot() >= 0 && !gentle
					&& floor(feet.below())) {
				press(false, false);
				place(next.below());
				return Status.WORKING;
			}
			MC.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
			MC.player.setXRot(20);
			press(flat > 0.15,
					next.getY() > feet.getY() && MC.player.onGround() && flat < 1.4 || MC.player.isInWater());
		}
		if (flat < (pillar ? 0.8 : 0.35) && Math.abs(MC.player.getY() - next.getY()) < 0.7 && (MC.player.onGround() || MC.player.isInWater())) {
			index++;
			stuck = 0;
			if (index >= path.size())
				press(false, false);
		}
		return Status.WORKING;
	}
}
