package net.aoba.module.modules.world.lectern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.aoba.module.modules.world.lectern.core.Target;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/lectern-roller.json, the same file the standalone Lectern Roller mod uses. */
public final class Config {
    /** The single book older versions saved; only read to fill {@link #books} the first time. */
    public String enchantment = "minecraft:mending";
    /** Books still wanted. Each one is taken off once it has been bought. */
    public java.util.List<String> books;
    public int minLevel = 1;
    public int minPrice = 1;
    public int maxPrice = 10;

    /** Multiplayer only: the world seed (number, or text exactly as typed at world creation). */
    public String worldSeed = "";

    /** Rerolls allowed for the first phase, which syncs with the world's trade sequence. */
    public int scoutCycles = 12;
    /** Extra rerolls on top of the predicted count, as a safety margin. */
    public int predictionMargin = 1;
    /** How far ahead (in rerolls) the predictor searches. */
    public int maxSearch = 5000;
    /** Cap used when no prediction is possible (blind mode). */
    public int fallbackMaxRerolls = 200;
    /** Only used for the time estimate shown when asking for your approval. */
    public double estimatedSecondsPerReroll = 5.0;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("lectern-roller.json");

    public java.util.List<String> wanted() {
        if (books == null) books = new java.util.ArrayList<>(java.util.List.of(enchantment));
        return books;
    }

    public java.util.OptionalLong seedOverride() {
        String s = worldSeed == null ? "" : worldSeed.trim();
        if (s.isEmpty()) return java.util.OptionalLong.empty();
        try { return java.util.OptionalLong.of(Long.parseLong(s)); }
        catch (NumberFormatException e) { return java.util.OptionalLong.of(s.hashCode()); } // same as the game for text seeds
    }

    public static Config load() {
        try (Reader r = Files.newBufferedReader(FILE)) {
            Config c = GSON.fromJson(r, Config.class);
            if (c != null) return c;
        } catch (Exception ignored) { }
        Config c = new Config();
        c.save();
        return c;
    }

    public void save() {
        try (Writer w = Files.newBufferedWriter(FILE)) { GSON.toJson(this, w); } catch (Exception ignored) { }
    }
}
