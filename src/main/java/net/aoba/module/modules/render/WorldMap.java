/*
 * Liquid-flow new/old chunk detection adapted from XaeroPlus (LiquidNewChunks),
 * Copyright (c) 2022 rfresh2, MIT License. See THIRD_PARTY_XaeroPlus_LICENSE.
 */
package net.aoba.module.modules.render;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.ChunkEvent;
import net.aoba.event.events.GameLeftEvent;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.ReceivePacketEvent;
import net.aoba.event.listeners.ChunkListener;
import net.aoba.event.listeners.GameLeftListener;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.ReceivePacketListener;
import net.aoba.gui.screens.WorldMapScreen;
import net.aoba.map.MapData;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

public class WorldMap extends Module
		implements ChunkListener, ReceivePacketListener, KeyDownListener, GameLeftListener {

	public final BooleanSetting trails = BooleanSetting.builder().id("worldmap_trails").displayName("Chunk Trails")
			.description("Red: newly generated. Green: generated earlier.").defaultValue(true).build();
	private final KeybindSetting openKey = KeybindSetting.builder().id("worldmap_open").displayName("Open Map Key")
			.defaultValue(Keybind.from(InputConstants.KEY_M)).build();
	private final KeybindSetting waypointKey = KeybindSetting.builder().id("worldmap_waypoint")
			.displayName("Waypoint Key").defaultValue(Keybind.from(InputConstants.KEY_B)).build();

	private MapData data;
	private String dataKey;
	private final Set<Long> scanned = new HashSet<>();

	public WorldMap() {
		super("WorldMap");
		setCategory(Category.of("Render"));
		setDescription("Minimap, world map, waypoints and chunk trails.");
		addSetting(trails);
		addSetting(openKey);
		addSetting(waypointKey);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(ChunkListener.class, this);
		Aoba.getInstance().eventManager.AddListener(ReceivePacketListener.class, this);
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.AddListener(GameLeftListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(ChunkListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(ReceivePacketListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(GameLeftListener.class, this);
		close();
	}

	@Override
	public void onToggle() {
	}

	/** Map for the current world and dimension, or null outside a world. */
	public MapData getData() {
		if (MC.level == null)
			return null;
		String world = MC.getCurrentServer() != null ? MC.getCurrentServer().ip
				: MC.getSingleplayerServer() != null
						? MC.getSingleplayerServer().getWorldData().getLevelName()
						: "unknown";
		String key = safe(world) + "/" + safe(MC.level.dimension().identifier().toString());
		if (!key.equals(dataKey)) {
			close();
			dataKey = key;
			data = new MapData(Path.of(MC.gameDirectory.getPath(), "aoba-map", key + ".bin"));
		}
		return data;
	}

	private static String safe(String s) {
		return s.replaceAll("[^A-Za-z0-9_-]", "_");
	}

	private void close() {
		if (data != null)
			data.save();
		data = null;
		dataKey = null;
		scanned.clear();
	}

	@Override
	public void onGameLeft(GameLeftEvent event) {
		close();
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player == null || MC.gui.screen() != null)
			return;
		if (event.GetKey() == openKey.getValue().getKeyCode()) {
			MC.gui.setScreen(new WorldMapScreen(this));
		} else if (event.GetKey() == waypointKey.getValue().getKeyCode()) {
			addWaypoint(MC.player.getBlockX(), MC.player.getBlockZ());
		}
	}

	public void addWaypoint(int x, int z) {
		MapData map = getData();
		if (map == null)
			return;
		String name = "Point " + (map.waypoints.size() + 1);
		map.waypoints.add(new MapData.Waypoint(name, x, z));
		map.save();
		sendChatMessage(name + " added at " + x + ", " + z);
	}

	@Override
	public void onChunkLoaded(ChunkEvent.Loaded event) {
		MapData map = getData();
		if (map == null)
			return;
		LevelChunk chunk = event.getChunk();
		long key = MapData.key(chunk.getPos().x(), chunk.getPos().z());
		MapData.Tile tile = map.tiles.computeIfAbsent(key, k -> new MapData.Tile());
		paint(chunk, tile);
		// A trail verdict is only trustworthy the first time a chunk is seen.
		if (scanned.add(key) && tile.trail == MapData.UNKNOWN && hasFlowedLiquid(chunk))
			tile.trail = MapData.OLD;
	}

	@Override
	public void onChunkUnloaded(ChunkEvent.Unloaded event) {
		MapData map = getData();
		if (map == null)
			return;
		LevelChunk chunk = event.getChunk();
		MapData.Tile tile = map.tiles.get(MapData.key(chunk.getPos().x(), chunk.getPos().z()));
		if (tile != null)
			paint(chunk, tile); // pick up block changes made while loaded
	}

	private void paint(LevelChunk chunk, MapData.Tile tile) {
		Level level = MC.level;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int row = 0; row < MapData.RES; row++) {
			for (int col = 0; col < MapData.RES; col++) {
				int lx = col * 2, lz = row * 2;
				int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
				// Under a ceiling (the Nether) look down from the player instead.
				if (level.dimensionType().hasCeiling() && MC.player != null)
					top = MC.player.getBlockY() + 8;
				int rgb = 0;
				for (int y = top; y >= level.getMinY(); y--) {
					pos.set(chunk.getPos().getMinBlockX() + lx, y, chunk.getPos().getMinBlockZ() + lz);
					rgb = chunk.getBlockState(pos).getMapColor(level, pos).col;
					if (rgb != 0) {
						// Light height shading.
						float shade = 0.8f + 0.05f * Math.floorMod(y, 5);
						rgb = ((int) (((rgb >> 16) & 255) * shade) << 16)
								| ((int) (((rgb >> 8) & 255) * shade) << 8) | (int) ((rgb & 255) * shade);
						break;
					}
				}
				tile.colors[row * MapData.RES + col] = rgb;
			}
		}
	}

	/** Liquid that had already flowed when the chunk arrived means it is old. */
	private boolean hasFlowedLiquid(LevelChunk chunk) {
		LevelChunkSection[] sections = chunk.getSections();
		for (LevelChunkSection section : sections) {
			if (section.hasOnlyAir())
				continue;
			for (int x = 0; x < 16; x++)
				for (int y = 0; y < 16; y++)
					for (int z = 0; z < 16; z++) {
						FluidState fluid = section.getBlockState(x, y, z).getFluidState();
						if (!fluid.isEmpty() && !fluid.isSource() && fluid.getAmount() < 2)
							return true;
					}
		}
		return false;
	}

	@Override
	public void onReceivePacket(ReceivePacketEvent event) {
		// Packets arrive on the network thread.
		if (event.GetPacket() instanceof ClientboundBlockUpdatePacket packet) {
			MC.execute(() -> checkFlow(packet.getPos(), packet.getBlockState()));
		} else if (event.GetPacket() instanceof ClientboundSectionBlocksUpdatePacket packet) {
			MC.execute(() -> packet.runUpdates((pos, state) -> checkFlow(pos.immutable(), state)));
		}
	}

	/** Liquid starting to flow from a source after loading means a new chunk. */
	private void checkFlow(BlockPos pos, BlockState state) {
		MapData map = getData();
		if (map == null || state.getFluidState().isEmpty() || state.getFluidState().isSource())
			return;
		MapData.Tile tile = map.tiles.get(MapData.key(pos.getX() >> 4, pos.getZ() >> 4));
		if (tile == null || tile.trail != MapData.UNKNOWN)
			return;
		for (Direction dir : new Direction[] { Direction.EAST, Direction.NORTH, Direction.WEST, Direction.SOUTH,
				Direction.UP }) {
			if (MC.level.getBlockState(pos.relative(dir)).getFluidState().isSource()) {
				tile.trail = MapData.NEW;
				return;
			}
		}
	}
}
