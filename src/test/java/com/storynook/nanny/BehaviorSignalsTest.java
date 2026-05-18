package com.storynook.nanny;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BehaviorSignalsTest {

    @Test
    public void strictMoodWithFlagOnUsesThreatPool() {
        assertTrue(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.STRICT, true, false, false));
    }

    @Test
    public void wardenMoodWithFlagOnUsesThreatPool() {
        assertTrue(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.WARDEN, true, false, false));
    }

    @Test
    public void sweetMoodNeverUsesThreatPool() {
        assertFalse(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.SWEET, true, true, true));
    }

    @Test
    public void caringMoodNeverUsesThreatPool() {
        assertFalse(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.CARING, true, true, true));
    }

    @Test
    public void customMoodNeedsAtLeastOneCapability() {
        assertFalse(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.CUSTOM, true, false, false));
        assertTrue(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.CUSTOM, true, true, false));
        assertTrue(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.CUSTOM, true, false, true));
    }

    @Test
    public void flagOffNeverUsesThreatPool() {
        assertFalse(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.STRICT, false, true, true));
        assertFalse(BehaviorSignals.shouldUseThreatPool(NannyData.MoodTier.WARDEN, false, true, true));
    }
}
