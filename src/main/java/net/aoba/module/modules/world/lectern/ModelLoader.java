package net.aoba.module.modules.world.lectern;

import com.google.gson.*;
import net.aoba.module.modules.world.lectern.core.TradeModel;
import net.aoba.module.modules.world.lectern.core.TradeModel.*;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Builds a {@link TradeModel} from the game's own data files (vanilla data pack inside the game jar).
 * Anything it does not fully understand makes it refuse (with a reason) instead of guessing,
 * because a wrong model would mean wrong predictions.
 */
public final class ModelLoader {
    public record Result(TradeModel model, String problem) {}

    private static final class Unsupported extends Exception {
        Unsupported(String m) { super(m); }
    }

    private static Result cached;

    public static synchronized Result librarianNovice() {
        if (cached == null) {
            try {
                cached = new Result(load("minecraft:librarian/level_1"), "");
            } catch (Unsupported e) {
                cached = new Result(null, e.getMessage());
            } catch (RuntimeException e) {
                cached = new Result(null, "unexpected data format (" + e + ")");
            }
        }
        return cached;
    }

    private static TradeModel load(String setId) throws Unsupported {
        JsonObject set = read(setId, "trade_set");
        if (!set.has("random_sequence")) throw new Unsupported("trade set has no named random sequence");
        String sequence = ns(set.get("random_sequence").getAsString());
        int amount = set.has("amount") ? constant(set.get("amount"), "trade amount") : 1;
        boolean dup = set.has("allow_duplicates") && set.get("allow_duplicates").getAsBoolean();
        if (!set.has("trades")) throw new Unsupported("trade set lists no trades");

        List<Trade> pool = new ArrayList<>();
        for (String id : resolve(set.get("trades"), "villager_trade")) pool.add(trade(id));
        if (pool.isEmpty()) throw new Unsupported("empty trade pool");
        return new TradeModel(sequence, amount, dup, List.copyOf(pool));
    }

    private static Trade trade(String id) throws Unsupported {
        JsonObject t = read(id, "villager_trade");
        if (t.has("merchant_predicate")) throw new Unsupported("conditional trades (" + id + ")");
        JsonObject gives = obj(t, "gives", id);
        String givesId = ns(str(gives, "id", id));
        int base = 0;
        if (t.has("wants")) {
            JsonObject w = t.getAsJsonObject("wants");
            base = w.has("count") ? constant(w.get("count"), "trade cost") : 1;
        }

        JsonObject fn = findEnchantFunction(t);
        if (fn == null) return new Trade(givesId, base, null);

        if (fn.has("only_compatible") && fn.get("only_compatible").getAsBoolean())
            throw new Unsupported("compatibility-filtered enchantments (" + id + ")");
        if (!fn.has("options")) throw new Unsupported("enchant_randomly without options (" + id + ")");
        boolean addsCost = false;
        for (Map.Entry<String, JsonElement> e : fn.entrySet())
            if (e.getKey().contains("cost") && e.getValue().isJsonPrimitive()
                    && e.getValue().getAsJsonPrimitive().isBoolean() && e.getValue().getAsBoolean()) addsCost = true;

        Set<String> doubled = new HashSet<>();
        if (t.has("double_trade_price_enchantments"))
            doubled.addAll(resolve(t.get("double_trade_price_enchantments"), "enchantment"));

        List<Option> options = new ArrayList<>();
        for (String eid : resolve(fn.get("options"), "enchantment")) {
            JsonObject def = read(eid, "enchantment");
            int max = def.has("max_level") ? def.get("max_level").getAsInt() : 1;
            options.add(new Option(eid, 1, max, doubled.contains(eid)));
        }
        if (options.isEmpty()) throw new Unsupported("empty enchantment pool (" + id + ")");
        return new Trade(givesId, base, new Enchant(List.copyOf(options), addsCost));
    }

    /** Finds an enchant_randomly function anywhere in the trade (functions may be nested or in lists). */
    private static JsonObject findEnchantFunction(JsonElement e) {
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            for (String key : new String[]{"function", "type"}) {
                if (o.has(key) && o.get(key).isJsonPrimitive()
                        && ns(o.get(key).getAsString()).equals("minecraft:enchant_randomly")) return o;
            }
            for (var en : o.entrySet()) { JsonObject f = findEnchantFunction(en.getValue()); if (f != null) return f; }
        } else if (e.isJsonArray()) {
            for (JsonElement c : e.getAsJsonArray()) { JsonObject f = findEnchantFunction(c); if (f != null) return f; }
        }
        return null;
    }

    // ---- id / tag resolution (tag order is preserved and de-duplicated, like the game) ----

    private static List<String> resolve(JsonElement e, String kind) throws Unsupported {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        collect(e, kind, out, 0);
        return new ArrayList<>(out);
    }

    private static void collect(JsonElement e, String kind, LinkedHashSet<String> out, int depth) throws Unsupported {
        if (depth > 16) throw new Unsupported("tag nesting too deep");
        if (e.isJsonArray()) { for (JsonElement c : e.getAsJsonArray()) collect(c, kind, out, depth + 1); return; }
        String s;
        if (e.isJsonObject()) s = e.getAsJsonObject().get("id").getAsString(); else s = e.getAsString();
        if (s.startsWith("#")) {
            JsonObject tag = readRaw(ns(s.substring(1)), "tags/" + kind);
            if (!tag.has("values")) throw new Unsupported("tag without values: " + s);
            collect(tag.get("values"), kind, out, depth + 1);
        } else out.add(ns(s));
    }

    // ---- small helpers ----

    private static int constant(JsonElement e, String what) throws Unsupported {
        if (e.isJsonPrimitive()) return e.getAsInt();
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            String type = o.has("type") ? ns(o.get("type").getAsString()) : "";
            if (type.equals("minecraft:constant") && o.has("value")) return o.get("value").getAsInt();
        }
        throw new Unsupported("random " + what);
    }

    private static JsonObject obj(JsonObject o, String key, String ctx) throws Unsupported {
        if (!o.has(key) || !o.get(key).isJsonObject()) throw new Unsupported("missing '" + key + "' in " + ctx);
        return o.getAsJsonObject(key);
    }

    private static String str(JsonObject o, String key, String ctx) throws Unsupported {
        if (!o.has(key)) throw new Unsupported("missing '" + key + "' in " + ctx);
        return o.get(key).getAsString();
    }

    private static String ns(String id) { return id.contains(":") ? id : "minecraft:" + id; }

    private static JsonObject read(String id, String kind) throws Unsupported { return readRaw(ns(id), kind); }

    private static JsonObject readRaw(String id, String dir) throws Unsupported {
        int c = id.indexOf(':');
        String path = "data/" + id.substring(0, c) + "/" + dir + "/" + id.substring(c + 1) + ".json";
        try (InputStream in = ModelLoader.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new Unsupported("game data file not found: " + path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException | JsonParseException ex) {
            throw new Unsupported("cannot read " + path);
        }
    }
}
