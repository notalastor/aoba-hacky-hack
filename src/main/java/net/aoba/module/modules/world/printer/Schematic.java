package net.aoba.module.modules.world.printer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The blocks of a schematic file, without air, moved so the lowest corner is 0,0,0.
 * Reads Litematica (.litematic), Sponge (.schem) and structure block (.nbt) files.
 */
public record Schematic(Map<BlockPos, BlockState> blocks, int sizeX, int sizeY, int sizeZ) {

	public static boolean supports(String name) {
		return name.endsWith(".litematic") || name.endsWith(".schem") || name.endsWith(".nbt");
	}

	public static Schematic load(Path file, HolderLookup<Block> registry) throws IOException {
		CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
		String name = file.getFileName().toString();
		Map<BlockPos, BlockState> blocks = new HashMap<>();
		if (name.endsWith(".litematic"))
			litematic(root, registry, blocks);
		else if (name.endsWith(".schem"))
			sponge(root, registry, blocks);
		else
			structure(root, registry, blocks);
		if (blocks.isEmpty())
			throw new IOException("no blocks in it");

		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		for (BlockPos pos : blocks.keySet()) {
			minX = Math.min(minX, pos.getX());
			minY = Math.min(minY, pos.getY());
			minZ = Math.min(minZ, pos.getZ());
			maxX = Math.max(maxX, pos.getX());
			maxY = Math.max(maxY, pos.getY());
			maxZ = Math.max(maxZ, pos.getZ());
		}
		Map<BlockPos, BlockState> moved = new HashMap<>();
		for (var entry : blocks.entrySet())
			moved.put(entry.getKey().offset(-minX, -minY, -minZ), entry.getValue());
		return new Schematic(moved, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
	}

	/**
	 * A palette entry. Read by hand so files keep loading whatever tag names the running game
	 * version writes; a block it doesn't know is left out.
	 */
	private static BlockState state(CompoundTag entry, HolderLookup<Block> registry) {
		StringBuilder text = new StringBuilder(entry.getString("Name").or(() -> entry.getString("id")).orElse("air"));
		CompoundTag properties = entry.getCompound("Properties").or(() -> entry.getCompound("properties"))
				.orElse(new CompoundTag());
		if (!properties.isEmpty()) {
			List<String> pairs = new ArrayList<>();
			for (String key : properties.keySet())
				pairs.add(key + "=" + properties.getStringOr(key, ""));
			text.append('[').append(String.join(",", pairs)).append(']');
		}
		try {
			return BlockStateParser.parseForBlock(registry, text.toString(), false).blockState();
		} catch (CommandSyntaxException e) {
			return Blocks.AIR.defaultBlockState();
		}
	}

	private static void put(Map<BlockPos, BlockState> blocks, BlockPos pos, BlockState state) {
		if (!state.isAir())
			blocks.put(pos, state);
	}

	private static void litematic(CompoundTag root, HolderLookup<Block> registry, Map<BlockPos, BlockState> blocks) {
		CompoundTag regions = root.getCompoundOrEmpty("Regions");
		for (String key : regions.keySet()) {
			CompoundTag region = regions.getCompoundOrEmpty(key);
			CompoundTag position = region.getCompoundOrEmpty("Position");
			CompoundTag size = region.getCompoundOrEmpty("Size");
			int w = size.getIntOr("x", 0), h = size.getIntOr("y", 0), l = size.getIntOr("z", 0);
			// A negative size means the region grows the other way from its position.
			int x0 = position.getIntOr("x", 0) + (w < 0 ? w + 1 : 0);
			int y0 = position.getIntOr("y", 0) + (h < 0 ? h + 1 : 0);
			int z0 = position.getIntOr("z", 0) + (l < 0 ? l + 1 : 0);
			w = Math.abs(w);
			h = Math.abs(h);
			l = Math.abs(l);

			ListTag list = region.getListOrEmpty("BlockStatePalette");
			List<BlockState> palette = new ArrayList<>();
			for (int i = 0; i < list.size(); i++)
				palette.add(state(list.getCompoundOrEmpty(i), registry));
			long[] data = region.getLongArray("BlockStates").orElse(new long[0]);
			if (palette.isEmpty() || data.length == 0)
				continue;

			// Indices are packed back to back and may straddle two longs.
			int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
			long mask = (1L << bits) - 1;
			long volume = (long) w * h * l;
			for (long i = 0; i < volume; i++) {
				long start = i * bits;
				int word = (int) (start >> 6), shift = (int) (start & 63);
				if (word >= data.length)
					break;
				long value = data[word] >>> shift;
				if (shift + bits > 64 && word + 1 < data.length)
					value |= data[word + 1] << (64 - shift);
				int id = (int) (value & mask);
				if (id < palette.size())
					put(blocks, new BlockPos(x0 + (int) (i % w), y0 + (int) (i / ((long) w * l)), z0 + (int) (i / w % l)),
							palette.get(id));
			}
		}
	}

	private static void sponge(CompoundTag root, HolderLookup<Block> registry, Map<BlockPos, BlockState> blocks)
			throws IOException {
		// Version 3 nests everything under "Schematic" and the block data under "Blocks".
		CompoundTag top = root.getCompound("Schematic").orElse(root);
		CompoundTag container = top.getCompound("Blocks").orElse(top);
		int w = top.getShortOr("Width", (short) 0) & 0xFFFF, l = top.getShortOr("Length", (short) 0) & 0xFFFF;
		CompoundTag names = container.getCompoundOrEmpty("Palette");
		Map<Integer, BlockState> palette = new HashMap<>();
		for (String key : names.keySet()) {
			try {
				palette.put(names.getIntOr(key, 0), BlockStateParser.parseForBlock(registry, key, false).blockState());
			} catch (CommandSyntaxException e) {
				throw new IOException("unknown block " + key);
			}
		}
		byte[] data = container.getByteArray("Data").or(() -> container.getByteArray("BlockData")).orElse(new byte[0]);
		if (w == 0 || l == 0)
			return;
		for (int i = 0, index = 0; i < data.length; index++) {
			int id = 0, shift = 0;
			byte b;
			do {
				b = data[i++];
				id |= (b & 0x7F) << shift;
				shift += 7;
			} while (b < 0 && i < data.length);
			BlockState state = palette.get(id);
			if (state != null)
				put(blocks, new BlockPos(index % w, index / (w * l), index / w % l), state);
		}
	}

	private static void structure(CompoundTag root, HolderLookup<Block> registry, Map<BlockPos, BlockState> blocks) {
		ListTag list = root.getListOrEmpty("palette");
		List<BlockState> palette = new ArrayList<>();
		for (int i = 0; i < list.size(); i++)
			palette.add(state(list.getCompoundOrEmpty(i), registry));
		ListTag entries = root.getListOrEmpty("blocks");
		for (int i = 0; i < entries.size(); i++) {
			CompoundTag entry = entries.getCompoundOrEmpty(i);
			ListTag pos = entry.getListOrEmpty("pos");
			int id = entry.getIntOr("state", -1);
			if (id >= 0 && id < palette.size())
				put(blocks, new BlockPos(pos.getIntOr(0, 0), pos.getIntOr(1, 0), pos.getIntOr(2, 0)), palette.get(id));
		}
	}
}
