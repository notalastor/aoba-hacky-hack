package net.aoba.map;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

/** Turns a loaded chunk into one colour and height per block column. */
public final class MapScanner {
	private MapScanner() {
	}

	/** Pass as caveY for one lasting picture of the Nether's open middle, whatever height the player is at. */
	public static final int OVERVIEW = Integer.MIN_VALUE + 1;

	/**
	 * @param caveY the player's height for the underground view, or
	 *              Integer.MIN_VALUE to map the surface
	 * @return true if the tile changed
	 */
	public static boolean paint(ClientLevel level, LevelChunk chunk, MapData.Tile tile, int caveY) {
		boolean cave = caveY != Integer.MIN_VALUE, overview = caveY == OVERVIEW;
		boolean changed = false;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int lz = 0; lz < 16; lz++) {
			for (int lx = 0; lx < 16; lx++) {
				int x = chunk.getPos().getMinBlockX() + lx, z = chunk.getPos().getMinBlockZ() + lz;
				int top = overview ? 75 : cave ? caveY + 3 : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
				int rgb = 0, height = 0;
				// In the underground view, first get out of the rock above the open space.
				boolean open = !cave;
				int lowest = overview ? 30 : cave ? Math.max(level.getMinY(), caveY - 32) : level.getMinY();
				for (int y = top; y >= lowest; y--) {
					BlockState state = chunk.getBlockState(pos.set(x, y, z));
					if (!open) {
						// Liquid counts as open, so the map keeps working while swimming in lava or water.
						open = state.isAir() || !state.getFluidState().isEmpty();
						continue;
					}
					if (state.isAir() || state.getMapColor(level, pos).col == 0)
						continue;
					height = y;
					if (state.getFluidState().getType().isSame(Fluids.WATER))
						rgb = water(level, chunk, pos, x, y, z);
					else if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.SHORT_GRASS)
							|| state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN))
						rgb = scale(BiomeColors.getAverageGrassColor(level, pos), 0.82f);
					else if (state.is(net.minecraft.tags.BlockTags.LEAVES))
						rgb = scale(BiomeColors.getAverageFoliageColor(level, pos), 0.62f);
					else
						rgb = state.getMapColor(level, pos).col;
					break;
				}
				if (rgb != 0 && overview)
					rgb = scale(rgb, Math.max(0.6f, 1f - Math.max(0, 75 - height) / 110f));
				else if (rgb != 0 && cave) // Deeper floors are darker.
					rgb = scale(rgb, Math.max(0.35f, 1f - Math.max(0, caveY - height) / 40f));
				int i = lz * 16 + lx;
				if (tile.colors[i] != rgb || tile.heights[i] != (short) height) {
					tile.colors[i] = rgb;
					tile.heights[i] = (short) height;
					changed = true;
				}
			}
		}
		return changed;
	}

	/** Biome water colour, blended with the floor in the shallows. */
	private static int water(ClientLevel level, LevelChunk chunk, BlockPos.MutableBlockPos pos, int x, int y, int z) {
		int water = scale(BiomeColors.getAverageWaterColor(level, pos), 0.9f);
		int depth = 1;
		BlockState floor = null;
		while (depth < 12 && y - depth >= level.getMinY()) {
			BlockState state = chunk.getBlockState(pos.set(x, y - depth, z));
			if (!state.getFluidState().getType().isSame(Fluids.WATER)) {
				floor = state;
				break;
			}
			depth++;
		}
		pos.set(x, y, z);
		int floorColor = floor == null ? 0 : floor.getMapColor(level, pos).col;
		float amount = Math.min(0.95f, 0.55f + depth * 0.05f);
		return mix(floorColor == 0 ? water : floorColor, water, amount);
	}

	static int scale(int rgb, float f) {
		int r = Math.min(255, (int) (((rgb >> 16) & 255) * f));
		int g = Math.min(255, (int) (((rgb >> 8) & 255) * f));
		int b = Math.min(255, (int) ((rgb & 255) * f));
		return r << 16 | g << 8 | b;
	}

	static int mix(int a, int b, float t) {
		int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
		int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
		int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
		return r << 16 | g << 8 | bl;
	}
}
