package com.storynook.PlayerStatsManagement;

/**
 * The numbers behind a laxative, in one place (pure Java, unit tested). The effect lives in three
 * PlayerStats fields: LaxEffectDelay (units until it starts), LaxEffectDuration (units it works) and
 * LaxEffectIntensity. One unit is one run of UpdateStats, which happens every 40 ticks (2 seconds).
 * The duration only counts down once the effect has started, so the time left is delay + duration.
 */
public final class LaxMath {

    private LaxMath() {}

    /** The longest the effect can be stacked, from every source, unless Laxative.Max_Minutes says otherwise. */
    public static final int DEFAULT_MAX_MINUTES = 30;
    /** The longest a Nanny's own doses can stack, unless Nanny.Behavior.Laxative_Nanny_Max_Minutes says otherwise. */
    public static final int DEFAULT_NANNY_MAX_MINUTES = 20;
    /** The cap before it became a setting (1000 units, about 33 minutes); kept for reference and tests. */
    public static final int OLD_CAP = 1000;
    /** Units in one minute. */
    public static final int UNITS_PER_MINUTE = 30;
    /** Seconds in one unit (UpdateStats runs every 2 seconds). */
    public static final int SECONDS_PER_UNIT = 2;
    /** What one Laxative item or a lax food adds (units): 60 seconds of effect. */
    public static final int DOSE_ITEM = 30;
    /** What food poisoning and the 1 in 100 milk adds (units): 50 seconds. */
    public static final int DOSE_POISON = 25;

    private static volatile int capUnits = DEFAULT_MAX_MINUTES * UNITS_PER_MINUTE;

    /** Sets the overall cap from the config (Laxative.Max_Minutes). At least one minute. */
    public static void setCapMinutes(int minutes) {
        capUnits = unitsOf(minutes);
    }

    /** The overall cap in units. */
    public static int capUnits() {
        return capUnits;
    }

    /** Minutes as units (at least one minute's worth, so a mistyped 0 cannot switch laxatives off by accident). */
    public static int unitsOf(int minutes) {
        return (int) Math.min((long) Math.max(1, minutes) * UNITS_PER_MINUTE, 1_000_000L);
    }

    /** The rule every dose follows: add the boost to the time already stacked, never beyond the cap. */
    public static int add(int current, int boost) {
        return add(current, boost, capUnits);
    }

    /** As {@link #add(int, int)} with an explicit cap in units. */
    public static int add(int current, int boost, int cap) {
        // Time stacked before the cap was lowered is kept: a dose never shortens what is already running.
        if (boost >= 0 && current >= cap) return current;
        return (int) Math.max(0L, Math.min((long) current + boost, cap));
    }

    /** How many more units fit before the cap. */
    public static int headroom(int current) {
        return headroom(current, capUnits);
    }

    /** As {@link #headroom(int)} with an explicit cap in units. */
    public static int headroom(int current, int cap) {
        return Math.max(0, cap - Math.max(0, current));
    }

    /** Milliseconds the effect still has to run: the wait before it starts plus the time it works. */
    public static long remainingMs(int delayUnits, int durationUnits) {
        return (Math.max(0, delayUnits) + (long) Math.max(0, durationUnits)) * SECONDS_PER_UNIT * 1000L;
    }

    /** When the effect is expected to be over if it keeps running from {@code nowMs}. */
    public static long endMs(long nowMs, int delayUnits, int durationUnits) {
        return nowMs + remainingMs(delayUnits, durationUnits);
    }
}
