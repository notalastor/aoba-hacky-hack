package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.gui.colors.Color;
import net.aoba.gui.theme.Theme;
import net.aoba.map.MapData;
import net.aoba.map.MapRenderer;
import net.aoba.map.MapSfx;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.Module;
import net.aoba.module.modules.movement.AutoPilot;
import net.aoba.module.modules.render.Privacy;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.Setting;
import net.aoba.utils.types.MouseButton;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * The world map in the client menu's own window: the map on the left, cards for
 * flying, chunk trails and finders on the right. Drag or WASD to pan, scroll to
 * zoom at the cursor, Space to return to the player, right-click to fly, walk or
 * mark a waypoint.
 */
public class WorldMapScreen extends AobaClickScreen {
	private static final int REGION = 512;
	private static final int KEY_W = InputConstants.KEY_W, KEY_A = InputConstants.KEY_A, KEY_S = InputConstants.KEY_S,
			KEY_D = InputConstants.KEY_D, KEY_SPACE = InputConstants.KEY_SPACE;
	private static final int RIGHT = InputConstants.KEY_RIGHT, LEFT = InputConstants.KEY_LEFT,
			DOWN = InputConstants.KEY_DOWN, UP = InputConstants.KEY_UP;
	private static final Shader MAP = Shader.image(new Color(255, 255, 255));
	/** Where the map sits inside the window. */
	private static final float MAP_X = 12, MAP_Y = 98, MAP_W = W - CARD_W - 38, MAP_H = H - MAP_Y - 12;

	private record Region(MapRenderer texture, int revision, int step) {
	}

	private record Item(String label, Runnable action) {
	}

	private final WorldMap module;
	private final Map<Long, Region> regions = new HashMap<>();
	private final Set<Integer> held = new HashSet<>();
	private final List<Item> menu = new ArrayList<>();
	private MapData shown;
	private double centerX, centerZ;
	/** Blocks per second left over from a drag. */
	private double velocityX, velocityZ;
	private float scale = 1f, targetScale = 1.5f;
	/** Window point that stays fixed while zooming. */
	private double zoomX, zoomY;
	private float menuX, menuY, menuOpen;
	private int viewLayer;
	/** The world map opens on the surface; the slice the player is in is one click away. */
	private boolean showCave;
	private boolean mapHeld, dragging, recentering, trails, grid, zoomedAtCursor;
	private long lastMove = System.nanoTime(), lastPan;

	public WorldMapScreen(WorldMap module) {
		this.module = module;
		expanded.add("map.fly");
		centerX = net.aoba.AobaClient.MC.player.getX();
		centerZ = net.aoba.AobaClient.MC.player.getZ();
	}

	@Override
	boolean onCards(float x, float y) {
		return x >= MAP_X + MAP_W + 6 && y >= MAP_Y;
	}

	private static float mapX() {
		return MAP_X + MAP_W / 2;
	}

	private static float mapY() {
		return MAP_Y + MAP_H / 2;
	}

	private static boolean onMap(double x, double y) {
		return x >= MAP_X && x < MAP_X + MAP_W && y >= MAP_Y && y < MAP_Y + MAP_H;
	}

	@Override
	void drawBody() {
		MapData data = module.getData();
		long now = System.nanoTime();
		float step = Math.min(0.1f, (now - lastMove) / 1_000_000_000f);
		lastMove = now;
		boolean animate = module.animations.getValue();
		if (data != null) {
			move(step, animate);
			menuOpen = animate ? menuOpen + (1f - menuOpen) * (1f - (float) Math.exp(-18f * step)) : 1f;
			if (data != shown || viewLayer != viewed() || trails != module.trails.getValue()
					|| grid != module.grid.getValue()) {
				release();
				shown = data;
				viewLayer = viewed();
				trails = module.trails.getValue();
				grid = module.grid.getValue();
			}
		}

		drawTitle(data);
		box(MAP_X - 1, MAP_Y - 1, MAP_W + 2, MAP_H + 2, 9, LINE);
		box(MAP_X, MAP_Y, MAP_W, MAP_H, 8, BAR);
		if (data != null) {
			clip(MAP_X + 2, MAP_Y + 2, MAP_W - 4, MAP_H - 4);
			drawMap(data, animate);
			drawMenu();
			unclip();
		}
		drawCards(mapCards(), MAP_X + MAP_W + 14, MAP_Y, CARD_W, MAP_H, 1, false);
	}

