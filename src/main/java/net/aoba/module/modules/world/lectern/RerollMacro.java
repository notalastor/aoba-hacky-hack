package net.aoba.module.modules.world.lectern;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.aoba.module.modules.world.lectern.core.Planner;
import net.aoba.module.modules.world.lectern.core.RoundSimulator;
import net.aoba.module.modules.world.lectern.core.Target;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Lectern reroll macro.
 *
 *  1. SYNC   a few rerolls so the predictor can find where the world's trade sequence is.
 *  2. ASK    once synced: tell the player the exact number of rerolls and ask for approval.
 *  3. ROLL   reroll until any wanted book shows up, buy it (this locks the villager), take it
 *            off the list, stop. The next librarian then looks for the ones still left.
 *
 * Every real trade screen is checked, so a wrong prediction can only cost rerolls, never a wrong purchase.
 */
public final class RerollMacro {

    private static final int PHASE_TIMEOUT_TICKS = 30 * 20;
    private static final double VILLAGER_SEARCH_RADIUS = 8.0;
    private static final double VILLAGER_RANGE = 3.0;
    private static final int LECTERN_SEARCH = 5;

    private enum Phase { IDLE, BREAK, WAIT_JOB_LOSS, PLACE, WAIT_JOB, OPEN, WAIT_OFFERS, BUY }

    private final Config cfg;
    /** Names of the start/stop and settings keys, for the messages. */
    private final java.util.function.Supplier<String> keyName, settingsKeyName;
    private Phase phase = Phase.IDLE;
    private boolean asking;               // a confirm screen is up; the macro is paused

    private Target goal;
    /** Display names of the wanted books, and the one being bought. */
    private final java.util.Map<String, String> names = new java.util.LinkedHashMap<>();
    private String buying;
    private int heldBefore;
    /** Librarians already traded with: their offers can't be rerolled any more. */
    private final java.util.Set<java.util.UUID> locked = new java.util.HashSet<>();
    private Planner planner;              // null = blind mode
    private boolean syncing;
    private BlockPos lecternPos;
    private int villagerId;
    private int budget;
    private int rolls;
    private int ticksInPhase;
    private boolean breakStarted;
    private int buyIndex, buyTicks;
    private boolean buyClicked;
    private int savedSlot = -1;

    public RerollMacro(Config cfg, java.util.function.Supplier<String> keyName,
                       java.util.function.Supplier<String> settingsKeyName) {
        this.cfg = cfg;
        this.keyName = keyName;
        this.settingsKeyName = settingsKeyName;
    }

    // ------------------------------------------------------------------ tick

    public void tick(Minecraft mc) {
        if (phase == Phase.IDLE || asking) return;

        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) { reset(); return; }

        var screen = Compat.screen(mc);
        if (screen instanceof AbstractContainerScreen<?> && !(screen instanceof MerchantScreen)) { stop(mc, "Stopped: another screen was opened.", false); return; }
        if (!p.isAlive()) { stop(mc, "Stopped: you died.", false); return; }
        // Eating or fighting comes first; wait without running out the timeout.
        if (net.aoba.utils.player.Priority.blocked(net.aoba.utils.player.Priority.WORK)) return;

        Villager v = villager(mc);
        if (v == null || !v.isAlive()) { stop(mc, "Stopped: the villager is gone.", true); return; }
        if (++ticksInPhase > PHASE_TIMEOUT_TICKS) { stop(mc, "Stopped: timed out during " + phase + ".", true); return; }

