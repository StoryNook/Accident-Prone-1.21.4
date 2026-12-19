package com.storynook.PlayerStatsManagement;

/**
 * The numbers behind a laxative, in one place (pure Java, unit tested). The effect lives in three
 * PlayerStats fields: LaxEffectDelay (units until it starts), LaxEffectDuration (units it works) and
 * LaxEffectIntensity. One unit is one run of UpdateStats, which happens every 40 ticks (2 seconds).
 * The duration only counts down once the effect has started, so the time left is delay + duration.
 */
public final class LaxMath {

    private LaxMath() {}

    /** The duration a player can have stacked, in units: 1000 units = 2000 seconds, about 33 minutes. */
    public static final int CAP = 1000;
    /** Seconds in one unit (UpdateStats runs every 2 seconds). */
    public static final int SECONDS_PER_UNIT = 2;
    /** What one Laxative item or a lax food adds (units): 60 seconds of effect. */
    public static final int DOSE_ITEM = 30;
    /** What food poisoning and the 1 in 100 milk adds (units): 50 seconds. */
    public static final int DOSE_POISON = 25;

    /** The rule every dose follows: add the boost to the time already stacked, never beyond {@link #CAP}. */
    public static int add(int current, int boost) {
        return (int) Math.max(0L, Math.min((long) current + boost, CAP));
    }

    /** How many more units fit before the cap. */
    public static int headroom(int current) {
        return Math.max(0, CAP - Math.max(0, current));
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
