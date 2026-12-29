package net.aoba.module.modules.render;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.map.MapData;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.Priority;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Outlines newly generated chunks and chunks someone generated before, and can turn the view along a line of the
 * older ones. The verdicts are the minimap's, so this keeps the minimap on.
 */
public class ChunkTrails extends Module implements Render3DListener, TickListener {

	private static final int LOOK_AHEAD = 8;

	private final BooleanSetting showNew = BooleanSetting.builder().id("chunktrails_new").displayName("Show New")
			.description("Pink outlines on newly generated chunks.").defaultValue(true).build();
	private final BooleanSetting showOld = BooleanSetting.builder().id("chunktrails_old").displayName("Show Old")
			.description("Green outlines on chunks generated earlier.").defaultValue(true).build();
	private final BooleanSetting follow = BooleanSetting.builder().id("chunktrails_follow").displayName("Follow Trail")
			.description("Turns your view along the old chunks ahead. Move with AutoWalk, a boat or elytra.")
			.defaultValue(false).build();
	private final FloatSetting drop = FloatSetting.builder().id("chunktrails_height").displayName("Height")
			.description("Blocks above (or below) your feet to draw at.").defaultValue(-1f).minValue(-64f)
			.maxValue(16f).step(1f).build();

	private final Shader newColor = Shader.solid(new Color(255, 45, 117));
	private final Shader oldColor = Shader.solid(new Color(60, 200, 120));

	private float heading;
	private boolean steering;
	private int ticks;

	public ChunkTrails() {
		super("ChunkTrails");
		setCategory(Category.of("Render"));
		setDescription("Shows new and old chunks in the world and follows a trail of old ones.");
		addSettings(showNew, showOld, follow, drop);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		steering = false;
		ticks = 0;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	private static WorldMap map() {
		return Aoba.getInstance().moduleManager.worldmap;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null)
			return;
		// Done here because settings load in no particular order.
		if (!map().state.getValue())
			map().state.setValue(true);
		if (!map().trails.getValue())
			map().trails.setValue(true);

		if (!follow.getValue()) {
			steering = false;
			return;
		}
		if (Priority.containerOpen() || Priority.blocked(Priority.WORK))
			return;
		if (!steering) {
			heading = MC.player.getYRot();
			steering = true;
			ticks = 0;
		}
		if (ticks++ % 10 == 0 && !aim()) {
			follow.setValue(false);
			sendChatMessage("ChunkTrails: no old chunks ahead, stopped following.");
			return;
		}
		float turn = Mth.wrapDegrees(heading - MC.player.getYRot());
		MC.player.setYRot(MC.player.getYRot() + Mth.clamp(turn, -5f, 5f));
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	/** Points the heading at the middle of the old chunks ahead. False if there are none. */
	private boolean aim() {
		MapData data = map().getData();
		if (data == null)
			return true;
		int cx = MC.player.getBlockX() >> 4, cz = MC.player.getBlockZ() >> 4;
		double sumX = 0, sumZ = 0;
		boolean found = false;
		for (int x = cx - LOOK_AHEAD; x <= cx + LOOK_AHEAD; x++) {
			for (int z = cz - LOOK_AHEAD; z <= cz + LOOK_AHEAD; z++) {
				MapData.Tile tile = data.tiles.get(MapData.key(x, z));
				if (tile == null || tile.trail != MapData.OLD)
					continue;
				double dx = (x << 4) + 8 - MC.player.getX(), dz = (z << 4) + 8 - MC.player.getZ();
				double far = Math.sqrt(dx * dx + dz * dz);
				if (far < 24 || far > LOOK_AHEAD * 16)
					continue;
				float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
				// Only ahead, so it never turns back the way it came.
				if (Math.abs(Mth.wrapDegrees(yaw - heading)) > 75)
					continue;
				sumX += dx / far;
				sumZ += dz / far;
				found = true;
			}
		}
		if (found)
			heading = (float) Math.toDegrees(Math.atan2(-sumX, sumZ));
		return found;
	}

	@Override
	public void onRender(Render3DEvent event) {
		MapData data = MC.player == null ? null : map().getData();
		if (data == null)
			return;
		int cx = MC.player.getBlockX() >> 4, cz = MC.player.getBlockZ() >> 4, range = 8;
		double y = MC.player.getBlockY() + drop.getValue();
		for (int x = cx - range; x <= cx + range; x++) {
			for (int z = cz - range; z <= cz + range; z++) {
				MapData.Tile tile = data.tiles.get(MapData.key(x, z));
				if (tile == null || tile.trail == MapData.UNKNOWN)
					continue;
				boolean fresh = tile.trail == MapData.NEW;
				if (!(fresh ? showNew : showOld).getValue())
					continue;
				// Inset so that neighbours' colours don't draw over each other.
				double x0 = (x << 4) + 0.5, z0 = (z << 4) + 0.5, x1 = x0 + 15, z1 = z0 + 15;
				Shader color = fresh ? newColor : oldColor;
				event.getRenderer().drawLine(new Vec3(x0, y, z0), new Vec3(x1, y, z0), color);
				event.getRenderer().drawLine(new Vec3(x1, y, z0), new Vec3(x1, y, z1), color);
				event.getRenderer().drawLine(new Vec3(x1, y, z1), new Vec3(x0, y, z1), color);
				event.getRenderer().drawLine(new Vec3(x0, y, z1), new Vec3(x0, y, z0), color);
			}
		}
	}
}
