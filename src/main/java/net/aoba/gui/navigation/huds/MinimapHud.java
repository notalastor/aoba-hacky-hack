package net.aoba.gui.navigation.huds;

import net.aoba.gui.theme.Theme;
import java.util.ArrayList;
import java.util.List;

import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.UIElement;
import net.aoba.gui.colors.Color;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.types.Rectangle;
import net.aoba.gui.types.ResizeMode;
import net.aoba.map.MapData;
import net.aoba.map.MapRenderer;
import net.aoba.map.MobHeads;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;

/** The minimap. Turned on and off by the Minimap module. */
public class MinimapHud extends HudWindow {
	private static final int TEXTURE = 512;
	private static final Shader MAP = Shader.image(new Color(255, 255, 255));
	/** The rim follows the HUD gradient. */
	private static Shader rim(float position) {
		return Theme.solid(Theme.hud(position));
	}

	private static final Shader CRIMSON = Shader.solid(new Color(193, 18, 31));
	private static final Shader WINE = Shader.solid(new Color(58, 13, 20));
	private static final Shader PINK = Shader.solid(new Color(255, 45, 117));
	private static final Shader BONE = Shader.solid(new Color(244, 233, 220));
	private static final Shader VOID = Shader.solid(new Color(18, 5, 8, 235));
	private static final Shader PASSIVE = Shader.solid(new Color(60, 200, 120));
	private static final Shader HOSTILE = Shader.solid(new Color(255, 40, 50));
	private static final Shader LOW = Shader.solid(new Color(120, 110, 105));

	private static final Shader FADED = Shader.image(new Color(140, 140, 140, 180));
	private MapRenderer texture;
	private MapData composedData;
	private int composedRevision = -1, composedX, composedZ;
	private String composedFlags = "";
	private long composedAt;
	private float shownScale, enlarge;
	private long lastFrame = System.nanoTime();

	public MinimapHud(float x, float y) {
		super("MinimapHud", x, y, 230f, 310f);
		setProperty(UIElement.MinHeightProperty, 230.0f);
		setProperty(UIElement.MinWidthProperty, 160.0f);
		resizeMode = ResizeMode.WidthAndHeight;
	}

	private float infoBottom;

	/** Middle of the free space right under the map and its text, or null while there is no map. */
	public Rectangle underMap() {
		WorldMap module = Aoba.getInstance().moduleManager.worldmap;
		if (!activated.getValue() && !getProperty(UIElement.IsVisibleProperty) || !module.state.getValue()
				|| infoBottom == 0 || enlarge > 0)
			return null;
		Rectangle pos = getActualSize();
		float size = Math.min(pos.width(), pos.height() - 76);
		return new Rectangle(pos.x() + size / 2 * scale(), pos.y() + (infoBottom - pos.y()) * scale() + 8, 0f, 0f);
	}

	@Override
	public void draw(Renderer2D renderer, float partialTicks) {
		WorldMap module = Aoba.getInstance().moduleManager.worldmap;
		MapData data = module.state.getValue() ? module.getData() : null;
		if (getProperty(UIElement.IsVisibleProperty) && MC.player != null && data != null)
			try {
				drawMap(renderer, module, data, partialTicks);
			} catch (RuntimeException e) {
				// A broken map must not take the game down, or lock the player out on every rejoin.
				com.mojang.logging.LogUtils.getLogger().error("Minimap failed, turning it off", e);
				module.state.setValue(false);
				MC.player.sendSystemMessage(net.minecraft.network.chat.Component
						.literal("Minimap hit an error and was turned off. Please send latest.log."));
			}
		super.draw(renderer, partialTicks);
	}

	private void drawMap(Renderer2D renderer, WorldMap module, MapData data, float partialTicks) {
		Rectangle pos = getActualSize();
		float size = Math.min(pos.width(), pos.height() - 76);
		float scale = module.zoomScale();
		float x = pos.x(), y = pos.y();

		// Ease the zoom and the enlarge, independent of frame rate.
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		boolean animate = module.animations.getValue();
		float ease = animate ? 1f - (float) Math.exp(-12f * dt) : 1f;
		enlarge += ((module.enlarged ? 1f : 0f) - enlarge) * ease;
		if (Math.abs(enlarge - (module.enlarged ? 1f : 0f)) < 0.005f)
			enlarge = module.enlarged ? 1f : 0f;
		if (enlarge > 0) {
			float screenW = MC.getWindow().getScreenWidth(), screenH = MC.getWindow().getScreenHeight();
			float big = Math.min(screenW, screenH) * 0.7f;
			x += ((screenW - big) / 2 - x) * enlarge;
			y += ((screenH - big) / 2 - y) * enlarge;
			size += (big - size) * enlarge;
			if (module.enlarged)
				scale = Math.max(1f, scale);
		}
		shownScale = shownScale == 0 ? scale : shownScale + (scale - shownScale) * ease;
		scale = shownScale;
		float radius = size / 2 - 15;
		float cx = x + size / 2, cy = y + size / 2;
		boolean round = module.round.getValue();

		double px = MC.player.xOld + (MC.player.getX() - MC.player.xOld) * partialTicks;
		double pz = MC.player.zOld + (MC.player.getZ() - MC.player.zOld) * partialTicks;
		// Turn so that the look direction points up.
		double angle = module.rotate.getValue() ? Math.toRadians(180 - MC.player.getViewYRot(partialTicks)) : 0;
		float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);

