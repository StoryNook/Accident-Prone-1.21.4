package com.storynook.PlayerStatsManagement;

/**
 * Messes in quick succession while a laxative works raise the bowel incontinence faster (pure Java,
 * unit tested). The second mess within the window counts x2 (Laxative.Rapid_Mess_Multiplier_Second),
 * the third and later x3 (Laxative.Rapid_Mess_Multiplier_Third). The window runs from the previous
 * laxative mess (Laxative.Rapid_Mess_Window_Minutes); a longer gap, or no laxative working, starts again.
 * Under a Nanny punishment the gain is multiplied once more (Laxative.Punishment_Mess_Multiplier, 1 = off).
 */
public final class LaxInconBoost {

    private LaxInconBoost() {}

    public static final int DEFAULT_WINDOW_MINUTES = 10;
    public static final double DEFAULT_SECOND = 2.0;
    public static final double DEFAULT_THIRD = 3.0;
    public static final double DEFAULT_PUNISHED = 2.0;

    /** @param count which laxative mess in the window this is (0 = not a laxative mess), @param multiplier what its incontinence gain is multiplied by */
    public record Step(int count, double multiplier) {}

    /** A laxative is working (its wait is over and time is left), not merely pending in its start delay. */
    public static boolean working(int delayUnits, int durationUnits) {
        return delayUnits <= 0 && durationUnits > 0;
    }

    /**
     * @param prevCount how many laxative messes were counted so far (0 = none)
     * @param lastAtMs  when the previous one happened
     */
    public static Step step(boolean laxWorking, int prevCount, long lastAtMs, long nowMs, long windowMs,
                            double second, double third) {
        return step(laxWorking, prevCount, lastAtMs, nowMs, windowMs, second, third, false, 1.0);
    }

    /**
     * As above, and while a laxative works and the player is under a Nanny punishment the multiplier is
     * multiplied again by {@code punishedFactor} (Laxative.Punishment_Mess_Multiplier), also for the first mess.
     */
    public static Step step(boolean laxWorking, int prevCount, long lastAtMs, long nowMs, long windowMs,
                            double second, double third, boolean punished, double punishedFactor) {
        if (!laxWorking) return new Step(0, 1.0);
        int count = prevCount <= 0 || nowMs - lastAtMs > windowMs ? 1 : prevCount + 1;
        double m = count == 1 ? 1.0 : count == 2 ? second : third;
        if (punished) m *= Math.max(0.0, punishedFactor);
        return new Step(count, Math.max(0.0, m));
    }

    /** The incontinence gain for one mess: nothing at all when the incontinence is locked, else base x multiplier. */
    public static double gain(double base, double multiplier, boolean locked) {
        return locked ? 0.0 : base * multiplier;
    }
}
