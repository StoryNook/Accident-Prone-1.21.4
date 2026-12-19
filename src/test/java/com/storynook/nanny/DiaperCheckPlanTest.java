package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.DiaperCheckPlan.Reason;
import com.storynook.nanny.DiaperCheckPlan.Verdict;
import com.storynook.nanny.NannyData.MoodTier;
import java.util.EnumSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Coverage for {@link DiaperCheckPlan}: waits by mood, reasons, the asleep rule, the minimum gap, the toggle, jitter. */
public class DiaperCheckPlanTest {

    private static final long MIN = 60_000L;
    private static final DiaperCheckPlan.Settings S = DiaperCheckPlan.Settings.defaults();

    private static DiaperCheckPlan.Input in(MoodTier mood, long sinceMs, double jitter, Set<Reason> reasons) {
        return new DiaperCheckPlan.Input(true, true, false, false, sinceMs, mood, jitter, reasons);
    }

    private static Verdict decide(MoodTier mood, long sinceMs) {
        return DiaperCheckPlan.decide(S, in(mood, sinceMs, 1.0, EnumSet.noneOf(Reason.class)));
    }

    @Test
    public void defaultWaitsByMood() {
        assertEquals(6 * MIN, S.baseMs(MoodTier.SWEET));
        assertEquals(5 * MIN, S.baseMs(MoodTier.CARING));
        assertEquals(4 * MIN, S.baseMs(MoodTier.STRICT));
        assertEquals(3 * MIN, S.baseMs(MoodTier.WARDEN));
        assertEquals(5 * MIN, S.baseMs(MoodTier.CUSTOM));
        assertEquals(5 * MIN, S.baseMs(null));
    }

    @Test
    public void dueOnlyOnceTheMoodsWaitHasRunOut() {
        assertEquals(Verdict.NOT_DUE, decide(MoodTier.SWEET, 6 * MIN - 1));
        assertEquals(Verdict.DUE, decide(MoodTier.SWEET, 6 * MIN));
        assertEquals(Verdict.NOT_DUE, decide(MoodTier.CARING, 5 * MIN - 1));
        assertEquals(Verdict.DUE, decide(MoodTier.CARING, 5 * MIN));
        assertEquals(Verdict.NOT_DUE, decide(MoodTier.STRICT, 4 * MIN - 1));
        assertEquals(Verdict.DUE, decide(MoodTier.STRICT, 4 * MIN));
        assertEquals(Verdict.NOT_DUE, decide(MoodTier.WARDEN, 3 * MIN - 1));
        assertEquals(Verdict.DUE, decide(MoodTier.WARDEN, 3 * MIN));
    }

    @Test
    public void configNumbersReplaceTheDefaultsAndBadOnesFallBack() {
        DiaperCheckPlan.Settings s = DiaperCheckPlan.Settings.fromMinutes(10, 9, 8, 7, 30);
        assertEquals(10 * MIN, s.baseMs(MoodTier.SWEET));
        assertEquals(7 * MIN, s.baseMs(MoodTier.WARDEN));
        assertEquals(30_000L, s.minGapMs());
        DiaperCheckPlan.Settings bad = DiaperCheckPlan.Settings.fromMinutes(0, -1, 0, 0, 0);
        assertEquals(6 * MIN, bad.baseMs(MoodTier.SWEET));
        assertEquals(5 * MIN, bad.baseMs(MoodTier.CARING));
        assertEquals(90_000L, bad.minGapMs());
    }

    @Test
    public void jitterStaysInRangeAndMovesTheWait() {
        Random rng = new Random(7);
        for (int i = 0; i < 500; i++) {
            double j = DiaperCheckPlan.jitter(rng);
            assertTrue(j >= DiaperCheckPlan.JITTER_MIN && j <= DiaperCheckPlan.JITTER_MAX);
        }
        assertEquals(Math.round(4 * MIN * 0.8), DiaperCheckPlan.waitMs(S, MoodTier.STRICT, 0.8));
        assertEquals(Math.round(4 * MIN * 1.2), DiaperCheckPlan.waitMs(S, MoodTier.STRICT, 1.2));
    }

