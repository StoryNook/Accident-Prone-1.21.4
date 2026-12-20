package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.CareAnswer.Decision;
import com.storynook.nanny.CareAnswer.Inputs;
import com.storynook.nanny.CareAnswer.Reason;
import com.storynook.nanny.CareRequest.Kind;
import com.storynook.nanny.NannyData.MoodTier;

class CareAnswerTest {

    private static CareAnswer.Answer a(Kind k, MoodTier t, int score, boolean rude, boolean can, boolean busy, boolean needy) {
        return CareAnswer.decide(new Inputs(k, t, score, rude, can, busy, needy));
    }

    @Test void politeRequestIsGivenInEveryMood() {
        for (MoodTier t : new MoodTier[]{MoodTier.SWEET, MoodTier.CARING, MoodTier.STRICT, MoodTier.WARDEN, MoodTier.CUSTOM, null}) {
            CareAnswer.Answer r = a(Kind.DRINK, t, 5, false, true, false, false);
            assertEquals(Decision.GIVE, r.decision(), String.valueOf(t));
            assertFalse(r.reminder());
        }
    }

    @Test void rudeRequestStrictAndWardenRefuseAskProperly() {
        for (MoodTier t : new MoodTier[]{MoodTier.STRICT, MoodTier.WARDEN}) {
            CareAnswer.Answer r = a(Kind.FOOD, t, 50, true, true, false, true);
            assertEquals(Decision.REFUSE, r.decision());
            assertEquals(Reason.ASK_PROPERLY, r.reason());
            assertFalse(r.startsTask());
        }
    }

    @Test void rudeRequestSweetAndCaringGiveWithAReminder() {
        for (MoodTier t : new MoodTier[]{MoodTier.SWEET, MoodTier.CARING, MoodTier.CUSTOM}) {
            CareAnswer.Answer r = a(Kind.DRINK, t, 0, true, true, false, false);
            assertEquals(Decision.GIVE, r.decision());
            assertTrue(r.reminder());
            assertTrue(CareAnswer.promptLine(Kind.DRINK, r).contains("ask nicely"));
        }
    }

    @Test void recordRuleMatchesTheWrittenTiers() {
        assertEquals(Decision.GIVE, a(Kind.DRINK, MoodTier.STRICT, -10, false, true, false, false).decision());
        assertEquals(Reason.RECORD, a(Kind.DRINK, MoodTier.STRICT, -11, false, true, false, false).reason());
        assertEquals(Decision.GIVE, a(Kind.FOOD, MoodTier.WARDEN, 0, false, true, false, false).decision());
        assertEquals(Decision.REFUSE, a(Kind.FOOD, MoodTier.WARDEN, -1, false, true, false, false).decision());
        assertEquals(Decision.GIVE, a(Kind.FOOD, MoodTier.CARING, -100, false, true, false, false).decision());
    }

    @Test void aNeedyLittleIsAlwaysGivenWhenPolite() {
        assertEquals(Decision.GIVE, a(Kind.DRINK, MoodTier.WARDEN, -50, false, true, false, true).decision());
    }

    @Test void noSuppliesIsAnHonestRefusal() {
        CareAnswer.Answer r = a(Kind.DRINK, MoodTier.SWEET, 50, false, false, false, true);
        assertEquals(Decision.REFUSE, r.decision());
        assertEquals(Reason.OUT_OF_SUPPLIES, r.reason());
        assertTrue(CareAnswer.promptLine(Kind.DRINK, r).contains("do not promise"));
    }

    @Test void busyGivesLaterAndStillStartsTheTask() {
        CareAnswer.Answer r = a(Kind.DRINK, MoodTier.CARING, 0, false, true, true, false);
        assertEquals(Decision.GIVE_LATER, r.decision());
        assertTrue(r.startsTask());
    }

    @Test void changeAndNothingGetNoAnswer() {
        assertNull(a(Kind.CHANGE, MoodTier.CARING, 0, false, true, false, false));
        assertNull(CareAnswer.decide(null));
        assertEquals("", CareAnswer.promptLine(Kind.DRINK, null));
    }

    @Test void promptLineSaysTheDecision() {
        assertEquals("You have decided: yes, you are giving them a drink now. Say so in your own words.",
                CareAnswer.promptLine(Kind.DRINK, a(Kind.DRINK, MoodTier.SWEET, 0, false, true, false, false)));
        assertTrue(CareAnswer.promptLine(Kind.FOOD, a(Kind.FOOD, MoodTier.WARDEN, 0, true, true, false, false))
                .contains("ask properly"));
    }
}
