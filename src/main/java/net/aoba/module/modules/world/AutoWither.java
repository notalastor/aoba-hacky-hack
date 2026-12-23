/*
 * Port of AutoWither from Meteor Rejects (AntiCope). GPL-3.0.
 */
package net.aoba.module.modules.world;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.utils.FindItemResult;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class AutoWither extends Module implements TickListener {

	public AutoWither() {
		super("AutoWither");
		setCategory(Category.of("World"));
		setDescription("Builds one wither in front of you, then turns off.");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	private BlockPos foot;
	private Direction side;
	private int stage, wait;

	@Override
	public void onToggle() {
		foot = null;
		stage = 0;
		wait = 0;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null || --wait > 0)
			return;
		if (foot == null) {
			Direction forward = MC.player.getDirection();
			side = forward.getClockWise();
			foot = MC.player.blockPosition().relative(forward, 3);
			if (!hasRoom()) {
				fail("Needs flat ground and a clear 3x3 space, 3 blocks ahead.");
				return;
			}
			if (count(Items.SOUL_SAND) + count(Items.SOUL_SOIL) < 4 || count(Items.WITHER_SKELETON_SKULL) < 3) {
				fail("Put 4 soul sand or soil and 3 wither skulls in your hotbar.");
				return;
			}
		}

		BlockPos mid = foot.above();
		BlockPos left = mid.relative(side.getOpposite());
		BlockPos right = mid.relative(side);
		boolean placed = switch (stage) {
		case 0 -> placeBody(foot.below(), Direction.UP);
		case 1 -> placeBody(foot, Direction.UP);
		case 2 -> placeBody(mid, side.getOpposite());
		case 3 -> placeBody(mid, side);
		case 4 -> place(mid, Direction.UP, Items.WITHER_SKELETON_SKULL);
		case 5 -> place(left, Direction.UP, Items.WITHER_SKELETON_SKULL);
		default -> place(right, Direction.UP, Items.WITHER_SKELETON_SKULL);
		};
		if (!placed) {
			fail("Ran out of materials.");
		} else if (++stage > 6) {
			state.setValue(false);
		}
		wait = 3;
	}

	private boolean hasRoom() {
		if (!MC.level.getBlockState(foot.below()).isSolid())
			return false;
		for (int s = -1; s <= 1; s++)
			for (int y = 0; y <= 2; y++)
				if (!MC.level.getBlockState(foot.relative(side, s).above(y)).canBeReplaced())
					return false;
		return true;
	}

	private int count(Item item) {
		int total = 0;
		for (int i = 0; i < 9; i++)
			if (MC.player.getInventory().getItem(i).is(item))
				total += MC.player.getInventory().getItem(i).getCount();
		return total;
	}

	private boolean placeBody(BlockPos against, Direction face) {
		return place(against, face, count(Items.SOUL_SAND) > 0 ? Items.SOUL_SAND : Items.SOUL_SOIL);
	}

	/** Places the item against one face of an existing block. */
	private boolean place(BlockPos against, Direction face, Item item) {
		FindItemResult found = findInHotbar(item);
		if (found.slot() < 0 || !swap(found.slot(), true))
			return false;
		Vec3 hit = Vec3.atCenterOf(against).add(face.getStepX() * 0.5, face.getStepY() * 0.5,
				face.getStepZ() * 0.5);
		MC.player.lookAt(EntityAnchorArgument.Anchor.EYES, hit);
		MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, against, false));
		swapBack();
		return true;
	}

	private void fail(String reason) {
		sendChatMessage("AutoWither: " + reason);
		state.setValue(false);
	}
}
