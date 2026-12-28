package net.aoba.module.modules.world.oresim;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What OreSim tells Baritone's miner. Baritone asks from its own threads, so the
 * module publishes a copy of its predictions here.
 */
public final class OreRadar {
	/** Blocks an ore can stand in for, besides ores themselves. Dirt, logs and the like never hold one. */
	private static final Set<String> HOST_BLOCKS = Set.of("stone", "granite", "diorite", "andesite", "tuff",
			"deepslate", "netherrack", "basalt", "blackstone", "ancient_debris");

	/** Null while OreSim is off or has no seed. */
	private static volatile Map<OreType, List<BlockPos>> predicted;
	private static Object lastFilter;
	private static Set<OreType> lastTypes;
	/** The Baritone miner last seen asking for ores. */
	private static volatile Object miner;

	private OreRadar() {
	}

	static void publish(Map<OreType, List<BlockPos>> ores) {
		predicted = ores;
	}

	public static boolean canHideOre(BlockState state) {
		String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return name.endsWith("_ore") || HOST_BLOCKS.contains(name);
	}

	/** True if OreSim is feeding Baritone and this block filter asks for an ore it predicts. */
	public static boolean covers(Object filter) {
		return predicted != null && !types(filter).isEmpty();
	}

	/**
	 * The predicted positions for what this miner is after, or null to let Baritone
	 * search for itself (OreSim off, or it is mining something that isn't an ore).
	 */
	public static List<BlockPos> locations(Object mineProcess) {
		miner = mineProcess;
		Map<OreType, List<BlockPos>> ores = predicted;
		if (ores == null)
			return null;
		Set<OreType> types = wanted(mineProcess);
		if (types.isEmpty())
			return null;
		List<BlockPos> out = new ArrayList<>();
		for (OreType type : types)
			out.addAll(ores.getOrDefault(type, List.of()));
		return out;
	}

	/** True while Baritone's miner is still running on ores. */
	static boolean minerBusy() {
		return miner != null && !wanted(miner).isEmpty();
	}

	/** Block names of one ore, in all its variants. */
	static List<String> blockNames(OreType type) {
		String base = type == OreType.DEBRIS ? "ancient_debris"
				: type == OreType.QUARTZ ? "nether_quartz_ore" : type.name().toLowerCase(Locale.ROOT) + "_ore";
		List<String> names = new ArrayList<>();
		for (String name : new String[] { base, "deepslate_" + base, "nether_" + base })
			if (BuiltInRegistries.BLOCK.stream()
					.anyMatch(b -> BuiltInRegistries.BLOCK.getKey(b).getPath().equals(name)))
				names.add(name);
		return names;
	}

	/** True if this miner is after ores that OreSim is steering it to. */
	public static boolean steers(Object mineProcess) {
		return predicted != null && !wanted(mineProcess).isEmpty();
	}

	private static Set<OreType> wanted(Object mineProcess) {
		try {
			for (Field field : mineProcess.getClass().getDeclaredFields()) {
				if (field.getType().getName().equals("baritone.dz")) {
					field.setAccessible(true);
					Object filter = field.get(mineProcess);
					if (filter != null)
						return types(filter);
				}
			}
		} catch (ReflectiveOperationException e) {
			com.mojang.logging.LogUtils.getLogger().error("Could not read Baritone's miner", e);
		}
		return Set.of();
	}

	private static synchronized Set<OreType> types(Object filter) {
		if (filter == lastFilter)
			return lastTypes;
		Set<OreType> types = EnumSet.noneOf(OreType.class);
		try {
			// BlockOptionalMetaLookup.has(BlockState) in the renamed jar.
			Method has = filter.getClass().getMethod("a", BlockState.class);
			Map<String, OreType> names = new java.util.HashMap<>();
			for (OreType type : OreType.values())
				for (String name : blockNames(type))
					names.put(name, type);
			for (var block : BuiltInRegistries.BLOCK) {
				OreType type = names.get(BuiltInRegistries.BLOCK.getKey(block).getPath());
				if (type != null && (boolean) has.invoke(filter, block.defaultBlockState()))
					types.add(type);
			}
		} catch (ReflectiveOperationException e) {
			com.mojang.logging.LogUtils.getLogger().error("Could not read Baritone's block filter", e);
		}
		lastFilter = filter;
		lastTypes = types;
		return types;
	}
}
