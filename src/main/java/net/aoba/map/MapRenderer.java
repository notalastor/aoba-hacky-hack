package net.aoba.map;

import static net.aoba.AobaClient.MC;

import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** A square GPU texture holding a north-up area of the map, one pixel per block. */
public final class MapRenderer implements AutoCloseable {
	/** Colour of unexplored land. */
	private static final int VOID = 0xFF120508;
	private static int nextId;

	public final int size;
	public final Identifier id;
	private final DynamicTexture texture;
	/** World block at pixel (0, 0). */
	public int originX, originZ;

	public MapRenderer(int size) {
		this.size = size;
		String name = "aoba_map_" + nextId++;
		id = Identifier.fromNamespaceAndPath("aoba", "dynamic/" + name);
		texture = new DynamicTexture(() -> name, size, size, true);
		MC.getTextureManager().register(id, texture);
	}

	/** Chunk trails are only recorded on the surface tiles. */
	public void compose(Map<Long, MapData.Tile> tiles, Map<Long, MapData.Tile> surface, int originX, int originZ,
			boolean trails, boolean grid) {
		this.originX = originX;
		this.originZ = originZ;
		NativeImage image = texture.getPixels();
		int endX = originX + size, endZ = originZ + size;
		for (int cz = originZ >> 4; cz <= (endZ - 1) >> 4; cz++) {
			for (int cx = originX >> 4; cx <= (endX - 1) >> 4; cx++) {
				MapData.Tile tile = tiles.get(MapData.key(cx, cz));
				MapData.Tile north = tiles.get(MapData.key(cx, cz - 1));
				MapData.Tile ground = surface.get(MapData.key(cx, cz));
				byte trail = trails && ground != null ? ground.trail : MapData.UNKNOWN;
				int x0 = Math.max(originX, cx << 4), x1 = Math.min(endX, (cx << 4) + 16);
				int z0 = Math.max(originZ, cz << 4), z1 = Math.min(endZ, (cz << 4) + 16);
				for (int z = z0; z < z1; z++) {
					for (int x = x0; x < x1; x++) {
						int argb = VOID;
						if (tile != null) {
							int lx = x & 15, lz = z & 15, i = lz * 16 + lx;
							int rgb = tile.colors[i];
							if (rgb != 0) {
								int above = lz > 0 ? tile.heights[i - 16]
										: north != null ? north.heights[240 + lx] : tile.heights[i];
								// Slopes facing north are lit, falling ones are shaded.
								int slope = tile.heights[i] - above;
								float shade = slope > 0 ? Math.min(1.25f, 1.08f + slope * 0.04f)
										: slope < 0 ? Math.max(0.62f, 0.84f + slope * 0.04f) : 0.96f;
								rgb = MapScanner.scale(rgb, shade);
							} else {
								rgb = VOID & 0xFFFFFF; // Solid rock in the underground view.
							}
							if (trail != MapData.UNKNOWN)
								rgb = MapScanner.mix(rgb, trail == MapData.NEW ? 0xFF2D75 : 0x3CC878, 0.3f);
							argb = 0xFF000000 | rgb;
						}
						if (grid && ((x & 15) == 0 || (z & 15) == 0))
							argb = 0xFF000000 | MapScanner.mix(argb, 0xE6B422, 0.35f);
						image.setPixel(x - originX, z - originZ, argb);
					}
				}
			}
		}
		texture.upload();
	}

	@Override
	public void close() {
		MC.getTextureManager().release(id);
	}
}
