package com.storynook.furniture.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.furniture.washer.WashProgress;
import com.storynook.furniture.washer.WasherRules;
import com.storynook.furniture.legacy.LegacyWasherRules.Verdict;

public class LegacyWasherRulesTest {

    @Test
    public void aPlainFurnaceIsNeverAnOldWasher() {
        assertFalse(LegacyWasherRules.isOldWasher("FURNACE", null));
        assertFalse(LegacyWasherRules.isOldWasher("FURNACE", 1));
        assertFalse(LegacyWasherRules.isOldWasher("BLAST_FURNACE", 626014));
        assertTrue(LegacyWasherRules.isOldWasher("FURNACE", 626014));
    }

    @Test
    public void theFirstPluginVersionsNamespaceCountsToo() {
        // A world from plugin 1.2.4 ("DiaperPlugin") carries diaperplugin:custommodeldata = 626014 only.
        assertEquals("diaperplugin", LegacyWasherRules.LEGACY_NAMESPACE);
        assertTrue(LegacyWasherRules.isOldWasher("FURNACE", null, 626014));
        assertTrue(LegacyWasherRules.isOldWasher("FURNACE", 626014, null));
        assertTrue(LegacyWasherRules.isOldWasher("FURNACE", 626014, 626014));
        assertFalse(LegacyWasherRules.isOldWasher("FURNACE", null, null));
        assertFalse(LegacyWasherRules.isOldWasher("FURNACE", 1, 2));
        assertFalse(LegacyWasherRules.isOldWasher("SMOKER", null, 626014));
        assertFalse(LegacyWasherRules.isOldWasher("CHEST", 626014, 626014));
    }

    @Test
    public void verdictFollowsFacingAndViewers() {
        assertEquals(Verdict.CONVERT, LegacyWasherRules.decide(false, 0f));
        assertEquals(Verdict.CONVERT, LegacyWasherRules.decide(false, 270f));
        assertEquals(Verdict.WAIT_VIEWERS, LegacyWasherRules.decide(true, 90f));
        assertEquals(Verdict.BLOCKED_FACING, LegacyWasherRules.decide(false, -1f));
        assertEquals(Verdict.BLOCKED_FACING, LegacyWasherRules.decide(true, -1f));
        assertEquals(Verdict.CONVERT, LegacyWasherRules.decide(false, WasherRules.yawForFacing("SOUTH")));
        assertEquals(Verdict.BLOCKED_FACING, LegacyWasherRules.decide(false, WasherRules.yawForFacing("UP")));
    }

    @Test
    public void aWashInProgressContinuesAtTheSameFraction() {
        WashProgress p = LegacyWasherRules.carryProgress(900, 100, 200);
        assertEquals(900, p.burnTime());
        assertEquals(100, p.cookTime());
        WashProgress q = LegacyWasherRules.carryProgress(300, 50, 100);   // a furnace total of 100: half way
        assertEquals(100, q.cookTime());
    }

    @Test
    public void idleOrOddFurnaceValuesAreSafe() {
        WashProgress idle = LegacyWasherRules.carryProgress(0, 0, 0);
        assertEquals(0, idle.burnTime());
        assertEquals(0, idle.cookTime());
        WashProgress odd = LegacyWasherRules.carryProgress(-4, 99999, 200);
        assertEquals(0, odd.burnTime());
        assertEquals(WashProgress.COOK_TOTAL - 1, odd.cookTime());
    }
}
