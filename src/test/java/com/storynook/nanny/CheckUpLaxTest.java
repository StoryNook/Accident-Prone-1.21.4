package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.CheckUp.Cause;
import com.storynook.nanny.CheckUp.Decision;
import com.storynook.nanny.CheckUp.Finding;
import com.storynook.nanny.CheckUp.Inputs;
import com.storynook.nanny.CheckUp.Lax;
import com.storynook.nanny.CheckUp.Remedy;
import com.storynook.nanny.NannyData.MoodTier;

public class CheckUpLaxTest {

    /** Everything else holds; only the laxative is given. */
    private static Inputs with(MoodTier t, Cause c, Lax lax) {
        return new Inputs(t, c, 2, 2, false, false, false, true, false, false,
                false, true, true, false, true, false, true, false, true, false, true, lax);
    }

    private static final Lax GONE_EARLY_CAN_REDOSE = new Lax(true, false, true, true);

    @Test
    public void aWorkingLaxativeIsNothingToReport() {
        assertFalse(CheckUp.decide(with(MoodTier.STRICT, Cause.LITTLE, new Lax(true, true, false, true))).found());
        assertFalse(CheckUp.decide(with(MoodTier.STRICT, Cause.LITTLE, Lax.NONE)).found());
    }

    @Test
    public void anEffectThatEndedWhenDueIsNotAFinding() {
        // expected but not running and not early = it ran its course
        assertFalse(CheckUp.decide(with(MoodTier.WARDEN, Cause.LITTLE, new Lax(true, false, false, false))).found());
    }

    @Test
    public void goneEarlyByTheLittlesDoingIsScoredAndDosedAgain() {
        Decision d = CheckUp.decide(with(MoodTier.STRICT, Cause.LITTLE, GONE_EARLY_CAN_REDOSE));
        assertEquals(Finding.LAXATIVE_GONE, d.finding());
        assertEquals(Remedy.REDOSE_LAXATIVE, d.remedy());
        assertTrue(d.scored());
        assertFalse(d.speak(), "a re-dose is not announced");
        String log = CheckUp.logLine("Sammy", d);
        assertNotNull(log);
        assertTrue(log.startsWith("[CheckUp] Sammy: LAXATIVE_GONE"), log);
        assertTrue(log.contains("REDOSE_LAXATIVE"), log);
    }

    @Test
    public void withoutRoomOrLeaveTheRecordIsJustDropped() {
        Decision d = CheckUp.decide(with(MoodTier.STRICT, Cause.LITTLE, new Lax(true, false, true, false)));
        assertEquals(Finding.LAXATIVE_GONE, d.finding());
        assertEquals(Remedy.DROP_RECORD, d.remedy(), "mood, gap or cap say no");
        assertTrue(d.scored(), "still the little's doing");
    }

    @Test
    public void aRestartADeathOrACaregiverIsNeverBlamedOrDosedAgain() {
        for (Cause c : new Cause[]{Cause.JUST_LOGGED_IN, Cause.DIED, Cause.SOMEBODY_ELSE}) {
            Decision d = CheckUp.decide(with(MoodTier.WARDEN, c, GONE_EARLY_CAN_REDOSE));
            assertEquals(Finding.LAXATIVE_GONE, d.finding(), c.name());
            assertEquals(Remedy.DROP_RECORD, d.remedy(), c.name());
            assertFalse(d.scored(), c.name());
        }
    }

    @Test
    public void herOwnActionMeansLookAgainLater() {
        assertFalse(CheckUp.decide(with(MoodTier.STRICT, Cause.HER_OWN_ACTION, GONE_EARLY_CAN_REDOSE)).found());
    }

    @Test
    public void aSweetNannyScoresNothing() {
        Decision d = CheckUp.decide(with(MoodTier.SWEET, Cause.LITTLE, GONE_EARLY_CAN_REDOSE));
        assertEquals(Finding.LAXATIVE_GONE, d.finding());
        assertFalse(d.scored());
    }

    @Test
    public void theOlderFindingsComeFirst() {
        Inputs noGear = new Inputs(MoodTier.STRICT, Cause.LITTLE, 2, 2, false, false, false, true, false, false,
                false, true, true, true, false, false, true, false, true, false, true, GONE_EARLY_CAN_REDOSE);
        assertEquals(Finding.PUNISHMENT_GEAR_MISSING, CheckUp.decide(noGear).finding());
        assertNull(CheckUp.logLine("x", CheckUp.Decision.ALL_WELL));
    }
}
