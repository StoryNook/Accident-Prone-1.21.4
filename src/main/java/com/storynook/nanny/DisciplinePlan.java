package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/**
 * The code-side decision of which punishment a Nanny carries out, for every chat tier. Pure (no
 * Bukkit), unit tested. {@link DisciplineDispatcher} builds the options from the game state (each
 * one says whether it can be carried out now, and if not why) and acts on the pick.
 *
 * <p>Punishments stack. They come in three kinds: a WEAR (binding leggings, diaper punishment), a
 * DOSE (laxative, hypnosis) and a PLACEMENT (crib nap, trap hold, leash). One of each kind can run
 * at once (the wear and dose counts are configurable); only one placement can ever run, because a
 * little cannot be in two places (a crib, a trap and a leash exclude each other). The same
 * punishment is never put on top of itself while it still runs. She prefers adding a kind that is
 * not running yet, then (with a higher per-kind limit) extends one; when everything possible is
 * running she waits.
 *
 * <p>The reason text is stable (no counters, no times) so a caller can log it once per change.
 */
public final class DisciplinePlan {

    private DisciplinePlan() {}

    public enum Kind { WEAR, DOSE, DOSE_BLADDER, PLACEMENT, DELAY, LOCK }

    /** The kind of a punishment action, or null for an unknown one. */
    public static Kind kindOf(String action) {
        if (action == null) return null;
        switch (action) {
            case "BINDING_LEGGINGS":
            case "DIAPER_PUNISHMENT":    return Kind.WEAR;
            case "LOCKING_PANTS":        return Kind.LOCK;   // the second lock goes on top of a wear punishment, so it is its own kind
            case "FORCE_FEED_LAXATIVE":
            case "HYPNOSIS_USE":         return Kind.DOSE;
            case "FORCE_FEED_DIURETIC":  return Kind.DOSE_BLADDER;   // its own kind: a laxative and a diuretic may work together
            case "LEASH_WARD":
            case "CRIB_NAP":
            case "TRAP_USE":
            case "HIGHCHAIR":            return Kind.PLACEMENT;   // a high chair she sat them in also holds them somewhere
            case "DELAYED_CHANGE":       return Kind.DELAY;
            default:                     return null;
        }
    }

    /** Wear and leash punishments are the "persistent" ones, held back at the mildest band. */
    public static boolean persistentAction(String action) {
        return "LEASH_WARD".equals(action) || "BINDING_LEGGINGS".equals(action) || "LOCKING_PANTS".equals(action)
                || "DIAPER_PUNISHMENT".equals(action);
    }

    /**
     * How many kinds she may have running together at this band: one at the mildest, two at
     * moderate, three at serious, all four at severe and the floor (the worst band reaches full stacks).
     */
    public static int maxKinds(DisciplineDispatcher.Band band) {
        if (band == null) return 0;
        switch (band) {
            case NONE:     return 0;
            case WARN:     return 1;
            case MODERATE: return 2;
            case SERIOUS:  return 3;
            default:       return 4;
        }
    }

    /**
     * One punishment she could pick.
     *
     * @param action  capability name (LEASH_WARD, TRAP_USE, ...)
     * @param blocked null when she can carry it out now, otherwise the reason she cannot
     */
    public record Option(String action, String blocked) {}

    /** {@code pick} is the chosen action; when null, {@code why} says why nothing was done (null: nothing is owed). */
    public record Decision(String pick, String why) {
        public static final Decision NOTHING_OWED = new Decision(null, null);
    }

    /**
     * The wait between two ladder punishments for this band, in minutes. The mildest band
     * (WARN) waits {@code mild} (Discipline_Cooldown_Minutes); the worse the score, the shorter the
     * wait. FLOOR uses the SEVERE value (the worst band). Never negative.
     */
    public static int pacingMinutes(DisciplineDispatcher.Band band, int mild, int moderate, int serious, int severe) {
        if (band == null) return Math.max(0, mild);
        int m;
        switch (band) {
            case MODERATE: m = moderate; break;
            case SERIOUS:  m = serious; break;
            case SEVERE:
            case FLOOR:    m = severe; break;
            default:       m = mild; break;
        }
        return Math.max(0, m);
    }

    /**
     * The punishments that have an end (a timer, a release, a served sentence) and so get a rest after it:
     * the leash, the crib nap, the trap hold, the delayed change, the diaper punishment, the binding
     * leggings and a high chair seat. Doses (laxative, hypnosis) are governed by their own re-dose gap.
     */
    public static final Set<String> RESTED = Set.of("LEASH_WARD", "CRIB_NAP", "TRAP_USE", "DELAYED_CHANGE",
            "DIAPER_PUNISHMENT", "BINDING_LEGGINGS", "LOCKING_PANTS", "HIGHCHAIR");

    /** The least rest at any band (minutes), unless the configured base itself is lower. */
    public static final int MIN_REST_MINUTES = 5;

    /**
     * How long a punishment that just ended rests before she may pick it again, in minutes. Scaled by band
     * like the pacing (the worse the score the shorter), but never below {@link #MIN_REST_MINUTES} (or the
     * base itself when that is lower).
     */
    public static int restMinutes(DisciplineDispatcher.Band band, int base, int mild, int moderate, int serious, int severe) {
        int b = Math.max(0, base);
        if (b == 0) return 0;
        int pace = pacingMinutes(band, mild, moderate, serious, severe);
        int scaled = mild <= 0 ? b : (int) Math.round(b * (double) pace / mild);
        return Math.min(b, Math.max(Math.min(MIN_REST_MINUTES, b), scaled));
    }

