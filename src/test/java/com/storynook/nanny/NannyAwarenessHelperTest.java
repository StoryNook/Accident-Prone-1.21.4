package com.storynook.nanny;

import java.util.Random;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NannyAwarenessHelperTest {

    @Test
    public void any100UnlocksOnWetnessAt100() {
        assertTrue(NannyAwarenessHelper.isRefusalUnlocked(100, 50, "any100"));
        assertTrue(NannyAwarenessHelper.isRefusalUnlocked(50, 100, "any100"));
        assertFalse(NannyAwarenessHelper.isRefusalUnlocked(99, 99, "any100"));
    }

    @Test
    public void both100UnlocksOnlyWhenBothMaxed() {
        assertFalse(NannyAwarenessHelper.isRefusalUnlocked(100, 50, "both100"));
        assertFalse(NannyAwarenessHelper.isRefusalUnlocked(50, 100, "both100"));
        assertTrue(NannyAwarenessHelper.isRefusalUnlocked(100, 100, "both100"));
    }

    @Test
    public void unknownModeDefaultsToAny100() {
        assertTrue(NannyAwarenessHelper.isRefusalUnlocked(100, 0, "garbage"));
    }

    @Test
    public void overdoseRoundingZeroMultiplierGivesZeroDoses() {
        assertEquals(0, NannyAwarenessHelper.roundOverdoseDoses(0.0, new Random(42)));
    }

    @Test
    public void overdoseRoundingIntegerMultiplierMatchesExactly() {
        assertEquals(2, NannyAwarenessHelper.roundOverdoseDoses(2.0, new Random(42)));
    }

    @Test
    public void overdoseRoundingFractionalIsBoundedByCeilAndFloor() {
        int doses = NannyAwarenessHelper.roundOverdoseDoses(1.5, new Random(0));
        assertTrue(doses == 1 || doses == 2);
    }
}