		compose(module, data, px, pz);

		drawFrame(renderer, cx, cy, radius, round);

		// The map is one polygon; rotating means rotating the texture coordinates.
		float[][] outline = outline(cx, cy, radius, round);
		int n = outline.length;
		float[] verts = new float[n * 6], uvs = new float[n * 6];
		for (int i = 0; i < n; i++) {
			float[][] corners = { { cx, cy }, outline[i], outline[(i + 1) % n] };
			for (int c = 0; c < 3; c++) {
				float sx = corners[c][0] - cx, sz = corners[c][1] - cy;
				verts[i * 6 + c * 2] = corners[c][0];
				verts[i * 6 + c * 2 + 1] = corners[c][1];
				double wx = px + (sx * cos + sz * sin) / scale;
				double wz = pz + (-sx * sin + sz * cos) / scale;
				uvs[i * 6 + c * 2] = (float) ((wx - texture.originX) / TEXTURE);
				uvs[i * 6 + c * 2 + 1] = (float) ((wz - texture.originZ) / TEXTURE);
			}
		}
		renderer.drawTexturedTriangles(texture.id, verts, uvs, MAP);

		drawEntities(renderer, module, cx, cy, radius, round, px, pz, scale, angle);

		// Waypoints stick to the edge when off the map.
		for (MapData.Waypoint point : data.waypoints) {
			if (!data.shows(point))
				continue;
			float[] p = project(point.x + 0.5 - px, point.z + 0.5 - pz, scale, cos, sin);
			float limit = limit(p[0], p[1], radius, round);
			WaypointRenderer.icon(renderer, point, cx + p[0] * limit, cy + p[1] * limit, limit < 1 ? 15 : 18);
			if (animate && point == module.pinged)
				WaypointRenderer.ping(renderer, point, cx + p[0] * limit, cy + p[1] * limit, module.pingedAt);
		}