    /** "resting N min" (N rounded up) while the rest after {@code endedAt} still runs, otherwise null. */
    public static String restBlocker(Long endedAt, long now, int restMinutes) {
        if (endedAt == null || restMinutes <= 0) return null;
        long left = endedAt + restMinutes * 60_000L - now;
        if (left <= 0) return null;
        return "resting " + ((left + 59_999L) / 60_000L) + " min";
    }

    /**
     * The options with the rest applied: a rested punishment that ended too recently is blocked (unless it
     * is blocked already, the first reason stays). Other punishments are untouched.
     */
    public static List<Option> applyRest(List<Option> options, java.util.function.Function<String, Long> endedAt,
                                         long now, int restMinutes) {
        List<Option> out = new ArrayList<>(options.size());
        for (Option o : options) {
            String rest = o.blocked() == null && RESTED.contains(o.action())
                    ? restBlocker(endedAt.apply(o.action()), now, restMinutes) : null;
            out.add(rest == null ? o : new Option(o.action(), rest));
        }
        return out;
    }

    /** Why the same punishment cannot be put on again while it still runs, or null. */
    public static String stackBlocker(Collection<String> running, String action) {
        return running != null && action != null && running.contains(action) ? "already in effect" : null;
    }

    private static int count(Collection<String> running, Kind k) {
        int n = 0;
        if (running != null) for (String a : running) if (kindOf(a) == k) n++;
        return n;
    }

    /** How many of this kind may run together: placements and the delay always one, the others as configured (at least one). */
    static int kindLimit(Kind k, int maxPerKind) {
        return k == Kind.PLACEMENT || k == Kind.DELAY || k == Kind.LOCK ? 1 : Math.max(1, maxPerKind);
    }

    /**
     * @param running     the punishments in effect now for this little (a trap hold, a crib nap, binding
     *                    leggings, a diaper punishment, the leash, a laxative or hypnosis still working)
     * @param lastAction  the punishment she picked last for this little (null if none): when another
     *                    is possible she picks that instead, so she varies what she does
     * @param maxPerKind  how many wear punishments and how many doses may run at once (default 1)
     */
    public static Decision decide(DisciplineDispatcher.Band band, boolean praiseGrace, boolean pacing,
                                  Collection<String> running, List<Option> options, IntUnaryOperator random,
                                  String lastAction, int maxPerKind) {
        return decide(band, praiseGrace, pacing, running, options, random, lastAction, maxPerKind, Set.of());
    }

    /**
     * @param redose punishments that may be put on again although they still run (today only the laxative,
     *               see {@link LaxDosePlan}): they skip "already in effect" and the per-kind limit and count
     *               as an extension, so they are only picked when nothing new can be started
     */
    public static Decision decide(DisciplineDispatcher.Band band, boolean praiseGrace, boolean pacing,
                                  Collection<String> running, List<Option> options, IntUnaryOperator random,
                                  String lastAction, int maxPerKind, Set<String> redose) {
        if (band == null || band == DisciplineDispatcher.Band.NONE) return Decision.NOTHING_OWED;
        if (praiseGrace) return new Decision(null, "she is easing off after kind words");
        if (pacing) return new Decision(null, "she is leaving time between two punishments");

        int persistentOk = DisciplineDispatcher.persistentSlotCap(band);
        Map<Kind, Integer> runningKinds = new EnumMap<>(Kind.class);
        for (Kind k : Kind.values()) runningKinds.put(k, count(running, k));
        int kindsRunning = 0;
        for (Kind k : Kind.values()) if (runningKinds.get(k) > 0) kindsRunning++;
        int kindsAllowed = maxKinds(band);

        List<String> fresh = new ArrayList<>();      // a kind that is not running yet: that is how she stacks
        List<String> extend = new ArrayList<>();     // another of a kind already running (higher per-kind limit)
        List<String> notes = new ArrayList<>();
        for (Option o : options) {
            Kind k = kindOf(o.action());
            if (k == null) continue;
            String block = o.blocked();
            boolean again = redose != null && redose.contains(o.action()) && running != null && running.contains(o.action());
            if (block == null && !again) block = stackBlocker(running, o.action());
            if (block == null && persistentAction(o.action()) && persistentOk <= 0) block = "too mild a score for it";
            int have = runningKinds.get(k);
            if (block == null && !again && have >= kindLimit(k, maxPerKind)) {
                block = k == Kind.PLACEMENT ? "she is already holding them somewhere" : "that kind is already running";
            }
            if (block == null && have == 0 && kindsRunning >= kindsAllowed) block = "enough running for this band";
            if (block != null) { notes.add(o.action() + " (" + block + ")"); continue; }
            (have == 0 ? fresh : extend).add(o.action());
        }
        List<String> pool = !fresh.isEmpty() ? fresh : extend;
        if (pool.size() > 1 && lastAction != null && pool.contains(lastAction)) {
            pool = new ArrayList<>(pool);
            pool.remove(lastAction);   // not the same one twice in a row while there is another to pick
        }
        if (!pool.isEmpty()) {
            int i = random == null ? 0 : random.applyAsInt(pool.size());
            return new Decision(pool.get(Math.max(0, Math.min(pool.size() - 1, i))), null);
        }
        StringBuilder why = new StringBuilder("no punishment she can carry out at band " + band + ":");
        boolean first = true;
        for (String n : notes) {
            why.append(first ? " " : "; ").append(n);
            first = false;
        }
        if (first) why.append(" nothing is available");
        return new Decision(null, why.toString());
    }
}
