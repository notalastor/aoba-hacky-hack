package net.aoba.map;

import java.util.HashMap;
import java.util.Map;

import net.aoba.gui.colors.Color;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;

/** Shared drawing code for the minimap and the world map. */
public final class MapRenderer {
	private static final Map<Integer, Shader> CACHE = new HashMap<>();
	private static final Shader NEW_CHUNK = Shader.solid(new Color(255, 60, 60, 90));
	private static final Shader OLD_CHUNK = Shader.solid(new Color(60, 255, 120, 70));
	private static final Shader WAYPOINT = Shader.solid(new Color(255, 200, 40));

	private static Shader shader(int rgb) {
		return CACHE.computeIfAbsent(rgb,
				c -> Shader.solid(new Color((c >> 16) & 255, (c >> 8) & 255, c & 255)));
	}

	/**
	 * Draws the area centred on (centerX, centerZ) into the given rectangle.
	 * scale is screen units per block.
	 */
	public static void draw(Renderer2D renderer, MapData data, float x, float y, float w, float h, double centerX,
			double centerZ, float scale, boolean trails) {
		float chunk = 16 * scale;
		// Merge samples when zoomed out so the draw count stays bounded.
		int step = chunk >= 24 ? 1 : chunk >= 12 ? 2 : chunk >= 6 ? 4 : 8;
		float cell = chunk / MapData.RES * step;

		int minCx = (int) Math.floor((centerX - w / 2 / scale) / 16);
		int maxCx = (int) Math.floor((centerX + w / 2 / scale) / 16);
		int minCz = (int) Math.floor((centerZ - h / 2 / scale) / 16);
		int maxCz = (int) Math.floor((centerZ + h / 2 / scale) / 16);

		for (int cx = minCx; cx <= maxCx; cx++) {
			for (int cz = minCz; cz <= maxCz; cz++) {
				MapData.Tile tile = data.tiles.get(MapData.key(cx, cz));
				if (tile == null)
					continue;
				float left = (float) (x + w / 2 + (cx * 16 - centerX) * scale);
				float top = (float) (y + h / 2 + (cz * 16 - centerZ) * scale);

				for (int row = 0; row < MapData.RES; row += step) {
					int start = 0;
					for (int col = step; col <= MapData.RES; col += step) {
						int previous = tile.colors[row * MapData.RES + start];
						if (col < MapData.RES && tile.colors[row * MapData.RES + col] == previous)
							continue;
						fill(renderer, left + start / step * cell, top + row / step * cell,
								(col - start) / step * cell, cell, x, y, w, h, shader(previous));
						start = col;
					}
				}

				if (trails && tile.trail != MapData.UNKNOWN)
					fill(renderer, left, top, chunk, chunk, x, y, w, h,
							tile.trail == MapData.NEW ? NEW_CHUNK : OLD_CHUNK);
			}
		}

		for (MapData.Waypoint point : data.waypoints) {
			float px = (float) (x + w / 2 + (point.x() - centerX) * scale);
			float py = (float) (y + h / 2 + (point.z() - centerZ) * scale);
			// Off-map waypoints stick to the edge.
			px = Math.max(x + 3, Math.min(x + w - 3, px));
			py = Math.max(y + 3, Math.min(y + h - 3, py));
			renderer.drawBox(px - 3, py - 3, 6, 6, WAYPOINT);
		}
	}

	private static void fill(Renderer2D renderer, float rx, float ry, float rw, float rh, float x, float y, float w,
			float h, Shader shader) {
		float x1 = Math.max(rx, x), y1 = Math.max(ry, y);
		float x2 = Math.min(rx + rw, x + w), y2 = Math.min(ry + rh, y + h);
		if (x2 > x1 && y2 > y1)
			renderer.drawBox(x1, y1, x2 - x1, y2 - y1, shader);
	}
}
