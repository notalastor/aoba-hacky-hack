package net.aoba.module.modules.world.lectern.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.OptionalInt;

import net.aoba.module.modules.world.lectern.core.TradeModel.Offer;

/**
 * Tracks where the shared trade sequence currently is, using only what the player has seen,
 * and answers "how many more rerolls until the target?".
 *
 * Position finding: the sequence is fully determined by the world seed, so the list of rounds
 * is known. A window of consecutive observed rounds is matched against it. Only a unique match
 * counts as synced; a later observation that disagrees with the prediction drops the sync.
 */
public final class Planner {
    public enum State { UNSYNCED, AMBIGUOUS, SYNCED }

    private static final int WINDOW = 12;     // observations kept for matching
    private static final int MIN_OBS = 3;     // never trust fewer than this many matching rounds

    private final TradeModel model;
    private final SequenceRandom origin;
    private final int searchLimit;

    private final List<List<Offer>> rounds = new ArrayList<>();
    private final List<String> prints = new ArrayList<>();
    private SequenceRandom cursor;

    private final Deque<String> window = new ArrayDeque<>();
    private State state = State.UNSYNCED;
    private int next = -1;               // index of the next round the game will hand out

    public Planner(TradeModel model, long worldSeed, int searchLimit) {
        this.model = model;
        this.origin = SequenceRandom.forSequence(worldSeed, model.sequenceId());
        this.cursor = origin.copy();
        this.searchLimit = searchLimit;
    }

    public State state() { return state; }
    public int nextRound() { return next; }
    public int observations() { return window.size(); }

    /** Feed one round the player really saw (fingerprint of its offers). */
    public void observe(String fingerprint) {
        if (state == State.SYNCED) {
            if (fingerprint.equals(printAt(next))) { next++; slide(fingerprint); return; }
            state = State.UNSYNCED;   // drift: forget the old position, re-find it below
            window.clear();
        }
        slide(fingerprint);
        relocate();
    }

    private void slide(String fp) {
        window.addLast(fp);
        while (window.size() > WINDOW) window.removeFirst();
    }

    private void relocate() {
        if (window.size() < MIN_OBS) { state = State.UNSYNCED; return; }
        List<String> w = new ArrayList<>(window);
        ensure(searchLimit + w.size());
        int hits = 0, at = -1;
        for (int i = 0; i <= searchLimit && i + w.size() <= prints.size(); i++) {
            boolean ok = true;
            for (int j = 0; j < w.size(); j++) if (!prints.get(i + j).equals(w.get(j))) { ok = false; break; }
            if (ok && ++hits > 1) break;
            if (ok) at = i;
        }
        if (hits == 1) { state = State.SYNCED; next = at + w.size(); }
        else { state = hits > 1 ? State.AMBIGUOUS : State.UNSYNCED; next = -1; }
    }

    /**
     * Rerolls (break/place/open cycles) until a round containing the target is shown.
     * 1 means the very next cycle. Empty if not synced or not found within maxCycles.
     */
    public OptionalInt cyclesToTarget(Target t, int maxCycles) {
        if (state != State.SYNCED) return OptionalInt.empty();
        int limit = Math.min(maxCycles, searchLimit);
        ensure(next + limit + 1);
        for (int j = 0; j < limit; j++) {
            for (Offer o : rounds.get(next + j)) if (t.matches(o)) return OptionalInt.of(j + 1);
        }
        return OptionalInt.empty();
    }

    private String printAt(int i) { ensure(i + 1); return prints.get(i); }

    private void ensure(int count) {
        while (rounds.size() < count) {
            List<Offer> r = RoundSimulator.round(model, cursor);
            rounds.add(r);
            prints.add(RoundSimulator.fingerprintOffers(r));
        }
    }
}
