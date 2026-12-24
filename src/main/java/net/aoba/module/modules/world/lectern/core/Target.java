package net.aoba.module.modules.world.lectern.core;

/** What the player wants: an enchantment, a minimum level and a base emerald price range. */
public record Target(String enchantId, int minLevel, int minPrice, int maxPrice) {
    public boolean matches(String id, int level, int price) {
        return id != null && id.equals(enchantId) && level >= minLevel
                && price >= minPrice && price <= maxPrice;
    }

    public boolean matches(TradeModel.Offer o) {
        return matches(o.enchantId(), o.level(), o.price());
    }
}
