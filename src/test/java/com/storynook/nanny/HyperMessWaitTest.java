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
    public void stuckIsHeldForAWhileThenChanged() {
        assertEquals(State.HELD, HyperMessWait.decide(true, true, true, 0, false, 300, 90_000));
        assertEquals(State.HELD, HyperMessWait.decide(true, true, true, 89_999, true, 300, 90_000));
        assertEquals(State.RELEASE, HyperMessWait.decide(true, true, true, 90_000, true, 300, 90_000));
    }
}
