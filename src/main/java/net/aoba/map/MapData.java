package net.aoba.map;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.logging.LogUtils;

/** Explored tiles and waypoints for one world and dimension. Main thread only. */
public class MapData {
	/** Blocks per chunk side. */
	public static final int RES = 16;
	public static final byte UNKNOWN = 0, NEW = 1, OLD = 2;
	private static final int MAGIC = 0x414D4150, VERSION = 4;
	/** Layer number of the surface; other layers are slices of height underground. */
	public static final int SURFACE = Integer.MIN_VALUE;
	public static final int LAYER_HEIGHT = 12;
	public static final String DEFAULT_SET = "Default";

	public static class Tile {
		/** 0xRRGGBB per block, 0 where nothing was found. */
		public final int[] colors = new int[RES * RES];
		public final short[] heights = new short[RES * RES];
		public byte trail = UNKNOWN;
	}

	public static class Waypoint {
		public String name;
		public int x, y, z, color;
		public boolean visible = true, death;
		public String set = DEFAULT_SET;

		public Waypoint(String name, int x, int y, int z, int color) {
			this.name = name;
			this.x = x;
			this.y = y;
			this.z = z;
			this.color = color;
		}
	}

	public final Map<Long, Tile> tiles = new HashMap<>();
	/** Underground tiles, by layer. */
	private final Map<Integer, Map<Long, Tile>> layers = new HashMap<>();
	public final List<Waypoint> waypoints = new ArrayList<>();
	/** Waypoint sets; only the current one is shown. Never empty. */
	public final List<String> sets = new ArrayList<>(List.of(DEFAULT_SET));
	public String currentSet = DEFAULT_SET;
	/** Bumped on every change so the renderer knows when to repaint. */
	public int revision;
	private final Map<Integer, Map<Long, Integer>> regionRevisions = new HashMap<>();
	private final Path file;

	public MapData(Path file) {
		this.file = file;
		load();
	}

	public static long key(int x, int z) {
		return (x & 0xFFFFFFFFL) | ((long) z << 32);
	}

	/** Death points show in every set. */
	public boolean shows(Waypoint w) {
		return w.visible && (w.death || w.set.equals(currentSet));
	}

	public void cycleSet(int step) {
		currentSet = sets.get(Math.floorMod(sets.indexOf(currentSet) + step, sets.size()));
		save();
	}

	public void addSet(String name) {
		if (!sets.contains(name))
			sets.add(name);
		currentSet = name;
		save();
	}

	/** Removes the current set and moves its waypoints to the default one. */
	public void removeSet() {
		if (currentSet.equals(DEFAULT_SET))
			return;
		for (Waypoint w : waypoints)
			if (w.set.equals(currentSet))
				w.set = DEFAULT_SET;
		sets.remove(currentSet);
		currentSet = DEFAULT_SET;
		save();
	}

	public Map<Long, Tile> tiles(int layer) {
		return layer == SURFACE ? tiles : layers.computeIfAbsent(layer, k -> new HashMap<>());
	}

	/** Marks a chunk as changed. */
	public void touch(int layer, int cx, int cz) {
		revision++;
		Map<Long, Integer> regions = regions(layer);
		regions.put(key(cx >> 5, cz >> 5), revision);
		// Shading of the chunk below depends on this one's last row.
		regions.put(key(cx >> 5, (cz + 1) >> 5), revision);
	}

	/** Regions are 32x32 chunks. */
	public Map<Long, Integer> regions(int layer) {
		return regionRevisions.computeIfAbsent(layer, k -> new HashMap<>());
	}

	private void load() {
		if (!Files.exists(file))
			return;
		try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
			int first = in.readInt();
			if (first != MAGIC) {
				// Version 1 started with the waypoint count. Keep those, rescan the terrain.
				for (int i = first; i > 0; i--)
					waypoints.add(new Waypoint(in.readUTF(), in.readInt(), 64, in.readInt(), 0xE6B422));
				return;
			}
			int version = in.readInt();
			if (version < 2 || version > VERSION)
				return;
			if (version >= 3) {
				sets.clear();
				for (int i = in.readInt(); i > 0; i--)
					sets.add(in.readUTF());
				currentSet = in.readUTF();
			}
			for (int i = in.readInt(); i > 0; i--) {
				Waypoint w = new Waypoint(in.readUTF(), in.readInt(), in.readInt(), in.readInt(), in.readInt());
				w.visible = in.readBoolean();
				w.death = in.readBoolean();
				if (version >= 3)
					w.set = in.readUTF();
				waypoints.add(w);
			}
			readTiles(in, SURFACE);
			if (version >= 4)
				for (int i = in.readInt(); i > 0; i--)
					readTiles(in, in.readInt());
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not load map " + file, e);
		}
	}

	public void save() {
		try {
			Files.createDirectories(file.getParent());
			try (DataOutputStream out = new DataOutputStream(
					new BufferedOutputStream(Files.newOutputStream(file)))) {
				out.writeInt(MAGIC);
				out.writeInt(VERSION);
				out.writeInt(sets.size());
				for (String set : sets)
					out.writeUTF(set);
				out.writeUTF(currentSet);
				out.writeInt(waypoints.size());
				for (Waypoint w : waypoints) {
					out.writeUTF(w.name);
					out.writeInt(w.x);
					out.writeInt(w.y);
					out.writeInt(w.z);
					out.writeInt(w.color);
					out.writeBoolean(w.visible);
					out.writeBoolean(w.death);
					out.writeUTF(w.set);
				}
				writeTiles(out, tiles);
				out.writeInt(layers.size());
				for (Map.Entry<Integer, Map<Long, Tile>> layer : layers.entrySet()) {
					out.writeInt(layer.getKey());
					writeTiles(out, layer.getValue());
				}
			}
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not save map " + file, e);
		}
	}

	private void readTiles(DataInputStream in, int layer) throws IOException {
		Map<Long, Tile> into = tiles(layer);
		for (int i = in.readInt(); i > 0; i--) {
			long k = in.readLong();
			Tile t = new Tile();
			t.trail = in.readByte();
			for (int c = 0; c < t.colors.length; c++) {
				t.colors[c] = in.readInt();
				t.heights[c] = in.readShort();
			}
			into.put(k, t);
			touch(layer, (int) k, (int) (k >> 32));
		}
	}

	private static void writeTiles(DataOutputStream out, Map<Long, Tile> tiles) throws IOException {
		out.writeInt(tiles.size());
		for (Map.Entry<Long, Tile> e : tiles.entrySet()) {
			Tile t = e.getValue();
			out.writeLong(e.getKey());
			out.writeByte(t.trail);
			for (int c = 0; c < t.colors.length; c++) {
				out.writeInt(t.colors[c]);
				out.writeShort(t.heights[c]);
			}
		}
	}
}
