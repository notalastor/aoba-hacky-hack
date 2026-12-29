/*
 * OreSim from Meteor Rejects (AntiCope), GPL-3.0, with mining of several ore types at once.
 */
package net.aoba.module.modules.world.oresim;

import net.aoba.utils.player.Priority;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.screens.ModulePanel;
import net.aoba.map.Pathing;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shows where the world seed puts ores, and walks Baritone to every picked type, nearest first.
 * The positions come from the generator, not from the blocks the server shows.
 */
public class OreSim extends Module
		implements TickListener, Render3DListener, KeyDownListener, ModulePanel {
	private static final int CHUNKS_PER_TICK = 3, MAX_BOXES = 2500;
	private final Map<OreType, BooleanSetting> picked = new EnumMap<>(OreType.class);
	private final Map<OreType, Shader> shaders = new EnumMap<>(OreType.class);
	private final FloatSetting chunkRange = FloatSetting.builder().id("oresim_range").displayName("Chunk Range")
			.description("How many chunks around you to predict.").defaultValue(3f).minValue(1f).maxValue(8f).step(1f)
			.build();
	private final KeybindSetting mineKey = KeybindSetting.builder().id("oresim_mine_key")
			.displayName("Mine / Stop Key").defaultValue(Keybind.from(InputConstants.KEY_J)).build();

	private int sincePublish = 5;

	private final Map<Long, Map<OreType, Set<BlockPos>>> chunks = new HashMap<>();
	/** Real ore found touching a prediction: the rest of a vein the simulation missed. */
	private final Map<OreType, Set<BlockPos>> found = new EnumMap<>(OreType.class);
	/** Positions handed to Baritone that still held something, to count what gets mined. */
	private final Set<BlockPos> open = new HashSet<>();
	private OreSeeds seeds;
	private OreGenerator generator;
	private ClientLevel level;
	private Long seed;

	private boolean mining, commandSent;
	private int waitTicks, mined;

	public OreSim() {
		super("OreSim");
		setCategory(Category.of("World"));
		setDescription("Shows ores from the world seed and mines the ones you pick with Baritone.");
		for (OreType type : OreType.values()) {
			BooleanSetting setting = BooleanSetting.builder().id("oresim_" + type.name().toLowerCase())
					.displayName(type.label).description("Show and mine " + type.label + ".")
					.defaultValue(type.selectedByDefault).onUpdate(value -> commandSent = false).build();
			picked.put(type, setting);
			shaders.put(type, Shader.solid(type.color));
			addSetting(setting);
		}
		addSetting(chunkRange);
		addSetting(mineKey);
	}

	private OreSeeds seeds() {
		if (seeds == null)
			seeds = OreSeeds.shared();
		return seeds;
	}

	private boolean isPicked(OreType type) {
		return picked.get(type).getValue();
	}

	@Override
	public void buildPanel(Ui ui) {
		if (MC.getSingleplayerServer() != null)
			ui.note("World seed: automatic in singleplayer.");
		else
			ui.field("seed", "World seed of this server", seeds().typed(), seeds()::type);
		ui.note(net.aoba.mixin.baritone.BaritonePlugin.matches()
				? "While on, Baritone's #mine only goes to simulated ores."
				: "#mine follows OreSim only with baritone-standalone-fabric-1.20.0.");
		ui.button("mine", mining ? "Stop mining" : "Start mining", () -> {
			if (!mining)
				ui.closeMenu();
			toggleMining();
		});
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		if (MC.player != null && seeds().current() == null)
			tell("No world seed for this server yet. Type it in under OreSim in the menu.");
	}

	@Override
	public void onDisable() {
		stopMining(null);
		OreRadar.publish(null);
		sincePublish = 5;
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		chunks.clear();
		found.clear();
		open.clear();
		level = null;
		generator = null;
	}

	@Override
	public void onToggle() {
	}

	private static void tell(String text) {
		if (MC.player != null)
			MC.player.sendSystemMessage(Component.literal("[OreSim] " + text));
	}

	/** Starts or stops mining the picked ores with Baritone's #mine. */
	public void toggleMining() {
		if (mining) {
			stopMining("Stopped after " + mined + " ores.");
			return;
		}
		if (MC.player == null)
			return;
		if (!state.getValue())
			state.setValue(true);
		if (!Pathing.isAvailable() || !net.aoba.mixin.baritone.BaritonePlugin.matches()) {
			tell("Mining needs baritone-standalone-fabric-1.20.0 in your mods folder.");
			return;
		}
		if (seeds().current() == null) {
			tell("No world seed for this server yet.");
			return;
		}
		if (picked.values().stream().noneMatch(BooleanSetting::getValue)) {
			tell("Pick at least one ore first.");
			return;
		}
		mining = true;
		commandSent = false;
		waitTicks = mined = 0;
		open.clear();
		tell("Mining. Press " + mineKey.getValue().getKey().getDisplayName().getString() + " again to stop.");
	}

	private void stopMining(String why) {
		if (!mining)
			return;
		mining = false;
		Pathing.command("stop");
		if (why != null)
			tell(why);
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player != null && MC.gui.screen() == null && event.GetKey() == mineKey.getValue().getKeyCode())
			toggleMining();
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.level == null || MC.player == null) {
			mining = false;
			chunks.clear();
			found.clear();
			OreRadar.publish(null);
			level = null;
			return;
		}
		Long now = seeds().current();
		if (MC.level != level || !java.util.Objects.equals(now, seed)) {
			stopMining("Stopped: the world changed.");
			level = MC.level;
			seed = now;
			chunks.clear();
			found.clear();
			open.clear();
			generator = seed == null ? null : new OreGenerator(level.dimension(), seed);
		}
		if (generator == null) {
			OreRadar.publish(null);
			return;
		}
		boolean predictedAll = predictNearby();
		if (++sincePublish >= 5)
			publish();
		if (mining)
			mine(predictedAll);
	}

	/** A few chunks per tick, nearest first, so switching the module on doesn't freeze the game. */
	private boolean predictNearby() {
		ChunkPos center = MC.player.chunkPosition();
		int range = chunkRange.getValue().intValue(), done = 0;
		chunks.keySet().removeIf(key -> Math.abs(ChunkPos.getX(key) - center.x()) > range + 1
				|| Math.abs(ChunkPos.getZ(key) - center.z()) > range + 1);
		for (int ring = 0; ring <= range; ring++) {
			for (int dx = -ring; dx <= ring; dx++) {
				for (int dz = -ring; dz <= ring; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != ring)
						continue;
					int x = center.x() + dx, z = center.z() + dz;
					long key = ChunkPos.pack(x, z);
					if (chunks.containsKey(key) || !neighboursLoaded(x, z))
						continue;
					ChunkAccess chunk = level.getChunk(x, z, ChunkStatus.FULL, false);
					chunks.put(key, generator.generate(level, chunk));
					if (++done >= CHUNKS_PER_TICK)
						return false;
				}
			}
		}
		return true;
	}

	/** Veins reach over chunk borders, so the eight chunks around must be there too. */
	private boolean neighboursLoaded(int x, int z) {
		for (int dx = -1; dx <= 1; dx++)
			for (int dz = -1; dz <= 1; dz++)
				if (!level.hasChunk(x + dx, z + dz))
					return false;
		return true;
	}

	/** Not mined yet, and a block that can really be an ore (anti-xray servers show stone instead). */
	private boolean stillThere(BlockPos pos) {
		return OreRadar.canHideOre(level.getBlockState(pos));
	}

	/** Hands Baritone's miner the unmined predictions plus the rest of their veins. */
	private void publish() {
		sincePublish = 0;
		boolean ownWorld = MC.getSingleplayerServer() != null;
		Map<OreType, List<BlockPos>> ores = new EnumMap<>(OreType.class);
		Map<OreType, List<BlockPos>> anchors = new EnumMap<>(OreType.class);
		for (Map<OreType, Set<BlockPos>> chunk : chunks.values())
			chunk.forEach((type, positions) -> {
				List<BlockPos> list = ores.computeIfAbsent(type, t -> new ArrayList<>());
				for (BlockPos pos : positions) {
					if (stillThere(pos))
						list.add(pos);
					if (isPicked(type) && pos.distSqr(MC.player.blockPosition()) < 64 * 64)
						anchors.computeIfAbsent(type, t -> new ArrayList<>()).add(pos);
				}
			});
		anchors.forEach((type, start) -> {
			Set<BlockPos> extra = found.computeIfAbsent(type, t -> new HashSet<>());
			List<String> names = OreRadar.blockNames(type);
			Set<BlockPos> predictions = new HashSet<>(start);
			ArrayDeque<BlockPos> queue = new ArrayDeque<>(start);
			queue.addAll(extra);
			while (!queue.isEmpty()) {
				BlockPos from = queue.poll();
				for (BlockPos near : BlockPos.betweenClosed(from.offset(-1, -1, -1), from.offset(1, 1, 1))) {
					if (predictions.contains(near) || extra.contains(near) || !level.hasChunkAt(near))
						continue;
					BlockState state = level.getBlockState(near);
					// Servers with anti-xray fake hidden ores, so there only trust ones already in view.
					if (names.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath())
							&& (ownWorld || exposed(near))) {
						BlockPos pos = near.immutable();
						extra.add(pos);
						queue.add(pos);
					}
				}
			}
			for (BlockPos pos : extra)
				if (stillThere(pos))
					ores.computeIfAbsent(type, t -> new ArrayList<>()).add(pos);
		});
		for (Iterator<BlockPos> it = open.iterator(); it.hasNext();) {
			BlockPos pos = it.next();
			if (level.hasChunkAt(pos) && !stillThere(pos)) {
				mined++;
				it.remove();
			}
		}
		ores.forEach((type, list) -> {
			if (isPicked(type))
				open.addAll(list);
		});
		OreRadar.publish(ores);
	}

	private boolean exposed(BlockPos pos) {
		for (Direction side : Direction.values())
			if (level.getBlockState(pos.relative(side)).isAir())
				return true;
		return false;
	}

	/** Baritone does the walking and digging: this only starts its #mine and notices when it ends. */
	private void mine(boolean predictedAll) {
		if (!MC.player.isAlive()) {
			stopMining("Stopped: you died.");
			return;
		}
		// Eating or fighting: Baritone is paused, so don't count the time.
		if (Priority.blocked(Priority.WORK))
			return;
		if (commandSent) {
			if (++waitTicks > 40 && !OreRadar.minerBusy()) {
				mining = false;
				tell("Baritone finished. Mined " + mined + ".");
			}
			return;
		}
		List<String> blocks = new ArrayList<>();
		for (OreType type : OreType.values())
			if (isPicked(type))
				blocks.addAll(OreRadar.blockNames(type));
		boolean any = open.stream().anyMatch(this::stillThere);
		if (any && (predictedAll || waitTicks > 40)) {
			commandSent = true;
			waitTicks = 0;
			Pathing.command("mine " + String.join(" ", blocks));
		} else if (++waitTicks > 200) {
			stopMining("No picked ores nearby. Move further and start again.");
		}
	}

	@Override
	public void onRender(Render3DEvent event) {
		int boxes = 0;
		for (Map<OreType, Set<BlockPos>> chunk : chunks.values()) {
			for (Map.Entry<OreType, Set<BlockPos>> ores : chunk.entrySet()) {
				if (!isPicked(ores.getKey()))
					continue;
				for (BlockPos pos : ores.getValue()) {
					if (!stillThere(pos))
						continue;
					if (++boxes > MAX_BOXES)
						return;
					event.getRenderer().drawBox(new AABB(pos), shaders.get(ores.getKey()), 2f);
				}
			}
		}
	}
}
