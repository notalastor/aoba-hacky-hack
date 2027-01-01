package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.utils.types.MouseButton;
import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.gui.theme.Theme;
import net.aoba.gui.types.Rectangle;
import net.aoba.module.Module;
import net.aoba.module.modules.movement.AutoPilot;
import net.aoba.module.modules.render.Privacy;
import net.aoba.settings.Setting;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.IntegerSetting;
import net.aoba.settings.types.StringSetting;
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
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Drag or WASD to pan, scroll to zoom at the cursor, Space to return to the
 * player, right-click to fly, walk or mark a waypoint. The Tools panel holds the
 * autopilot, chunk trails and finders.
 */
public class WorldMapScreen extends Screen {
	private static final int REGION = 512;
	private static final int KEY_W = InputConstants.KEY_W, KEY_A = InputConstants.KEY_A, KEY_S = InputConstants.KEY_S,
			KEY_D = InputConstants.KEY_D, KEY_SPACE = InputConstants.KEY_SPACE;
	private static final int RIGHT = InputConstants.KEY_RIGHT, LEFT = InputConstants.KEY_LEFT,
			DOWN = InputConstants.KEY_DOWN, UP = InputConstants.KEY_UP;
	private static final Shader MAP = Shader.image(new Color(255, 255, 255));
	private static final float PANEL = 176, ROW = 15;
	/** Remembered between openings. */
	private static boolean panelOpen = true;
	private static final Set<String> expanded = new HashSet<>();

	private record Region(MapRenderer texture, int revision, int step) {
	}

	private record Item(String label, Runnable action) {
	}

	private record Hit(float x, float y, float w, float h, Runnable action) {
	}

	private record Slide(float x, float y, float w, float h, float min, float max, float step, Consumer<Float> set) {
		void to(double mouseX) {
			float at = (float) Math.clamp((mouseX - x) / w, 0, 1);
			float value = min + (max - min) * at;
			if (step > 0)
				value = Math.round(value / step) * step;
			set.accept(Math.clamp(value, min, max));
		}
	}

