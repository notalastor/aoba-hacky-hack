package net.aoba.module.modules.world.lectern;

import net.aoba.module.modules.world.lectern.core.TradeModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** In-game settings: search the enchantments, pick one, set level and price range. Saves on every change. */
public final class SettingsScreen extends Screen {

    private record Choice(String id, String name, int maxLevel) {}

    private final Config cfg;
    private final Screen parent;
    private final List<Choice> all = new ArrayList<>();
    private List<Choice> shown = List.of();
    private String query = "";
    private int page;

    private int px, py, pw, ph, rows;
    private final List<Button> rowButtons = new ArrayList<>();
    private Button prev, next;

    public SettingsScreen(Config cfg, Screen parent) {
        super(Component.literal("Lectern Roller"));
        this.cfg = cfg;
        this.parent = parent;
        loadChoices();
    }

    /** Enchantments the librarian can actually offer (from the trade data), or all if that's unknown. */
    private void loadChoices() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Set<String> allowed = new HashSet<>();
        var loaded = ModelLoader.librarianNovice();
        if (loaded.model() != null)
            for (TradeModel.Trade t : loaded.model().pool())
                if (t.enchant() != null) for (TradeModel.Option o : t.enchant().options()) allowed.add(o.id());

        mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements().forEach(ref -> {
            String id = ref.key().identifier().toString();
            if (allowed.isEmpty() || allowed.contains(id))
                all.add(new Choice(id, ref.value().description().getString(), ref.value().getMaxLevel()));
        });
        all.sort(Comparator.comparing(Choice::name));
    }

    /** No vanilla blur behind this screen. */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
    }

    @Override
    protected void init() {
        pw = Math.min(320, width - 12);
        ph = Math.min(310, height - 12);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        rows = Math.max(2, Math.min(8, (ph - 222) / 20));

        EditBox search = addRenderableWidget(new EditBox(font, px + 10, py + 28, pw - 20, 20, Component.literal("Search")));
        search.setHint(Component.literal("Search enchantments..."));
        search.setMaxLength(40);
        search.setValue(query);
        search.setResponder(v -> { query = v; page = 0; refresh(); });
        setInitialFocus(search);

        rowButtons.clear();
        for (int i = 0; i < rows; i++) {
            final int slot = i;
            Button b = addRenderableWidget(Button.builder(Component.empty(), btn -> choose(slot))
                    .bounds(px + 10, py + 54 + i * 20, pw - 20, 20).build());
            rowButtons.add(b);
        }
        int navY = py + 54 + rows * 20 + 2;
        prev = addRenderableWidget(Button.builder(Component.literal("< Prev"), b -> { page--; refresh(); })
                .bounds(px + 10, navY, 70, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal("Next >"), b -> { page++; refresh(); })
                .bounds(px + pw - 80, navY, 70, 20).build());

        int y = navY + 28;
        stepper(y,      () -> cfg.minLevel, v -> cfg.minLevel = v, 1, () -> Math.max(1, selectedMax()));
        stepper(y + 22, () -> cfg.minPrice, v -> cfg.minPrice = v, 1, () -> cfg.maxPrice);
        stepper(y + 44, () -> cfg.maxPrice, v -> cfg.maxPrice = v, 1, () -> TradeModel.MAX_PRICE, () -> cfg.minPrice);

        EditBox seed = addRenderableWidget(new EditBox(font, px + 10, y + 86, pw - 20, 20, Component.literal("World seed")));
        seed.setMaxLength(64);
        seed.setHint(Component.literal("World seed (servers only)"));
        seed.setValue(cfg.worldSeed == null ? "" : cfg.worldSeed);
        seed.setResponder(v -> { cfg.worldSeed = v.trim(); cfg.save(); });

        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(px + (pw - 100) / 2, py + ph - 26, 100, 20).build());
        refresh();
    }

    // [-] value [+] using two small buttons; the value itself is drawn in extractRenderState.
    private void stepper(int y, java.util.function.IntSupplier get, java.util.function.IntConsumer set,
                         int lo, java.util.function.IntSupplier hi) {
        stepper(y, get, set, lo, hi, () -> lo);
    }

    private void stepper(int y, java.util.function.IntSupplier get, java.util.function.IntConsumer set,
                         int lo, java.util.function.IntSupplier hi, java.util.function.IntSupplier floor) {
        int bx = px + pw - 70;
        addRenderableWidget(Button.builder(Component.literal("-"), b -> {
            set.accept(Math.max(Math.max(lo, floor.getAsInt()), get.getAsInt() - 1)); cfg.save();
        }).bounds(bx, y, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> {
            set.accept(Math.min(hi.getAsInt(), get.getAsInt() + 1)); cfg.save();
        }).bounds(bx + 40, y, 20, 20).build());
    }

    private int selectedMax() {
        for (Choice c : all) if (c.id().equals(cfg.enchantment)) return c.maxLevel();
        return 5;
    }

    private void choose(int slot) {
        int i = page * rows + slot;
        if (i < 0 || i >= shown.size()) return;
        Choice c = shown.get(i);
        cfg.enchantment = c.id();
        cfg.minLevel = Math.max(1, Math.min(cfg.minLevel, c.maxLevel()));
        cfg.save();
        refresh();
    }

    private void refresh() {
        String f = query.trim().toLowerCase(Locale.ROOT);
        shown = all.stream().filter(c -> c.name().toLowerCase(Locale.ROOT).contains(f)
                || c.id().toLowerCase(Locale.ROOT).contains(f)).toList();
        int pages = Math.max(1, (shown.size() + rows - 1) / rows);
        page = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < rowButtons.size(); i++) {
            Button b = rowButtons.get(i);
            int idx = page * rows + i;
            b.visible = idx < shown.size();
            if (b.visible) {
                Choice c = shown.get(idx);
                boolean sel = c.id().equals(cfg.enchantment);
                b.setMessage(Component.literal((sel ? "> " : "   ") + c.name() + "   (max " + c.maxLevel() + ")"));
            }
        }
        if (prev != null) prev.active = page > 0;
        if (next != null) next.active = page < pages - 1;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy == 0) return false;
        page += sy < 0 ? 1 : -1;
        refresh();
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(px, py, px + pw, py + ph, 0xF4120508);
        g.fill(px, py, px + pw, py + 1, 0xFFE6B422);
        g.fill(px, py + ph - 1, px + pw, py + ph, 0xFFE6B422);
        g.fill(px, py, px + 1, py + ph, 0xFFE6B422);
        g.fill(px + pw - 1, py, px + pw, py + ph, 0xFFE6B422);
        g.text(font, "Lectern Roller - target trade", px + 10, py + 10, 0xFFE6B422, true);
        if (all.isEmpty())
            g.text(font, "Join a world to list enchantments.", px + 10, py + 60, 0xFFAAAAAA, true);

        int navY = py + 54 + rows * 20 + 2;
        int pages = Math.max(1, (shown.size() + rows - 1) / rows);
        String pg = "Page " + (page + 1) + "/" + pages;
        g.text(font, pg, px + (pw - font.width(pg)) / 2, navY + 6, 0xFFAAAAAA, true);

        int y = navY + 28;
        String sel = cfg.enchantment;
        for (Choice c : all) if (c.id().equals(cfg.enchantment)) sel = c.name();
        g.text(font, "Selected: " + sel, px + 10, y - 12, 0xFF8CFF8C, true);
        g.text(font, "Minimum level", px + 10, y + 6, 0xFFFFFFFF, true);
        g.text(font, "Minimum price (emeralds)", px + 10, y + 28, 0xFFFFFFFF, true);
        g.text(font, "Maximum price (emeralds)", px + 10, y + 50, 0xFFFFFFFF, true);
        g.text(font, "World seed: needed on servers, automatic in singleplayer", px + 10, y + 74, 0xFFAAAAAA, true);
        int vx = px + pw - 70 + 20;
        center(g, String.valueOf(cfg.minLevel), vx, y + 6);
        center(g, String.valueOf(cfg.minPrice), vx, y + 28);
        center(g, String.valueOf(cfg.maxPrice), vx, y + 50);
        super.extractRenderState(g, mx, my, delta);
    }

    private void center(GuiGraphicsExtractor g, String s, int x, int y) {
        g.text(font, s, x + (20 - font.width(s)) / 2, y, 0xFFFFFFFF, true);
    }

    @Override public void onClose() { cfg.save(); Compat.setScreen(minecraft, parent); }
    @Override public boolean isPauseScreen() { return false; }
}
