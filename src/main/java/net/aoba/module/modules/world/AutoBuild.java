package net.aoba.module.modules.world;

import net.aoba.utils.player.Priority;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.gui.screens.ModulePanel;
import net.aoba.mixin.BlockItemInvoker;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.module.modules.world.printer.Litematica;
import net.aoba.utils.path.Walker;
import net.minecraft.world.level.Level;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A schematic printer that only does what a player could: it turns to a face of an existing block,
 * waits for the server to see the turn, and right-clicks with the block in hand.
 */
public class AutoBuild extends Module implements Render3DListener, TickListener, ModulePanel {

	/** The properties that say how a block was placed. The rest follow from the neighbours. */
	private static final List<String> PLACED_PROPERTIES = List.of("facing", "axis", "half", "type", "rotation", "face",
			"hinge", "orientation", "hanging", "attachment", "vertical_direction");
	private static final double[] SPOTS = { 0, -0.3, 0.3 };
	private static final int SEARCH_PER_TICK = 48, MAX_BOXES = 1500;

	/** Blocks that take several of their item: each click adds one. */
	private static final List<String> COUNTS = List.of("candles", "pickles", "eggs", "layers", "flower_amount",
			"segment_amount");

	/** item is what to hold (null: anything); adjust changes a block that is already there. */
	private record Click(BlockPos pos, BlockPos support, Direction face, Vec3 point, boolean adjust, Item item,
			boolean sneak) {
	}

	/** A click on the placed block that brings it closer to the goal; a null item means any hand will do. */
	private record Fix(Item item) {
	}

	private final FloatSetting delay = FloatSetting.builder().id("autobuild_delay").displayName("Delay")
			.description("Ticks to wait after each block. Raise it if a server drops blocks.").defaultValue(1f)
			.minValue(0f).maxValue(10f).step(1f).build();
	private final FloatSetting turnSpeed = FloatSetting.builder().id("autobuild_turn_speed").displayName("Turn Speed")
			.description("Degrees per tick your view turns toward the next block.").defaultValue(90f).minValue(10f)
			.maxValue(180f).step(5f).build();
	private final BooleanSetting preview = BooleanSetting.builder().id("autobuild_preview").displayName("Preview")
			.description("Outlines what is left to build, and wrong blocks in red.").defaultValue(true).build();
	private final BooleanSetting layers = BooleanSetting.builder().id("autobuild_layers_v2").displayName("Layer By Layer")
			.description("Finishes the lowest layer before starting the next one.").defaultValue(true).build();
	private final BooleanSetting walk = BooleanSetting.builder().id("autobuild_walk").displayName("Walk To Next")
			.description("Walks around the build to the next block out of reach, without breaking anything.")
			.defaultValue(true).build();

	private final Shader todoColor = Shader.solid(new Color(0f, 1f, 1f, 1f));
	private final Shader wrongColor = Shader.solid(new Color(1f, 0f, 0f, 1f));

	/** World position to wanted state, lowest first. */
	private final List<Map.Entry<BlockPos, BlockState>> wanted = new ArrayList<>();
	private final Map<BlockPos, BlockState> goals = new java.util.HashMap<>();
	private final List<BlockPos> todo = new ArrayList<>(), wrong = new ArrayList<>();
	private final Map<String, Integer> missing = new TreeMap<>();
	/** Items still needed for everything left to place. */
	private final Map<Item, Integer> materials = new java.util.HashMap<>();
	private Click target;
	private int wait, aimed, cursor, sincScan;
	private String status = "Load a blueprint in Litematica.";
	private final Walker walker = new Walker();
	/** Where the walker is heading, and places it could not get to or work on from there. */
	private BlockPos walkingTo;
	private final java.util.Set<BlockPos> skipped = new java.util.HashSet<>();
	/** Walked up to from every side since the last block went down, so not worth another walk yet. */
	private final java.util.Set<BlockPos> tried = new java.util.HashSet<>();
	/** How many walks each block has had: one to wherever is closest, then one to each side. */
	private final Map<BlockPos, Integer> walks = new java.util.HashMap<>();
	private static final Direction[] SIDES = { null, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST };
	/** The pass now collecting the blueprint, a slice per tick. */
	private final List<Map.Entry<BlockPos, BlockState>> found = new ArrayList<>();
	private List<Litematica.Area> areas = List.of();
	private java.util.function.Predicate<BlockPos> shownLayers;
	private int area, passWait, skipAge;
	private long offset;
	private static final int COLLECT_PER_TICK = 30000;
	private boolean sneaking;

