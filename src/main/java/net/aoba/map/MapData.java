package net.aoba.map;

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
	/** Samples per chunk side (one sample covers 2x2 blocks). */
	public static final int RES = 8;
	public static final byte UNKNOWN = 0, NEW = 1, OLD = 2;

	public static class Tile {
		public final int[] colors = new int[RES * RES];
		public byte trail = UNKNOWN;
	}

	public record Waypoint(String name, int x, int z) {
	}

	public final Map<Long, Tile> tiles = new HashMap<>();
	public final List<Waypoint> waypoints = new ArrayList<>();
	private final Path file;

	public MapData(Path file) {
		this.file = file;
		load();
	}

	public static long key(int cx, int cz) {
		return (cx & 0xFFFFFFFFL) | ((long) cz << 32);
	}

	private void load() {
		if (!Files.exists(file))
			return;
		try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
			for (int i = in.readInt(); i > 0; i--)
				waypoints.add(new Waypoint(in.readUTF(), in.readInt(), in.readInt()));
			for (int i = in.readInt(); i > 0; i--) {
				long k = in.readLong();
				Tile t = new Tile();
				t.trail = in.readByte();
				for (int c = 0; c < t.colors.length; c++)
					t.colors[c] = in.readInt();
				tiles.put(k, t);
			}
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not load map " + file, e);
		}
	}

	public void save() {
		try {
			Files.createDirectories(file.getParent());
			try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
				out.writeInt(waypoints.size());
				for (Waypoint w : waypoints) {
					out.writeUTF(w.name());
					out.writeInt(w.x());
					out.writeInt(w.z());
				}
				out.writeInt(tiles.size());
				for (Map.Entry<Long, Tile> e : tiles.entrySet()) {
					out.writeLong(e.getKey());
					out.writeByte(e.getValue().trail);
					for (int c : e.getValue().colors)
						out.writeInt(c);
				}
			}
		} catch (IOException e) {
			LogUtils.getLogger().error("Could not save map " + file, e);
		}
	}
}
