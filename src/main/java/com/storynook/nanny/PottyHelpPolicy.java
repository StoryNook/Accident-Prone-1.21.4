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
     * @param streak      consecutive-accident count for the little
     * @param threshold   Nanny_Potty_Help_After_Accidents (0 = no streak gate)
     * @param bladderUrge Toilet.needsToiletRelief(..., true)
     * @param bowelUrge   Toilet.needsToiletRelief(..., false)
     * @param bladder     current bladder level
     * @param bowels      current bowels level
     * @return 100 base, 110 when the urging stat is >= 99; -1 when any gate fails
     */
    /** Minimum fill for an urge to "count" — matches the player-side sit
     *  threshold in Toilet.interactWithCauldron (it only relieves when the
     *  stat is > 10). Without this, a recent warning timestamp keeps the
     *  urge "active" even after the little has been emptied. */
    public static final int RELIEF_TARGET_MIN_FILL = 10;

    public static int escortPriority(boolean playerOptIn, boolean nannyEnable,
                                     int streak, int threshold,
                                     boolean bladderUrge, boolean bowelUrge,
                                     double bladder, double bowels) {
        if (!playerOptIn || !nannyEnable) return -1;
        if (streak < threshold) return -1;          // threshold 0 always passes
        // An urge only counts if there's actually something to relieve — a
        // recent warning timestamp persists across /pee, so checking the
        // warning alone would re-escort a just-relieved little to the toilet.
        boolean realBladder = bladderUrge && bladder > RELIEF_TARGET_MIN_FILL;
        boolean realBowel   = bowelUrge   && bowels  > RELIEF_TARGET_MIN_FILL;
        if (!realBladder && !realBowel) return -1;
        boolean bursting = (realBladder && bladder >= 99) || (realBowel && bowels >= 99);
        return bursting ? 110 : 100;
    }
}
