package net.aoba.map;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.mojang.logging.LogUtils;

/** Explored tiles and waypoints for one world and dimension. Main thread only. */
public class MapData {
	/** Blocks per chunk side. */
	public static final int RES = 16;
	public static final byte UNKNOWN = 0, NEW = 1, OLD = 2;
	private static final int MAGIC = 0x414D4150, VERSION = 5;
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

	/** Regions held in memory at most. Each is 32x32 chunks, under 2 MB when fully explored. */
	private static final int CACHE = 48;
	private static final String REGION_SUFFIX = ".region";

	private record RegionKey(int layer, long at) {
	}

	private static final class Region {
		final Map<Long, Tile> tiles = new HashMap<>();
		boolean dirty;
	}

	/** The chunks of one layer. Regions are read from disk when first asked for. */
	public final class Tiles {
		private final int layer;

		private Tiles(int layer) {
			this.layer = layer;
		}

		public Tile get(long key) {
			return region(layer, regionOf(key)).tiles.get(key);
		}

		public Tile computeIfAbsent(long key, Function<Long, Tile> make) {
			return region(layer, regionOf(key)).tiles.computeIfAbsent(key, make);
		}
	}

	/** Least recently used first, so that is what gets dropped. */
	private final LinkedHashMap<RegionKey, Region> cache = new LinkedHashMap<>(64, 0.75f, true);
	public final Tiles tiles = new Tiles(SURFACE);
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

	public Tiles tiles(int layer) {
		return layer == SURFACE ? tiles : new Tiles(layer);
	}

	/** Marks a chunk as changed. */
	public void touch(int layer, int cx, int cz) {
		revision++;
		Region region = cache.get(new RegionKey(layer, key(cx >> 5, cz >> 5)));
		if (region != null)
			region.dirty = true;
		Map<Long, Integer> regions = regions(layer);
		regions.put(key(cx >> 5, cz >> 5), revision);
		// Shading of the chunk below depends on this one's last row.
		regions.put(key(cx >> 5, (cz + 1) >> 5), revision);
	}

	/** Regions are 32x32 chunks. */
	public Map<Long, Integer> regions(int layer) {
		return regionRevisions.computeIfAbsent(layer, k -> new HashMap<>());
	}

	/** How many regions are in memory. */
	public int loadedRegions() {
		return cache.size();
	}

	private static long regionOf(long key) {
		return key((int) key >> 5, (int) (key >> 32) >> 5);
	}

	/** Region files live in a folder beside the map file. */
	private Path folder() {
		return file.resolveSibling(file.getFileName() + ".d");
	}

	private Path regionFile(int layer, long at) {
		String name = layer == SURFACE ? "s" : Integer.toString(layer);
		return folder().resolve(name + "_" + (int) at + "_" + (int) (at >> 32) + REGION_SUFFIX);
	}

	private Region region(int layer, long at) {
		RegionKey key = new RegionKey(layer, at);
		Region region = cache.get(key);
		if (region != null)
			return region;
		region = new Region();
		Path path = regionFile(layer, at);
		if (Files.exists(path)) {
			try (DataInputStream in = open(path)) {
				while (true)
					readTile(in, region.tiles);
			} catch (EOFException end) {
				// The end of the file, or of what was written before a crash.
			} catch (IOException e) {
				LogUtils.getLogger().error("Could not load map region " + path, e);
			}
		}
		cache.put(key, region);
		var oldest = cache.entrySet().iterator();
		while (cache.size() > CACHE) {
			var entry = oldest.next();
			if (entry.getValue().dirty)
				saveRegion(entry.getKey(), entry.getValue());
			oldest.remove();
		}
		return region;
	}

	private static DataInputStream open(Path path) throws IOException {
		return new DataInputStream(new BufferedInputStream(Files.newInputStream(path)));
	}

	private static void readTile(DataInputStream in, Map<Long, Tile> into) throws IOException {
		long k = in.readLong();
		Tile t = new Tile();
		t.trail = in.readByte();
		for (int c = 0; c < t.colors.length; c++) {
			t.colors[c] = in.readInt();
			t.heights[c] = in.readShort();
		}
		into.put(k, t);
	}

	private static void writeTile(DataOutputStream out, long k, Tile t) throws IOException {
		out.writeLong(k);
		out.writeByte(t.trail);
		for (int c = 0; c < t.colors.length; c++) {
			out.writeInt(t.colors[c]);
			out.writeShort(t.heights[c]);
		}
	}

	/** Written beside the old file first, so a crash mid-save can't leave half a file. */
	private static void replace(Path path, Writer writer) throws IOException {
		Files.createDirectories(path.getParent());
		Path fresh = path.resolveSibling(path.getFileName() + ".tmp");
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(fresh)))) {
			writer.write(out);
		}
		Files.move(fresh, path, StandardCopyOption.REPLACE_EXISTING);
	}

	private interface Writer {
		void write(DataOutputStream out) throws IOException;
	}

	private void saveRegion(RegionKey key, Region region) {
		Path path = regionFile(key.layer(), key.at());
		try {
			replace(path, out -> {
				for (Map.Entry<Long, Tile> e : region.tiles.entrySet())
					writeTile(out, e.getKey(), e.getValue());
			});
			region.dirty = false;
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not save map region " + path, e);
		}
	}

	/** Lists the regions on disk, so the world map knows what there is to draw. */
	private void index() {
		if (!Files.isDirectory(folder()))
			return;
		try (var files = Files.list(folder())) {
			files.forEach(path -> {
				String name = path.getFileName().toString();
				if (!name.endsWith(REGION_SUFFIX))
					return;
				String[] part = name.substring(0, name.length() - REGION_SUFFIX.length()).split("_");
				try {
					int layer = part[0].equals("s") ? SURFACE : Integer.parseInt(part[0]);
					regions(layer).put(key(Integer.parseInt(part[1]), Integer.parseInt(part[2])), ++revision);
				} catch (RuntimeException ignored) {
					// Not one of ours.
				}
			});
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not list map " + folder(), e);
		}
	}

	private void load() {
		index();
		if (!Files.exists(file))
			return;
		boolean old = false;
		try (DataInputStream in = open(file)) {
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
			if (version < 5) {
				old = true;
				split(in, SURFACE);
				if (version >= 4)
					for (int i = in.readInt(); i > 0; i--)
						split(in, in.readInt());
			}
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not load map " + file, e);
		}
		if (old) {
			// The terrain is in region files now; this also stops it being split again.
			save();
			index();
		}
	}

	/** Moves the tiles of an old all-in-one file into region files, one at a time to spare memory. */
	private void split(DataInputStream in, int layer) throws IOException {
		Map<Long, Tile> one = new HashMap<>();
		for (int i = in.readInt(); i > 0; i--) {
			one.clear();
			readTile(in, one);
			for (Map.Entry<Long, Tile> e : one.entrySet()) {
				Path path = regionFile(layer, regionOf(e.getKey()));
				Files.createDirectories(path.getParent());
				try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
						Files.newOutputStream(path, StandardOpenOption.CREATE, StandardOpenOption.APPEND)))) {
					writeTile(out, e.getKey(), e.getValue());
				}
			}
		}
	}

	public void save() {
		cache.forEach((key, region) -> {
			if (region.dirty)
				saveRegion(key, region);
		});
		try {
			replace(file, out -> {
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
			});
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not save map " + file, e);
		}
	}
}
