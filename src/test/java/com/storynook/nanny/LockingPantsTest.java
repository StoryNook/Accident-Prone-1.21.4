package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class LockingPantsTest {

    @Test
    public void theHarsherBandIsBelowBinding() {
        assertEquals(-80, LockingPants.DEFAULT_SCORE);
        assertTrue(DisciplineDispatcher.scoreFloorForCapability("LOCKING_PANTS")
                < DisciplineDispatcher.scoreFloorForCapability("BINDING_LEGGINGS"));
        assertTrue(DisciplineDispatcher.scoreFloorForCapability("LOCKING_PANTS")
                > DisciplineDispatcher.scoreFloorForCapability("DIAPER_PUNISHMENT"));
    }

    @Test
    public void notOfferedAboveTheThresholdOrNextToOtherPants() {
        assertNull(LockingPants.blockedWhy(-80, -80, false, false, false), "at the threshold she may");
        assertNull(LockingPants.blockedWhy(-100, -80, false, false, false));
        assertEquals("too mild a score for locking pants", LockingPants.blockedWhy(-79, -80, false, false, false));
        assertEquals("already in cursed pants", LockingPants.blockedWhy(-100, -80, false, true, true));
        assertEquals("already serving a diaper punishment", LockingPants.blockedWhy(-100, -80, false, false, true));
        assertEquals("already in locking pants", LockingPants.blockedWhy(-100, -80, true, false, false));
    }

    @Test
    public void theDiaperPunishmentIsNotStartedOverTheLockingPants() {
        assertEquals("already in locking pants", LockingPants.punishmentBlockedWhy(true));
        assertNull(LockingPants.punishmentBlockedWhy(false));
    }

    @Test
    public void whatWasWornIsHandedBackExceptADiaperItem() {
        assertEquals(LockingPants.PriorSlot.NOTHING, LockingPants.priorSlot(true, false, false));
        assertEquals(LockingPants.PriorSlot.DIAPER_ITEM, LockingPants.priorSlot(false, true, false));
        assertEquals(LockingPants.PriorSlot.HAND_BACK, LockingPants.priorSlot(false, false, false), "their own pants or armour");
        assertEquals(LockingPants.PriorSlot.LOCKING_PANTS, LockingPants.priorSlot(false, false, true));
    }

    @Test
    public void theSlotIsFrozenOnlyInLockingPants() {
        assertTrue(LockingPants.slotIsFrozen(true));
        assertFalse(LockingPants.slotIsFrozen(false));
        assertTrue(LockingPants.changeSwapsPants(true));
        assertFalse(LockingPants.changeSwapsPants(false));
    }

    @Test
    public void theLookFollowsTheDiaper() {
        assertEquals(626015, LockingPants.modelFor(0, 0));
        assertEquals(626015, LockingPants.modelFor(99, 99));
        assertEquals(626016, LockingPants.modelFor(100, 0));
        assertEquals(626017, LockingPants.modelFor(0, 100));
        assertEquals(626018, LockingPants.modelFor(100, 100));
    }

    @Test
    public void theLittleIsToldWhatLocksThemAndWho() {
        String t = LockingPants.toiletRefusal("Sammy");
        assertTrue(t.contains("Locking Pants") && t.contains("Sammy") && t.contains("toilet") && t.contains("diaper"));
        String r = LockingPants.removeRefusal("Sammy");
        assertTrue(r.contains("Locking Pants") && r.contains("Sammy") && r.contains("cannot take them off"));
        assertTrue(LockingPants.toiletRefusal(null).contains("your Nanny"));
    }

    @Test
    public void theyComeOffOnlyOnceTheScoreHasRecoveredAndTheyWereWornAWhile() {
        long min = 10 * 60_000L;
        assertFalse(LockingPants.releaseDue(-10, 0, min, min), "score not recovered");
        assertFalse(LockingPants.releaseDue(5, 0, min - 1, min), "not worn long enough");
        assertTrue(LockingPants.releaseDue(0, 0, min, min));
    }

    @Test
    public void pantsWithNoOrderBehindThemAreStray() {
        assertTrue(LockingPants.strayPants(true, false));
        assertFalse(LockingPants.strayPants(true, true));
        assertFalse(LockingPants.strayPants(false, false));
    }

    @Test
    public void aLockedDiaperAndLockingPantsAreSeparateOrders() {
        assertEquals("BINDING_LEGGINGS", LockingPants.BINDING, "saved Nannies already hold this name");
        assertEquals("LOCKING_PANTS", LockingPants.ACTION);
    }

    @Test
    public void theyAreAWearPunishmentOfTheirOwnKindAndRested() {
        assertEquals(DisciplinePlan.Kind.LOCK, DisciplinePlan.kindOf("LOCKING_PANTS"));
        assertTrue(DisciplinePlan.persistentAction("LOCKING_PANTS"));
        assertTrue(DisciplinePlan.RESTED.contains("LOCKING_PANTS"));
        assertTrue(DisciplineDispatcher.severityRank("BINDING_LEGGINGS") < DisciplineDispatcher.severityRank("LOCKING_PANTS"));
        assertTrue(DisciplineDispatcher.severityRank("LOCKING_PANTS") < DisciplineDispatcher.severityRank("DIAPER_PUNISHMENT"));
    }
}