	/** The menu's header and tab row, with the map's own buttons as tabs. */
	private void drawTitle(MapData data) {
		renderer.drawEllipse(30, 28, 13, color(GOLD));
		renderer.drawEllipse(30, 28, 9, color(BAR));
		renderer.drawPolygon(23, 21, 14, 14,
				new float[] { 0.5f, 0, 1, 0.5f, 0.5f, 1, 0.5f, 0, 0.5f, 1, 0, 0.5f }, color(PINK));
		text("Sajjad's Edition", 52, 19, GOLD, 2f);

		if (data != null) {
			boolean pointed = onMap(mouseX, mouseY);
			int bx = pointed ? blockX(mouseX) : minecraft.player.getBlockX();
			int bz = pointed ? blockZ(mouseY) : minecraft.player.getBlockZ();
			MapData.Tile tile = data.tiles(viewLayer).get(MapData.key(bx >> 4, bz >> 4));
			String at = Privacy.blockX(bx) + ", "
					+ (!pointed ? minecraft.player.getBlockY()
							: tile == null ? "?" : tile.heights[(bz & 15) * 16 + (bx & 15)])
					+ ", " + Privacy.blockZ(bz);
			box(640, 17, 220, 22, 8, LINE);
			box(641, 18, 218, 20, 7, BAR);
			text(at, 650, 24, BONE, 1f);
			String where = dimensionName() + (viewLayer != MapData.SURFACE ? " - Cave" : "");
			text(where, 852 - font.width(where), 24, FADED, 1f);
		}

		boolean over = over(W - 40, 16, 24, 24);
		box(W - 40, 16, 24, 24, 7, over ? CRIMSON : BAR);
		text("x", W - 28 - font.width("x") * 0.75f, 21, BONE, 1.5f);
		hit("close", W - 40, 16, 24, 24, this::onClose);

		renderer.drawBox(1, 54, W - 2, 1, color(LINE));
		renderer.drawBox(1, 90, W - 2, 1, color(LINE));
		if (data == null)
			return;
		float x = 14;
		x = tab("World Map", x, true, () -> recentering = true);
		x = tab("Centre", x, false, () -> recentering = true);
		x = tab("Waypoints", x, false, () -> minecraft.gui.setScreen(WaypointScreen.list(module)));
		x = tab("Set: " + data.currentSet, x, false, () -> data.cycleSet(1));
		if (module.inCave())
			x = tab(showCave ? "Cave" : "Surface", x, false, () -> showCave = !showCave);
		String help = "Drag: move   Scroll: zoom   Space: centre   Right-click: fly, walk, waypoint";
		if (x + font.width(help) + 20 < W)
			text(help, W - 16 - font.width(help), 68, FADED, 1f);
	}

	private float tab(String name, float x, boolean active, Runnable action) {
		float w = font.width(name) * 1.15f + 26;
		float t = ease("maptab." + name, active || over(x, 58, w, 30) ? 1 : 0);
		if (t > 0.02f)
			box(x, 59, w, 28, 7, alpha(TRACK, 0.75f * t));
		text(name, x + 13, 68, active ? GOLD : mix(FADED, BONE, t), 1.15f);
		if (active)
			box(x + 6, 87, w - 12, 3, 1.5f, GOLD);
		hit("maptab." + name, x, 58, w, 32, () -> {
			GuiSfx.CLICK.play();
			action.run();
		});
		return x + w + 4;
	}

