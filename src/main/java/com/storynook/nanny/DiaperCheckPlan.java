package com.storynook.nanny;

import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

/**
 * When is a diaper check due? Pure decision, no Bukkit, unit tested with a seeded {@link Random}.
 *
 * <p>The base wait between two checks depends on her mood (Sweet 6 minutes, Caring 5, Strict 4,
 * Warden 3 by default) and is stretched or shrunk a little per Nanny and little by a jitter drawn
 * from a seeded random, so 100 Nannies do not check in step. A reason shortens it: something the
 * little said (asked to be checked, talked about the potty or an accident), a refused potty trip,
 * a laxative that is working or a punishment that runs, and "she suspects it is time for a change"
 * (the diaper has reached her change threshold and she has not looked yet). Rules, in this order:
 * <ol>
 *   <li>The Behavior toggle is off: never.</li>
 *   <li>The little is not within her reach rules (see the caller): not now.</li>
 *   <li>She is busy with a carry, a change, a meal or a crib order: not now.</li>
 *   <li>The little asked: now, as long as the last check was not just before.</li>
 *   <li>Not twice within the minimum gap.</li>
 *   <li>The little is asleep (in bed, in a crib): not, unless the check is overdue by twice the wait.</li>
 *   <li>Otherwise: due when the (shortened) wait has run out.</li>
 * </ol>
 */
public final class DiaperCheckPlan {

    private DiaperCheckPlan() {}

    /** Why a check comes sooner. */
    public enum Reason {
        /** The little said "check me" or similar. */
        ASKED,
        /** The diaper is at her change threshold and she has not looked since. */
        SUSPECTS_CHANGE,
        /** The little said something about the potty or an accident. */
        POTTY_TALK,
        /** The little was told to hold it or to use the diaper. */
        REFUSED_POTTY,
        /** A laxative she gave is working. */
        LAXATIVE,
        /** A diaper punishment runs. */
        PUNISHMENT
    }

    /** The answer. */
    public enum Verdict {
        OFF, OUT_OF_REACH, BUSY, TOO_SOON, ASLEEP, NOT_DUE, DUE, DUE_ASKED;

        /** She should go and check now. */
        public boolean check() { return this == DUE || this == DUE_ASKED; }
    }

    /** The server's numbers (config). */
    public record Settings(long sweetMs, long caringMs, long strictMs, long wardenMs,
                           long minGapMs, long askedGapMs) {

        public static final long DEFAULT_MIN_GAP_MS = 90_000L;
        /** After a check a little who asks may still be checked this soon: she is not a vending machine, but she is not deaf. */
        public static final long DEFAULT_ASKED_GAP_MS = 15_000L;

        /** The defaults of config.yml: 6, 5, 4 and 3 minutes, 90 seconds apart at the least. */
        public static Settings defaults() {
            return fromMinutes(6, 5, 4, 3, 90);
        }

        /** Built from config numbers; a number that is not positive uses the default for it. */
        public static Settings fromMinutes(int sweet, int caring, int strict, int warden, int minGapSeconds) {
            return new Settings(minutes(sweet, 6), minutes(caring, 5), minutes(strict, 4), minutes(warden, 3),
                    minGapSeconds > 0 ? minGapSeconds * 1000L : DEFAULT_MIN_GAP_MS, DEFAULT_ASKED_GAP_MS);
        }

        private static long minutes(int m, int def) {
            return (m > 0 ? m : def) * 60_000L;
        }

        /** The base wait for a mood; a custom or unknown mood counts as Caring, like her written lines. */
        public long baseMs(NannyData.MoodTier tier) {
            if (tier == null) return caringMs;
            return switch (tier) {
                case SWEET -> sweetMs;
                case CARING, CUSTOM -> caringMs;
                case STRICT -> strictMs;
                case WARDEN -> wardenMs;
            };
        }
    }

    /** The smallest and largest share of the base wait the jitter gives (0.8 to 1.2). */
    public static final double JITTER_MIN = 0.8;
    public static final double JITTER_MAX = 1.2;

    /** A jitter factor between {@link #JITTER_MIN} and {@link #JITTER_MAX}; the caller keeps it per Nanny and little. */
    public static double jitter(Random rng) {
        return JITTER_MIN + rng.nextDouble() * (JITTER_MAX - JITTER_MIN);
    }