		drawArrow(renderer, cx, cy, Math.toRadians(MC.player.getViewYRot(partialTicks)) + angle);
		drawCompass(renderer, cx, cy, radius, round, cos, sin);
		if (enlarge == 0)
			drawInfo(renderer, module, cx, y + size + 2);
	}

	private void compose(WorldMap module, MapData data, double px, double pz) {
		if (texture == null)
			texture = new MapRenderer(TEXTURE);
		boolean cave = module.inCave();
		String flags = "" + module.layer + module.trails.getValue() + module.grid.getValue();
		int x = (int) Math.floor(px), z = (int) Math.floor(pz);
		boolean moved = Math.abs(x - composedX) > 8 || Math.abs(z - composedZ) > 8;
		boolean changed = data != composedData || !flags.equals(composedFlags);
		// Block changes are picked up at most five times a second.
		boolean stale = data.revision != composedRevision && System.currentTimeMillis() - composedAt > 200;
		if (!moved && !changed && !stale)
			return;
		composedData = data;
		composedFlags = flags;
		composedRevision = data.revision;
		composedX = x;
		composedZ = z;
		composedAt = System.currentTimeMillis();
		texture.compose(data.tiles(module.layer), data.tiles, x - TEXTURE / 2, z - TEXTURE / 2,
				module.trails.getValue(), module.grid.getValue());
	}

	private static float[][] outline(float cx, float cy, float r, boolean round) {
		if (!round)
			return new float[][] { { cx - r, cy - r }, { cx + r, cy - r }, { cx + r, cy + r }, { cx - r, cy + r } };
		float[][] points = new float[64][];
		for (int i = 0; i < points.length; i++) {
			double a = Math.PI * 2 * i / points.length;
			points[i] = new float[] { cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r };
		}
		return points;
	}

	/** Gold rim, wine band and crimson inner line, with a gold stud on each diagonal. */
	private static void drawFrame(Renderer2D renderer, float cx, float cy, float r, boolean round) {
		Shader[] layers = { VOID, rim(0), rim(90), WINE, CRIMSON };
		float[] grow = { 9, 8, 6, 5, 2 };
		float rim = r + grow[1];
		Theme.glow(renderer, cx - rim - 1, cy - rim - 1, rim * 2 + 2, rim * 2 + 2, round ? rim + 1 : 6, Theme.hud(0));
		for (int i = 0; i < layers.length; i++) {
			float g = r + grow[i];
			// A fully rounded box is a circle with enough segments for large radii.
			renderer.drawRoundedBox(cx - g, cy - g, g * 2, g * 2, round ? g : 2 + grow[i] / 2, layers[i]);
		}
		float d = (r + 5) * (round ? 0.7071f : 1f);
		for (int sx = -1; sx <= 1; sx += 2)
			for (int sy = -1; sy <= 1; sy += 2)
				diamond(renderer, cx + sx * d, cy + sy * d, 5, rim(0));
	}

	private static void diamond(Renderer2D renderer, float x, float y, float r, Shader shader) {
		renderer.drawPolygon(x - r, y - r, r * 2, r * 2,
				new float[] { 0.5f, 0, 1, 0.5f, 0.5f, 1, 0.5f, 0, 0.5f, 1, 0, 0.5f }, shader);
	}

	private void drawEntities(Renderer2D renderer, WorldMap module, float cx, float cy, float radius, boolean round,
			double px, double pz, float scale, double angle) {
		float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
		List<AbstractClientPlayer> players = new ArrayList<>();
		for (Entity entity : MC.level.entitiesForRendering()) {
			if (entity == MC.player)
				continue;
			Shader color;
			float dot = 4;
			LivingEntity mob = entity instanceof LivingEntity living ? living : null;
			if (entity instanceof AbstractClientPlayer player) {
				if (module.players.getValue() && !player.isSpectator())
					players.add(player);
				continue;
			} else if (entity instanceof Enemy) {
				if (!module.hostiles.getValue())
					continue;
				color = HOSTILE;
			} else if (entity instanceof LivingEntity) {
				if (!module.passives.getValue())
					continue;
				color = PASSIVE;
			} else if (entity instanceof ItemEntity && module.items.getValue()) {
				color = BONE;
				dot = 3;
			} else {
				continue;
			}
			float[] p = project(entity.getX() - px, entity.getZ() - pz, scale, cos, sin);
			if (limit(p[0], p[1], radius, round) < 1)
				continue;
			// Mobs well above or below the player are greyed out.
			boolean far = Math.abs(entity.getY() - MC.player.getY()) > 12;
			if (far)
				color = LOW;
			float x = cx + p[0], y = cy + p[1];
			// Every head is the same size, the same as a player's.
			if (mob != null && module.mobHeads.getValue()
					&& MobHeads.draw(renderer, mob, x, y, 16, far ? FADED : MAP))
				continue;
			renderer.drawEllipse(x, y, dot, color);
		}

		// Players last so they are never hidden under mobs. Off-map ones stay on the edge.
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		for (AbstractClientPlayer player : players) {
			float[] p = project(player.getX() - px, player.getZ() - pz, scale, cos, sin);
			float limit = limit(p[0], p[1], radius, round);
			float hx = cx + p[0] * limit, hy = cy + p[1] * limit;
			Identifier skin = player.getSkin().body().texturePath();
			renderer.drawSprite(skin, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f, hx - 8, hy - 8, 16, 16, MAP);
			renderer.drawSprite(skin, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f, hx - 8, hy - 8, 16, 16, MAP);
			drawLook(renderer, hx, hy, Math.toRadians(player.getYHeadRot()) + angle, 11, PINK);
			int dy = (int) (player.getY() - MC.player.getY());
			String name = player.getName().getString() + (Math.abs(dy) > 3 ? (dy > 0 ? " +" : " ") + dy : "");
			renderer.drawStringWithScale(name, hx - font.width(name) * 0.75f, hy + 12, BONE, 1.5f, font);
		}
	}

	/** A small arrowhead just outside a player's head, pointing where they look. */
	private static void drawLook(Renderer2D renderer, float x, float y, double facing, float reach, Shader shader) {
		// Same convention as yaw: 0 points down the screen.
		float fx = -(float) Math.sin(facing), fy = (float) Math.cos(facing);
		float tipX = x + fx * (reach + 6), tipY = y + fy * (reach + 6);
		float baseX = x + fx * reach, baseY = y + fy * reach;
		float left = x - reach - 8, top = y - reach - 8, size = (reach + 8) * 2;
		renderer.drawPolygon(left, top, size, size, new float[] { (tipX - left) / size, (tipY - top) / size,
				(baseX - fy * 4 - left) / size, (baseY + fx * 4 - top) / size, (baseX + fy * 4 - left) / size,
				(baseY - fx * 4 - top) / size }, shader);
	}

	private static float[] project(double dx, double dz, float scale, float cos, float sin) {
		return new float[] { (float) (dx * cos - dz * sin) * scale, (float) (dx * sin + dz * cos) * scale };
	}

	/** Factor that pulls a point back onto the map edge; 1 if it is inside. */
	private static float limit(float x, float y, float radius, boolean round) {
		double distance = round ? Math.hypot(x, y) : Math.max(Math.abs(x), Math.abs(y));
		return distance <= radius ? 1f : (float) (radius / distance);
	}

	private static void drawArrow(Renderer2D renderer, float cx, float cy, double facing) {
		// facing is measured like Minecraft yaw: 0 points down the screen.
		float fx = -(float) Math.sin(facing), fy = (float) Math.cos(facing);
		arrow(renderer, cx, cy, fx, fy, 14, VOID);
		arrow(renderer, cx, cy, fx, fy, 11, PINK);
	}

	private static void arrow(Renderer2D renderer, float cx, float cy, float fx, float fy, float s, Shader shader) {
		float rx = -fy, ry = fx;
		float[] xs = { cx + fx * s, cx - fx * s * 0.8f + rx * s * 0.7f, cx - fx * s * 0.3f,
				cx - fx * s * 0.8f - rx * s * 0.7f };
		float[] ys = { cy + fy * s, cy - fy * s * 0.8f + ry * s * 0.7f, cy - fy * s * 0.3f,
				cy - fy * s * 0.8f - ry * s * 0.7f };
		float left = cx - s * 2, top = cy - s * 2, w = s * 4;
		int[] order = { 0, 1, 2, 0, 2, 3 };
		float[] tris = new float[12];
		for (int i = 0; i < order.length; i++) {
			tris[i * 2] = (xs[order[i]] - left) / w;
			tris[i * 2 + 1] = (ys[order[i]] - top) / w;
		}
		renderer.drawPolygon(left, top, w, w, tris, shader);
	}

	private static void drawCompass(Renderer2D renderer, float cx, float cy, float radius, boolean round, float cos,
			float sin) {
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		String[] letters = { "N", "E", "S", "W" };
		int[][] directions = { { 0, -1 }, { 1, 0 }, { 0, 1 }, { -1, 0 } };
		for (int i = 0; i < 4; i++) {
			float dx = directions[i][0] * cos - directions[i][1] * sin;
			float dy = directions[i][0] * sin + directions[i][1] * cos;
			float reach = radius + 3;
			double edge = round ? 1 : Math.max(Math.abs(dx), Math.abs(dy));
			float x = cx + (float) (dx * reach / edge), y = cy + (float) (dy * reach / edge);
			renderer.drawEllipse(x, y, 12, i == 0 ? rim(0) : rim(90));
			renderer.drawEllipse(x, y, 11, i == 0 ? CRIMSON : VOID);
			renderer.drawStringWithScale(letters[i], x - font.width(letters[i]), y - 8, BONE, 2f, font);
		}
	}

	private void drawInfo(Renderer2D renderer, WorldMap module, float cx, float y) {
		List<String> lines = new ArrayList<>();
		if (module.coords.getValue())
			lines.add((int) net.aoba.module.modules.render.Privacy.x(MC.player.getBlockX()) + ", " + MC.player.getBlockY() + ", "
					+ (int) net.aoba.module.modules.render.Privacy.z(MC.player.getBlockZ()));
		if (module.biome.getValue())
			lines.add(MC.level.getBiome(MC.player.blockPosition()).unwrapKey()
					.map(key -> title(key.identifier().getPath())).orElse(""));
		if (module.info.getValue())
			lines.add(title(MC.player.getDirection().getName()) + "  Light "
					+ MC.level.getMaxLocalRawBrightness(MC.player.blockPosition())
					+ (module.inCave() ? "  Cave" : ""));
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		// One step under the game's own text size, so it follows the GUI Scale option.
		float scale = Math.max(2, MC.getWindow().getGuiScale() - 1);
		for (String line : lines) {
			float w = font.width(line) * scale;
			renderer.drawShadowString(line, cx - w / 2, y + 3, BONE, VOID, scale, font);
			y += 10 * scale + 3;
		}
		infoBottom = y;
	}

	private static String title(String id) {
		StringBuilder out = new StringBuilder();
		for (String word : id.split("_"))
			if (!word.isEmpty())
				out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0)))
						.append(word.substring(1));
		return out.toString();
	}
}