        switch (phase) {
            case BREAK -> tickBreak(mc, p);
            case WAIT_JOB_LOSS -> { if (v.getVillagerData().profession().is(VillagerProfession.NONE)) go(Phase.PLACE); }
            case PLACE -> tickPlace(mc, p);
            case WAIT_JOB -> { if (v.getVillagerData().profession().is(VillagerProfession.LIBRARIAN)) go(Phase.OPEN); }
            case OPEN -> tickOpen(mc, p, v);
            case WAIT_OFFERS -> tickOffers(mc, p);
            case BUY -> tickBuy(mc, p);
            default -> { }
        }
    }

    /** The start/stop key was pressed. */
    public void toggle(Minecraft mc) {
        if (mc.player == null || asking) return;
        if (phase != Phase.IDLE) stop(mc, "Macro stopped.", true);
        else if (Compat.screen(mc) == null) begin(mc);
    }

    /** The module was switched off. */
    public void cancel(Minecraft mc) {
        if (phase != Phase.IDLE) stop(mc, "Macro stopped.", true);
    }

    // ------------------------------------------------------- start + consent

    private void begin(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (cfg.wanted().isEmpty()) { Compat.tell(mc, "Pick at least one book first (" + settingsKeyName.get() + ")."); return; }
        goal = target(mc);
        if (goal.books().isEmpty()) { Compat.tell(mc, "None of the picked books exist in this world."); return; }

        BlockPos lectern = nearestLectern(mc);
        if (lectern == null) { Compat.tell(mc, "No lectern within reach."); return; }
        Villager v = nearestVillager(mc, lectern);
        if (v == null) { Compat.tell(mc, "No villager within " + (int) VILLAGER_SEARCH_RADIUS + " blocks of that lectern."); return; }
        if (hotbarSlot(p, Items.LECTERN) < 0) { Compat.tell(mc, "Put a lectern in your hotbar (the macro places it back)."); return; }
        if (count(p, Items.BOOK) < 1) { Compat.tell(mc, "You need at least one plain book to buy an enchanted book."); return; }
        int emeralds = count(p, Items.EMERALD);

        // Predictor: needs the trade data model and the world seed.
        planner = null;
        String why = "";
        var loaded = ModelLoader.librarianNovice();
        OptionalLong seed = mc.getSingleplayerServer() != null
                ? OptionalLong.of(mc.getSingleplayerServer().overworld().getSeed()) : cfg.seedOverride();
        if (loaded.model() == null) why = "trade data not understood: " + loaded.problem();
        else if (seed.isEmpty()) why = "world seed unknown: press " + settingsKeyName.get() + " and type it into the World seed box";
        else planner = new Planner(loaded.model(), seed.getAsLong(), cfg.maxSearch);

        String want = describe();
        String funds = emeralds < goal.maxPrice() ? "\nWarning: you carry " + emeralds + " emeralds, less than your max price." : "";
        String msg;
        int b;
        if (planner != null) {
            b = cfg.scoutCycles;
            syncing = true;
            msg = "Target: " + want + "\nStep 1 of 2: up to " + b + " rerolls to sync with this world's trade sequence"
                    + " (usually 3-5). Then I'll tell you the exact number needed and ask again." + funds;
        } else {
            b = cfg.fallbackMaxRerolls;
            syncing = false;
            msg = "Target: " + want + "\nNo prediction (" + why + ").\nI'll reroll blindly, up to " + b + " times (~"
                    + minutes(b) + " min), stopping as soon as it appears." + funds;
        }
        lecternPos = lectern;
        villagerId = v.getId();
        budget = b;
        rolls = 0;
        ask(mc, "Start lectern reroll macro?", msg, () -> {
            savedSlot = p.getInventory().getSelectedSlot();
            breakStarted = false;
            boolean bg = keepRunningInBackground(mc);
            Compat.tell(mc, "Started. Press " + keyName.get() + " again to stop." + (bg ? " You can switch to other windows; it keeps running."
                    : " Could not disable pause-on-lost-focus: press F3+P once so it keeps running when you switch windows."));
            go(Phase.BREAK);
        });
    }

    /** Pause everything and show a yes/no screen. */
    private void ask(Minecraft mc, String title, String message, Runnable onYes) {
        asking = true;
        if (phase == Phase.IDLE) phase = Phase.BREAK; // so "no" goes through stop()
        Compat.setScreen(mc, new ConfirmScreen(yes -> {
            asking = false;
            Compat.setScreen(mc, null);
            if (yes) { ticksInPhase = 0; onYes.run(); } else stop(mc, "Cancelled.", false);
        }, Component.literal(title), Component.literal(message)));
    }

    private int minutes(int cycles) { return (int) Math.ceil(cycles * cfg.estimatedSecondsPerReroll / 60.0); }

    // --------------------------------------------------------------- phases

    private void tickBreak(Minecraft mc, LocalPlayer p) {
        BlockState state = mc.level.getBlockState(lecternPos);
        if (state.isAir()) { mc.gameMode.stopDestroyBlock(); go(Phase.WAIT_JOB_LOSS); return; }
        if (!state.is(Blocks.LECTERN)) { stop(mc, "Stopped: the block at the lectern position changed.", true); return; }
        if (p.getEyePosition().distanceTo(Vec3.atCenterOf(lecternPos)) > p.blockInteractionRange()) {
            stop(mc, "Stopped: lectern out of reach.", true); return;
        }
        selectSlot(mc, bestToolSlot(p, state));
        if (!breakStarted) { mc.gameMode.startDestroyBlock(lecternPos, Direction.UP); breakStarted = true; }
        else mc.gameMode.continueDestroyBlock(lecternPos, Direction.UP);
        Compat.swing(mc, InteractionHand.MAIN_HAND);
    }

    private void tickPlace(Minecraft mc, LocalPlayer p) {
        int slot = hotbarSlot(p, Items.LECTERN);
        if (slot < 0) return; // dropped item not picked up yet; stand next to the lectern
        selectSlot(mc, slot);
        BlockPos below = lecternPos.below();
        if (mc.level.getBlockState(below).isAir()) { stop(mc, "Stopped: nothing below the lectern spot to place against.", true); return; }
        Vec3 hit = Vec3.atCenterOf(below).add(0, 0.5, 0);
        InteractionResult r = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, below, false));
        if (r.consumesAction()) { Compat.swing(mc, InteractionHand.MAIN_HAND); go(Phase.WAIT_JOB); }
    }

    private void tickOpen(Minecraft mc, LocalPlayer p, Villager v) {
        if (v.getBoundingBox().distanceToSqr(p.getEyePosition()) > VILLAGER_RANGE * VILLAGER_RANGE) {
            stop(mc, "Stopped: stay within 3 blocks of the villager.", true); return;
        }
        InteractionResult r = mc.gameMode.interact(p, v, new EntityHitResult(v), InteractionHand.MAIN_HAND);
        if (r.consumesAction()) go(Phase.WAIT_OFFERS);
    }

    private void tickOffers(Minecraft mc, LocalPlayer p) {
        if (!(Compat.screen(mc) instanceof MerchantScreen screen)) return;
        MerchantMenu menu = screen.getMenu();
        MerchantOffers offers = menu.getOffers();
        if (offers.isEmpty()) return; // arrive a tick or two after the screen opens
        rolls++;

        // 1. Is the wanted trade right here? (checked against the real offers, never the prediction)
        for (int i = 0; i < offers.size(); i++) {
            if (matches(offers.get(i))) {
                buying = wantedBook(offers.get(i));
                heldBefore = held(p, buying) + (holds(menu.getCarried(), buying) ? 1 : 0);
                Compat.tell(mc, "Found " + names.get(buying) + " after " + rolls + " rerolls. Buying to lock it...");
                buyIndex = i; buyTicks = 0; buyClicked = false;
                menu.setSelectionHint(i);
                menu.tryMoveItems(i);
                p.connection.send(new ServerboundSelectTradePacket(i));
                go(Phase.BUY);
                return;
            }
        }

        // 2. Feed what we saw to the predictor.
        if (planner != null) planner.observe(fingerprint(offers));
        Compat.setOverlay(mc, "Reroll " + rolls + "/" + budget + (planner == null ? "" : "  [" + planner.state() + "]"));

        // 3. Synced? Then tell the player the exact number and ask.
        if (planner != null && planner.state() == Planner.State.SYNCED) {
            OptionalInt c = planner.cyclesToTarget(goal, cfg.maxSearch);
            if (c.isEmpty()) {
                stop(mc, "Synced, but that trade doesn't appear in the next " + cfg.maxSearch
                        + " rerolls (price range too tight?). Nothing more to do.", true);
                return;
            }
            if (syncing) {
                syncing = false;
                int newBudget = rolls + c.getAsInt() + cfg.predictionMargin;
                p.closeContainer();
                int need = c.getAsInt();
                ask(mc, "Synced. Continue?",
                        "Target: " + describe() + "\nThe first of them should appear in " + need + " more rerolls (+"
                                + cfg.predictionMargin + " margin), about " + minutes(need) + " min.\n"
                                + "It will break and re-place your lectern " + (need + cfg.predictionMargin)
                                + " more times at most, then buy the trade to lock it.",
                        () -> { budget = newBudget; breakStarted = false; go(Phase.BREAK); });
                return;
            }
            budget = Math.min(budget, rolls + c.getAsInt() + cfg.predictionMargin); // can only shrink without asking
        }

        // 4. Budget used up?
        if (rolls >= budget) {
            if (syncing) {
                // Could not sync in the first phase: offer blind mode instead of silently doing more.
                syncing = false;
                p.closeContainer();
                ask(mc, "Couldn't sync",
                        "I couldn't pin down this world's trade sequence (wrong or missing seed?).\nContinue blindly for up to "
                                + cfg.fallbackMaxRerolls + " more rerolls (~" + minutes(cfg.fallbackMaxRerolls) + " min)?",
                        () -> { budget = rolls + cfg.fallbackMaxRerolls; breakStarted = false; go(Phase.BREAK); });
                return;
            }
            stop(mc, "Used the approved " + budget + " rerolls without a match"
                    + (planner != null && planner.state() != Planner.State.SYNCED ? " (the prediction drifted, e.g. another villager rerolled)" : "")
                    + ". Run again to continue.", true);
            return;
        }
        p.closeContainer();
        breakStarted = false;
        go(Phase.BREAK);
    }

    /** Buying gives the villager trade XP, which permanently locks its offers. */
    private void tickBuy(Minecraft mc, LocalPlayer p) {
        if (!(Compat.screen(mc) instanceof MerchantScreen screen)) { stop(mc, "Stopped: trade screen closed before buying.", false); return; }
        MerchantMenu menu = screen.getMenu();
        buyTicks++;
        // A plain click takes exactly one trade. A shift-click would keep buying until the emeralds ran out.
        if (!buyClicked) {
            if (menu.getSlot(2).hasItem()) {
                try { pickUpSlot(mc, menu.containerId, 2, p); }
                catch (RuntimeException e) { stop(mc, "Found the trade but couldn't click it: " + e.getMessage(), false); return; }
                buyClicked = true; buyTicks = 0;
            } else if (buyTicks > 20) {
                stop(mc, "Found the trade (#" + (buyIndex + 1) + ") but couldn't buy it. Check you have the emeralds and a book. Trade left unlocked.", false);
            }
            return;
        }
        if (buyTicks == 3 && !menu.getCarried().isEmpty()) {
            // Slots 3 and up are the player's inventory.
            for (int i = 3; i < menu.slots.size(); i++)
                if (!menu.getSlot(i).hasItem()) { pickUpSlot(mc, menu.containerId, i, p); break; }
        }
        if (buyTicks >= 8) {
            boolean have = held(p, buying) + (holds(menu.getCarried(), buying) ? 1 : 0) > heldBefore;
            p.closeContainer();
            stop(mc, have ? bought(mc) : "Clicked buy but no matching book is in your inventory. Check the villager manually.",
                    false);
        }
    }

    // ------------------------------------------------------------- matching

    private Target target(Minecraft mc) {
        var registry = mc.level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        java.util.Map<String, Integer> lowest = new java.util.HashMap<>();
        names.clear();
        for (String id : cfg.wanted())
            registry.listElements().filter(ref -> ref.key().identifier().toString().equals(id)).findFirst()
                    .ifPresent(ref -> {
                        // One level slider for all of them, so cap it at what each book goes up to.
                        lowest.put(id, Math.min(cfg.minLevel, ref.value().getMaxLevel()));
                        names.put(id, ref.value().description().getString());
                    });
        return new Target(lowest, cfg.minPrice, cfg.maxPrice);
    }

    private String describe() {
        String books = String.join(", ", names.values());
        return (names.size() > 1 ? "the first of " : "") + books
                + (cfg.minLevel > 1 ? " (level " + cfg.minLevel + "+)" : "")
                + " for " + goal.minPrice() + "-" + goal.maxPrice() + " emeralds";
    }

    /** Takes the bought book off the list and says what is left. */
    private String bought(Minecraft mc) {
        cfg.wanted().remove(buying);
        cfg.save();
        Villager v = villager(mc);
        if (v != null) locked.add(v.getUUID());
        String name = names.remove(buying);
        String done = "Done: bought " + name + " after " + rolls + " rerolls. ";
        return done + (cfg.wanted().isEmpty() ? "That was the last book on your list."
                : "Left: " + String.join(", ", names.values()) + ". Go to the next librarian and press " + keyName.get() + ".");
    }

    private boolean matches(MerchantOffer offer) {
        return wantedBook(offer) != null;
    }

    /** The wanted enchantment this offer sells at a good price, or null. */
    private String wantedBook(MerchantOffer offer) {
        ItemStack result = offer.getResult();
        if (!result.is(Items.ENCHANTED_BOOK)) return null;
        ItemEnchantments ench = result.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        int price = offer.getBaseCostA().getCount();
        for (var h : ench.keySet()) {
            String id = h.unwrapKey().orElseThrow().identifier().toString();
            if (goal.matches(id, ench.getLevel(h), price)) return id;
        }
        return null;
    }

    private static int held(LocalPlayer p, String id) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++)
            if (holds(p.getInventory().getItem(i), id)) n++;
        return n;
    }

    private static boolean holds(ItemStack s, String id) {
        if (!s.is(Items.ENCHANTED_BOOK)) return false;
        ItemEnchantments ench = s.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (var h : ench.keySet())
            if (h.unwrapKey().orElseThrow().identifier().toString().equals(id)) return true;
        return false;
    }

    /** Same identity the predictor uses: book -> "enchant@level", anything else -> item id. */
    private static String fingerprint(MerchantOffers offers) {
        List<String> tokens = new ArrayList<>();
        for (MerchantOffer o : offers) {
            ItemStack r = o.getResult();
            ItemEnchantments ench = r.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
            if (r.is(Items.ENCHANTED_BOOK) && !ench.isEmpty()) {
                for (var h : ench.keySet())
                    tokens.add(h.unwrapKey().orElseThrow().identifier().toString() + "@" + ench.getLevel(h));
            } else tokens.add(BuiltInRegistries.ITEM.getKey(r.getItem()).toString());
        }
        return RoundSimulator.fingerprint(tokens);
    }

    // -------------------------------------------------------------- helpers

    // ---- keep running while the game window is not focused ----
    // Minecraft opens the pause menu when the window loses focus ("Pause on lost focus"). That would stop
    // the macro, so it is switched off while the macro runs and put back afterwards.
    private boolean pauseChanged;
    private Object pauseBefore;

    private boolean keepRunningInBackground(Minecraft mc) {
        try {
            Field f = mc.options.getClass().getDeclaredField("pauseOnLostFocus");
            f.setAccessible(true);
            Object v = f.get(mc.options);
            if (v instanceof Boolean b) {
                pauseBefore = b; f.set(mc.options, false);
            } else {   // an option object with get()/set(value)
                pauseBefore = v.getClass().getMethod("get").invoke(v);
                v.getClass().getMethod("set", Object.class).invoke(v, false);
            }
            pauseChanged = true;
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private void restorePause() {
        if (!pauseChanged) return;
        pauseChanged = false;
        try {
            Minecraft mc = Minecraft.getInstance();
            Field f = mc.options.getClass().getDeclaredField("pauseOnLostFocus");
            f.setAccessible(true);
            Object v = f.get(mc.options);
            if (v instanceof Boolean) f.set(mc.options, pauseBefore);
            else v.getClass().getMethod("set", Object.class).invoke(v, pauseBefore);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static java.lang.reflect.Method clickMethod;
    private static Object pickUpInput;

    /**
     * Left-clicks a menu slot. The game's click method has been renamed between releases, so it is located
     * by its shape (int, int, int, ContainerInput, Player) instead of by name.
     */
    private static void pickUpSlot(Minecraft mc, int containerId, int slot, LocalPlayer p) {
        try {
            if (clickMethod == null) {
                for (var m : MultiPlayerGameMode.class.getMethods()) {
                    Class<?>[] t = m.getParameterTypes();
                    if (t.length == 5 && t[0] == int.class && t[1] == int.class && t[2] == int.class
                            && t[3] == ContainerInput.class) { clickMethod = m; break; }
                }
                Object[] all = ContainerInput.class.getEnumConstants();
                if (all != null) for (Object o : all) if (o.toString().equals("PICKUP")) pickUpInput = o;
                if (clickMethod == null || pickUpInput == null) throw new IllegalStateException("click method not found");
            }
            clickMethod.invoke(mc.gameMode, containerId, slot, 0, pickUpInput, p);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(String.valueOf(e.getCause() != null ? e.getCause() : e));
        }
    }

    private void go(Phase next) { phase = next; ticksInPhase = 0; }

    private void stop(Minecraft mc, String message, boolean closeScreen) {
        if (mc.player != null) {
            if (closeScreen && Compat.screen(mc) instanceof MerchantScreen) mc.player.closeContainer();
            if (savedSlot >= 0) selectSlot(mc, savedSlot);
            Compat.tell(mc, message);
        }
        reset();
    }

    private void reset() { restorePause(); phase = Phase.IDLE; asking = false; breakStarted = false; buyClicked = false; syncing = false; savedSlot = -1; }

    private Villager villager(Minecraft mc) { return mc.level.getEntity(villagerId) instanceof Villager v ? v : null; }

    private static void selectSlot(Minecraft mc, int slot) {
        if (slot < 0 || mc.player.getInventory().getSelectedSlot() == slot) return;
        mc.player.getInventory().setSelectedSlot(slot);
        mc.player.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    private Villager nearestVillager(Minecraft mc, BlockPos pos) {
        Vec3 c = Vec3.atCenterOf(pos);
        return mc.level.getEntitiesOfClass(Villager.class, new AABB(pos).inflate(VILLAGER_SEARCH_RADIUS))
                .stream().filter(v -> !locked.contains(v.getUUID()))
                .min(Comparator.comparingDouble(v -> v.distanceToSqr(c))).orElse(null);
    }

    private static BlockPos nearestLectern(Minecraft mc) {
        LocalPlayer p = mc.player;
        Vec3 eye = p.getEyePosition();
        double reach = p.blockInteractionRange();
        BlockPos origin = BlockPos.containing(eye), best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-LECTERN_SEARCH, -LECTERN_SEARCH, -LECTERN_SEARCH),
                origin.offset(LECTERN_SEARCH, LECTERN_SEARCH, LECTERN_SEARCH))) {
            if (!mc.level.getBlockState(pos).is(Blocks.LECTERN)) continue;
            double d = eye.distanceTo(Vec3.atCenterOf(pos));
            if (d <= reach && d < bestD) { bestD = d; best = pos.immutable(); }
        }
        return best;
    }

    private static int hotbarSlot(LocalPlayer p, net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(item)) return i;
        return -1;
    }

    private static int count(LocalPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    /** Fastest non-lectern hotbar item for this block (falls back to the current slot). */
    private static int bestToolSlot(LocalPlayer p, BlockState state) {
        int best = p.getInventory().getSelectedSlot();
        float speed = p.getInventory().getItem(best).is(Items.LECTERN) ? 0f : p.getInventory().getItem(best).getDestroySpeed(state);
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(Items.LECTERN)) continue;
            float sp = s.getDestroySpeed(state);
            if (sp > speed) { speed = sp; best = i; }
        }
        return best;
    }
}
