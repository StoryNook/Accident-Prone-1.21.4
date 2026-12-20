package com.storynook.nanny;

import com.storynook.PlayerStatsManagement.DiureticMath;
import com.storynook.PlayerStatsManagement.LaxMath;

/**
 * When she may dose a diuretic (pure Java, unit tested): the mirror of {@link LaxDosePlan} with the diuretic's own
 * cap. One more dose is not allowed past her own cap, and a dose on top of one that still works waits out the gap
 * since her last diuretic.
 */
public final class DiuDosePlan {

    private DiuDosePlan() {}

    /** Her cap in units: her own setting, never above Diuretic.Max_Minutes. */
    public static int herCapUnits(int herMinutes) {
        return Math.min(LaxMath.unitsOf(herMinutes), DiureticMath.capUnits());
    }

    /** Why one more dose does not fit on top of what is stacked, or null. */
    public static String doseBlocker(int durationUnits, int herCapUnits) {
        if (LaxMath.headroom(durationUnits, herCapUnits) < DiureticMath.DOSE_ITEM) return "already at her limit";
        return null;
    }

    /** Why she cannot add a dose to one that works now, or null. */
    public static String redoseBlocker(long now, long lastDoseMs, long gapMs, int durationUnits, int herCapUnits) {
        if (lastDoseMs > 0 && now - lastDoseMs < Math.max(0L, gapMs)) return "too soon after her last dose";
        return doseBlocker(durationUnits, herCapUnits);
    }
}