	public AutoBuild() {
		super("AutoBuild");
		setCategory(Category.of("World"));
		setDescription("Builds the blueprint Litematica is showing, placing like a player does.");
		addSettings(delay, turnSpeed, preview, layers, walk);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		target = null;
		wait = 0;
		clearBlueprint();
		status = Litematica.installed() ? "Looking for a blueprint." : "Litematica is not installed.";
		if (MC.player != null && !Litematica.installed())
			sendChatMessage("AutoBuild: " + status + " It reads the blueprint Litematica shows.");
	}

	private void clearBlueprint() {
		walker.stop();
		walkingTo = null;
		skipped.clear();
		tried.clear();
		walks.clear();
		wanted.clear();
		goals.clear();
		todo.clear();
		wrong.clear();
		materials.clear();
		found.clear();
		areas = List.of();
		area = passWait = skipAge = 0;
		offset = 0;
		cursor = sincScan = 0;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		releaseSneak();
		clearBlueprint();
		target = null;
	}

	@Override
	public void onToggle() {
	}

	/** Goes through the shown placements, and swaps in the result once it has seen all of them. */
	private void collect() {
		if (!Litematica.installed())
			return;
		try {
			Level ghost = Litematica.world();
			if (ghost == null)
				return;
			if (area >= areas.size()) {
				if (passWait-- > 0)
					return;
				areas = Litematica.areas();
				shownLayers = Litematica.layers();
				area = 0;
				offset = 0;
				found.clear();
				if (areas.isEmpty()) {
					adopt();
					return;
				}
			}
			BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
			for (int budget = COLLECT_PER_TICK; budget > 0 && area < areas.size(); budget--) {
				Litematica.Area box = areas.get(area);
				long w = box.max().getX() - box.min().getX() + 1, h = box.max().getY() - box.min().getY() + 1,
						l = box.max().getZ() - box.min().getZ() + 1;
				if (offset >= w * h * l) {
					area++;
					offset = 0;
					continue;
				}
				at.set(box.min().getX() + (int) (offset % w), box.min().getY() + (int) (offset / (w * l)),
						box.min().getZ() + (int) (offset / w % l));
				offset++;
				if (!MC.level.hasChunkAt(at) || !shownLayers.test(at))
					continue;
				BlockState state = ghost.getBlockState(at);
				if (!state.isAir() && buildable(state))
					found.add(Map.entry(at.immutable(), state));
			}
			if (area >= areas.size())
				adopt();
		} catch (ReflectiveOperationException | RuntimeException e) {
			status = "This Litematica version can't be read.";
			sendChatMessage("AutoBuild: " + status);
			com.mojang.logging.LogUtils.getLogger().error("Reading Litematica failed", e);
			state.setValue(false);
		}
	}

