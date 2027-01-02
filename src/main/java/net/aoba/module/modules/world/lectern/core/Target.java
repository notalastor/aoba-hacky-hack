package net.aoba.module.modules.world.lectern.core;

import java.util.Map;

/**
 * What the player wants: any one of these enchantments (id to the lowest level that will do)
 * within a base emerald price range.
 */
public record Target(Map<String, Integer> books, int minPrice, int maxPrice) {
    public boolean matches(String id, int level, int price) {
        if (id == null || price < minPrice || price > maxPrice) return false;
        Integer lowest = books.get(id);
        return lowest != null && level >= lowest;
    }

    public boolean matches(TradeModel.Offer o) {
        return matches(o.enchantId(), o.level(), o.price());
    }
}