    @Test
    public void jitterIsDeterministicForASeedAndDiffersBetweenSeeds() {
        Random a = new Random(42), b = new Random(42), c = new Random(43);
        for (int i = 0; i < 20; i++) assertEquals(DiaperCheckPlan.jitter(a), DiaperCheckPlan.jitter(b));
        assertNotEquals(DiaperCheckPlan.jitter(new Random(42)), DiaperCheckPlan.jitter(c));
        // a hundred Nannies, a hundred waits: not all the same
        Set<Long> waits = new java.util.HashSet<>();
        for (int i = 0; i < 100; i++) waits.add(DiaperCheckPlan.waitMs(S, MoodTier.CARING, DiaperCheckPlan.jitter(new Random(i))));
        assertTrue(waits.size() > 50);
    }

    @Test
    public void aReasonBringsTheCheckForwardToTheMinimumGap() {
        for (Reason r : new Reason[] {Reason.POTTY_TALK, Reason.REFUSED_POTTY, Reason.SUSPECTS_CHANGE}) {
            Set<Reason> reasons = EnumSet.of(r);
            assertEquals(Verdict.TOO_SOON, DiaperCheckPlan.decide(S, in(MoodTier.SWEET, 89_999, 1.0, reasons)), r.name());
            assertEquals(Verdict.DUE, DiaperCheckPlan.decide(S, in(MoodTier.SWEET, 90_000, 1.0, reasons)), r.name());
        }
        // the same moment without a reason is not due
        assertEquals(Verdict.NOT_DUE, decide(MoodTier.SWEET, 90_000));
    }

    @Test
    public void aLaxativeOrAPunishmentHalvesTheWait() {
        for (Reason r : new Reason[] {Reason.LAXATIVE, Reason.PUNISHMENT}) {
            Set<Reason> reasons = EnumSet.of(r);
            assertEquals(Verdict.NOT_DUE, DiaperCheckPlan.decide(S, in(MoodTier.SWEET, 3 * MIN - 1, 1.0, reasons)));
            assertEquals(Verdict.DUE, DiaperCheckPlan.decide(S, in(MoodTier.SWEET, 3 * MIN, 1.0, reasons)));
        }
        // never below the minimum gap, however short the wait
        DiaperCheckPlan.Settings tiny = DiaperCheckPlan.Settings.fromMinutes(1, 1, 1, 1, 90);
        assertEquals(90_000L, DiaperCheckPlan.waitMs(tiny, MoodTier.WARDEN, 0.8, EnumSet.of(Reason.PUNISHMENT)));
    }

    @Test
    public void notTwiceWithinTheMinimumGap() {
        assertEquals(Verdict.TOO_SOON, decide(MoodTier.WARDEN, 0));
        assertEquals(Verdict.TOO_SOON, decide(MoodTier.WARDEN, 89_999));
        // even a wait shorter than the gap cannot fire inside it
        DiaperCheckPlan.Settings tiny = DiaperCheckPlan.Settings.fromMinutes(1, 1, 1, 1, 90);
        assertEquals(Verdict.TOO_SOON, DiaperCheckPlan.decide(tiny, in(MoodTier.WARDEN, 60_000, 0.8, EnumSet.noneOf(Reason.class))));
        assertEquals(Verdict.DUE, DiaperCheckPlan.decide(tiny, in(MoodTier.WARDEN, 90_000, 0.8, EnumSet.noneOf(Reason.class))));
    }

    @Test
    public void aLittleWhoAsksIsCheckedAtOnceBarAFewSeconds() {
        Set<Reason> asked = EnumSet.of(Reason.ASKED);
        assertEquals(Verdict.TOO_SOON, DiaperCheckPlan.decide(S, in(MoodTier.WARDEN, 14_999, 1.0, asked)));
        assertEquals(Verdict.DUE_ASKED, DiaperCheckPlan.decide(S, in(MoodTier.WARDEN, 15_000, 1.0, asked)));
        assertEquals(Verdict.DUE_ASKED, DiaperCheckPlan.decide(S, in(MoodTier.SWEET, 20_000, 1.0, asked)));
        assertTrue(Verdict.DUE_ASKED.check());
        assertFalse(Verdict.TOO_SOON.check());
    }

