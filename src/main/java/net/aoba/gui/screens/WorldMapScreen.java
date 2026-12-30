package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.utils.types.MouseButton;
import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.map.MapData;
import net.aoba.map.MapRenderer;
import net.aoba.map.MapSfx;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Drag or WASD to pan, scroll to zoom at the cursor, Space to return to the
 * player, right-click for the waypoint menu.
 */
public class WorldMapScreen extends Screen {
	private static final int REGION = 512;
	private static final int KEY_W = InputConstants.KEY_W, KEY_A = InputConstants.KEY_A, KEY_S = InputConstants.KEY_S,
			KEY_D = InputConstants.KEY_D, KEY_SPACE = InputConstants.KEY_SPACE;
	private static final int RIGHT = InputConstants.KEY_RIGHT, LEFT = InputConstants.KEY_LEFT,
			DOWN = InputConstants.KEY_DOWN, UP = InputConstants.KEY_UP;
	private static final Shader MAP = Shader.image(new Color(255, 255, 255));
	private static final Shader BACK = Shader.solid(new Color(18, 5, 8));
	private static final Shader BAR = Shader.solid(new Color(58, 13, 20, 235));
	private static final Shader MENU = Shader.solid(new Color(18, 5, 8, 245));
	private static final Shader HOVER = Shader.solid(new Color(193, 18, 31));
	private static final Shader GOLD = Shader.solid(new Color(230, 180, 34));
	private static final Shader PINK = Shader.solid(new Color(255, 45, 117));
	private static final Shader BONE = Shader.solid(new Color(244, 233, 220));

	private record Region(MapRenderer texture, int revision, int step) {
	}

	private record Item(String label, Runnable action) {
	}

	private record Hit(float x, float y, float w, float h, Runnable action) {
	}

	private final WorldMap module;
	private final Map<Long, Region> regions = new HashMap<>();
	private final Set<Integer> held = new HashSet<>();
	private final List<Item> menu = new ArrayList<>();
	private final List<Hit> hits = new ArrayList<>();
	private MapData shown;
	private double centerX, centerZ;
	/** Blocks per second left over from a drag. */
	private double velocityX, velocityZ;
	private float scale = 1f, targetScale = 1.5f;
	/** Screen point that stays fixed while zooming. */
	private double zoomX, zoomY;
	private float menuX, menuY, menuOpen, intro;
	private int layer;
	/** The world map opens on the surface; the slice the player is in is one click away. */
	private boolean showCave;
	private boolean dragging, recentering, trails, grid, zoomedAtCursor;
	private long lastFrame = System.nanoTime(), lastDrag;

	public WorldMapScreen(WorldMap module) {
		super(Component.nullToEmpty("World Map"));
		this.module = module;
		centerX = net.aoba.AobaClient.MC.player.getX();
		centerZ = net.aoba.AobaClient.MC.player.getZ();
	}

