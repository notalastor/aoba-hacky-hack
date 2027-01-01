/*
 * Liquid-flow new/old chunk detection adapted from XaeroPlus (LiquidNewChunks),
 * Copyright (c) 2022 rfresh2, MIT License. See THIRD_PARTY_XaeroPlus_LICENSE.
 */
package net.aoba.module.modules.render;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.ChunkEvent;
import net.aoba.event.events.GameLeftEvent;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.ReceivePacketEvent;
import net.aoba.event.events.Render2DEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.ChunkListener;
import net.aoba.event.listeners.GameLeftListener;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.ReceivePacketListener;
import net.aoba.event.listeners.Render2DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.screens.WaypointScreen;
import net.aoba.gui.screens.WorldMapScreen;
import net.aoba.map.MapData;
import net.aoba.map.MapScanner;
import net.aoba.map.MapSfx;
import net.aoba.map.MobHeads;
import net.aoba.map.Pathing;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

public class WorldMap extends Module implements ChunkListener, ReceivePacketListener, KeyDownListener,
		GameLeftListener, TickListener, Render2DListener {

	private static final int[] COLORS = { 0xC1121F, 0xFF2D75, 0xE6B422, 0xF4E9DC, 0x3CC878, 0x46A0FF, 0xA45CFF,
			0xFF8C28 };
	/** Zoom levels in screen pixels per block. */
	public static final float[] ZOOMS = { 0.5f, 1f, 2f, 3f, 5f };

	public final BooleanSetting round = bool("minimap_round", "Round Map", "Circle instead of square.", true);
	public final BooleanSetting rotate = bool("minimap_rotate", "Rotate With Player",
			"Off locks north to the top.", true);
	public final BooleanSetting coords = bool("minimap_coords", "Coordinates", "Show position under the map.", true);
	public final BooleanSetting biome = bool("minimap_biome", "Biome", "Show the biome under the map.", true);
	public final BooleanSetting info = bool("minimap_info", "Facing and Light", "Show direction and light level.",
			true);
	public final BooleanSetting players = bool("minimap_players", "Players", "Player heads on the map.", true);
	public final BooleanSetting hostiles = bool("minimap_hostiles", "Hostile Mobs", "Red dots.", true);
	public final BooleanSetting passives = bool("minimap_passives", "Passive Mobs", "Green dots.", true);
	public final BooleanSetting items = bool("minimap_items", "Items", "White dots for dropped items.", true);
	public final BooleanSetting caveMode = bool("minimap_cave", "Cave Mode",
			"Switch to an underground view when you are below ground.", true);
	public final BooleanSetting netherOverview = bool("minimap_nether_overview", "Nether Overview",
			"One lasting Nether map. Off draws a separate slice for every height.", true);
	public final BooleanSetting grid = bool("minimap_grid", "Chunk Grid", "Draw chunk borders on the map.", false);
	public final BooleanSetting trails = bool("worldmap_trails", "Chunk Trails",
			"Pink: newly generated. Green: generated earlier.", false);
	public final BooleanSetting palettes = bool("worldmap_palettes", "Palette Detection",
			"Also judge chunks by leftovers from generation. Works on dry land, not in the End; turn off if a server makes it wrong.",
			true);
	public final BooleanSetting inWorld = bool("minimap_inworld", "Waypoints In World",
			"Show waypoint markers in the game view.", true);
	public final BooleanSetting deathPoints = bool("minimap_death", "Death Waypoint",
			"Mark where you died.", true);
	public final BooleanSetting mobHeads = bool("minimap_heads", "Mob Heads",
			"Show mobs as face icons instead of dots.", true);
	public final BooleanSetting sounds = bool("minimap_sounds", "Map Sounds",
			"Sounds when you use the maps and waypoints.", true);
	public final BooleanSetting animations = bool("minimap_animations", "Map Animations",
			"Sliding, fading and ping effects on the maps.", true);
	public final FloatSetting zoom = FloatSetting.builder().id("minimap_zoom").displayName("Zoom")
			.description("Minimap zoom level.").defaultValue(2f).minValue(0f).maxValue(ZOOMS.length - 1f).step(1f)
			.build();

	private final KeybindSetting openKey = key("worldmap_open", "World Map Key", InputConstants.KEY_M);
	private final KeybindSetting waypointKey = key("worldmap_waypoint", "New Waypoint Key", InputConstants.KEY_B);
	private final KeybindSetting listKey = key("minimap_list", "Waypoint List Key", InputConstants.KEY_U);
	private final KeybindSetting zoomInKey = key("minimap_zoom_in", "Zoom In Key", InputConstants.KEY_I);
	private final KeybindSetting zoomOutKey = key("minimap_zoom_out", "Zoom Out Key", InputConstants.KEY_O);
	private final KeybindSetting enlargeKey = key("minimap_enlarge", "Enlarge Key", InputConstants.KEY_Z);

	/** Toggled by the enlarge key. */
	public boolean enlarged;
	/** The height layer on screen: the surface, or a slice around the player. */
	public int layer = MapData.SURFACE;

	/** The newest waypoint, for the ping effect. */
	public MapData.Waypoint pinged;
	public long pingedAt;

	private MapData data;
	private String dataKey;
	private final Set<Long> scanned = new HashSet<>();
	/** Loaded chunks still to be drawn, so that everything seen ends up on the map. */
	private final Set<Long> unpainted = new LinkedHashSet<>();
	/** Called old only for lack of leftovers, so flowing liquid may still prove them new. */
	private final Set<Long> guessed = new HashSet<>();
	private int ticks, cursor, settle;
	private boolean wasDead;

	public WorldMap() {
		super("Minimap");
		setCategory(Category.of("Render"));
		setDescription("Minimap, world map, radar and waypoints.");
		for (var setting : new net.aoba.settings.Setting<?>[] { round, rotate, zoom, coords, biome, info, players,
				hostiles, passives, items, mobHeads, sounds, animations, caveMode, netherOverview, grid, trails, palettes, inWorld, deathPoints, openKey, waypointKey,
				listKey, zoomInKey, zoomOutKey, enlargeKey })
			addSetting(setting);
	}

	private static BooleanSetting bool(String id, String name, String description, boolean value) {
		return BooleanSetting.builder().id(id).displayName(name).description(description).defaultValue(value).build();
	}

	private static KeybindSetting key(String id, String name, int code) {
		return KeybindSetting.builder().id(id).displayName(name).defaultValue(Keybind.from(code)).build();
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(ChunkListener.class, this);
		Aoba.getInstance().eventManager.AddListener(ReceivePacketListener.class, this);
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.AddListener(GameLeftListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(Render2DListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(ChunkListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(ReceivePacketListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(GameLeftListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render2DListener.class, this);
		showHud(false);
		close();
	}

	@Override
	public void onToggle() {
	}

	/** One switch: the module turns its HUD element on and off. */
	private void showHud(boolean show) {
		var gui = Aoba.getInstance().guiManager;
		if (gui != null && gui.minimapHud != null && gui.minimapHud.activated.getValue() != show)
			gui.minimapHud.activated.setValue(show);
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
		MobHeads.clear();
		scanned.clear();
		unpainted.clear();
		guessed.clear();
	}

	@Override
	public void onGameLeft(GameLeftEvent event) {
		close();
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		showHud(true);
		MapData map = getData();
		if (map == null || MC.player == null)
			return;
		ticks++;

		boolean dead = MC.player.isDeadOrDying();
		if (dead && !wasDead && deathPoints.getValue()) {
			// Keep only the latest death.
			map.waypoints.removeIf(w -> w.death);
			MapData.Waypoint point = new MapData.Waypoint("Death", MC.player.getBlockX(), MC.player.getBlockY(),
					MC.player.getBlockZ(), 0xC1121F);
			point.death = true;
			map.waypoints.add(point);
			map.save();
		}
		wasDead = dead;

		updateLayer();

		// Keep the area around the player fresh: the own chunk often, the rest in turns.
		int cx = MC.player.getBlockX() >> 4, cz = MC.player.getBlockZ() >> 4;
		if (ticks % 4 == 0)
			scan(map, cx, cz);
		int radius = 6, side = radius * 2 + 1;
		for (int i = 0; i < (inCave() ? 6 : 3); i++) {
			cursor = (cursor + 1) % (side * side);
			scan(map, cx - radius + cursor % side, cz - radius + cursor / side);
		}
		paintQueued(map);
		if (ticks % 400 == 0)
			map.save();
	}

	public boolean inCave() {
		return layer != MapData.SURFACE;
	}

	/** Draws waiting chunks for a few milliseconds a tick. */
	private void paintQueued(MapData map) {
		long end = System.nanoTime() + 4_000_000L;
		var waiting = unpainted.iterator();
		while (waiting.hasNext() && System.nanoTime() < end) {
			long key = waiting.next();
			waiting.remove();
			scan(map, (int) key, (int) (key >> 32));
		}
	}

	private boolean overview() {
		return netherOverview.getValue() && MC.level.dimensionType().hasCeiling();
	}

	/** What to tell the scanner for the layer being drawn. */
	private int scanHeight() {
		if (inCave())
			return MC.player.getBlockY();
		return overview() ? MapScanner.OVERVIEW : Integer.MIN_VALUE;
	}

	private void updateLayer() {
		BlockPos pos = MC.player.blockPosition();
		boolean below;
		if (overview()) {
			below = false;
		} else if (MC.level.dimensionType().hasCeiling()) {
			below = pos.getY() < 127; // Above the Nether roof the surface view is right.
		} else {
			int cover = MC.level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) - pos.getY();
			below = cover > 5 && MC.level.getBrightness(LightLayer.SKY, pos.above()) < 10;
		}
		int wanted = caveMode.getValue() && below ? Math.floorDiv(pos.getY(), MapData.LAYER_HEIGHT)
				: MapData.SURFACE;
		if (wanted == layer) {
			settle = 0;
		} else if (++settle > 8) { // Ignore jumps and doorways.
			layer = wanted;
			settle = 0;
		}
	}

	private void scan(MapData map, int cx, int cz) {
		if (!MC.level.hasChunk(cx, cz))
			return;
		LevelChunk chunk = MC.level.getChunk(cx, cz);
		MapData.Tile tile = map.tiles(layer).computeIfAbsent(MapData.key(cx, cz), k -> new MapData.Tile());
		if (MapScanner.paint(MC.level, chunk, tile, scanHeight()))
			map.touch(layer, cx, cz);
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		var gui = Aoba.getInstance().guiManager;
		if (MC.player == null || MC.gui.screen() != null || gui.isClickGuiOpen()
				|| net.aoba.gui.GuiManager.isKeyboardInputActive())
			return;
		int key = event.GetKey();
		if (key == openKey.getValue().getKeyCode()) {
			MapSfx.OPEN.play();
			MC.gui.setScreen(new WorldMapScreen(this));
		} else if (key == waypointKey.getValue().getKeyCode()) {
			if (getData() != null)
				MC.gui.setScreen(WaypointScreen.create(this, MC.player.getBlockX(), MC.player.getBlockY(),
						MC.player.getBlockZ()));
		} else if (key == listKey.getValue().getKeyCode()) {
			if (getData() != null)
				MC.gui.setScreen(WaypointScreen.list(this));
		} else if (key == zoomInKey.getValue().getKeyCode()) {
			zoom.setValue(Math.min(ZOOMS.length - 1f, zoom.getValue() + 1f));
			MapSfx.ZOOM_IN.play();
		} else if (key == zoomOutKey.getValue().getKeyCode()) {
			zoom.setValue(Math.max(0f, zoom.getValue() - 1f));
			MapSfx.ZOOM_OUT.play();
		} else if (key == enlargeKey.getValue().getKeyCode()) {
			enlarged = !enlarged;
			(enlarged ? MapSfx.OPEN : MapSfx.CLOSE).play();
		}
	}

	@Override
	public void onRender(Render2DEvent event) {
		MapData map = getData();
		if (map != null && inWorld.getValue() && MC.gui.screen() == null)
			WaypointRenderer.draw(event.getRenderer(), map);
	}

	public float zoomScale() {
		return ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, Math.round(zoom.getValue())))];
	}

	/** Starts Baritone walking there. Y may be null if the height is unknown. */
	public boolean goTo(int x, Integer y, int z) {
		if (!Pathing.command("goto " + x + (y == null ? "" : " " + y) + " " + z)) {
			MapSfx.ERROR.play();
			sendChatMessage("Go here needs Baritone, which isn't installed. Nothing was sent.");
			return false;
		}
		MapSfx.GO.play();
		sendChatMessage("Heading to " + Privacy.blockX(x) + ", " + Privacy.blockZ(z) + ". Type #stop to cancel.");
		return true;
	}

	public void ping(MapData.Waypoint point) {
		pinged = point;
		pingedAt = System.currentTimeMillis();
	}

	public MapData.Waypoint newWaypoint(String name, int x, int y, int z) {
		MapData map = getData();
		int color = COLORS[map == null ? 0 : map.waypoints.size() % COLORS.length];
		MapData.Waypoint point = new MapData.Waypoint(name, x, y, z, color);
		if (map != null)
			point.set = map.currentSet;
		return point;
	}

	public static int nextColor(int color) {
		for (int i = 0; i < COLORS.length; i++)
			if (COLORS[i] == color)
				return COLORS[(i + 1) % COLORS.length];
		return COLORS[0];
	}

	@Override
	public void onChunkLoaded(ChunkEvent.Loaded event) {
		MapData map = getData();
		if (map == null)
			return;
		LevelChunk chunk = event.getChunk();
		int cx = chunk.getPos().x(), cz = chunk.getPos().z();
		long key = MapData.key(cx, cz);
		MapData.Tile tile = map.tiles.computeIfAbsent(key, k -> new MapData.Tile());
		unpainted.add(key);
		// A trail verdict is only trustworthy the first time a chunk is seen.
		if (scanned.add(key) && tile.trail == MapData.UNKNOWN) {
			if (hasFlowedLiquid(chunk)) {
				tile.trail = MapData.OLD;
			} else if (palettes.getValue() && MC.level.dimension() != Level.END) {
				// Fresh chunks have several such sections; a reloaded one has at most one, from blocks changed since.
				// The End doesn't behave this way, so it is left to the liquid check.
				if (leftoverSections(chunk) >= 2) {
					tile.trail = MapData.NEW;
				} else {
					tile.trail = MapData.OLD;
					guessed.add(key);
				}
			}
			if (tile.trail != MapData.UNKNOWN)
				map.touch(MapData.SURFACE, cx, cz);
		}
	}

	@Override
	public void onChunkUnloaded(ChunkEvent.Unloaded event) {
		MapData map = getData();
		if (map == null)
			return;
		LevelChunk chunk = event.getChunk();
		int cx = chunk.getPos().x(), cz = chunk.getPos().z();
		MapData.Tile tile = map.tiles.get(MapData.key(cx, cz));
		// Pick up block changes made while loaded.
		if (tile != null && (!MC.level.dimensionType().hasCeiling() || overview()) && MapScanner.paint(MC.level,
				chunk, tile, overview() ? MapScanner.OVERVIEW : Integer.MIN_VALUE))
			map.touch(MapData.SURFACE, cx, cz);
	}

	/**
	 * Sections whose palette lists a block that is no longer in them. Generation leaves such entries behind; saving
	 * a chunk to disk drops them.
	 */
	public static int leftoverSections(LevelChunk chunk) {
		int count = 0;
		for (LevelChunkSection section : chunk.getSections()) {
			if (section.hasOnlyAir())
				continue;
			Set<BlockState> used = new HashSet<>();
			section.getStates().getAll(used::add);
			// Very mixed sections use the global palette, which lists every block there is.
			if (used.size() <= 256 && section.getStates().maybeHas(state -> !used.contains(state)))
				count++;
		}
		return count;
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
		int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
		MapData.Tile tile = map.tiles.get(MapData.key(cx, cz));
		if (tile == null || tile.trail != MapData.UNKNOWN && !guessed.contains(MapData.key(cx, cz)))
			return;
		for (Direction dir : new Direction[] { Direction.EAST, Direction.NORTH, Direction.WEST, Direction.SOUTH,
				Direction.UP }) {
			if (MC.level.getBlockState(pos.relative(dir)).getFluidState().isSource()) {
				tile.trail = MapData.NEW;
				guessed.remove(MapData.key(cx, cz));
				map.touch(MapData.SURFACE, cx, cz);
				return;
			}
		}
	}
}
