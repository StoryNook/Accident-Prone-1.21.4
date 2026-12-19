package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

public class BedLinesTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    @Test
    public void oneBedtimeLinePerBedtimeEvenWhenTheCarryIsRetried() {
        BedLines b = new BedLines();
        assertTrue(b.sayPutDown(A, true, 0));
        assertFalse(b.sayPutDown(A, true, 30_000), "a regrab 30 s later says nothing");
        assertFalse(b.sayPutDown(A, true, BedLines.REPEAT_MS - 1));
        assertTrue(b.sayPutDown(A, true, BedLines.REPEAT_MS), "a real second bedtime later is fine");
    }

    @Test
    public void otherLittlesAreNotAffected() {
        BedLines b = new BedLines();
        assertTrue(b.sayPutDown(A, true, 0));
        assertTrue(b.sayPutDown(B, true, 1));
    }

    @Test
    public void noGoodMorningWhenTheNightWasSkippedSixSecondsLater() {
        BedLines b = new BedLines();
        b.putDown(A, 1_000);
        assertTrue(b.sayPutDown(A, true, 1_000));
        assertFalse(b.sayWake(A, true, 7_000), "the owner's case: bedtime, then good morning 6 s later");
        assertFalse(b.sayWake(A, true, 1_000 + BedLines.QUICK_NIGHT_MS - 1));
    }

    @Test
    public void aRealMorningGetsOneGoodMorning() {
        BedLines b = new BedLines();
        b.putDown(A, 0);
        assertTrue(b.sayWake(A, true, 600_000));
        assertFalse(b.sayWake(A, true, 601_000), "not twice");
    }

    @Test
    public void napAndNightLinesAreSeparateKinds() {
        BedLines b = new BedLines();
        assertTrue(b.sayPutDown(A, true, 0));
        assertTrue(b.sayPutDown(A, false, 10), "a nap line is a different kind from the bedtime line");
        assertFalse(b.sayPutDown(A, false, 20));
    }
}
