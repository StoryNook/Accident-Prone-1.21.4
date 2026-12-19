package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.HyperMessWait.State;

public class HyperMessWaitTest {

    @Test
    public void onlyAStrictOrWardenNannyWithTheSaggingDiaperOn() {
        assertEquals(State.NONE, HyperMessWait.decide(false, true, false, 0, true, 150, 90_000));
        assertEquals(State.NONE, HyperMessWait.decide(true, false, true, 0, true, 400, 90_000));
    }

    @Test
    public void aLaxativeAtWorkIsLeftToFillTheDiaper() {
        assertEquals(State.BUILDING, HyperMessWait.decide(true, true, false, 0, true, 60, 90_000));
        assertEquals(State.NONE, HyperMessWait.decide(true, true, false, 0, true, 0, 90_000), "nothing in it yet");
        assertEquals(State.NONE, HyperMessWait.decide(true, true, false, 0, false, 250, 90_000), "no laxative: ordinary rules");
    }

    @Test
    public void withoutAPunishmentAnOrdinaryMessIsChangedByTheUsualRules() {
        assertEquals(State.NONE, HyperMessWait.decide(true, true, false, 0, true, 60, 90_000, false), "no waiting for hyper mess");
        assertEquals(State.BUILDING, HyperMessWait.decide(true, true, false, 0, true, 60, 90_000, true));
        assertEquals(State.HELD, HyperMessWait.decide(true, true, true, 0, true, 300, 90_000, false), "already stuck: still held");
    }

    @Test
    public void stuckIsHeldForAWhileThenChanged() {
        assertEquals(State.HELD, HyperMessWait.decide(true, true, true, 0, false, 300, 90_000));
        assertEquals(State.HELD, HyperMessWait.decide(true, true, true, 89_999, false, 300, 90_000));
        assertEquals(State.RELEASE, HyperMessWait.decide(true, true, true, 90_000, false, 300, 90_000));
    }

    @Test
    public void noChangeUntilTheLaxativesHaveWornOff() {
        assertEquals(State.HELD, HyperMessWait.decide(true, true, true, 600_000, true, 900, 90_000));
        assertEquals(State.RELEASE, HyperMessWait.decide(true, true, true, 600_000, false, 900, 90_000));
    }

    @Test
    public void aBratEarnsAnotherDoseButNotEndlessly() {
        org.junit.jupiter.api.Assertions.assertTrue(HyperMessWait.earnsDose(-50, -58, 0, Long.MAX_VALUE));
        org.junit.jupiter.api.Assertions.assertFalse(HyperMessWait.earnsDose(-50, -57, 0, Long.MAX_VALUE), "not enough of a drop");
        org.junit.jupiter.api.Assertions.assertFalse(HyperMessWait.earnsDose(-50, -70, HyperMessWait.MAX_EXTRA_DOSES, Long.MAX_VALUE));
        org.junit.jupiter.api.Assertions.assertFalse(HyperMessWait.earnsDose(-50, -70, 1, 30_000), "too soon after the last one");
    }
}