	private void adopt() {
		boolean first = wanted.isEmpty();
		wanted.clear();
		wanted.addAll(found);
		found.clear();
		wanted.sort(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> e) -> e.getKey().getY()));
		goals.clear();
		for (var entry : wanted)
			goals.put(entry.getKey(), entry.getValue());
		passWait = 10;
		if (wanted.isEmpty()) {
			todo.clear();
			wrong.clear();
			materials.clear();
			status = "No blueprint shown. Load one in Litematica and place it.";
		} else if (first) {
			scan();
			status = "Blueprint found: " + todo.size() + " blocks to place.";
			sendChatMessage("AutoBuild: " + status);
		}
	}

	/** Walks toward the lowest, closest block that can be built with what is carried. */
	private boolean startWalk() {
		if (!walk.getValue() || !MC.player.onGround())
			return false;
		Vec3 eye = MC.player.getEyePosition();
		int lowest = lowestLayer();
		BlockPos best = todo.stream().filter(p -> !skipped.contains(p) && !tried.contains(p) && p.getY() <= lowest).filter(p -> {
			BlockState goal = goals.get(p);
			if (goal == null)
				return false;
			BlockState now = MC.level.getBlockState(p);
			Fix fix = fix(now, goal);
			Item item = fix != null ? fix.item()
					: (moreNeeded(now, goal) > 0 ? goal : first(goal)).getBlock().asItem();
			return item == null || has(item);
		}).min(Comparator.comparingDouble((BlockPos p) -> p.getY() * 64.0 + Vec3.atCenterOf(p).distanceTo(eye)))
				.orElse(null);
		if (best == null)
			return false;
		walkingTo = best;
		// Doors, stairs and the like take their direction from where the player stands.
		int walked = walks.merge(best, 1, Integer::sum);
		walker.approach(best, SIDES[(walked - 1) % SIDES.length]);
		status = "Walking to the next block. " + todo.size() + " left.";
		return true;
	}

	/** Upper halves and bed heads appear by themselves; liquids and portals can't be placed. */
	private static boolean buildable(BlockState state) {
		if (state.getBlock() instanceof LiquidBlock
				|| !(state.getBlock() instanceof FlowerPotBlock) && state.getBlock().asItem() == Items.AIR)
			return false;
		String half = value(state, "half"), part = value(state, "part");
		if (state.getBlock() instanceof FlowerPotBlock)
			return true;
		return !("upper".equals(half) && (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof DoublePlantBlock))
				&& !"head".equals(part);
	}

	private static <T extends Comparable<T>> String name(BlockState state, Property<T> property) {
		return property.getName(state.getValue(property));
	}

	private static String value(BlockState state, String property) {
		for (Property<?> p : state.getProperties())
			if (p.getName().equals(property))
				return name(state, p);
		return null;
	}

	private static boolean matches(BlockState state, BlockState goal) {
		if (state == null || state.getBlock() != goal.getBlock())
			return false;
		for (String property : PLACED_PROPERTIES) {
			// Stair shape and the like depend on neighbours, and doors report "half" as well.
			String a = value(state, property), b = value(goal, property);
			if (b != null && !b.equals(a))
				return false;
		}
		return true;
	}

	private static int number(BlockState state, String property) {
		String value = value(state, property);
		return value == null ? 0 : Integer.parseInt(value);
	}

	/** How many more of its own item the placed block still takes. */
	private static int moreNeeded(BlockState now, BlockState goal) {
		if (now.getBlock() != goal.getBlock())
			return 0;
		if (goal.getBlock() instanceof SlabBlock)
			return goal.getValue(SlabBlock.TYPE) == SlabType.DOUBLE && now.getValue(SlabBlock.TYPE) != SlabType.DOUBLE
					? 1 : 0;
		for (String property : COUNTS)
			if (value(goal, property) != null)
				return Math.max(0, number(goal, property) - number(now, property));
		return 0;
	}

	/** What goes down first: an empty pot before the plant, dirt before the hoe or shovel. */
	private static BlockState first(BlockState goal) {
		if (goal.getBlock() instanceof FlowerPotBlock)
			return Blocks.FLOWER_POT.defaultBlockState();
		if (goal.is(Blocks.FARMLAND) || goal.is(Blocks.DIRT_PATH))
			return Blocks.DIRT.defaultBlockState();
		return goal;
	}

	private static boolean differs(BlockState now, BlockState goal, String property) {
		String a = value(now, property), b = value(goal, property);
		return b != null && !b.equals(a);
	}

	/** The click that changes a block after it is down, or null if none is needed. */
	private Fix fix(BlockState now, BlockState goal) {
		Block block = goal.getBlock();
		if (goal.is(Blocks.FARMLAND) && (now.is(Blocks.DIRT) || now.is(Blocks.GRASS_BLOCK) || now.is(Blocks.DIRT_PATH)))
			return new Fix(tool(ItemTags.HOES, Items.IRON_HOE));
		if (goal.is(Blocks.DIRT_PATH) && (now.is(Blocks.DIRT) || now.is(Blocks.GRASS_BLOCK)))
			return new Fix(tool(ItemTags.SHOVELS, Items.IRON_SHOVEL));
		if (block instanceof FlowerPotBlock pot && now.is(Blocks.FLOWER_POT) && !goal.is(Blocks.FLOWER_POT))
			return new Fix(pot.getPotted().asItem());
		if (now.getBlock() != block)
			return null;
		if (block instanceof RepeaterBlock && differs(now, goal, "delay")
				|| block instanceof ComparatorBlock && differs(now, goal, "mode")
				|| block instanceof NoteBlock && differs(now, goal, "note")
				|| block instanceof DaylightDetectorBlock && differs(now, goal, "inverted")
				|| block instanceof LeverBlock && differs(now, goal, "powered"))
			return new Fix(null);
		// A powered door is opened by its redstone; iron ones don't open by hand.
		if ((block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock)
				&& block != Blocks.IRON_DOOR && block != Blocks.IRON_TRAPDOOR && !"true".equals(value(goal, "powered"))
				&& !"upper".equals(value(now, "half")) && differs(now, goal, "open"))
			return new Fix(null);
		if ((block instanceof CandleBlock || block instanceof CampfireBlock) && differs(now, goal, "lit")
				&& moreNeeded(now, goal) == 0) {
			if ("true".equals(value(goal, "lit")))
				return "true".equals(value(now, "waterlogged")) ? null : new Fix(Items.FLINT_AND_STEEL);
			if (block instanceof CampfireBlock)
				return new Fix(tool(ItemTags.SHOVELS, Items.IRON_SHOVEL));
		}
		return null;
	}

	/** The first tool of this kind the player carries. */
	private static Item tool(TagKey<Item> kind, Item fallback) {
		var inventory = MC.player.getInventory();
		for (int i = 0; i < 36; i++)
			if (inventory.getItem(i).is(kind))
				return inventory.getItem(i).getItem();
		return fallback;
	}

	/** Where the other half of a double chest goes. */
	private static BlockPos partner(BlockPos pos, BlockState goal) {
		Direction facing = goal.getValue(ChestBlock.FACING);
		return pos.relative(goal.getValue(ChestBlock.TYPE) == ChestType.LEFT ? facing.getClockWise()
				: facing.getCounterClockWise());
	}

	private static boolean doubleChest(BlockState goal) {
		return goal.getBlock() instanceof ChestBlock && goal.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
	}

	/** The first half of a double chest stays single until the second is placed. */
	private static boolean halfChest(BlockPos pos, BlockState now, BlockState goal) {
		return doubleChest(goal) && now.getBlock() == goal.getBlock()
				&& now.getValue(ChestBlock.TYPE) == ChestType.SINGLE
				&& now.getValue(ChestBlock.FACING) == goal.getValue(ChestBlock.FACING)
				&& MC.level.getBlockState(partner(pos, goal)).getBlock() != goal.getBlock();
	}

	private void scan() {
		todo.clear();
		wrong.clear();
		materials.clear();
		for (var entry : wanted) {
			BlockPos pos = entry.getKey();
			if (!MC.level.hasChunkAt(pos))
				continue;
			BlockState now = MC.level.getBlockState(pos), goal = entry.getValue();
			Fix fix = fix(now, goal);
			int more = moreNeeded(now, goal);
			if (now.canBeReplaced() && now.getBlock() != goal.getBlock()) {
				todo.add(pos);
				BlockState start = first(goal);
				int count = 1;
				if (goal.getBlock() instanceof SlabBlock && goal.getValue(SlabBlock.TYPE) == SlabType.DOUBLE)
					count = 2;
				for (String property : COUNTS)
					count = Math.max(count, number(goal, property));
				materials.merge(start.getBlock().asItem(), count, Integer::sum);
				if (goal.getBlock() instanceof FlowerPotBlock pot && !goal.is(Blocks.FLOWER_POT))
					materials.merge(pot.getPotted().asItem(), 1, Integer::sum);
			} else if (fix != null || more > 0) {
				todo.add(pos);
				if (more > 0)
					materials.merge(goal.getBlock().asItem(), more, Integer::sum);
				else if (goal.getBlock() instanceof FlowerPotBlock)
					materials.merge(fix.item(), 1, Integer::sum);
			} else if (!matches(now, goal) && !halfChest(pos, now, goal))
				wrong.add(pos);
		}
	}

	private static boolean clickOpensSomething(BlockState state) {
		Block b = state.getBlock();
		return b instanceof BaseEntityBlock || b instanceof CraftingTableBlock || b instanceof DoorBlock
				|| b instanceof TrapDoorBlock || b instanceof FenceGateBlock || b instanceof ButtonBlock
				|| b instanceof LeverBlock || b instanceof BedBlock || b instanceof AnvilBlock || b instanceof DiodeBlock
				|| b instanceof NoteBlock;
	}

	/** The face the crosshair would hit looking from the eyes at this point, if it is in reach. */
	private BlockHitResult look(Vec3 point) {
		Vec3 eye = MC.player.getEyePosition();
		Vec3 end = eye.add(point.subtract(eye).scale(1.02));
		BlockHitResult ray = MC.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, MC.player));
		if (ray.getType() != HitResult.Type.BLOCK)
			return null;
		double reach = MC.player.blockInteractionRange();
		return ray.getLocation().distanceToSqr(eye) <= reach * reach ? ray : null;
	}

	private float[] angles(Vec3 point) {
		Vec3 d = point.subtract(MC.player.getEyePosition());
		float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
		float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
		return new float[] { yaw, pitch };
	}

	/** What vanilla would place for this click, looking the way the click needs. */
	private BlockState simulate(ItemStack stack, BlockHitResult hit, float yaw, float pitch) {
		float oldYaw = MC.player.getYRot(), oldPitch = MC.player.getXRot(), oldHead = MC.player.getYHeadRot();
		MC.player.setYRot(yaw);
		MC.player.setXRot(pitch);
		MC.player.setYHeadRot(yaw);
		try {
			BlockPlaceContext context = new BlockPlaceContext(MC.player, InteractionHand.MAIN_HAND, stack, hit);
			if (!context.canPlace())
				return null;
			BlockState state = ((BlockItemInvoker) (Object) stack.getItem()).aoba$getPlacementState(context);
			return state == null ? null : state;
		} finally {
			MC.player.setYRot(oldYaw);
			MC.player.setXRot(oldPitch);
			MC.player.setYHeadRot(oldHead);
		}
	}

	/** Whether this click gets the position closer to the goal. */
	private boolean lands(BlockPos pos, BlockState goal, ItemStack stack, BlockHitResult hit, float yaw, float pitch) {
		BlockPlaceContext context = new BlockPlaceContext(MC.player, InteractionHand.MAIN_HAND, stack, hit);
		if (!context.getClickedPos().equals(pos))
			return false;
		BlockState result = simulate(stack, hit, yaw, pitch);
		if (result == null)
			return false;
		BlockState now = MC.level.getBlockState(pos);
		// Adding to what is there: the second slab, another candle or layer of snow.
		if (moreNeeded(now, goal) > 0)
			return result.getBlock() == goal.getBlock() && (goal.getBlock() instanceof SlabBlock
					? result.getValue(SlabBlock.TYPE) == SlabType.DOUBLE
					: moreNeeded(result, goal) < moreNeeded(now, goal));
		BlockState start = first(goal);
		// The first half of a double slab is any single slab.
		if (start.getBlock() instanceof SlabBlock && start.getValue(SlabBlock.TYPE) == SlabType.DOUBLE)
			return result.getBlock() == start.getBlock();
		if (start.getBlock() instanceof ChestBlock) {
			if (result.getBlock() != start.getBlock()
					|| result.getValue(ChestBlock.FACING) != start.getValue(ChestBlock.FACING))
				return false;
			// Sneaking keeps a chest single.
			if (!doubleChest(start))
				return true;
			boolean partnerThere = MC.level.getBlockState(partner(pos, start)).getBlock() == start.getBlock();
			return result.getValue(ChestBlock.TYPE) == (partnerThere ? start.getValue(ChestBlock.TYPE) : ChestType.SINGLE);
		}
		return matches(result, start);
	}

	/** A way to click this position into its wanted state from where the player stands. */
	private Click plan(BlockPos pos, BlockState goal) {
		BlockState now = MC.level.getBlockState(pos);
		Fix fix = fix(now, goal);
		if (fix != null) {
			// Any spot on it will do; try several in case something is in the way of the middle.
			for (double a : SPOTS) {
				for (double b : SPOTS) {
					var outline = now.getShape(MC.level, pos);
					double height = outline.isEmpty() ? 0.1 : outline.bounds().maxY - 0.02;
					Vec3 point = Vec3.atBottomCenterOf(pos).add(a, height, b);
					BlockHitResult hit = look(point);
					// Hoes and shovels don't work from underneath.
					if (hit != null && hit.getBlockPos().equals(pos) && hit.getDirection() != Direction.DOWN)
						return new Click(pos, pos, hit.getDirection(), point, true, fix.item(), false);
				}
			}
			return null;
		}
		int more = moreNeeded(now, goal);
		BlockState start = more > 0 ? goal : first(goal);
		if (!(start.getBlock().asItem() instanceof BlockItem item))
			return null;
		ItemStack stack = new ItemStack(item);
		// Sand and gravel only once there is something under them.
		if (goal.getBlock() instanceof FallingBlock && MC.level.getBlockState(pos.below()).canBeReplaced())
			return null;
		// A half-built double slab can also be finished by clicking the slab itself.
		boolean half = more > 0;
		for (int i = 0; i < (half ? 12 : 6); i++) {
			Direction face = Direction.values()[i % 6].getOpposite();
			BlockPos support = i < 6 ? pos.relative(Direction.values()[i]) : pos;
			BlockState supportState = MC.level.getBlockState(support);
			if (i < 6 && supportState.canBeReplaced())
				continue;
			// Sneaking to use a chest or the like would stop a double chest from joining.
			if (doubleChest(start) && clickOpensSomething(supportState))
				continue;
			Vec3 middle = Vec3.atCenterOf(support).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
			// The face of a half slab is not on the edge of the block.
			var shape = supportState.getShape(MC.level, support);
			if (!shape.isEmpty()) {
				var box = shape.bounds();
				double edge = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(face.getAxis())
						: box.min(face.getAxis());
				middle = middle.with(face.getAxis(), support.get(face.getAxis()) + edge);
			}
			for (double a : SPOTS) {
				for (double b : SPOTS) {
					Vec3 point = switch (face.getAxis()) {
					case X -> middle.add(0, a, b);
					case Y -> middle.add(a, 0, b);
					case Z -> middle.add(a, b, 0);
					};
					BlockHitResult hit = look(point);
					if (hit == null || !hit.getBlockPos().equals(support))
						continue;
					float[] rot = angles(hit.getLocation());
					if (lands(pos, goal, stack, hit, rot[0], rot[1]))
						return new Click(pos, support, hit.getDirection(), hit.getLocation(), false, item,
								start.getBlock() instanceof ChestBlock && !doubleChest(start)
										|| more == 0 && clickOpensSomething(supportState));
				}
			}
		}
		return null;
	}

	/** Puts the item in the selected hand, fetching it from the inventory (or creative) if needed. */
	private boolean hold(Item item) {
		var inventory = MC.player.getInventory();
		if (inventory.getSelectedItem().is(item))
			return true;
		for (int i = 0; i < 9; i++) {
			if (inventory.getItem(i).is(item)) {
				inventory.setSelectedSlot(i);
				return true;
			}
		}
		int selected = inventory.getSelectedSlot();
		for (int i = 9; i < 36; i++) {
			if (inventory.getItem(i).is(item)) {
				MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, i, selected, ContainerInput.SWAP,
						MC.player);
				return true;
			}
		}
		if (MC.player.hasInfiniteMaterials()) {
			ItemStack stack = new ItemStack(item, item.getDefaultMaxStackSize());
			inventory.setItem(selected, stack);
			MC.gameMode.handleCreativeModeItemAdd(stack, 36 + selected);
			return true;
		}
		return false;
	}

	private int count(Item item) {
		int total = 0;
		for (int i = 0; i < 36; i++)
			if (MC.player.getInventory().getItem(i).is(item))
				total += MC.player.getInventory().getItem(i).getCount();
		return total;
	}

	private boolean has(Item item) {
		if (MC.player.hasInfiniteMaterials())
			return true;
		for (int i = 0; i < 36; i++)
			if (MC.player.getInventory().getItem(i).is(item))
				return true;
		return false;
	}

	/** The highest layer to build on yet. Blocks given up on don't hold the rest back. */
	private int lowestLayer() {
		if (!layers.getValue())
			return Integer.MAX_VALUE;
		return todo.stream().filter(p -> !skipped.contains(p) && !tried.contains(p)).mapToInt(BlockPos::getY).min().orElse(Integer.MAX_VALUE);
	}

	/** Looks for the next block, a slice of the list per tick so big builds stay smooth. */
	private Click next() {
		if (cursor == 0)
			missing.clear();
		double range = MC.player.blockInteractionRange() + 1;
		Vec3 eye = MC.player.getEyePosition();
		List<BlockPos> near = new ArrayList<>();
		for (BlockPos pos : todo)
			if (Vec3.atCenterOf(pos).distanceToSqr(eye) <= range * range)
				near.add(pos);
		// Lowest layer first, then the closest block on it.
		int lowest = lowestLayer();
		near.removeIf(p -> p.getY() > lowest);
		near.sort(Comparator.comparingInt((BlockPos p) -> p.getY())
				.thenComparingInt(p -> order(goals.get(p)))
				.thenComparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(eye)));
		int planned = 0;
		for (int i = cursor; i < near.size(); i++) {
			BlockPos pos = near.get(i);
			BlockState goal = goals.get(pos);
			BlockState now = MC.level.getBlockState(pos);
			Fix fix = fix(now, goal);
			Item item = fix != null ? fix.item()
					: (moreNeeded(now, goal) > 0 ? goal : first(goal)).getBlock().asItem();
			if (item != null && !has(item)) {
				missing.merge(new ItemStack(item).getHoverName().getString(), 1, Integer::sum);
				continue;
			}
			if (planned++ >= SEARCH_PER_TICK) {
				cursor = i;
				return null;
			}
			Click click = plan(pos, goal);
			if (click != null) {
				cursor = 0;
				return click;
			}
		}
		cursor = 0;
		return null;
	}

	/** Within a layer: full blocks, then what hangs on them, then what reacts to its neighbours. */
	private static int order(BlockState goal) {
		if (goal.getBlock() instanceof ObserverBlock)
			return 2;
		return goal.canOcclude() ? 0 : 1;
	}

	private void releaseSneak() {
		if (sneaking)
			MC.options.keyShift.setDown(false);
		sneaking = false;
	}

	@Override
	public void onTick(Pre event) {
		if (MC.player == null || MC.level == null)
			return;
		collect();
		if (!state.getValue() || wanted.isEmpty())
			return;
		// What could not be reached a while ago may be reachable now.
		if (++skipAge > 600) {
			skipAge = 0;
			skipped.clear();
			walks.clear();
		}
		if (--sincScan <= 0) {
			sincScan = 10;
			scan();
			if (todo.isEmpty()) {
				status = "Finished.";
				sendChatMessage(wrong.isEmpty() ? "AutoBuild: finished." :
						"AutoBuild: nothing left to place. " + wrong.size() + " blocks are wrong (shown red).");
				state.setValue(false);
				return;
			}
		}
		if (Priority.containerOpen() || MC.player.isUsingItem() || Priority.blocked(Priority.WORK)) {
			releaseSneak();
			walker.stop();
			walkingTo = null;
			target = null;
			return;
		}
		if (walkingTo != null) {
			Walker.Status result = walker.tick();
			if (result == Walker.Status.WORKING)
				return;
			if (walks.getOrDefault(walkingTo, 0) >= SIDES.length)
				(result == Walker.Status.FAILED ? skipped : tried).add(walkingTo);
			walkingTo = null;
			return;
		}
		if (wait > 0) {
			wait--;
			return;
		}

		if (target == null) {
			releaseSneak();
			target = next();
			aimed = 0;
			if (target == null) {
				if (cursor == 0 && !startWalk())
					status = todo.size() + " left. " + (missing.isEmpty()
							? "Move closer: the rest is too high or can't be reached."
							: "Missing: " + String.join(", ", missing.entrySet().stream()
									.map(e -> e.getKey() + " x" + e.getValue()).limit(4).toList()));
				return;
			}
		}

		BlockState goal = goals.get(target.pos());
		if (goal == null || (target.item() != null && !hold(target.item()))) {
			target = null;
			return;
		}

		// Turn toward the click point.
		float[] rot = angles(target.point());
		float max = turnSpeed.getValue();
		float dyaw = net.minecraft.util.Mth.wrapDegrees(rot[0] - MC.player.getYRot());
		float dpitch = rot[1] - MC.player.getXRot();
		MC.player.setYRot(MC.player.getYRot() + Math.max(-max, Math.min(max, dyaw)));
		MC.player.setXRot(MC.player.getXRot() + Math.max(-max, Math.min(max, dpitch)));
		boolean sneak = target.sneak();
		// Holding sneak would stop a click on the block itself from working.
		if (!sneak)
			releaseSneak();
		if (sneak && !sneaking) {
			MC.options.keyShift.setDown(true);
			sneaking = true;
		}
		// The server learns the new view at the end of the tick, so click on the next one.
		if (Math.abs(dyaw) > max || Math.abs(dpitch) > max || aimed++ == 0 || sneak && !MC.player.isShiftKeyDown()) {
			if (aimed > 40)
				target = null;
			return;
		}

		BlockHitResult hit = look(target.point());
		boolean good = hit != null && hit.getBlockPos().equals(target.support()) && (target.adjust()
				|| lands(target.pos(), goal, MC.player.getMainHandItem(), hit, MC.player.getYRot(), MC.player.getXRot()));
		if (good && InteractionUtils.interactBlock(hit, InteractionHand.MAIN_HAND)) {
			wait = delay.getValue().intValue();
			status = todo.size() + " left.";
			tried.clear();
			walks.clear();
			sincScan = Math.min(sincScan, 2);
		}
		target = null;
	}

	@Override
	public void onTick(Post event) {
	}

	@Override
	public void onRender(Render3DEvent event) {
		if (!preview.getValue())
			return;
		int drawn = 0;
		Vec3 eye = MC.player.getEyePosition();
		for (BlockPos pos : wrong)
			if (drawn++ < MAX_BOXES)
				event.getRenderer().drawBox(new AABB(pos), wrongColor, 1.0f);
		for (BlockPos pos : todo)
			if (Vec3.atCenterOf(pos).distanceToSqr(eye) < 24 * 24 && drawn++ < MAX_BOXES)
				event.getRenderer().drawBox(new AABB(pos).deflate(0.1), todoColor, 1.0f);
	}

	@Override
	public void buildPanel(Ui ui) {
		ui.note(status);
		if (state.getValue() && MC.player != null && !materials.isEmpty()) {
			ui.note("Still needed (you have):");
			materials.entrySet().stream().sorted(Map.Entry.<Item, Integer>comparingByValue().reversed()).limit(8)
					.forEach(e -> ui.note(new ItemStack(e.getKey()).getHoverName().getString() + " " + e.getValue() + " ("
							+ count(e.getKey()) + ")"));
		}
		ui.note("Place the blueprint in Litematica; it is picked up by itself.");
	}
}
