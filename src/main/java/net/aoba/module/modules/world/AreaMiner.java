package net.aoba.module.modules.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.gui.theme.Theme;
import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.path.Walker;
import net.aoba.utils.player.Priority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.AABB;

/**
 * Clears a box, top layer first, with its own route finding. A block it cannot reach is set
 * aside and tried once more at the end instead of stopping the whole job.
 */
public class AreaMiner extends TickModule implements Render3DListener {
	private final FloatSetting size = number("size", "Radius", 4f, 1f, 32f, 1f);
	private final FloatSetting down = number("down", "Layers Down", 3f, 0f, 64f, 1f);
	private final FloatSetting up = number("up", "Layers Up", 2f, 0f, 32f, 1f);
	private final StringSetting first = text("corner1", "Corner 1 (x y z)", "");
	private final StringSetting second = text("corner2", "Corner 2 (x y z)", "");
	private final StringSetting only = text("only", "Only Blocks (names)", "");
	private final BooleanSetting hurt = flag("stop_damage", "Stop On Damage", true);

	private final Walker walker = new Walker();
	private final Set<BlockPos> skipped = new HashSet<>();
	private final net.aoba.rendering.MarkerStyle style = new net.aoba.rendering.MarkerStyle(this);
	private BlockPos min, max, target;
	private boolean retried;
	private float health;
	private int mined, idle;

	public AreaMiner() {
		super("AreaMiner", "World", "Mines out an area, walking, climbing and digging to whatever it needs.");
	}

	private static BlockPos parse(String text) {
		String[] parts = text.trim().split("[ ,]+");
		if (parts.length != 3)
			return null;
		try {
			return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	@Override
	protected void start() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		skipped.clear();
		target = min = null;
		retried = false;
		mined = idle = 0;
	}

	@Override
	protected void stop() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		walker.stop();
	}

	private void bounds() {
		BlockPos a = parse(first.getValue()), b = parse(second.getValue());
		if (a == null || b == null) {
			BlockPos me = MC.player.blockPosition();
			int r = size.getValue().intValue();
			a = me.offset(-r, -down.getValue().intValue(), -r);
			b = me.offset(r, up.getValue().intValue() - 1, r);
		}
		min = BlockPos.min(a, b);
		max = BlockPos.max(a, b);
		health = MC.player.getHealth();
	}

	private boolean wanted(BlockPos pos) {
		if (!Walker.diggable(pos))
			return false;
		if (only.getValue().isBlank())
			return true;
		String name = BuiltInRegistries.BLOCK.getKey(MC.level.getBlockState(pos).getBlock()).getPath();
		for (String part : only.getValue().split(","))
			if (!part.isBlank() && name.contains(part.trim().toLowerCase()))
				return true;
		return false;
	}

	/** Highest first, then closest. Blocks with an open side come before buried ones. */
	private BlockPos pick() {
		List<BlockPos> all = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(min, max))
			if (!skipped.contains(pos) && wanted(pos))
				all.add(pos.immutable());
		BlockPos me = MC.player.blockPosition();
		Comparator<BlockPos> order = Comparator.comparingInt((BlockPos p) -> -p.getY())
				.thenComparingInt(p -> open(p) ? 0 : 1).thenComparingDouble(p -> p.distSqr(me));
		return all.stream().min(order).orElse(null);
	}

	private boolean open(BlockPos pos) {
		for (Direction side : Direction.values())
			if (MC.level.getBlockState(pos.relative(side)).isAir())
				return true;
		return false;
	}

	@Override
	protected void tick() {
		if (min == null)
			bounds();
		if (hurt.getValue() && MC.player.getHealth() < health - 0.5f) {
			finish("stopped, you took damage.");
			return;
		}
		health = MC.player.getHealth();
		if (Priority.containerOpen() || MC.player.isUsingItem() || Priority.blocked(Priority.WORK))
			return;
		if (target == null) {
			target = pick();
			if (target == null) {
				if (!skipped.isEmpty() && !retried) {
					retried = true;
					skipped.clear();
					return;
				}
				// Gravel and sand may still be falling.
				if (++idle < 20)
					return;
				finish("done, " + mined + " blocks mined"
						+ (skipped.isEmpty() ? "." : ", " + skipped.size() + " could not be reached."));
				return;
			}
			idle = 0;
			walker.mine(target);
		}
		switch (walker.tick()) {
			case DONE -> {
				mined++;
				target = null;
			}
			case FAILED -> {
				skipped.add(target);
				target = null;
			}
			default -> {
			}
		}
	}

	@Override
	public void onRender(Render3DEvent event) {
		if (min != null)
			// Outline only: a filled area would hide what is being mined.
			event.getRenderer().drawBox(new AABB(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1,
					max.getZ() + 1), Theme.solid(0), Theme.solid(Theme.hud(0)), 1.5f);
		if (target != null)
			style.draw(event.getRenderer(), new AABB(target));
	}
}
