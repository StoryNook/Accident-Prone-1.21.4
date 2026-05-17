package com.storynook;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

public class DesignGateTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 5, 16);

    @Test
    void freeDesignAlwaysEquippable() {
        assertTrue(DesignGate.canEquipBy(false, null, TODAY, false, false));
    }

    @Test
    void supporterOnlyRequiresSupporterPerm() {
        assertFalse(DesignGate.canEquipBy(true, null, TODAY, false, false));
        assertTrue (DesignGate.canEquipBy(true, null, TODAY, true,  false));
        assertFalse(DesignGate.canEquipBy(true, null, TODAY, false, true));
    }

    @Test
    void preReleaseRequiresEarlyAccessPerm() {
        LocalDate future = TODAY.plusDays(30);
        assertFalse(DesignGate.canEquipBy(false, future, TODAY, false, false));
        assertTrue (DesignGate.canEquipBy(false, future, TODAY, false, true));
        assertFalse(DesignGate.canEquipBy(false, future, TODAY, true,  false));
    }

    @Test
    void postReleaseIsFreeForAll() {
        LocalDate past = TODAY.minusDays(1);
        assertTrue(DesignGate.canEquipBy(false, past, TODAY, false, false));
    }

    @Test
    void supporterOnlyOverridesReleaseDate() {
        LocalDate past = TODAY.minusDays(7);
        assertFalse(DesignGate.canEquipBy(true, past, TODAY, false, false));
        assertTrue (DesignGate.canEquipBy(true, past, TODAY, true,  false));
    }

    @Test
    void releaseDateIsTheUnlockDay() {
        // isBefore is strict, so today >= release passes for non-supporter-only.
        assertTrue(DesignGate.canEquipBy(false, TODAY, TODAY, false, false));
    }
}
