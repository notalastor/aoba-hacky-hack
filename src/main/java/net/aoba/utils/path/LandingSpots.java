package net.aoba.utils.path;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Flat, dry, open ground to put an elytra down on. */
public final class LandingSpots {
	private static final Minecraft MC = Minecraft.getInstance();

	private LandingSpots() {
	}

	private static boolean ground(BlockPos pos) {
		BlockState state = MC.level.getBlockState(pos);
		return !state.getCollisionShape(MC.level, pos).isEmpty() && state.getFluidState().isEmpty()
				&& !state.is(Blocks.MAGMA_BLOCK) && !state.is(Blocks.CACTUS) && !state.is(Blocks.CAMPFIRE)
				&& !state.is(Blocks.POINTED_DRIPSTONE);
	}

	private static boolean air(BlockPos pos) {
		BlockState state = MC.level.getBlockState(pos);
		return state.getCollisionShape(MC.level, pos).isEmpty() && state.getFluidState().isEmpty()
				&& !state.is(Blocks.FIRE);
	}

	/** The first standing spot at or below this height in one column, or null. */
	private static BlockPos column(int x, int z, int top) {
		if (!MC.level.hasChunk(x >> 4, z >> 4))
			return null;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, top, z);
		// Start in open air, so a roof isn't mistaken for the ground under us.
		for (int y = top; y > MC.level.getMinY() + 1; y--) {
			pos.set(x, y, z);
			if (air(pos))
				continue;
			return ground(pos) && y < top - 2 ? pos.above().immutable() : null;
		}
		return null;
	}

	private static boolean safe(BlockPos spot) {
		for (int x = -1; x <= 1; x++)
			for (int z = -1; z <= 1; z++) {
				BlockPos pos = spot.offset(x, 0, z);
				if (!ground(pos.below()) && !ground(pos.below(2)) || !air(pos) || !air(pos.above())
						|| !air(pos.above(3)))
					return false;
			}
		return true;
	}

	/** The safe spot closest to x/z, searching down from {@code top}, or null. */
	public static BlockPos find(int x, int z, int top, int radius) {
		for (int r = 0; r <= radius; r += 2)
			for (int dx = -r; dx <= r; dx += 2)
				for (int dz = -r; dz <= r; dz += 2) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r)
						continue;
					BlockPos spot = column(x + dx, z + dz, top);
					if (spot != null && safe(spot))
						return spot;
				}
		return null;
	}
}
