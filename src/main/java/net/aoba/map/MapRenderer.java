package net.aoba.map;

import static net.aoba.AobaClient.MC;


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

	/** Blocks per pixel. */
	private final int step;

	public MapRenderer(int size) {
		this(size, 1);
	}

	/** Covers size blocks a side with one pixel for every step blocks, for zoomed out views. */
	public MapRenderer(int size, int step) {
		this.step = step;
		this.size = size;
		String name = "aoba_map_" + nextId++;
		id = Identifier.fromNamespaceAndPath("aoba", "dynamic/" + name);
		texture = new DynamicTexture(() -> name, size / step, size / step, true);
		MC.getTextureManager().register(id, texture);
	}

	/** Chunk trails are only recorded on the surface tiles. */
	public void compose(MapData.Tiles tiles, MapData.Tiles surface, int originX, int originZ,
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
				for (int z = z0; z < z1; z += step) {
					for (int x = x0; x < x1; x += step) {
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
						if (grid && step == 1 && ((x & 15) == 0 || (z & 15) == 0))
							argb = 0xFF000000 | MapScanner.mix(argb, 0xE6B422, 0.35f);
						image.setPixel((x - originX) / step, (z - originZ) / step, argb);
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