	private void drawMap(MapData data, boolean animate) {
		drawTiles(data);
		for (MapData.Waypoint point : data.waypoints) {
			if (!data.shows(point))
				continue;
			float px = screenX(point.x + 0.5), py = screenY(point.z + 0.5);
			if (!onMap(px, py))
				continue;
			boolean near = Math.hypot(px - mouseX, py - mouseY) < 10;
			WaypointRenderer.icon(renderer, point, px, py, near ? 16 : 13);
			if (animate && point == module.pinged)
				WaypointRenderer.ping(renderer, point, px, py, module.pingedAt);
			float w = font.width(point.name);
			box(px - w / 2 - 4, py + 10, w + 8, 12, 4, alpha(VOID, 0.85f));
			text(point.name, px - w / 2, py + 12, BONE, 1f);
		}
		float px = screenX(minecraft.player.getX()), py = screenY(minecraft.player.getZ());
		double yaw = Math.toRadians(minecraft.player.getYRot());
		if (onMap(px, py)) {
			arrow(renderer, px, py, yaw, 11, Theme.solid(0xE0000000));
			arrow(renderer, px, py, yaw, 8.5f, Theme.solid(Theme.client(0)));
		}
	}

	private void drawMenu() {
		if (menu.isEmpty())
			return;
		float w = 118, h = (menu.size() * 18 + 8) * menuOpen;
		box(menuX - 1, menuY - 1, w + 2, h + 2, 9, GOLD);
		box(menuX, menuY, w, h, 8, CARD);
		for (int i = 0; i < menu.size(); i++) {
			Item item = menu.get(i);
			float y = menuY + 4 + i * 18;
			if (y + 16 > menuY + h)
				break;
			boolean lit = over(menuX, y, w, 18);
			if (lit)
				box(menuX + 4, y, w - 8, 17, 5, CRIMSON);
			text(item.label, menuX + 10, y + 5, lit ? BONE : FADED, 1f);
		}
	}

	// ---- cards

	private static AutoPilot pilot() {
		return Aoba.getInstance().moduleManager.autopilot;
	}

