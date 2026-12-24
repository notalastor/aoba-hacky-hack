package net.aoba.module.modules.world.lectern.core;

import java.util.List;

/** The parts of a trade set that affect random draws, extracted from the game's data. */
public record TradeModel(String sequenceId, int amount, boolean allowDuplicates, List<Trade> pool) {

    /** One trade in the pool. {@code enchant} is null for ordinary trades. */
    public record Trade(String gives, int baseCost, Enchant enchant) {}

    /** An enchant-randomly book trade. Options keep the game's order (it indexes into them). */
    public record Enchant(List<Option> options, boolean addsCost) {}

    public record Option(String id, int minLevel, int maxLevel, boolean doublePrice) {}

    /** One generated offer. enchantId is null unless it is an enchanted book. */
    public record Offer(String gives, String enchantId, int level, int price) {
        /** Order-independent identity used to compare against what the player really sees. */
        public String token() { return enchantId == null ? gives : enchantId + "@" + level; }
    }

    public static final int MAX_PRICE = 64;
}