	/** No vanilla blur or darkening behind this screen. */
	@Override
	public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY,
			final float a) {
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

		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		boolean animate = module.animations.getValue();
		move(dt, animate);
		intro = animate ? intro + (1f - intro) * (1f - (float) Math.exp(-10f * dt)) : 1f;
		menuOpen = animate ? menuOpen + (1f - menuOpen) * (1f - (float) Math.exp(-18f * dt)) : 1f;

		if (data != shown || layer != viewed() || trails != module.trails.getValue() || grid != module.grid.getValue()) {
			release();
			shown = data;
			layer = viewed();
			trails = module.trails.getValue();
			grid = module.grid.getValue();
		}

		Renderer2D renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());
		renderer.drawBox(0, 0, width, height, BACK);
		drawTiles(renderer, data);

		Font font = GuiManager.fontSetting.getValue().getRenderer();
		for (MapData.Waypoint point : data.waypoints) {
			if (!data.shows(point))
				continue;
			float px = screenX(point.x + 0.5), py = screenY(point.z + 0.5);
			boolean hover = Math.hypot(px - mouseX, py - mouseY) < 8;
			WaypointRenderer.icon(renderer, point, px, py, hover ? 14 : 11);
			if (animate && point == module.pinged)
				WaypointRenderer.ping(renderer, point, px, py, module.pingedAt);
			renderer.drawStringWithScale(point.name, px - font.width(point.name) / 2f, py + 9, BONE, 1f, font);
		}

		float px = screenX(minecraft.player.getX()), py = screenY(minecraft.player.getZ());
		double yaw = Math.toRadians(minecraft.player.getYRot());
		renderer.drawLine(px, py, px - (float) Math.sin(yaw) * 10, py + (float) Math.cos(yaw) * 10, 2, PINK);
		renderer.drawEllipse(px, py, 4, PINK);

		// Fade in from dark when the map opens.
		if (intro < 0.99f)
			renderer.drawBox(0, 0, width, height, Shader.solid(new Color(18, 5, 8, (int) (255 * (1 - intro)))));

		hits.clear();
		drawBars(renderer, font, data, mouseX, mouseY);
		drawMenu(renderer, font, mouseX, mouseY);
	}

	/** Keyboard panning, drag momentum, flying back to the player and zoom. */
	private void move(float dt, boolean animate) {
		double speed = 500 / scale * dt;
		double dx = (held(KEY_D, RIGHT) ? 1 : 0) - (held(KEY_A, LEFT) ? 1 : 0);
		double dz = (held(KEY_S, DOWN) ? 1 : 0) - (held(KEY_W, UP) ? 1 : 0);
		if (dx != 0 || dz != 0) {
			centerX += dx * speed;
			centerZ += dz * speed;
			recentering = false;
			velocityX = velocityZ = 0;
		}
		if (!dragging && animate) {
			centerX += velocityX * dt;
			centerZ += velocityZ * dt;
			double decay = Math.exp(-6 * dt);
			velocityX *= decay;
			velocityZ *= decay;
		}
		if (recentering) {
			double ease = animate ? 1 - Math.exp(-9 * dt) : 1;
			centerX += (minecraft.player.getX() - centerX) * ease;
			centerZ += (minecraft.player.getZ() - centerZ) * ease;
			if (Math.hypot(minecraft.player.getX() - centerX, minecraft.player.getZ() - centerZ) < 0.5)
				recentering = false;
		}
		float old = scale;
		scale += (targetScale - scale) * (animate ? 1f - (float) Math.exp(-14f * dt) : 1f);
		if (!recentering && zoomedAtCursor) {
			// Keep the block under the cursor where it is.
			centerX += (zoomX - width / 2.0) * (1 / old - 1 / scale);
			centerZ += (zoomY - height / 2.0) * (1 / old - 1 / scale);
		}
	}

	private boolean held(int letter, int arrow) {
		return held.contains(letter) || held.contains(arrow);
	}

	private int viewed() {
		return showCave ? module.layer : MapData.SURFACE;
	}

	private void drawTiles(Renderer2D renderer, MapData data) {
		// One texture per visible region, coarser the further out, built for a few milliseconds a frame.
		int step = scale >= 0.75f ? 1 : scale >= 0.375f ? 2 : scale >= 0.1875f ? 4 : 8;
		long end = System.nanoTime() + 8_000_000L;
		boolean built = false;
		Set<Long> visible = new HashSet<>();
		int x0 = (int) Math.floor((centerX - width / 2.0 / scale) / REGION);
		int x1 = (int) Math.floor((centerX + width / 2.0 / scale) / REGION);
		int z0 = (int) Math.floor((centerZ - height / 2.0 / scale) / REGION);
		int z1 = (int) Math.floor((centerZ + height / 2.0 / scale) / REGION);
		for (int rz = z0; rz <= z1; rz++) {
			for (int rx = x0; rx <= x1; rx++) {
				long key = MapData.key(rx, rz);
				Integer revision = data.regions(layer).get(key);
				if (revision == null)
					continue;
				visible.add(key);
				Region region = regions.get(key);
				boolean stale = region == null || region.revision != revision || region.step != step;
				if (stale && (!built || System.nanoTime() < end)) {
					built = true;
					MapRenderer texture = region != null && region.step == step ? region.texture : null;
					if (texture == null) {
						if (region != null)
							region.texture.close();
						texture = new MapRenderer(REGION, step);
					}
					texture.compose(data.tiles(layer), data.tiles, rx * REGION, rz * REGION, trails, grid);
					region = new Region(texture, revision, step);
					regions.put(key, region);
				}
				if (region != null)
					renderer.drawTexturedQuad(region.texture.id, screenX(rx * (double) REGION),
							screenY(rz * (double) REGION), REGION * scale, REGION * scale, MAP);
			}
		}
		// Full detail textures are a megabyte each, so drop what has scrolled out of sight.
		if (regions.size() > visible.size() + 64)
			regions.entrySet().removeIf(entry -> {
				if (visible.contains(entry.getKey()))
					return false;
				entry.getValue().texture.close();
				return true;
			});
	}

	private void drawBars(Renderer2D renderer, Font font, MapData data, int mouseX, int mouseY) {
		float slide = (1 - intro) * -26;
		int bx = blockX(mouseX), bz = blockZ(mouseY);
		MapData.Tile tile = data.tiles(layer).get(MapData.key(bx >> 4, bz >> 4));
		String info = bx + ", " + (tile == null ? "?" : tile.heights[(bz & 15) * 16 + (bx & 15)]) + ", " + bz;
		renderer.drawBox(0, slide, width, 22, BAR);
		renderer.drawBox(0, slide + 22, width, 1, GOLD);
		if (layer != MapData.SURFACE)
			info += "   Cave view";
		renderer.drawStringWithScale(info, 8, slide + 7, GOLD, 1f, font);

		float x = width - 6;
		x = button(renderer, font, "Effects: " + onOff(module.animations.getValue()), x, slide + 4, mouseX, mouseY,
				() -> module.animations.setValue(!module.animations.getValue()));
		x = button(renderer, font, "Sounds: " + onOff(module.sounds.getValue()), x, slide + 4, mouseX, mouseY,
				() -> module.sounds.setValue(!module.sounds.getValue()));
		x = button(renderer, font, "Waypoints", x, slide + 4, mouseX, mouseY,
				() -> minecraft.gui.setScreen(WaypointScreen.list(module)));
		x = button(renderer, font, "Set: " + data.currentSet, x, slide + 4, mouseX, mouseY, () -> data.cycleSet(1));
		x = button(renderer, font, "Centre", x, slide + 4, mouseX, mouseY, () -> recentering = true);
		if (module.inCave())
			button(renderer, font, showCave ? "View: Cave" : "View: Surface", x, slide + 4, mouseX, mouseY,
					() -> showCave = !showCave);

		String help = "Drag or WASD: move   Scroll: zoom   Space: centre   Right-click: menu";
		renderer.drawStringWithScale(help, (width - font.width(help)) / 2f, height - 12 - slide, BONE, 1f, font);
	}

	private static String onOff(boolean on) {
		return on ? "On" : "Off";
	}

	/** Draws a button ending at right and returns where the next one ends. */
	private float button(Renderer2D renderer, Font font, String label, float right, float y, int mouseX, int mouseY,
			Runnable action) {
		float w = font.width(label) + 10, x = right - w;
		boolean hover = mouseX >= x && mouseX <= right && mouseY >= y && mouseY <= y + 14;
		renderer.drawRoundedBox(x, y, w, 14, 4, hover ? HOVER : MENU);
		renderer.drawStringWithScale(label, x + 5, y + 3, hover ? GOLD : BONE, 1f, font);
		hits.add(new Hit(x, y, w, 14, action));
		return x - 4;
	}

	private void drawMenu(Renderer2D renderer, Font font, int mouseX, int mouseY) {
		if (menu.isEmpty())
			return;
		float w = 92, h = menu.size() * 16 + 6;
		float shownH = h * menuOpen;
		renderer.drawRoundedBox(menuX - 1, menuY - 1, w + 2, shownH + 2, 6, GOLD);
		renderer.drawRoundedBox(menuX, menuY, w, shownH, 5, MENU);
		for (int i = 0; i < menu.size(); i++) {
			Item item = menu.get(i);
			float y = menuY + 3 + i * 16;
			if (y + 14 > menuY + shownH)
				break;
			boolean hover = mouseX >= menuX && mouseX <= menuX + w && mouseY >= y && mouseY < y + 16;
			if (hover)
				renderer.drawRoundedBox(menuX + 3, y, w - 6, 15, 3, HOVER);
			renderer.drawStringWithScale(item.label, menuX + (hover ? 11 : 8), y + 4, hover ? GOLD : BONE, 1f,
					font);
		}
	}

	private void openMenu(MapData data, double mouseX, double mouseY) {
		menu.clear();
		MapData.Waypoint on = null;
		for (MapData.Waypoint point : data.waypoints)
			if (data.shows(point)
					&& Math.hypot(screenX(point.x + 0.5) - mouseX, screenY(point.z + 0.5) - mouseY) < 8)
				on = point;
		if (on != null) {
			MapData.Waypoint point = on;
			menu.add(new Item("Go here", () -> go(point.x, point.death ? Integer.valueOf(point.y) : null, point.z)));
			menu.add(new Item("Edit", () -> minecraft.gui.setScreen(WaypointScreen.edit(module, point))));
			menu.add(new Item("Delete", () -> {
				data.waypoints.remove(point);
				data.save();
				MapSfx.DELETE.play();
			}));
		} else {
			int bx = blockX(mouseX), bz = blockZ(mouseY);
			MapData.Tile tile = data.tiles(layer).get(MapData.key(bx >> 4, bz >> 4));
			int by = tile == null ? minecraft.player.getBlockY() : tile.heights[(bz & 15) * 16 + (bx & 15)] + 1;
			menu.add(new Item("Go here", () -> go(bx, null, bz)));
			menu.add(new Item("New waypoint",
					() -> minecraft.gui.setScreen(WaypointScreen.create(module, bx, by, bz))));
		}
		menuX = (float) Math.min(mouseX, width - 96);
		menuY = (float) Math.min(mouseY, height - menu.size() * 16 - 10);
		menuOpen = 0;
		MapSfx.CLICK.play();
	}

	private void go(int x, Integer y, int z) {
		if (module.goTo(x, y, z))
			onClose();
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
		held.clear();
		dragging = false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (event.button() != MouseButton.LEFT)
			return false;
		long now = System.nanoTime();
		double seconds = Math.max(0.004, Math.min(0.1, (now - lastDrag) / 1_000_000_000.0));
		lastDrag = now;
		centerX -= dx / scale;
		centerZ -= dy / scale;
		// Smoothed so one jittery sample doesn't fling the map.
		velocityX = velocityX * 0.5 - dx / scale / seconds * 0.5;
		velocityZ = velocityZ * 0.5 - dy / scale / seconds * 0.5;
		dragging = true;
		recentering = false;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragging = false;
		// No fling if the mouse had stopped before letting go.
		if (System.nanoTime() - lastDrag > 80_000_000L)
			velocityX = velocityZ = 0;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		zoomedAtCursor = true;
		zoomX = mouseX;
		zoomY = mouseY;
		float next = (float) Math.max(1 / 32.0, Math.min(8, targetScale * Math.pow(1.25, scrollY)));
		if (next != targetScale)
			(scrollY > 0 ? MapSfx.ZOOM_IN : MapSfx.ZOOM_OUT).play();
		targetScale = next;
		menu.clear();
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		MapData data = module.getData();
		if (data == null)
			return super.mouseClicked(event, doubleClick);
		velocityX = velocityZ = 0;
		if (event.button() == MouseButton.RIGHT) {
			openMenu(data, event.x(), event.y());
			return true;
		}
		if (event.button() == MouseButton.LEFT) {
			if (!menu.isEmpty()) {
				int index = (int) Math.floor((event.y() - menuY - 3) / 16);
				Item item = event.x() >= menuX && event.x() <= menuX + 92 && index >= 0 && index < menu.size()
						? menu.get(index)
						: null;
				menu.clear();
				if (item != null) {
					MapSfx.CLICK.play();
					item.action.run();
				}
				return true;
			}
			for (Hit hit : hits) {
				if (event.x() >= hit.x && event.x() <= hit.x + hit.w && event.y() >= hit.y
						&& event.y() <= hit.y + hit.h) {
					hit.action.run();
					MapSfx.CLICK.play();
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (key == KEY_SPACE) {
			recentering = true;
			velocityX = velocityZ = 0;
			MapSfx.CLICK.play();
			return true;
		}
		if (key == KEY_W || key == KEY_A || key == KEY_S || key == KEY_D || key == RIGHT || key == LEFT || key == DOWN
				|| key == UP) {
			held.add(key);
			menu.clear();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		held.remove(event.key());
		return super.keyReleased(event);
	}
}
