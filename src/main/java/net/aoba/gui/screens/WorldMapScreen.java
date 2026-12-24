package net.aoba.gui.screens;

import java.util.HashMap;
import java.util.Map;

import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.map.MapData;
import net.aoba.map.MapRenderer;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Drag to pan, scroll to zoom, right-click to add or edit a waypoint. */
public class WorldMapScreen extends Screen {
	private static final int REGION = 512;
	private static final Shader MAP = Shader.image(new Color(255, 255, 255));
	private static final Shader BACK = Shader.solid(new Color(18, 5, 8));
	private static final Shader BAR = Shader.solid(new Color(58, 13, 20, 235));
	private static final Shader GOLD = Shader.solid(new Color(230, 180, 34));
	private static final Shader PINK = Shader.solid(new Color(255, 45, 117));
	private static final Shader BONE = Shader.solid(new Color(244, 233, 220));

	private record Region(MapRenderer texture, int revision) {
	}

	private final WorldMap module;
	private final Map<Long, Region> regions = new HashMap<>();
	private MapData shown;
	private double centerX, centerZ;
	private float scale = 1f, targetScale = 1.5f;
	private long lastFrame = System.nanoTime();
	private boolean trails, grid;

	public WorldMapScreen(WorldMap module) {
		super(Component.nullToEmpty("World Map"));
		this.module = module;
		centerX = net.aoba.AobaClient.MC.player.getX();
		centerZ = net.aoba.AobaClient.MC.player.getZ();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY,
			final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		MapData data = module.getData();
		if (data == null)
			return;

		// Frame-rate independent easing.
		long now = System.nanoTime();
		float dt = (now - lastFrame) / 1_000_000_000f;
		lastFrame = now;
		scale += (targetScale - scale) * (1f - (float) Math.exp(-14f * dt));

		if (data != shown || trails != module.trails.getValue() || grid != module.grid.getValue()) {
			release();
			shown = data;
			trails = module.trails.getValue();
			grid = module.grid.getValue();
		}

		Renderer2D renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());
		renderer.drawBox(0, 0, width, height, BACK);

		// One texture per visible region; build at most two per frame.
		int budget = 2;
		int x0 = (int) Math.floor((centerX - width / 2.0 / scale) / REGION);
		int x1 = (int) Math.floor((centerX + width / 2.0 / scale) / REGION);
		int z0 = (int) Math.floor((centerZ - height / 2.0 / scale) / REGION);
		int z1 = (int) Math.floor((centerZ + height / 2.0 / scale) / REGION);
		for (int rz = z0; rz <= z1; rz++) {
			for (int rx = x0; rx <= x1; rx++) {
				long key = MapData.key(rx, rz);
				Integer revision = data.regions().get(key);
				if (revision == null)
					continue;
				Region region = regions.get(key);
				if ((region == null || region.revision != revision) && budget > 0) {
					budget--;
					MapRenderer texture = region == null ? new MapRenderer(REGION) : region.texture;
					texture.compose(data.tiles, rx * REGION, rz * REGION, trails, grid);
					region = new Region(texture, revision);
					regions.put(key, region);
				}
				if (region == null)
					continue;
				float left = (float) (width / 2.0 + (rx * REGION - centerX) * scale);
				float top = (float) (height / 2.0 + (rz * REGION - centerZ) * scale);
				renderer.drawTexturedQuad(region.texture.id, left, top, REGION * scale, REGION * scale, MAP);
			}
		}

		Font font = GuiManager.fontSetting.getValue().getRenderer();
		for (MapData.Waypoint point : data.waypoints) {
			if (!point.visible)
				continue;
			float px = screenX(point.x + 0.5), py = screenY(point.z + 0.5);
			WaypointRenderer.icon(renderer, point, px, py, 11);
			renderer.drawStringWithScale(point.name, px - font.width(point.name) / 2f, py + 8, BONE, 1f, font);
		}

		float px = screenX(minecraft.player.getX()), py = screenY(minecraft.player.getZ());
		double yaw = Math.toRadians(minecraft.player.getYRot());
		renderer.drawLine(px, py, px - (float) Math.sin(yaw) * 10, py + (float) Math.cos(yaw) * 10, 2, PINK);
		renderer.drawEllipse(px, py, 4, PINK);

		int bx = blockX(mouseX), bz = blockZ(mouseY);
		MapData.Tile tile = data.tiles.get(MapData.key(bx >> 4, bz >> 4));
		String info = bx + ", " + (tile == null ? "?" : tile.heights[(bz & 15) * 16 + (bx & 15)]) + ", " + bz;
		renderer.drawBox(0, 0, width, 18, BAR);
		renderer.drawBox(0, 18, width, 1, GOLD);
		renderer.drawStringWithScale(info, 8, 5, GOLD, 1f, font);
		String help = "Drag: move   Scroll: zoom   Right-click: waypoint";
		renderer.drawStringWithScale(help, width - font.width(help) - 8, 5, BONE, 1f, font);
	}

	private float screenX(double x) {
		return (float) (width / 2.0 + (x - centerX) * scale);
	}

	private float screenY(double z) {
		return (float) (height / 2.0 + (z - centerZ) * scale);
	}

	private int blockX(double mouseX) {
		return (int) Math.floor(centerX + (mouseX - width / 2.0) / scale);
	}

	private int blockZ(double mouseY) {
		return (int) Math.floor(centerZ + (mouseY - height / 2.0) / scale);
	}

	private void release() {
		regions.values().forEach(region -> region.texture.close());
		regions.clear();
	}

	@Override
	public void removed() {
		release();
		shown = null;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (event.button() != 0)
			return false;
		centerX -= dx / scale;
		centerZ -= dy / scale;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		targetScale = (float) Math.max(0.25, Math.min(8, targetScale * Math.pow(1.2, scrollY)));
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		MapData data = module.getData();
		if (event.button() != 1 || data == null)
			return super.mouseClicked(event, doubleClick);
		for (MapData.Waypoint point : data.waypoints) {
			if (point.visible && Math.hypot(screenX(point.x + 0.5) - event.x(),
					screenY(point.z + 0.5) - event.y()) < 8) {
				minecraft.gui.setScreen(WaypointScreen.edit(module, point));
				return true;
			}
		}
		int bx = blockX(event.x()), bz = blockZ(event.y());
		MapData.Tile tile = data.tiles.get(MapData.key(bx >> 4, bz >> 4));
		int by = tile == null ? minecraft.player.getBlockY() : tile.heights[(bz & 15) * 16 + (bx & 15)] + 1;
		minecraft.gui.setScreen(WaypointScreen.create(module, bx, by, bz));
		return true;
	}
}