	private final WorldMap module;
	private final Map<Long, Region> regions = new HashMap<>();
	private final Set<Integer> held = new HashSet<>();
	private final List<Item> menu = new ArrayList<>();
	private final List<Hit> hits = new ArrayList<>();
	/** Controls of the tool panel that follow the mouse while held. */
	private final List<Slide> slides = new ArrayList<>();
	private Slide sliding;
	private String focus, focusText = "";
	private Consumer<String> focusSet;
	private float panelScroll, panelHeight;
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
		renderer.drawBox(0, 0, width, height, solid(Theme.shade(0xFF0E0708, true)));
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
			pill(renderer, px - font.width(point.name) / 2f - 3, py + 8, font.width(point.name) + 6, 11);
			renderer.drawStringWithScale(point.name, px - font.width(point.name) / 2f, py + 10, solid(BONE), 1f, font);
		}

		float px = screenX(minecraft.player.getX()), py = screenY(minecraft.player.getZ());
		double yaw = Math.toRadians(minecraft.player.getYRot());
		arrow(renderer, px, py, yaw, 9, solid(0xE0000000));
		arrow(renderer, px, py, yaw, 7, solid(Theme.client(0)));

		// Fade in from dark when the map opens.
		if (intro < 0.99f)
			renderer.drawBox(0, 0, width, height, solid((int) (255 * (1 - intro)) << 24 | 0x0E0708));

		hits.clear();
		slides.clear();
		drawBars(renderer, font, data, mouseX, mouseY);
		if (panelOpen)
			drawPanel(renderer, font, mouseX, mouseY);
		drawMenu(renderer, font, mouseX, mouseY);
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

	// ---- look

	private static final int BONE = 0xFFF4EDE9, FADED = 0xFFA89A98;

	private static Shader solid(int argb) {
		return Theme.solid(argb);
	}

	private static int panelColor() {
		return Theme.shade(0xEC170A0D, true);
	}

	private static int rowColor() {
		return Theme.shade(0xFF2E1219, true);
	}

	private static void pill(Renderer2D renderer, float x, float y, float w, float h) {
		renderer.drawRoundedBox(x, y, w, h, Math.min(5, h / 2), solid(panelColor()));
	}

	private boolean over(double mouseX, double mouseY, float x, float y, float w, float h) {
		return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
	}

	/** True over the tool panel, which takes the mouse from the map. */
	private boolean onPanel(double mouseX, double mouseY) {
		return panelOpen && over(mouseX, mouseY, width - PANEL - 6, 28, PANEL, height - 34);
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
		String at = Privacy.blockX(bx) + ", " + (tile == null ? "?" : tile.heights[(bz & 15) * 16 + (bx & 15)]) + ", "
				+ Privacy.blockZ(bz);
		String where = dimensionName() + (layer != MapData.SURFACE ? " - Cave" : "");
		float w = font.width(at) + font.width(where) + 24;
		pill(renderer, 6, slide + 6, w, 18);
		renderer.drawRoundedBox(9, slide + 9, 2, 12, 1, solid(Theme.client(0)));
		renderer.drawStringWithScale(at, 15, slide + 11, solid(BONE), 1f, font);
		renderer.drawStringWithScale(where, 21 + font.width(at), slide + 11, solid(FADED), 1f, font);

		float x = width - 6;
		x = button(renderer, font, "Tools", x, slide + 8, mouseX, mouseY, panelOpen, () -> panelOpen = !panelOpen);
		x = button(renderer, font, "Waypoints", x, slide + 8, mouseX, mouseY, false,
				() -> minecraft.gui.setScreen(WaypointScreen.list(module)));
		x = button(renderer, font, "Set: " + data.currentSet, x, slide + 8, mouseX, mouseY, false,
				() -> data.cycleSet(1));
		x = button(renderer, font, "Centre", x, slide + 8, mouseX, mouseY, false, () -> recentering = true);
		if (module.inCave())
			button(renderer, font, showCave ? "Cave" : "Surface", x, slide + 8, mouseX, mouseY, showCave,
					() -> showCave = !showCave);

		String help = "Drag: move   Scroll: zoom   Space: centre   Right-click: fly, walk, waypoint";
		float room = width - (panelOpen ? PANEL + 12 : 0);
		if (font.width(help) + 12 < room) {
			pill(renderer, (room - font.width(help)) / 2f - 6, height - 18 - slide, font.width(help) + 12, 14);
			renderer.drawStringWithScale(help, (room - font.width(help)) / 2f, height - 15 - slide, solid(FADED), 1f,
					font);
		}
	}

	/** Draws a button ending at right and returns where the next one ends. */
	private float button(Renderer2D renderer, Font font, String label, float right, float y, int mouseX, int mouseY,
			boolean lit, Runnable action) {
		float w = font.width(label) + 12, x = right - w;
		boolean hover = over(mouseX, mouseY, x, y, w, 15);
		renderer.drawRoundedBox(x, y, w, 15, 5, solid(hover ? rowColor() : panelColor()));
		if (lit)
			renderer.drawRoundedBox(x + 5, y + 13, w - 10, 1.5f, 0.5f, solid(Theme.client(x)));
		renderer.drawStringWithScale(label, x + 6, y + 3.5f, solid(lit || hover ? BONE : FADED), 1f, font);
		hits.add(new Hit(x, y, w, 15, action));
		return x - 3;
	}

	private void drawMenu(Renderer2D renderer, Font font, int mouseX, int mouseY) {
		if (menu.isEmpty())
			return;
		float w = 104, h = menu.size() * 16 + 6;
		float shownH = h * menuOpen;
		renderer.drawRoundedBox(menuX, menuY, w, shownH, 5, solid(panelColor()));
		renderer.drawRoundedBoxOutline(menuX, menuY, w, shownH, 5, 1, solid(Theme.client(0)));
		for (int i = 0; i < menu.size(); i++) {
			Item item = menu.get(i);
			float y = menuY + 3 + i * 16;
			if (y + 14 > menuY + shownH)
				break;
			boolean hover = over(mouseX, mouseY, menuX, y, w, 16);
			if (hover)
				renderer.drawRoundedBox(menuX + 3, y, w - 6, 15, 3, solid(rowColor()));
			renderer.drawStringWithScale(item.label, menuX + 8, y + 4, solid(hover ? BONE : FADED), 1f, font);
		}
	}

	// ---- tool panel: flying, chunk trails and finders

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

	private static List<Module> tools() {
		var all = Aoba.getInstance().moduleManager;
		return List.of(all.autopilot, all.elytraFly, all.chunktrails, all.basealert, all.chestesp, all.logoutspots,
				all.anchorhunter, all.privacy, all.worldmap);
	}

	private void drawPanel(Renderer2D renderer, Font font, int mouseX, int mouseY) {
		float px = width - PANEL - 6 + (1 - intro) * (PANEL + 6), py = 28, ph = height - 34;
		renderer.drawRoundedBox(px, py, PANEL, ph, 7, solid(panelColor()));
		renderer.drawRoundedBox(px + 8, py + 1, PANEL - 16, 1.5f, 0.5f, solid(Theme.client(0)));
		panelScroll = Math.clamp(panelScroll, 0, Math.max(0, panelHeight - ph + 8));
		renderer.beginClip(new Rectangle(px, py + 5, PANEL, ph - 10));
		float x = px + 8, w = PANEL - 16, start = py + 7 - panelScroll, y = start;
		AutoPilot pilot = pilot();

		y = heading(renderer, font, "FLY TO", x, y);
		float half = (w - 4) / 2;
		// Typed numbers are masked like every other coordinate once the box is left.
		Integer tx = number(pilot.targetX()), tz = number(pilot.targetZ());
		field(renderer, font, "to.x", "X", pilot.targetX(), tx == null ? pilot.targetX() : Privacy.blockX(tx), x, y,
				half, mouseX, mouseY, pilot::setTargetX);
		field(renderer, font, "to.z", "Z", pilot.targetZ(), tz == null ? pilot.targetZ() : Privacy.blockZ(tz),
				x + half + 4, y, half, mouseX, mouseY, pilot::setTargetZ);
		y += 18;
		for (AutoPilot.FlightMode mode : AutoPilot.FlightMode.values())
			choice(renderer, font, mode == AutoPilot.FlightMode.Normal ? "Normal" : "Pitch 40",
					x + mode.ordinal() * (half + 4), y, half, pilot.mode() == mode, mouseX, mouseY,
					() -> pilot.setMode(mode));
		y += 18;
		boolean flying = pilot.state.getValue();
		choice(renderer, font, flying ? "Stop" : "Fly there", x, y, half, true, mouseX, mouseY, () -> {
			pilot.state.setValue(!flying);
			if (!flying)
				onClose();
		});
		choice(renderer, font, "Walk there", x + half + 4, y, half, false, mouseX, mouseY, () -> {
			Integer gx = number(pilot.targetX()), gz = number(pilot.targetZ());
			if (gx != null && gz != null)
				go(gx, null, gz);
		});
		y += 18;
		for (var line : font.getSplitter().splitLines(pilot.status(), (int) w, net.minecraft.network.chat.Style.EMPTY)) {
			renderer.drawStringWithScale(line.getString(), x, y, solid(FADED), 1f, font);
			y += 10;
		}
		y += 4;

		y = heading(renderer, font, "FLIGHT, TRAILS AND FINDERS", x, y);
		for (Module tool : tools())
			y = card(renderer, font, tool, x, y, w, mouseX, mouseY);
		panelHeight = y - start;
		renderer.endClip();
	}

	private float heading(Renderer2D renderer, Font font, String text, float x, float y) {
		renderer.drawStringWithScale(text, x, y + 1, solid(Theme.client(x)), 1f, font);
		return y + 13;
	}

	/** Only what is inside the panel can be clicked. */
	private void hit(float x, float y, float w, float h, Runnable action) {
		if (y + h > 33 && y < height - 11)
			hits.add(new Hit(x, Math.max(y, 33), w, Math.min(y + h, height - 11) - Math.max(y, 33), action));
	}

	private void choice(Renderer2D renderer, Font font, String label, float x, float y, float w, boolean lit,
			int mouseX, int mouseY, Runnable action) {
		boolean hover = over(mouseX, mouseY, x, y, w, ROW);
		renderer.drawRoundedBox(x, y, w, ROW, 4, solid(lit ? Theme.clientFill(x) : hover ? rowColor() : 0x30FFFFFF));
		renderer.drawStringWithScale(label, x + (w - font.width(label)) / 2f, y + 3.5f,
				solid(lit || hover ? BONE : FADED), 1f, font);
		hit(x, y, w, ROW, action);
	}

	private void field(Renderer2D renderer, Font font, String id, String label, String value, String masked, float x,
			float y, float w, int mouseX, int mouseY, Consumer<String> set) {
		boolean on = id.equals(focus);
		renderer.drawRoundedBox(x, y, w, ROW, 4, solid(0x70000000));
		if (on || over(mouseX, mouseY, x, y, w, ROW))
			renderer.drawRoundedBoxOutline(x, y, w, ROW, 4, 1, solid(Theme.client(x)));
		renderer.drawStringWithScale(label, x + 4, y + 3.5f, solid(FADED), 1f, font);
		float left = x + 8 + font.width(label), room = w - (left - x) - 6;
		String shown = on ? focusText + "_" : masked;
		while (shown.length() > 1 && font.width(shown) > room)
			shown = shown.substring(1);
		renderer.drawStringWithScale(shown, left, y + 3.5f, solid(BONE), 1f, font);
		hit(x, y, w, ROW, () -> {
			focus = id;
			focusText = value;
			focusSet = set;
		});
	}

	private void toggle(Renderer2D renderer, float x, float y, boolean on) {
		renderer.drawRoundedBox(x, y, 18, 9, 4.5f, solid(on ? Theme.client(x) : 0x50FFFFFF));
		renderer.drawEllipse(x + (on ? 13.5f : 4.5f), y + 4.5f, 3.5f, solid(on ? BONE : FADED));
	}

	/** A module: its switch, and its settings when opened. */
	private float card(Renderer2D renderer, Font font, Module tool, float x, float y, float w, int mouseX,
			int mouseY) {
		boolean open = expanded.contains(tool.getName()), on = tool.state.getValue();
		String name = tool == module ? "Map" : tool.getName();
		renderer.drawRoundedBox(x, y, w, ROW + 1, 4,
				solid(over(mouseX, mouseY, x, y, w, ROW) ? rowColor() : 0x28FFFFFF));
		renderer.drawStringWithScale((open ? "- " : "+ ") + name, x + 5, y + 4, solid(on ? BONE : FADED), 1f, font);
		toggle(renderer, x + w - 22, y + 3.5f, on);
		hit(x + w - 26, y, 26, ROW, tool::toggle);
		hit(x, y, w - 26, ROW, () -> {
			if (!expanded.remove(tool.getName()))
				expanded.add(tool.getName());
		});
		y += ROW + 3;
		if (!open)
			return y;
		for (Setting<?> setting : tool.getSettings()) {
			// The destination and mode have their own controls above.
			if (setting == tool.state || setting.ID.equals("autopilot_x") || setting.ID.equals("autopilot_z")
					|| setting.ID.equals("autopilot_mode"))
				continue;
			y = setting(renderer, font, setting, x + 4, y, w - 4, mouseX, mouseY);
		}
		choice(renderer, font, "All settings", x + 4, y, w - 4, false, mouseX, mouseY,
				() -> minecraft.gui.setScreen(AobaClickScreen.openAt(tool)));
		return y + ROW + 5;
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private float setting(Renderer2D renderer, Font font, Setting<?> setting, float x, float y, float w, int mouseX,
			int mouseY) {
		String name = setting.displayName;
		if (setting instanceof BooleanSetting flag) {
			renderer.drawStringWithScale(fit(font, name, w - 26), x, y + 2, solid(FADED), 1f, font);
			toggle(renderer, x + w - 20, y + 1, flag.getValue());
			hit(x, y, w, 12, () -> flag.setValue(!flag.getValue()));
			return y + 14;
		}
		if (setting instanceof FloatSetting f)
			return slider(renderer, font, name, f.min_value, f.max_value, f.step, f.getValue(), f::setValue, x, y, w);
		if (setting instanceof IntegerSetting i)
			return slider(renderer, font, name, i.min_value, i.max_value, 1, i.getValue(),
					v -> i.setValue(Math.round(v)), x, y, w);
		if (setting instanceof EnumSetting choice) {
			choice(renderer, font, fit(font, name + ": " + choice.getValue(), w - 6), x, y, w, false, mouseX, mouseY,
					() -> {
						Enum current = (Enum) choice.getValue();
						Object[] all = current.getDeclaringClass().getEnumConstants();
						choice.setValue(all[(current.ordinal() + 1) % all.length]);
					});
			return y + ROW + 3;
		}
		if (setting instanceof StringSetting string) {
			renderer.drawStringWithScale(fit(font, name, w), x, y + 1, solid(FADED), 1f, font);
			field(renderer, font, setting.ID, "", string.getValue(), string.getValue(), x, y + 11, w, mouseX, mouseY,
					string::setValue);
			return y + 29;
		}
		return y;
	}

	private float slider(Renderer2D renderer, Font font, String name, float min, float max, float step, float value,
			Consumer<Float> set, float x, float y, float w) {
		String shown = step >= 1 ? Integer.toString(Math.round(value)) : String.format("%.2f", value);
		renderer.drawStringWithScale(fit(font, name, w - font.width(shown) - 6), x, y + 1, solid(FADED), 1f, font);
		renderer.drawStringWithScale(shown, x + w - font.width(shown), y + 1, solid(BONE), 1f, font);
		float at = max > min ? Math.clamp((value - min) / (max - min), 0, 1) : 0;
		renderer.drawRoundedBox(x, y + 12, w, 3, 1.5f, solid(0x50FFFFFF));
		renderer.drawRoundedBox(x, y + 12, Math.max(3, w * at), 3, 1.5f, solid(Theme.client(x)));
		renderer.drawEllipse(x + w * at, y + 13.5f, 3.5f, solid(BONE));
		if (y + 17 > 33 && y + 9 < height - 11)
			slides.add(new Slide(x, y + 8, w, 10, min, max, step, set));
		return y + 20;
	}

	private static String fit(Font font, String text, float w) {
		if (font.width(text) <= w)
			return text;
		while (text.length() > 1 && font.width(text + "..") > w)
			text = text.substring(0, text.length() - 1);
		return text + "..";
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
			menu.add(new Item("Fly here", () -> {
				pilot().flyTo(bx, bz);
				onClose();
			}));
			menu.add(new Item("Walk here", () -> go(bx, null, bz)));
			menu.add(new Item("Set destination", () -> pilot().setTarget(bx, bz)));
			menu.add(new Item("New waypoint",
					() -> minecraft.gui.setScreen(WaypointScreen.create(module, bx, by, bz))));
		}
		menuX = (float) Math.min(mouseX, width - 108);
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
		if (sliding != null) {
			sliding.to(event.x());
			return true;
		}
		// A press that began on the panel never drags the map.
		if (onPanel(event.x() - dx, event.y() - dy) && !dragging)
			return true;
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
		sliding = null;
		// No fling if the mouse had stopped before letting go.
		if (System.nanoTime() - lastDrag > 80_000_000L)
			velocityX = velocityZ = 0;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (onPanel(mouseX, mouseY)) {
			panelScroll -= (float) scrollY * 24;
			return true;
		}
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
		focus = null;
		if (event.button() == MouseButton.RIGHT) {
			if (onPanel(event.x(), event.y()))
				return true;
			openMenu(data, event.x(), event.y());
			return true;
		}
		if (event.button() == MouseButton.LEFT) {
			if (!menu.isEmpty()) {
				int index = (int) Math.floor((event.y() - menuY - 3) / 16);
				Item item = event.x() >= menuX && event.x() <= menuX + 104 && index >= 0 && index < menu.size()
						? menu.get(index)
						: null;
				menu.clear();
				if (item != null) {
					MapSfx.CLICK.play();
					item.action.run();
				}
				return true;
			}
			for (Slide slide : slides) {
				if (over(event.x(), event.y(), slide.x - 3, slide.y, slide.w + 6, slide.h)) {
					sliding = slide;
					slide.to(event.x());
					return true;
				}
			}
			for (Hit hit : hits) {
				if (over(event.x(), event.y(), hit.x, hit.y, hit.w, hit.h)) {
					hit.action.run();
					MapSfx.CLICK.play();
					return true;
				}
			}
			if (onPanel(event.x(), event.y()))
				return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (focus == null)
			return false;
		if (focusText.length() < 64) {
			focusText += event.codepointAsString();
			focusSet.accept(focusText);
		}
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (focus != null) {
			if (key == InputConstants.KEY_BACKSPACE && !focusText.isEmpty()) {
				focusText = focusText.substring(0, focusText.length() - 1);
				focusSet.accept(focusText);
			} else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_ESCAPE
					|| key == InputConstants.KEY_TAB) {
				focus = null;
			}
			return true;
		}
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