	private static Integer number(String text) {
		try {
			return (int) Math.floor(Double.parseDouble(text.trim().replace(",", "")));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private List<Card> mapCards() {
		List<Card> cards = new ArrayList<>();
		AutoPilot pilot = pilot();
		cards.add(new Card("map.fly", "Fly to", pilot.state.getValue() ? "Flying" : "Destination", null, null,
				this::flyBody));
		var all = Aoba.getInstance().moduleManager;
		for (Module tool : List.of(all.autopilot, all.elytraFly, all.chunktrails, all.basealert, all.chestesp,
				all.logoutspots, all.anchorhunter, all.privacy, all.worldmap)) {
			boolean on = tool.state.getValue();
			cards.add(new Card(tool.getName(), tool == module ? "Map" : tool.getName(), on ? "Enabled" : "Disabled",
					on, () -> {
						tool.toggle();
						(tool.state.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
					}, panel -> {
						// The destination and mode are on the card above.
						for (Setting<?> setting : tool.getSettings())
							if (setting != tool.state && !setting.ID.equals("autopilot_x")
									&& !setting.ID.equals("autopilot_z") && !setting.ID.equals("autopilot_mode"))
								panel.setting(setting);
						resetColors(panel, tool);
					}));
		}
		return cards;
	}

	private void flyBody(Panel panel) {
		AutoPilot pilot = pilot();
		// Typed numbers are masked like every other coordinate once the box is left.
		Integer x = number(pilot.targetX()), z = number(pilot.targetZ());
		panel.masked("x", "X", pilot.targetX(), x == null ? pilot.targetX() : Privacy.blockX(x), pilot::setTargetX);
		panel.masked("z", "Z", pilot.targetZ(), z == null ? pilot.targetZ() : Privacy.blockZ(z), pilot::setTargetZ);
		for (AutoPilot.FlightMode mode : AutoPilot.FlightMode.values())
			panel.choice("mode." + mode, mode == AutoPilot.FlightMode.Normal ? "Normal" : "Pitch 40",
					pilot.mode() == mode, () -> pilot.setMode(mode));
		panel.gap(4);
		boolean flying = pilot.state.getValue();
		panel.button("fly", flying ? "Stop" : "Fly there", () -> {
			pilot.state.setValue(!flying);
			if (!flying)
				onClose();
		});
		panel.button("walk", "Walk there", () -> {
			Integer gx = number(pilot.targetX()), gz = number(pilot.targetZ());
			if (gx != null && gz != null)
				go(gx, null, gz);
		});
		panel.note(pilot.status());
		if (net.aoba.AobaClient.MC.level.dimension() == net.minecraft.world.level.Level.NETHER)
			panel.note("Server seed and resuming a trip are on the AutoPilot menu card.");
	}

	private static void arrow(Renderer2D renderer, float x, float y, double yaw, float size, Shader shader) {
		// Same convention as yaw: 0 points down the screen.
		float fx = -(float) Math.sin(yaw), fy = (float) Math.cos(yaw), rx = -fy, ry = fx;
		float[] xs = { x + fx * size, x - fx * size * 0.8f + rx * size * 0.7f, x - fx * size * 0.3f,
				x - fx * size * 0.8f - rx * size * 0.7f };
		float[] ys = { y + fy * size, y - fy * size * 0.8f + ry * size * 0.7f, y - fy * size * 0.3f,
				y - fy * size * 0.8f - ry * size * 0.7f };
		float left = x - size * 2, top = y - size * 2, w = size * 4;
		int[] order = { 0, 1, 2, 0, 2, 3 };
		float[] tris = new float[12];
		for (int i = 0; i < order.length; i++) {
			tris[i * 2] = (xs[order[i]] - left) / w;
			tris[i * 2 + 1] = (ys[order[i]] - top) / w;
		}
		renderer.drawPolygon(left, top, w, w, tris, shader);
	}

	private static String dimensionName() {
		String path = net.aoba.AobaClient.MC.level.dimension().identifier().getPath();
		return path.equals("the_nether") ? "Nether" : path.equals("the_end") ? "End"
				: path.equals("overworld") ? "Overworld" : path;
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
			centerX += (zoomX - mapX()) * (1 / old - 1 / scale);
			centerZ += (zoomY - mapY()) * (1 / old - 1 / scale);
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
		int x0 = (int) Math.floor((centerX - MAP_W / 2.0 / scale) / REGION);
		int x1 = (int) Math.floor((centerX + MAP_W / 2.0 / scale) / REGION);
		int z0 = (int) Math.floor((centerZ - MAP_H / 2.0 / scale) / REGION);
		int z1 = (int) Math.floor((centerZ + MAP_H / 2.0 / scale) / REGION);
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

	private int viewed() {
		return showCave ? module.layer : MapData.SURFACE;
	}

	private void drawTiles(MapData data) {
		// One texture per visible region, coarser the further out, built for a few milliseconds a frame.
		int step = scale >= 0.75f ? 1 : scale >= 0.375f ? 2 : scale >= 0.1875f ? 4 : 8;
		long end = System.nanoTime() + 8_000_000L;
		boolean built = false;
		Set<Long> visible = new HashSet<>();
		int x0 = (int) Math.floor((centerX - MAP_W / 2.0 / scale) / REGION);
		int x1 = (int) Math.floor((centerX + MAP_W / 2.0 / scale) / REGION);
		int z0 = (int) Math.floor((centerZ - MAP_H / 2.0 / scale) / REGION);
		int z1 = (int) Math.floor((centerZ + MAP_H / 2.0 / scale) / REGION);
		for (int rz = z0; rz <= z1; rz++) {
			for (int rx = x0; rx <= x1; rx++) {
				long key = MapData.key(rx, rz);
				Integer revision = data.regions(viewLayer).get(key);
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
					texture.compose(data.tiles(viewLayer), data.tiles, rx * REGION, rz * REGION, trails, grid);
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
			MapData.Tile tile = data.tiles(viewLayer).get(MapData.key(bx >> 4, bz >> 4));
			int by = tile == null ? minecraft.player.getBlockY() : tile.heights[(bz & 15) * 16 + (bx & 15)] + 1;
			menu.add(new Item("Fly here", () -> {
				pilot().flyTo(bx, bz);
				onClose();
			}));
			menu.add(new Item("Walk here", () -> go(bx, null, bz)));
			menu.add(new Item("Set destination", () -> pilot().setTarget(bx, bz)));
			menu.add(new Item("New waypoint",
					() -> minecraft.gui.setScreen(WaypointScreen.create(module, bx, by, bz))));
		}
		menuX = (float) Math.min(mouseX, MAP_X + MAP_W - 118);
		menuY = (float) Math.min(mouseY, MAP_Y + MAP_H - menu.size() * 18 - 8);
		menuOpen = 0;
		MapSfx.CLICK.play();
	}

	private void go(int x, Integer y, int z) {
		if (module.goTo(x, y, z))
			onClose();
	}

	private float screenX(double x) {
		return (float) (mapX() + (x - centerX) * scale);
	}

	private float screenY(double z) {
		return (float) (mapY() + (z - centerZ) * scale);
	}

	private int blockX(double x) {
		return (int) Math.floor(centerX + (x - mapX()) / scale);
	}

	private int blockZ(double y) {
		return (int) Math.floor(centerZ + (y - mapY()) / scale);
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
		mapHeld = dragging = false;
		super.removed();
	}

	// ---- input, in the window's own units

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		MapData data = module.getData();
		double x = (event.x() - originX) / zoom, y = (event.y() - originY) / zoom;
		velocityX = velocityZ = 0;
		boolean left = event.button() == MouseButton.LEFT;
		if (data != null && left && !menu.isEmpty()) {
			int index = (int) Math.floor((y - menuY - 4) / 18);
			Item item = x >= menuX && x < menuX + 118 && index >= 0 && index < menu.size() ? menu.get(index) : null;
			menu.clear();
			if (item != null) {
				MapSfx.CLICK.play();
				item.action.run();
				return true;
			}
		}
		if (data == null || !onMap(x, y))
			return super.mouseClicked(event, doubleClick);
		focus = null;
		if (event.button() == MouseButton.RIGHT)
			openMenu(data, x, y);
		else if (left)
			mapHeld = true;
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (!mapHeld)
			return super.mouseDragged(event, dx, dy);
		long now = System.nanoTime();
		double seconds = Math.max(0.004, Math.min(0.1, (now - lastPan) / 1_000_000_000.0));
		lastPan = now;
		double mx = dx / zoom / scale, mz = dy / zoom / scale;
		centerX -= mx;
		centerZ -= mz;
		// Smoothed so one jittery sample doesn't fling the map.
		velocityX = velocityX * 0.5 - mx / seconds * 0.5;
		velocityZ = velocityZ * 0.5 - mz / seconds * 0.5;
		dragging = true;
		recentering = false;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		mapHeld = dragging = false;
		// No fling if the mouse had stopped before letting go.
		if (System.nanoTime() - lastPan > 80_000_000L)
			velocityX = velocityZ = 0;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
		double x = (mx - originX) / zoom, y = (my - originY) / zoom;
		if (!onMap(x, y))
			return super.mouseScrolled(mx, my, scrollX, scrollY);
		zoomedAtCursor = true;
		zoomX = x;
		zoomY = y;
		float next = (float) Math.max(1 / 32.0, Math.min(8, targetScale * Math.pow(1.25, scrollY)));
		if (next != targetScale)
			(scrollY > 0 ? MapSfx.ZOOM_IN : MapSfx.ZOOM_OUT).play();
		targetScale = next;
		menu.clear();
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (focus == null && binding == null) {
			if (key == KEY_SPACE) {
				recentering = true;
				return true;
			}
			if (key == KEY_W || key == KEY_A || key == KEY_S || key == KEY_D || key == UP || key == DOWN || key == LEFT
					|| key == RIGHT) {
				held.add(key);
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		held.remove(event.key());
		return super.keyReleased(event);
	}

	@Override
	public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
		// There is no module search here; only a clicked box takes text.
		return focus != null && super.charTyped(event);
	}
}
