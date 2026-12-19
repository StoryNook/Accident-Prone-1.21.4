package com.storynook.nanny;

import com.storynook.PlayerStatsManagement.LaxMath;

/**
 * When she may put a laxative on top of one that is still working (pure Java, unit tested). This is
 * the one deliberate exception to "never double the same punishment" in {@link DisciplinePlan}: a
 * re-dose extends the effect with the same add-and-cap rule as any dose ({@link LaxMath}), but only
 * when the band calls for it, a minimum gap has passed since her last dose, and the stacked time is
 * still below the cap.
 */
public final class LaxDosePlan {

    private LaxDosePlan() {}

    /** Nanny.Behavior.Laxative_Redose_Gap_Minutes: the least time between two of her doses. */
    public static final int DEFAULT_GAP_MINUTES = 4;

    /** The worse bands call for more than one dose; at the mildest band one is enough. */
    public static boolean bandCalls(DisciplineDispatcher.Band band) {
        return band == DisciplineDispatcher.Band.MODERATE || band == DisciplineDispatcher.Band.SERIOUS
                || band == DisciplineDispatcher.Band.SEVERE || band == DisciplineDispatcher.Band.FLOOR;
    }

    /**
     * Why she cannot add another dose now, or null when she can.
     *
     * @param lastDoseMs    when she last gave one (0 when she never did)
     * @param durationUnits the player's LaxEffectDuration now
     */
    public static String redoseBlocker(long now, long lastDoseMs, long gapMs, int durationUnits) {
        if (lastDoseMs > 0 && now - lastDoseMs < Math.max(0L, gapMs)) return "too soon after her last dose";
        if (LaxMath.headroom(durationUnits) < LaxMath.DOSE_ITEM) return "already at the cap";
        return null;
    }

    public static long gapMs(int gapMinutes) {
        return Math.max(0, gapMinutes) * 60_000L;
    }
}