    /**
     * What she knows now.
     *
     * @param enabled       the "Diaper Checks" toggle
     * @param inReach       the little is within her reach rules (home radius, or near her while she follows)
     * @param busy          a carry, a change, a meal, a crib order or a mercy break is under way
     * @param asleep        the little is asleep in a bed or a crib
     * @param sinceLastMs   milliseconds since her last check of this little (a huge number when never)
     * @param mood          her mood
     * @param jitter        the factor kept for this pair (see {@link #jitter})
     * @param reasons       what makes a check come sooner (may be empty)
     */
    public record Input(boolean enabled, boolean inReach, boolean busy, boolean asleep, long sinceLastMs,
                        NannyData.MoodTier mood, double jitter, Set<Reason> reasons) {
        public Input {
            reasons = reasons == null || reasons.isEmpty() ? EnumSet.noneOf(Reason.class) : EnumSet.copyOf(reasons);
        }
    }

    /** The wait after a check at which one is due, with no reason: the base wait for her mood times the jitter. */
    public static long waitMs(Settings s, NannyData.MoodTier mood, double jitter) {
        return Math.max(s.minGapMs(), Math.round(s.baseMs(mood) * jitter));
    }

    /**
     * The wait with the reasons applied: a pending thing the little said, a refused potty trip or a
     * suspected change brings the check forward to the minimum gap; a laxative or a punishment halves it.
     */
    public static long waitMs(Settings s, NannyData.MoodTier mood, double jitter, Set<Reason> reasons) {
        long wait = waitMs(s, mood, jitter);
        if (reasons == null || reasons.isEmpty()) return wait;
        if (reasons.contains(Reason.POTTY_TALK) || reasons.contains(Reason.REFUSED_POTTY)
                || reasons.contains(Reason.SUSPECTS_CHANGE) || reasons.contains(Reason.ASKED)) {
            return s.minGapMs();
        }
        if (reasons.contains(Reason.LAXATIVE) || reasons.contains(Reason.PUNISHMENT)) {
            return Math.max(s.minGapMs(), wait / 2);
        }
        return wait;
    }

    /** The reason to put in the log: the first that applies, in the order of {@link Reason}; null for none. */
    public static Reason primary(Set<Reason> reasons) {
        if (reasons == null) return null;
        for (Reason r : Reason.values()) if (reasons.contains(r)) return r;
        return null;
    }

    /** Whether the check is overdue by twice the plain wait (so she looks even at a little who sleeps). */
    public static boolean overdueDouble(Settings s, NannyData.MoodTier mood, double jitter, long sinceLastMs) {
        return sinceLastMs >= 2L * waitMs(s, mood, jitter);
    }

    /**
     * Whether she holds back a change that is due until she has checked: only with checks on, only for
     * an ordinary need she has not looked at yet, never for what she notices without looking (it
     * leaks, the little is stuck, a rash has formed), and never once the last check is overdue by
     * twice the wait (a little she cannot reach is not left sitting).
     */
    public static boolean holdChangeForCheck(boolean enabled, boolean changeDue, boolean knowsChangeDue,
                                             boolean obvious, boolean stuck, boolean rashFormed, boolean overdueDouble) {
        if (!enabled || !changeDue || knowsChangeDue) return false;
        if (obvious || stuck || rashFormed) return false;
        return !overdueDouble;
    }

    /** The decision. */
    public static Verdict decide(Settings s, Input in) {
        if (!in.enabled()) return Verdict.OFF;
        if (!in.inReach()) return Verdict.OUT_OF_REACH;
        if (in.busy()) return Verdict.BUSY;
        if (in.reasons().contains(Reason.ASKED)) {
            return in.sinceLastMs() >= s.askedGapMs() ? Verdict.DUE_ASKED : Verdict.TOO_SOON;
        }
        if (in.sinceLastMs() < s.minGapMs()) return Verdict.TOO_SOON;
        if (in.asleep()) {
            return overdueDouble(s, in.mood(), in.jitter(), in.sinceLastMs()) ? Verdict.DUE : Verdict.ASLEEP;
        }
        return in.sinceLastMs() >= waitMs(s, in.mood(), in.jitter(), in.reasons()) ? Verdict.DUE : Verdict.NOT_DUE;
    }
}