    @Test
    public void aSleepingLittleIsOnlyCheckedWhenOverdueByTwice() {
        Set<Reason> none = EnumSet.noneOf(Reason.class);
        DiaperCheckPlan.Input asleepNormal = new DiaperCheckPlan.Input(true, true, false, true, 5 * MIN, MoodTier.CARING, 1.0, none);
        assertEquals(Verdict.ASLEEP, DiaperCheckPlan.decide(S, asleepNormal));
        DiaperCheckPlan.Input almost = new DiaperCheckPlan.Input(true, true, false, true, 10 * MIN - 1, MoodTier.CARING, 1.0, none);
        assertEquals(Verdict.ASLEEP, DiaperCheckPlan.decide(S, almost));
        DiaperCheckPlan.Input overdue = new DiaperCheckPlan.Input(true, true, false, true, 10 * MIN, MoodTier.CARING, 1.0, none);
        assertEquals(Verdict.DUE, DiaperCheckPlan.decide(S, overdue));
        // a reason does not wake them either
        DiaperCheckPlan.Input reasoned = new DiaperCheckPlan.Input(true, true, false, true, 2 * MIN, MoodTier.CARING, 1.0, EnumSet.of(Reason.POTTY_TALK));
        assertEquals(Verdict.ASLEEP, DiaperCheckPlan.decide(S, reasoned));
        assertTrue(DiaperCheckPlan.overdueDouble(S, MoodTier.CARING, 1.0, 10 * MIN));
        assertFalse(DiaperCheckPlan.overdueDouble(S, MoodTier.CARING, 1.0, 10 * MIN - 1));
    }

    @Test
    public void toggleOffReachAndBusyBlockEverything() {
        Set<Reason> asked = EnumSet.of(Reason.ASKED, Reason.PUNISHMENT);
        assertEquals(Verdict.OFF, DiaperCheckPlan.decide(S,
                new DiaperCheckPlan.Input(false, true, false, false, 99 * MIN, MoodTier.WARDEN, 1.0, asked)));
        assertEquals(Verdict.OUT_OF_REACH, DiaperCheckPlan.decide(S,
                new DiaperCheckPlan.Input(true, false, false, false, 99 * MIN, MoodTier.WARDEN, 1.0, asked)));
        assertEquals(Verdict.BUSY, DiaperCheckPlan.decide(S,
                new DiaperCheckPlan.Input(true, true, true, false, 99 * MIN, MoodTier.WARDEN, 1.0, asked)));
        assertEquals(Verdict.OFF, DiaperCheckPlan.decide(S,
                new DiaperCheckPlan.Input(false, false, true, true, 0, null, 1.0, null)));
    }

    @Test
    public void primaryReasonFollowsTheOrderOfTheEnum() {
        assertNull(DiaperCheckPlan.primary(null));
        assertNull(DiaperCheckPlan.primary(EnumSet.noneOf(Reason.class)));
        assertEquals(Reason.ASKED, DiaperCheckPlan.primary(EnumSet.of(Reason.PUNISHMENT, Reason.ASKED)));
        assertEquals(Reason.LAXATIVE, DiaperCheckPlan.primary(EnumSet.of(Reason.PUNISHMENT, Reason.LAXATIVE)));
    }

    @Test
    public void aChangeIsHeldBackUntilSheHasLookedExceptWhatSheNoticesAnyway() {
        // enabled, due, not yet looked, nothing obvious, not overdue: she waits for the check
        assertTrue(DiaperCheckPlan.holdChangeForCheck(true, true, false, false, false, false, false));
        // toggle off: she just knows
        assertFalse(DiaperCheckPlan.holdChangeForCheck(false, true, false, false, false, false, false));
        // nothing due, or she has looked and found it
        assertFalse(DiaperCheckPlan.holdChangeForCheck(true, false, false, false, false, false, false));
        assertFalse(DiaperCheckPlan.holdChangeForCheck(true, true, true, false, false, false, false));
        // leaking, stuck, a formed rash: she notices without looking
        assertFalse(DiaperCheckPlan.holdChangeForCheck(true, true, false, true, false, false, false));
        assertFalse(DiaperCheckPlan.holdChangeForCheck(true, true, false, false, true, false, false));
        assertFalse(DiaperCheckPlan.holdChangeForCheck(true, true, false, false, false, true, false));
        // the check is overdue by twice the wait: she is never left holding off for ever
        assertFalse(DiaperCheckPlan.holdChangeForCheck(true, true, false, false, false, false, true));
    }
}
