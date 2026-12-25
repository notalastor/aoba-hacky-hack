/*
 * OreSim from Meteor Rejects (AntiCope), GPL-3.0, with mining of several ore types at once.
 */
package net.aoba.module.modules.world.oresim;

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
	/** Ticks of standing still without digging, or on one ore in all, before it is given up on. */
	private static final int IDLE_TICKS = 100, TARGET_TICKS = 1200;
	/** Ores given up on in a row before mining stops. */
	private static final int MAX_FAILURES = 8;
	private final Map<OreType, BooleanSetting> picked = new EnumMap<>(OreType.class);
	private final Map<OreType, Shader> shaders = new EnumMap<>(OreType.class);
	private final FloatSetting chunkRange = FloatSetting.builder().id("oresim_range").displayName("Chunk Range")
			.description("How many chunks around you to predict.").defaultValue(3f).minValue(1f).maxValue(8f).step(1f)
			.build();
	private final KeybindSetting mineKey = KeybindSetting.builder().id("oresim_mine_key")
			.displayName("Mine / Stop Key").defaultValue(Keybind.from(InputConstants.KEY_J)).build();

	private final BooleanSetting radar = BooleanSetting.builder().id("oresim_baritone")
			.displayName("Baritone uses OreSim").description("Baritone's mine command goes to the predicted ores.")
			.defaultValue(false).onUpdate(value -> sincePublish = 20).build();
	private int sincePublish = 20;

	private final Map<Long, Map<OreType, Set<BlockPos>>> chunks = new HashMap<>();
	private final Set<BlockPos> givenUp = new HashSet<>();
	private OreSeeds seeds;
	private OreGenerator generator;
	private ClientLevel level;
	private Long seed;

	private boolean mining;
	private BlockPos target;
	private Vec3 anchor;
	private int idleTicks, targetTicks, emptyTicks, failures, mined;

	public OreSim() {
		super("OreSim");
		setCategory(Category.of("World"));
		setDescription("Shows ores from the world seed and mines the ones you pick with Baritone.");
		for (OreType type : OreType.values()) {
			BooleanSetting setting = BooleanSetting.builder().id("oresim_" + type.name().toLowerCase())
					.displayName(type.label).description("Show and mine " + type.label + ".")
					.defaultValue(type.selectedByDefault).onUpdate(value -> target = null).build();
			picked.put(type, setting);
			shaders.put(type, Shader.solid(type.color));
			addSetting(setting);
		}
		addSetting(radar);
		addSetting(chunkRange);
		addSetting(mineKey);
	}

	private OreSeeds seeds() {
		if (seeds == null)
			seeds = new OreSeeds();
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
		if (radar.getValue())
			ui.note(net.aoba.mixin.baritone.BaritonePlugin.matches()
					? "Baritone's mine command now follows OreSim, e.g. #mine diamond_ore."
					: "Needs baritone-standalone-fabric-1.20.0.");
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
		sincePublish = 20;
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		chunks.clear();
		givenUp.clear();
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

	/** Starts or stops walking to the picked ores. Switches the module on if needed. */
	public void toggleMining() {
		if (mining) {
			stopMining("Stopped after " + mined + " ores.");
			return;
		}
		if (MC.player == null)
			return;
		if (!state.getValue())
			state.setValue(true);
		if (!Pathing.isAvailable()) {
			tell("Mining needs Baritone 1.20.0 (for 26.3) in your mods folder.");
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
		target = null;
		mined = 0;
		failures = 0;
		emptyTicks = 0;
		givenUp.clear();
		tell("Mining. Press " + mineKey.getValue().getKey().getDisplayName().getString() + " again to stop.");
	}

	private void stopMining(String why) {
		if (!mining)
			return;
		mining = false;
		target = null;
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
			givenUp.clear();
			generator = seed == null ? null : new OreGenerator(level.dimension(), seed);
		}
		if (generator == null) {
			OreRadar.publish(null);
			return;
		}
		predictNearby();
		publish();
		if (mining)
			mine();
	}

	/** A few chunks per tick, nearest first, so switching the module on doesn't freeze the game. */
	private void predictNearby() {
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
						return;
				}
			}
		}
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

	/** Hands Baritone's miner a fresh copy of the unmined predictions, once a second. */
	private void publish() {
		if (!radar.getValue()) {
			OreRadar.publish(null);
			return;
		}
		if (++sincePublish < 20)
			return;
		sincePublish = 0;
		Map<OreType, List<BlockPos>> ores = new EnumMap<>(OreType.class);
		for (Map<OreType, Set<BlockPos>> chunk : chunks.values())
			chunk.forEach((type, positions) -> {
				List<BlockPos> list = ores.computeIfAbsent(type, t -> new ArrayList<>());
				for (BlockPos pos : positions)
					if (stillThere(pos))
						list.add(pos);
			});
		OreRadar.publish(ores);
	}

	/** Baritone won't dig next to water or lava, and nobody can dig bedrock to fit their head in. */
	private boolean reachable(BlockPos pos) {
		for (BlockPos feetOrHead : new BlockPos[] { pos, pos.above() }) {
			if (level.getBlockState(feetOrHead).getDestroySpeed(level, feetOrHead) < 0)
				return false;
			for (Direction side : Direction.values())
				if (!level.getFluidState(feetOrHead.relative(side)).isEmpty())
					return false;
		}
		return true;
	}

	/** Every picked, unmined, predicted ore in the loaded range. */
	private List<BlockPos> wanted() {
		List<BlockPos> out = new ArrayList<>();
		for (Map<OreType, Set<BlockPos>> chunk : chunks.values()) {
			for (Map.Entry<OreType, Set<BlockPos>> ores : chunk.entrySet()) {
				if (!isPicked(ores.getKey()))
					continue;
				for (Iterator<BlockPos> it = ores.getValue().iterator(); it.hasNext();) {
					BlockPos pos = it.next();
					if (!stillThere(pos))
						it.remove();
					else if (!givenUp.contains(pos))
						out.add(pos);
				}
			}
		}
		return out;
	}

	private void mine() {
		if (!MC.player.isAlive()) {
			stopMining("Stopped: you died.");
			return;
		}
		if (target != null && !stillThere(target)) {
			mined++;
			failures = 0;
			target = null;
		}
		if (target != null) {
			if (MC.gameMode.isDestroying() || MC.player.position().distanceTo(anchor) > 1.5) {
				anchor = MC.player.position();
				idleTicks = 0;
			} else {
				idleTicks++;
			}
			if (idleTicks > IDLE_TICKS || ++targetTicks > TARGET_TICKS) {
				// The rest of the vein is just as hard to get to.
				for (BlockPos pos : wanted())
					if (pos.distSqr(target) <= 4)
						givenUp.add(pos);
				givenUp.add(target);
				target = null;
				if (++failures >= MAX_FAILURES) {
					stopMining("Stopped: Baritone couldn't reach the last " + MAX_FAILURES + " veins. Mined " + mined + ".");
					return;
				}
			}
		}
		if (target == null) {
			BlockPos from = MC.player.blockPosition();
			BlockPos next = null;
			for (BlockPos pos : wanted())
				if ((next == null || pos.distSqr(from) < next.distSqr(from)) && reachable(pos))
					next = pos;
			if (next == null) {
				// Chunks may still be on the way; give up only once everything in range is predicted.
				if (++emptyTicks > 200)
					stopMining("No picked ores left nearby. Move further and start again. Mined " + mined + ".");
				return;
			}
			target = next;
			anchor = MC.player.position();
			idleTicks = targetTicks = emptyTicks = 0;
			Pathing.command("goto " + target.getX() + " " + target.getY() + " " + target.getZ());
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
