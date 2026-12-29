package net.aoba.module.modules.world;

import net.aoba.utils.player.Priority;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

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
import net.aoba.module.modules.world.printer.Schematic;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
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

	private record Click(BlockPos pos, BlockPos support, Direction face, Vec3 point, boolean adjust) {
	}

	private final FloatSetting delay = FloatSetting.builder().id("autobuild_delay").displayName("Delay")
			.description("Ticks to wait after each block. Raise it if a server drops blocks.").defaultValue(1f)
			.minValue(0f).maxValue(10f).step(1f).build();
	private final FloatSetting turnSpeed = FloatSetting.builder().id("autobuild_turn_speed").displayName("Turn Speed")
			.description("Degrees per tick your view turns toward the next block.").defaultValue(90f).minValue(10f)
			.maxValue(180f).step(5f).build();
	private final BooleanSetting preview = BooleanSetting.builder().id("autobuild_preview").displayName("Preview")
			.description("Outlines what is left to build, and wrong blocks in red.").defaultValue(true).build();
	private final StringSetting file = StringSetting.builder().id("autobuild_file").displayName("Schematic")
			.defaultValue("").build();
	private final StringSetting placement = StringSetting.builder().id("autobuild_placement").displayName("Placement")
			.defaultValue("").build();

	private final Shader todoColor = Shader.solid(new Color(0f, 1f, 1f, 1f));
	private final Shader wrongColor = Shader.solid(new Color(1f, 0f, 0f, 1f));

	/** World position to wanted state, lowest first. */
	private final List<Map.Entry<BlockPos, BlockState>> wanted = new ArrayList<>();
	private final Map<BlockPos, BlockState> goals = new java.util.HashMap<>();
	private final List<BlockPos> todo = new ArrayList<>(), wrong = new ArrayList<>();
	private final Map<String, Integer> missing = new TreeMap<>();
	private Click target;
	private int wait, aimed, cursor, sincScan;
	private String status = "Pick a schematic.";
	private boolean sneaking;

	public AutoBuild() {
		super("AutoBuild");
		setCategory(Category.of("World"));
		setDescription("Builds a schematic block by block, placing like a player does.");
		addSettings(delay, turnSpeed, preview, file, placement);
	}

	public static Path folder() {
		return MC.gameDirectory.toPath().resolve("schematics");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		target = null;
		wait = 0;
		if (MC.player == null)
			return;
		load(false);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		releaseSneak();
		wanted.clear();
		todo.clear();
		wrong.clear();
		target = null;
	}

	@Override
	public void onToggle() {
	}

	private static List<String> files() {
		try {
			Files.createDirectories(folder());
			try (Stream<Path> found = Files.walk(folder(), 3)) {
				return found.filter(Files::isRegularFile).map(p -> folder().relativize(p).toString().replace('\\', '/'))
						.filter(Schematic::supports).sorted(Comparator.naturalOrder()).toList();
			}
		} catch (IOException e) {
			return List.of();
		}
	}

	/** Reads the file and lays it out in the world, at the saved spot or in front of the player. */
	private void load(boolean here) {
		wanted.clear();
		todo.clear();
		wrong.clear();
		target = null;
		String name = file.getValue();
		if (name.isEmpty()) {
			status = "Pick a schematic in the menu. Files go in " + folder();
			sendChatMessage(status);
			return;
		}
		Schematic schematic;
		try {
			schematic = Schematic.load(folder().resolve(name), MC.level.holderLookup(Registries.BLOCK));
		} catch (Exception e) {
			status = "Can't read " + name + ": " + e.getMessage();
			sendChatMessage(status);
			return;
		}

		BlockPos origin = null;
		int turns = 0;
		String[] saved = placement.getValue().split("\\|", 2);
		if (saved.length == 2 && saved[0].equals(name)) {
			String[] n = saved[1].split(",");
			try {
				turns = Integer.parseInt(n[3]);
				origin = new BlockPos(Integer.parseInt(n[0]), Integer.parseInt(n[1]), Integer.parseInt(n[2]));
			} catch (RuntimeException ignored) {
				// A hand-edited config: place it afresh.
			}
		}
		Rotation rotation = Rotation.values()[Math.floorMod(turns, 4)];
		if (here || origin == null) {
			// Just in front of the player, centred sideways.
			Direction ahead = MC.player.getDirection();
			boolean swap = turns % 2 != 0;
			int w = swap ? schematic.sizeZ() : schematic.sizeX(), l = swap ? schematic.sizeX() : schematic.sizeZ();
			BlockPos feet = MC.player.blockPosition();
			origin = switch (ahead) {
			case EAST -> feet.offset(2, 0, -l / 2);
			case WEST -> feet.offset(-1 - w, 0, -l / 2);
			case SOUTH -> feet.offset(-w / 2, 0, 2);
			default -> feet.offset(-w / 2, 0, -1 - l);
			};
			placement.setValue(name + "|" + origin.getX() + "," + origin.getY() + "," + origin.getZ() + "," + turns);
		}

		// Rotating moves blocks to negative coordinates; bring the lowest corner back to the origin.
		int shiftX = 0, shiftZ = 0;
		for (BlockPos pos : schematic.blocks().keySet()) {
			BlockPos turned = pos.rotate(rotation);
			shiftX = Math.min(shiftX, turned.getX());
			shiftZ = Math.min(shiftZ, turned.getZ());
		}
		for (var entry : schematic.blocks().entrySet()) {
			BlockPos pos = entry.getKey().rotate(rotation).offset(origin.getX() - shiftX, origin.getY(),
					origin.getZ() - shiftZ);
			BlockState state = entry.getValue().rotate(rotation);
			if (buildable(state))
				wanted.add(Map.entry(pos, state));
		}
		goals.clear();
		for (var entry : wanted)
			goals.put(entry.getKey(), entry.getValue());
		wanted.sort(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> e) -> e.getKey().getY()));
		sincScan = 0;
		scan();
		status = name + " at " + origin.toShortString() + ": " + todo.size() + " blocks to place.";
		sendChatMessage(status);
	}

	/** Upper halves and bed heads appear by themselves; liquids and portals can't be placed. */
	private static boolean buildable(BlockState state) {
		if (state.getBlock() instanceof LiquidBlock || state.getBlock().asItem() == net.minecraft.world.item.Items.AIR)
			return false;
		String half = value(state, "half"), part = value(state, "part");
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

	/** Repeater delay and comparator mode are set by clicking the placed block. */
	private static boolean needsAdjusting(BlockState now, BlockState goal) {
		if (now.getBlock() != goal.getBlock())
			return false;
		if (goal.getBlock() instanceof RepeaterBlock)
			return !value(now, "delay").equals(value(goal, "delay"));
		return goal.getBlock() instanceof ComparatorBlock && !value(now, "mode").equals(value(goal, "mode"));
	}

	private static boolean doubleSlabPending(BlockState now, BlockState goal) {
		return now.getBlock() == goal.getBlock() && goal.getBlock() instanceof SlabBlock
				&& goal.getValue(SlabBlock.TYPE) == SlabType.DOUBLE && now.getValue(SlabBlock.TYPE) != SlabType.DOUBLE;
	}

	private void scan() {
		todo.clear();
		wrong.clear();
		for (var entry : wanted) {
			BlockPos pos = entry.getKey();
			if (!MC.level.hasChunkAt(pos))
				continue;
			BlockState now = MC.level.getBlockState(pos), goal = entry.getValue();
			if (now.canBeReplaced() && now.getBlock() != goal.getBlock() || doubleSlabPending(now, goal)
					|| needsAdjusting(now, goal))
				todo.add(pos);
			else if (!matches(now, goal))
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

	private boolean lands(BlockPos pos, BlockState goal, ItemStack stack, BlockHitResult hit, float yaw, float pitch) {
		BlockPlaceContext context = new BlockPlaceContext(MC.player, InteractionHand.MAIN_HAND, stack, hit);
		if (!context.getClickedPos().equals(pos))
			return false;
		BlockState result = simulate(stack, hit, yaw, pitch);
		if (result == null)
			return false;
		// The first half of a double slab is any single slab.
		if (goal.getBlock() instanceof SlabBlock && goal.getValue(SlabBlock.TYPE) == SlabType.DOUBLE)
			return result.getBlock() == goal.getBlock();
		return matches(result, goal);
	}

	/** A way to click this position into its wanted state from where the player stands. */
	private Click plan(BlockPos pos, BlockState goal) {
		BlockState now = MC.level.getBlockState(pos);
		if (needsAdjusting(now, goal)) {
			// Any spot on it will do; try several in case something is in the way of the middle.
			for (double a : SPOTS) {
				for (double b : SPOTS) {
					Vec3 point = Vec3.atBottomCenterOf(pos).add(a, 0.1, b);
					BlockHitResult hit = look(point);
					if (hit != null && hit.getBlockPos().equals(pos))
						return new Click(pos, pos, hit.getDirection(), point, true);
				}
			}
			return null;
		}
		if (!(goal.getBlock().asItem() instanceof BlockItem item))
			return null;
		ItemStack stack = new ItemStack(item);
		// Sand and gravel only once there is something under them.
		if (goal.getBlock() instanceof FallingBlock && MC.level.getBlockState(pos.below()).canBeReplaced())
			return null;
		// A half-built double slab can also be finished by clicking the slab itself.
		boolean half = doubleSlabPending(now, goal);
		for (int i = 0; i < (half ? 12 : 6); i++) {
			Direction face = Direction.values()[i % 6].getOpposite();
			BlockPos support = i < 6 ? pos.relative(Direction.values()[i]) : pos;
			BlockState supportState = MC.level.getBlockState(support);
			if (i < 6 && supportState.canBeReplaced())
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
						return new Click(pos, support, hit.getDirection(), hit.getLocation(), false);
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

	private boolean has(Item item) {
		if (MC.player.hasInfiniteMaterials())
			return true;
		for (int i = 0; i < 36; i++)
			if (MC.player.getInventory().getItem(i).is(item))
				return true;
		return false;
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
		near.sort(Comparator.comparingInt((BlockPos p) -> p.getY())
				.thenComparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(eye)));
		int tried = 0;
		for (int i = cursor; i < near.size(); i++) {
			BlockPos pos = near.get(i);
			BlockState goal = goals.get(pos);
			// Setting a repeater or comparator needs nothing in hand.
			if (!needsAdjusting(MC.level.getBlockState(pos), goal) && !has(goal.getBlock().asItem())) {
				missing.merge(goal.getBlock().getName().getString(), 1, Integer::sum);
				continue;
			}
			if (tried++ >= SEARCH_PER_TICK) {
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

	private void releaseSneak() {
		if (sneaking)
			MC.options.keyShift.setDown(false);
		sneaking = false;
	}

	@Override
	public void onTick(Pre event) {
		if (MC.player == null || MC.level == null || wanted.isEmpty())
			return;
		if (--sincScan <= 0) {
			sincScan = 10;
			scan();
			if (todo.isEmpty()) {
				sendChatMessage(wrong.isEmpty() ? "AutoBuild: finished." :
						"AutoBuild: nothing left to place. " + wrong.size() + " blocks are wrong (shown red).");
				state.setValue(false);
				return;
			}
		}
		if (Priority.containerOpen() || MC.player.isUsingItem() || Priority.blocked(Priority.WORK)) {
			releaseSneak();
			target = null;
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
				if (cursor == 0)
					status = todo.size() + " left. " + (missing.isEmpty()
							? "Move closer or to another side."
							: "Missing: " + String.join(", ", missing.entrySet().stream()
									.map(e -> e.getKey() + " x" + e.getValue()).limit(4).toList()));
				return;
			}
		}

		BlockState goal = goals.get(target.pos());
		if (goal == null || (!target.adjust() && !hold(goal.getBlock().asItem()))) {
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
		boolean sneak = !target.adjust() && clickOpensSomething(MC.level.getBlockState(target.support()));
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
		List<String> found = files();
		if (found.isEmpty())
			ui.note("Put .litematic, .schem or .nbt files in " + folder());
		for (String name : found)
			ui.choice("schematic:" + name, name, name.equals(file.getValue()), () -> {
				file.setValue(name);
				if (state.getValue())
					load(false);
				else
					status = "Stand where the build should start, then turn AutoBuild on.";
			});
		ui.button("move", "Move build to me", () -> {
			if (!state.getValue())
				state.setValue(true);
			load(true);
		});
		ui.button("rotate", "Rotate 90 degrees", () -> {
			String[] saved = placement.getValue().split("\\|", 2);
			String[] n = saved.length == 2 ? saved[1].split(",") : new String[0];
			if (n.length != 4)
				return;
			placement.setValue(saved[0] + "|" + n[0] + "," + n[1] + "," + n[2] + "," + (Integer.parseInt(n[3].trim()) + 1) % 4);
			if (state.getValue())
				load(false);
		});
	}
}
