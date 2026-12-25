package net.aoba.module.modules.world.oresim;

import static net.aoba.AobaClient.MC;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import net.fabricmc.loader.api.FabricLoader;

/** World seeds by server address, in config/aoba-ore-seeds.json. Singleplayer reads the real one. */
final class OreSeeds {
	private final Path file = FabricLoader.getInstance().getConfigDir().resolve("aoba-ore-seeds.json");
	private final Map<String, String> seeds = new HashMap<>();

	OreSeeds() {
		try {
			if (Files.exists(file)) {
				Map<String, String> saved = new Gson().fromJson(Files.readString(file),
						new TypeToken<Map<String, String>>() {
						}.getType());
				if (saved != null)
					seeds.putAll(saved);
			}
		} catch (IOException | RuntimeException e) {
			e.printStackTrace();
		}
	}

	private static String server() {
		return MC.getCurrentServer() == null ? null : MC.getCurrentServer().ip.toLowerCase(Locale.ROOT);
	}

	/** The text the user typed for this server, or "". */
	String typed() {
		return seeds.getOrDefault(server(), "");
	}

	void type(String seed) {
		if (server() == null)
			return;
		if (seed.isBlank())
			seeds.remove(server());
		else
			seeds.put(server(), seed.trim());
		try {
			Files.writeString(file, new Gson().toJson(seeds));
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	/** Null when the seed of the current world isn't known. */
	Long current() {
		if (MC.getSingleplayerServer() != null)
			return MC.getSingleplayerServer().overworld().getSeed();
		String text = typed();
		if (text.isEmpty())
			return null;
		try {
			return Long.parseLong(text);
		} catch (NumberFormatException e) {
			return (long) text.hashCode(); // the way vanilla turns a word into a seed
		}
	}
}
