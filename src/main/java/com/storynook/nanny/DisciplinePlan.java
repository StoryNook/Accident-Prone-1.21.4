package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * The code-side decision of which punishment a Nanny carries out, for every chat tier. Pure (no
 * Bukkit), unit tested. {@link DisciplineDispatcher} builds the options from the game state (each
 * one says whether it can be carried out now, and if not why) and acts on the pick.
 *
 * <p>The reason text is stable (no counters, no times) so a caller can log it once per change.
 */
public final class DisciplinePlan {

    private DisciplinePlan() {}

    /**
     * One punishment she could pick.
     *
     * @param action       capability name (LEASH_WARD, TRAP_USE, ...)
     * @param persistent   taken from the pool that is limited by the band's slot cap
     * @param event        taken from the event pool (no cap)
     * @param blocked      null when she can carry it out now, otherwise the reason she cannot
     */
    public record Option(String action, boolean persistent, boolean event, String blocked) {}

    /** {@code pick} is the chosen action; when null, {@code why} says why nothing was done (null: nothing is owed). */
    public record Decision(String pick, String why) {
        public static final Decision NOTHING_OWED = new Decision(null, null);
    }

    public static Decision decide(DisciplineDispatcher.Band band, boolean praiseGrace, boolean pacing,
                                  int activePersistent, List<Option> options, IntUnaryOperator random) {
        if (band == null || band == DisciplineDispatcher.Band.NONE) return Decision.NOTHING_OWED;
        if (praiseGrace) return new Decision(null, "she is easing off after kind words");
        if (pacing) return new Decision(null, "she is leaving time between two punishments");

        int slotCap = DisciplineDispatcher.persistentSlotCap(band);
        List<String> pool = new ArrayList<>();
        if (activePersistent < slotCap) {
            for (Option o : options) if (o.persistent() && o.blocked() == null) pool.add(o.action());
        }
        if (pool.isEmpty()) {
            for (Option o : options) if (o.event() && o.blocked() == null) pool.add(o.action());
        }
        if (!pool.isEmpty()) {
            int i = random == null ? 0 : random.applyAsInt(pool.size());
            return new Decision(pool.get(Math.max(0, Math.min(pool.size() - 1, i))), null);
        }

        StringBuilder why = new StringBuilder("no punishment she can carry out at band " + band + ":");
        boolean first = true;
        for (Option o : options) {
            if (o.blocked() == null) continue;   // possible, but its pool is full
            why.append(first ? " " : "; ").append(o.action()).append(" (").append(o.blocked()).append(")");
            first = false;
        }
        if (first) why.append(" every possible one is already in effect");
        return new Decision(null, why.toString());
    }
}
