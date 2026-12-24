package net.aoba.module.modules.world.lectern.core;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import net.aoba.module.modules.world.lectern.core.TradeModel.*;

/** Replays one "round" (one librarian getting its novice trades) from the shared sequence. */
public final class RoundSimulator {
    private RoundSimulator() {}

    public static List<Offer> round(TradeModel m, SequenceRandom rng) {
        List<Trade> pool = new ArrayList<>(m.pool());
        List<Offer> out = new ArrayList<>();
        while (out.size() < m.amount() && !pool.isEmpty()) {
            int idx = rng.nextInt(pool.size());
            Trade t = pool.get(idx);
            if (!m.allowDuplicates()) pool.remove(idx);

            String ench = null;
            int level = 0, extra = 0;
            if (t.enchant() != null) {
                List<Option> opts = t.enchant().options();
                Option o = opts.get(rng.nextInt(opts.size()));
                level = rng.levelBetween(o.minLevel(), o.maxLevel());
                if (t.enchant().addsCost()) {
                    extra = 2 + rng.nextInt(5 + level * 10) + 3 * level;
                    if (o.doublePrice()) extra *= 2;
                }
                ench = o.id();
            }
            int price = Math.min(TradeModel.MAX_PRICE, t.baseCost() + extra);
            if (price < 1) {
                if (m.allowDuplicates()) pool.remove(idx);
                continue;
            }
            out.add(new Offer(t.gives(), ench, level, price));
        }
        return out;
    }

    /** Sorted, comma-joined tokens: the identity of a round. */
    public static String fingerprint(List<String> tokens) {
        return tokens.stream().sorted().collect(Collectors.joining(","));
    }

    public static String fingerprintOffers(List<Offer> offers) {
        return fingerprint(offers.stream().map(Offer::token).toList());
    }
}
