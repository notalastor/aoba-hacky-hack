package net.aoba.module.modules.world;

import java.util.ArrayList;
import java.util.List;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.ShaderSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.AABB;

/** Places a ready-made shape in front of or around you from the blocks on your hotbar. */
public class AutoBuild extends Module implements Render3DListener, TickListener {

	public enum Shape {
		SHELTER, WALL, PLATFORM, STAIRS, BRIDGE
	}

	private final EnumSetting<Shape> shape = EnumSetting.<Shape>builder().id("autobuild_shape").displayName("Shape")
			.description("Shelter: walls and a roof around you. Wall, Stairs and Bridge go the way you face.")
			.defaultValue(Shape.SHELTER).build();

	private final FloatSetting size = FloatSetting.builder().id("autobuild_size").displayName("Size")
			.description("Width of a wall or platform, length of stairs or a bridge.").defaultValue(5f).minValue(2f)
			.maxValue(8f).step(1f).build();

	private final FloatSetting height = FloatSetting.builder().id("autobuild_height").displayName("Height")
			.description("Height of a wall.").defaultValue(3f).minValue(1f).maxValue(5f).step(1f).build();

	private final FloatSetting perTick = FloatSetting.builder().id("autobuild_per_tick").displayName("Blocks Per Tick")
			.description("How fast to place. Lower it if a server drops blocks.").defaultValue(2f).minValue(1f)
			.maxValue(8f).step(1f).build();

	private final ShaderSetting color = ShaderSetting.builder().id("autobuild_color").displayName("Color")
			.description("Color of the blocks still to place.").defaultValue(Shader.solid(new Color(0f, 1f, 0f, 1f)))
			.build();

	private final List<BlockPos> plan = new ArrayList<>();
	private int idle;

	public AutoBuild() {
		super("AutoBuild");
		setCategory(Category.of("World"));
		setDescription("Builds a shelter, wall, platform, stairs or bridge for you.");
		addSettings(shape, size, height, perTick, color);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		plan.clear();
		idle = 0;
		if (MC.player != null)
			draw(MC.player.blockPosition(), MC.player.getDirection());
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		plan.clear();
	}

	@Override
	public void onToggle() {
	}

	/** Lists the shape's blocks, lowest and nearest first so each has something to stand on. */
	private void draw(BlockPos feet, Direction ahead) {
		Direction right = ahead.getClockWise();
		int n = size.getValue().intValue();
		switch (shape.getValue()) {
		case SHELTER -> {
			for (int y = 0; y <= 2; y++)
				for (int x = -1; x <= 1; x++)
					for (int z = -1; z <= 1; z++)
						if (Math.max(Math.abs(x), Math.abs(z)) == 1)
							plan.add(feet.offset(x, y, z));
			plan.add(feet.above(2));
		}
		case WALL -> {
			for (int y = 0; y < height.getValue().intValue(); y++)
				for (int i = 0; i < n; i++)
					plan.add(feet.relative(ahead, 2).relative(right, i - n / 2).above(y));
		}
		case PLATFORM -> {
			for (int x = -(n / 2); x <= n / 2; x++)
				for (int z = -(n / 2); z <= n / 2; z++)
					plan.add(feet.offset(x, -1, z));
		}
		case STAIRS -> {
			for (int i = 1; i <= n; i++) {
				// The block under each step gives it a face to be placed against.
				if (i > 1)
					plan.add(feet.relative(ahead, i).above(i - 2));
				plan.add(feet.relative(ahead, i).above(i - 1));
			}
		}
		case BRIDGE -> {
			for (int i = 1; i <= n; i++)
				plan.add(feet.relative(ahead, i).below());
		}
		}
	}

	private int blockSlot() {
		int selected = MC.player.getInventory().getSelectedSlot();
		if (usable(MC.player.getInventory().getItem(selected)))
			return selected;
		for (int i = 0; i < 9; i++)
			if (usable(MC.player.getInventory().getItem(i)))
				return i;
		return -1;
	}

	private boolean usable(ItemStack stack) {
		return stack.getItem() instanceof BlockItem item && !(item.getBlock() instanceof FallingBlock)
				&& item.getBlock().defaultBlockState().isSolid();
	}

	@Override
	public void onRender(Render3DEvent event) {
		for (BlockPos pos : plan)
			if (MC.level.getBlockState(pos).canBeReplaced())
				event.getRenderer().drawBox(new AABB(pos), color.getValue(), 1.0f);
	}

	@Override
	public void onTick(Pre event) {
		if (MC.player == null || MC.level == null || MC.gui.screen() != null || MC.player.isUsingItem())
			return;
		plan.removeIf(pos -> !MC.level.getBlockState(pos).canBeReplaced());
		if (plan.isEmpty()) {
			state.setValue(false);
			return;
		}
		int before = MC.player.getInventory().getSelectedSlot();
		int placed = 0;
		double reach = MC.player.blockInteractionRange();
		for (BlockPos pos : plan) {
			if (placed >= perTick.getValue().intValue())
				break;
			if (new AABB(pos).distanceToSqr(MC.player.getEyePosition()) > reach * reach
					|| new AABB(pos).intersects(MC.player.getBoundingBox()) || InteractionUtils.getPlaceSide(pos) == null)
				continue;
			int slot = blockSlot();
			if (slot < 0) {
				sendChatMessage("AutoBuild stopped: no blocks on the hotbar.");
				state.setValue(false);
				break;
			}
			MC.player.getInventory().setSelectedSlot(slot);
			if (InteractionUtils.placeBlock(pos, InteractionHand.MAIN_HAND))
				placed++;
		}
		MC.player.getInventory().setSelectedSlot(before);
		// Nothing left we can reach (or something is in the way): give up after ten seconds, time enough to walk closer.
		idle = placed == 0 ? idle + 1 : 0;
		if (idle > 200) {
			sendChatMessage("AutoBuild stopped: " + plan.size() + " blocks out of reach.");
			state.setValue(false);
		}
	}

	@Override
	public void onTick(Post event) {
	}
}
