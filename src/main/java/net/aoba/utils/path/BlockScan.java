package net.aoba.utils.path;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Looks for a kind of block in the chunks around the player, a few chunks a tick. */
public final class BlockScan {
	private static final Minecraft MC = Minecraft.getInstance();
	private final Predicate<BlockState> wanted;
	private final int radius;
	private final Map<Long, List<BlockPos>> chunks = new LinkedHashMap<>();
	private List<BlockPos> found = new ArrayList<>();
	private Object level;
	private int next;

	public BlockScan(Predicate<BlockState> wanted, int radius) {
		this.wanted = wanted;
		this.radius = radius;
	}

	public void reset() {
		chunks.clear();
		found = new ArrayList<>();
		next = 0;
	}

	public List<BlockPos> found() {
		return found;
	}

	public void tick() {
		if (MC.level != level) {
			level = MC.level;
			reset();
		}
		int side = radius * 2 + 1;
		int cx = MC.player.getBlockX() >> 4, cz = MC.player.getBlockZ() >> 4;
		for (int i = 0; i < 4; i++) {
			int x = cx - radius + next % side, z = cz - radius + next / side;
			next = (next + 1) % (side * side);
			if (MC.level.hasChunk(x, z))
				chunks.put((long) x << 32 | z & 0xFFFFFFFFL, scan(MC.level.getChunk(x, z)));
			if (next == 0) {
				chunks.keySet().removeIf(key -> Math.abs((int) (key >> 32) - cx) > radius
						|| Math.abs((int) (long) key - cz) > radius);
				break;
			}
		}
		List<BlockPos> all = new ArrayList<>();
		chunks.values().forEach(all::addAll);
		found = all;
	}

	private List<BlockPos> scan(LevelChunk chunk) {
		List<BlockPos> out = new ArrayList<>();
		LevelChunkSection[] sections = chunk.getSections();
		for (int s = 0; s < sections.length && out.size() < 64; s++) {
			LevelChunkSection section = sections[s];
			if (section.hasOnlyAir() || !section.maybeHas(wanted))
				continue;
			int baseY = (MC.level.getMinSectionY() + s) << 4;
			for (int i = 0; i < 4096 && out.size() < 64; i++) {
				int x = i & 15, y = i >> 8, z = i >> 4 & 15;
				if (wanted.test(section.getBlockState(x, y, z)))
					out.add(new BlockPos((chunk.getPos().getMinBlockX()) + x, baseY + y,
							chunk.getPos().getMinBlockZ() + z));
			}
		}
		return out;
	}
}
