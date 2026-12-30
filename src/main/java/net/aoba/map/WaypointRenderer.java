package net.aoba.map;

import static net.aoba.AobaClient.MC;

import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.Font;
import net.minecraft.world.phys.Vec3;

/** Waypoint icons, on the maps and floating in the game view. */
public final class WaypointRenderer {
	private static final Shader EDGE = Shader.solid(new Color(18, 5, 8, 230));
	private static final Shader TEXT = Shader.solid(new Color(244, 233, 220));
	private static final Shader LABEL = Shader.solid(new Color(18, 5, 8, 150));

	private WaypointRenderer() {
	}

	public static Shader solid(int rgb) {
		return Shader.solid(new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255));
	}

	/** A coloured badge with the waypoint's first letter (a cross for deaths). */
	public static void icon(Renderer2D renderer, MapData.Waypoint point, float x, float y, float size) {
		renderer.drawRoundedBox(x - size / 2 - 1, y - size / 2 - 1, size + 2, size + 2, 3, EDGE);
		renderer.drawRoundedBox(x - size / 2, y - size / 2, size, size, 2, solid(point.color));
		if (point.death) {
			float r = size * 0.28f;
			renderer.drawLine(x - r, y - r, x + r, y + r, size / 7, EDGE);
			renderer.drawLine(x - r, y + r, x + r, y - r, size / 7, EDGE);
		} else if (!point.name.isEmpty()) {
			Font font = GuiManager.fontSetting.getValue().getRenderer();
			String letter = point.name.substring(0, point.name.offsetByCodePoints(0, 1)).toUpperCase();
			float scale = size / 11f;
			renderer.drawStringWithScale(letter, x - font.width(letter) * scale / 2, y - 4f * scale, EDGE, scale,
					font);
		}
	}

	/** Two expanding rings for a second and a half after a waypoint is placed. */
	public static void ping(Renderer2D renderer, MapData.Waypoint point, float x, float y, long since) {
		float t = (System.currentTimeMillis() - since) / 1500f;
		if (t >= 1f)
			return;
		for (int i = 0; i < 2; i++) {
			float wave = (t * 2 + i * 0.5f) % 1f;
			float r = 6 + wave * 22;
			Shader ring = Shader.solid(new Color((point.color >> 16) & 255, (point.color >> 8) & 255,
					point.color & 255, (int) (230 * (1 - wave) * (1 - t))));
			renderer.drawRoundedBoxOutline(x - r, y - r, r * 2, r * 2, r, 2f, ring);
		}
	}

	/** Where a point in the world falls on the screen (GUI scaled), or null if it is behind or off it. */
	private static float[] project(Renderer2D renderer, double x, double y, double z) {
		Camera camera = MC.gameRenderer.mainCamera();
		double yaw = Math.toRadians(camera.yRot()), pitch = Math.toRadians(camera.xRot());
		double sy = Math.sin(yaw), cy = Math.cos(yaw), sp = Math.sin(pitch), cp = Math.cos(pitch);
		int width = renderer.getDrawContext().guiWidth(), height = renderer.getDrawContext().guiHeight();
		double focal = height / 2.0 / Math.tan(Math.toRadians(camera.getFov()) / 2);
		double dx = x - camera.position().x, dy = y - camera.position().y, dz = z - camera.position().z;
		// Camera space: forward, right and up.
		double forward = -dx * sy * cp - dy * sp + dz * cy * cp;
		if (forward < 0.1)
			return null;
		double right = -dx * cy - dz * sy;
		double up = -dx * sy * sp + dy * cp + dz * cy * sp;
		float px = (float) (width / 2.0 + right * focal / forward);
		float py = (float) (height / 2.0 - up * focal / forward);
		return px < 0 || py < 0 || px > width || py > height ? null : new float[] { px, py };
	}

	/** A line of text floating at a point in the world. */
	public static void label(Renderer2D renderer, Vec3 at, String text) {
		float[] p = project(renderer, at.x, at.y, at.z);
		if (p == null)
			return;
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		float w = font.width(text);
		renderer.drawRoundedBox(p[0] - w / 2 - 3, p[1] - 6, w + 6, 12, 3, LABEL);
		renderer.drawStringWithScale(text, p[0] - w / 2, p[1] - 4, TEXT, 1f, font);
	}

	/** Projects every visible waypoint onto the screen. Coordinates are GUI scaled. */
	public static void draw(Renderer2D renderer, MapData data) {
		Camera camera = MC.gameRenderer.mainCamera();
		double yaw = Math.toRadians(camera.yRot()), pitch = Math.toRadians(camera.xRot());
		double sy = Math.sin(yaw), cy = Math.cos(yaw), sp = Math.sin(pitch), cp = Math.cos(pitch);
		int width = renderer.getDrawContext().guiWidth(), height = renderer.getDrawContext().guiHeight();
		double focal = height / 2.0 / Math.tan(Math.toRadians(camera.getFov()) / 2);
		Font font = GuiManager.fontSetting.getValue().getRenderer();

		for (MapData.Waypoint point : data.waypoints) {
			if (!data.shows(point))
				continue;
			double dx = point.x + 0.5 - camera.position().x;
			double dy = point.y + 1.0 - camera.position().y;
			double dz = point.z + 0.5 - camera.position().z;
			// Camera space: forward, right and up.
			double forward = -dx * sy * cp - dy * sp + dz * cy * cp;
			if (forward < 0.1)
				continue;
			double right = -dx * cy - dz * sy;
			double up = -dx * sy * sp + dy * cp + dz * cy * sp;
			float px = (float) (width / 2.0 + right * focal / forward);
			float py = (float) (height / 2.0 - up * focal / forward);
			if (px < 0 || py < 0 || px > width || py > height)
				continue;

			icon(renderer, point, px, py, 11);
			// Name and distance only when looking near it.
			if (Math.hypot(px - width / 2.0, py - height / 2.0) < 50) {
				String text = point.name + "  " + (int) Math.sqrt(dx * dx + dy * dy + dz * dz) + "m";
				float w = font.width(text);
				renderer.drawRoundedBox(px - w / 2 - 3, py + 9, w + 6, 12, 3, LABEL);
				renderer.drawStringWithScale(text, px - w / 2, py + 11, TEXT, 1f, font);
			}
		}
	}
}
