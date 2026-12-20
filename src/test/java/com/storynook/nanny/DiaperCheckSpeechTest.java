package com.storynook.nanny;

import static com.storynook.nanny.DiaperCheckResult.Result.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DiaperCheckSpeechTest {
    private static final long MIN = 60_000L;

    @Test
    void sameResultWithinTenMinutesIsSilent() {
        DiaperCheckSpeech s = new DiaperCheckSpeech();
        assertTrue(s.claim("n:l", MESSY, 0, false));
        assertFalse(s.claim("n:l", MESSY, 2 * MIN, false));
        assertFalse(s.claim("n:l", MESSY, 4 * MIN, false));
    }

    @Test
    void speaksAgainAfterTenMinutes() {
        DiaperCheckSpeech s = new DiaperCheckSpeech();
        assertTrue(s.claim("n:l", MESSY, 0, false));
        assertFalse(s.claim("n:l", MESSY, 9 * MIN, false));
        assertTrue(s.claim("n:l", MESSY, 10 * MIN, false));
    }

    @Test
    void worseResultAndAskedChecksAlwaysSpeak() {
        DiaperCheckSpeech s = new DiaperCheckSpeech();
        assertTrue(s.claim("n:l", WET_LITTLE, 0, false));
        assertTrue(s.claim("n:l", MESSY, MIN, false));
        assertTrue(s.claim("n:l", LEAKING, 2 * MIN, false));
        assertFalse(s.claim("n:l", LEAKING, 3 * MIN, false));
        assertTrue(s.claim("n:l", LEAKING, 4 * MIN, true));
    }

    @Test
    void littlesAreIndependentAndCleanResultsAreSaidToo() {
        DiaperCheckSpeech s = new DiaperCheckSpeech();
        assertTrue(s.claim("n:a", MESSY, 0, false));
        assertTrue(s.claim("n:b", MESSY, MIN, false));
        assertTrue(s.claim("n:a", DRY, 2 * MIN, false));   // changed since: a different result
    }

    @Test
    void rankOrder() {
        assertTrue(DiaperCheckSpeech.rank(DRY) < DiaperCheckSpeech.rank(WET_LITTLE));
        assertTrue(DiaperCheckSpeech.rank(WET_LITTLE) < DiaperCheckSpeech.rank(WET_LOT));
        assertTrue(DiaperCheckSpeech.rank(WET_LOT) < DiaperCheckSpeech.rank(MESSY));
        assertTrue(DiaperCheckSpeech.rank(MESSY) < DiaperCheckSpeech.rank(LEAKING));
    }
}
