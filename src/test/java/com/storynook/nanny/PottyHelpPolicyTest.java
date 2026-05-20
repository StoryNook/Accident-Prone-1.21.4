package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class PottyHelpPolicyTest {

    // escortPriority(playerOptIn, nannyEnable, streak, threshold,
    //                bladderUrge, bowelUrge, bladder, bowels)

    @Test public void allGatesOff_returnsMinusOne() {
        assertEquals(-1, PottyHelpPolicy.escortPriority(false, false, 0, 3, false, false, 0, 0));
    }
    @Test public void playerOnNannyOff_returnsMinusOne() {
        assertEquals(-1, PottyHelpPolicy.escortPriority(true, false, 5, 3, true, false, 50, 50));
    }
    @Test public void nannyOnPlayerOff_returnsMinusOne() {
        assertEquals(-1, PottyHelpPolicy.escortPriority(false, true, 5, 3, true, false, 50, 50));
    }
    @Test public void streakBelowThreshold_returnsMinusOne() {
        assertEquals(-1, PottyHelpPolicy.escortPriority(true, true, 2, 3, true, false, 50, 50));
    }
    @Test public void noActiveUrge_returnsMinusOne() {
        assertEquals(-1, PottyHelpPolicy.escortPriority(true, true, 5, 3, false, false, 50, 50));
    }
    @Test public void allGatesPass_returns100() {
        assertEquals(100, PottyHelpPolicy.escortPriority(true, true, 3, 3, true, false, 50, 50));
    }
    @Test public void burstingBladder_returns110() {
        assertEquals(110, PottyHelpPolicy.escortPriority(true, true, 3, 3, true, false, 99, 50));
    }
    @Test public void burstingBowels_returns110() {
        assertEquals(110, PottyHelpPolicy.escortPriority(true, true, 3, 3, false, true, 50, 99));
    }
    @Test public void thresholdZero_bypassesStreakGate() {
        assertEquals(100, PottyHelpPolicy.escortPriority(true, true, 0, 0, true, false, 50, 50));
    }
}
