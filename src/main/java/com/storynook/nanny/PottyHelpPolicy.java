package com.storynook.nanny;

/**
 * Pure four-gate decision for the Nanny's potty-help escort. Free of
 * Plugin/Toilet/Bukkit so it is unit-testable; ToiletDestination resolves the
 * real inputs (player opt-in, Nanny enable, streak, threshold, urge flags,
 * stat levels) and calls {@link #escortPriority}.
 */
public final class PottyHelpPolicy {

    private PottyHelpPolicy() {}

    /**
     * @param playerOptIn PlayerStats.pottyHelp
     * @param nannyEnable NannyData.pottyEscort
     * @param streak      consecutive-accident count for the ward
     * @param threshold   Nanny_Potty_Help_After_Accidents (0 = no streak gate)
     * @param bladderUrge Toilet.needsToiletRelief(..., true)
     * @param bowelUrge   Toilet.needsToiletRelief(..., false)
     * @param bladder     current bladder level
     * @param bowels      current bowels level
     * @return 100 base, 110 when the urging stat is >= 99; -1 when any gate fails
     */
    public static int escortPriority(boolean playerOptIn, boolean nannyEnable,
                                     int streak, int threshold,
                                     boolean bladderUrge, boolean bowelUrge,
                                     double bladder, double bowels) {
        if (!playerOptIn || !nannyEnable) return -1;
        if (streak < threshold) return -1;          // threshold 0 always passes
        if (!bladderUrge && !bowelUrge) return -1;
        boolean bursting = (bladderUrge && bladder >= 99) || (bowelUrge && bowels >= 99);
        return bursting ? 110 : 100;
    }
}
