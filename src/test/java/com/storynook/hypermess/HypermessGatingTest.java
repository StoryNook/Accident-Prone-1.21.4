package com.storynook.hypermess;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HypermessGatingTest {

    // shouldTrigger(underwearType, fullness, threshold, accidentsFlag, alreadyStuck)
    // returns true when all gates pass.

    @Test void disabled_when_threshold_zero() {
        assertFalse(HypermessManager.shouldTrigger(3, 9999.0, 0, true, false));
    }

    @Test void disabled_when_accidents_flag_off() {
        assertFalse(HypermessManager.shouldTrigger(3, 9999.0, 1000, false, false));
    }

    @Test void skips_when_already_stuck() {
        assertTrue(HypermessManager.shouldTrigger(3, 9999.0, 1000, true, false));
        assertFalse(HypermessManager.shouldTrigger(3, 9999.0, 1000, true, true));
    }

    @Test void requires_underwear_type_2_or_3() {
        // type 0 / 1 never trigger no matter how full
        assertFalse(HypermessManager.shouldTrigger(0, 100000.0, 1000, true, false));
        assertFalse(HypermessManager.shouldTrigger(1, 100000.0, 1000, true, false));
        // type 2 / 3 can trigger
        assertTrue(HypermessManager.shouldTrigger(2, 1000.0, 1000, true, false));
        assertTrue(HypermessManager.shouldTrigger(3, 1000.0, 1000, true, false));
    }

    @Test void requires_fullness_at_or_above_threshold() {
        assertFalse(HypermessManager.shouldTrigger(2, 999.99, 1000, true, false));
        assertTrue(HypermessManager.shouldTrigger(2, 1000.0, 1000, true, false));
        assertTrue(HypermessManager.shouldTrigger(2, 1500.0, 1000, true, false));
    }
}
