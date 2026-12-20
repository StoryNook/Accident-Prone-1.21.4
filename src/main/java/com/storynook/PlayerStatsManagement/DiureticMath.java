package com.storynook.PlayerStatsManagement;

/**
 * The numbers behind a diuretic, in one place (pure Java, unit tested). It mirrors {@link LaxMath}: the
 * effect lives in PlayerStats.DurEffectDelay (units until it starts) and DurEffectDuration (units it works).
 * One unit is one run of UpdateStats (2 seconds); the duration only counts down once the effect has started.
 * Doses use the same add-and-cap rule as the laxative, with their own cap.
 */
public final class DiureticMath {

    private DiureticMath() {}

    /** The longest the effect can be stacked, from every source, unless Diuretic.Max_Minutes says otherwise (same as the laxative). */
    public static final int DEFAULT_MAX_MINUTES = LaxMath.DEFAULT_MAX_MINUTES;
    /** The longest a Nanny's own doses can stack, unless Nanny.Behavior.Diuretic_Nanny_Max_Minutes says otherwise. */
    public static final int DEFAULT_NANNY_MAX_MINUTES = LaxMath.DEFAULT_NANNY_MAX_MINUTES;
    /** What one Diuretic item or food adds (units): 60 seconds of effect, like one laxative. */
    public static final int DOSE_ITEM = LaxMath.DOSE_ITEM;
    /** How the bladder fills while it works, unless Diuretic.Bladder_Fill_Multiplier says otherwise. */
    public static final double DEFAULT_BLADDER_MULTIPLIER = 3.0;
    /** Wait before it starts, in units (about 1 to 3 minutes; a laxative takes 4 to 8). */
    public static final int DELAY_MIN = 30;
    public static final int DELAY_MAX = 90;

    private static volatile int capUnits = DEFAULT_MAX_MINUTES * LaxMath.UNITS_PER_MINUTE;

    /** Sets the overall cap from the config (Diuretic.Max_Minutes). At least one minute. */
    public static void setCapMinutes(int minutes) {
        capUnits = LaxMath.unitsOf(minutes);
    }

    public static int capUnits() {
        return capUnits;
    }

    /** The rule every dose follows: add the boost to the time already stacked, never beyond the cap. */
    public static int add(int current, int boost) {
        return LaxMath.add(current, boost, capUnits);
    }

    /** A random wait before it starts, in units; {@code roll} is in [0, 1). */
    public static int delayUnits(double roll) {
        double r = Math.max(0.0, Math.min(0.999999, roll));
        return DELAY_MIN + (int) (r * (DELAY_MAX - DELAY_MIN + 1));
    }

    /** True while the effect is working: started (no wait left) and time remains. */
    public static boolean working(int delayUnits, int durationUnits) {
        return DrainMath.working(delayUnits, durationUnits);
    }

    /** The bladder rate multiplier while it works (never below 1; a mistyped value cannot slow the bladder). */
    public static double bladderMultiplier(boolean working, double configured) {
        if (!working || Double.isNaN(configured)) return 1.0;
        return Math.max(1.0, configured);
    }
}
