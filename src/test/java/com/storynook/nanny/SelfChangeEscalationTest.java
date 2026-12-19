package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.NannyData.MoodTier;

public class SelfChangeEscalationTest {

    private static final long MIN = 60_000L;

    @Test
    public void everyViolationIsAnsweredButOnlyARepeatEscalates() {
        assertFalse(SelfChangeRule.escalates(null, 1000, 10 * MIN, MoodTier.WARDEN), "first time");
        assertTrue(SelfChangeRule.escalates(1000L, 1000 + 5_000, 10 * MIN, MoodTier.WARDEN), "5 s later");
        assertTrue(SelfChangeRule.escalates(1000L, 1000 + 9 * MIN, 10 * MIN, MoodTier.STRICT));
        assertFalse(SelfChangeRule.escalates(1000L, 1000 + 11 * MIN, 10 * MIN, MoodTier.STRICT), "too long ago");
        assertFalse(SelfChangeRule.escalates(1000L, 2000, 10 * MIN, MoodTier.CARING), "Caring never locks");
        assertFalse(SelfChangeRule.escalates(1000L, 2000, 10 * MIN, MoodTier.SWEET));
    }

    @Test
    public void scoreWindowIsTheSameHelper() {
        assertTrue(SelfChangeRule.within(1000L, 20_000, 30_000));
        assertFalse(SelfChangeRule.within(1000L, 40_000, 30_000));
        assertFalse(SelfChangeRule.within(null, 40_000, 30_000));
    }

    @Test
    public void strictAndWardenInsistOnThePutBack() {
        assertTrue(SelfChangeRule.putBackPriority(MoodTier.WARDEN) > 95, "above requested care");
        assertTrue(SelfChangeRule.putBackPriority(MoodTier.STRICT) > 95);
        assertEquals(72, SelfChangeRule.putBackPriority(MoodTier.CARING));
    }

    @Test
    public void providedSuppliesGiveTheChosenType() {
        assertEquals(3, SelfChangeRule.providedType(3));
        assertEquals(1, SelfChangeRule.providedType(1));
        assertEquals(2, SelfChangeRule.providedType(-1), "an ordinary change is a plain diaper");
        assertEquals(2, SelfChangeRule.providedType(0));
    }

    @Test
    public void lockRefusesUnlessSheSaidYes() {
        assertTrue(SelfChangeRule.lockBlocksSelfChange(true, false));
        assertFalse(SelfChangeRule.lockBlocksSelfChange(true, true));
        assertFalse(SelfChangeRule.lockBlocksSelfChange(false, false));
    }

    @Test
    public void putBackBlockerTexts() {
        assertNull(SelfChangeRule.putBackBlocker(false, false, false));
        assertNull(SelfChangeRule.putBackBlocker(false, true, true), "provided supplies cover an empty bag");
        assertNotNull(SelfChangeRule.putBackBlocker(false, true, false));
        assertNotNull(SelfChangeRule.putBackBlocker(true, false, true));
    }

    @Test
    public void timedLockExpires() {
        NannyData data = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "Sammy", null);
        UUID little = UUID.randomUUID();
        assertFalse(data.selfChangeLocked(little, 1000));
        data.lockSelfChange(little, 5000);
        assertTrue(data.selfChangeLocked(little, 4999));
        assertFalse(data.selfChangeLocked(little, 5000));
        assertFalse(data.selfChangeLocked(little, 5001));
    }

    @Test
    public void everyRealTypeChangeIsReportedOnceAndExemptOnesAreNot() {
        List<int[]> seen = new ArrayList<>();
        SelfChangeGuard.setHook((s, from, to) -> seen.add(new int[] {from, to}));
        try {
            PlayerStats stats = new PlayerStats();
            stats.applyUnderwear(3, 0);                       // 0 -> 3
            stats.applyUnderwear(3, 5);                       // same type, other design: not a type change
            stats.setUnderwearType(1);                        // 3 -> 1
            SelfChangeGuard.exempt(() -> stats.setUnderwearType(2));   // her own change
            SelfChangeGuard.exempt(() -> SelfChangeGuard.exempt(() -> stats.setUnderwearType(0)));
            stats.setUnderwearType(1);                        // 0 -> 1 after the exempt blocks are over
            assertEquals(3, seen.size());
            assertEquals(3, seen.get(0)[1]);
            assertEquals(1, seen.get(1)[1]);
            assertEquals(0, seen.get(2)[0]);
            assertFalse(SelfChangeGuard.isExempt());
        } finally {
            SelfChangeGuard.setHook(null);
        }
    }

    @Test
    public void scoreDriftFollowsTheConfiguredRate() {
        AtomicLong now = new AtomicLong(0);
        BehaviorScoreboard sb = new BehaviorScoreboard(now::get);
        sb.setDriftPerMcDay(2);   // twice the default: one point per 10 minutes
        NannyData data = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "Sammy", null);
        UUID little = UUID.randomUUID();
        sb.recordRaw(data, little, "t", -100);
        now.addAndGet(30 * MIN);
        assertEquals(-97, sb.getScore(data, little));
        sb.setDriftPerMcDay(0);   // off
        now.addAndGet(600 * MIN);
        assertEquals(-97, sb.getScore(data, little));
    }

    @Test
    public void goodBehaviourStillRaisesAScoreAtTheFloor() {
        BehaviorScoreboard sb = new BehaviorScoreboard(new AtomicLong(0)::get);
        NannyData data = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "Sammy", null);
        UUID little = UUID.randomUUID();
        sb.recordRaw(data, little, "t", -150);
        assertEquals(-100, sb.getScore(data, little));
        sb.record(data, little, "nice", 5);
        assertEquals(-95, sb.getScore(data, little));
    }
}
