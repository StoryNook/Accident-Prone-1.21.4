package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import com.storynook.nanny.NannyData.MoodTier;
import java.util.List;
import org.junit.jupiter.api.Test;

class PunishmentFactsTest {
    @Test
    void noReasonsMeansPoorBehaviourAndNoInventedDeed() {
        String s = PunishmentFacts.reasonsAndRule(List.of(), false);
        assertTrue(s.contains("poor for a while"));
        assertTrue(s.contains("never the reason"));
        assertFalse(s.contains("want them to use"));
    }

    @Test
    void realReasonsAreListedAndApprovalAdded() {
        String s = PunishmentFacts.reasonsAndRule(List.of("used the toilet after you said no (2 times)"), true);
        assertTrue(s.contains("used the toilet after you said no (2 times)"));
        assertTrue(s.contains("You want them to use their diaper"));
    }

    @Test
    void laxativeIsHerOwnActAndNeverBlamed() {
        String open = PunishmentFacts.forEvent("force_fed_lax", List.of(), true, true);
        assertTrue(open.contains("You gave them a laxative yourself"));
        assertTrue(open.contains("openly"));
        String coy = PunishmentFacts.forEvent("force_fed_lax", List.of(), true, false);
        assertTrue(coy.contains("coy"));
        assertTrue(coy.contains("never deny"));
        assertTrue(coy.contains("never blame"));
    }

    @Test
    void everyPunishmentEventSaysWhatSheDid() {
        for (String e : new String[]{"force_fed_lax", "crib_nap_punishment", "bound_in_diaper", "locking_pants_on", "leashed_ward",
                "hypnotized_ward", "change_delay_started", "toilet_blocked_punishment"}) {
            assertTrue(PunishmentFacts.isPunishmentEvent(e), e);
            assertTrue(PunishmentFacts.forEvent(e, List.of(), false, true).contains("yourself") || PunishmentFacts.forEvent(e, List.of(), false, true).contains("You "), e);
        }
        assertEquals("", PunishmentFacts.forEvent("diaper_check_dry", List.of(), false, true));
        assertFalse(PunishmentFacts.isPunishmentEvent(null));
    }

    @Test
    void approvalFollowsTheFlagOrAWardenVoice() {
        assertTrue(PunishmentFacts.approvesDiaperUse(true, MoodTier.CARING, null));
        assertTrue(PunishmentFacts.approvesDiaperUse(false, MoodTier.WARDEN, null));
        assertTrue(PunishmentFacts.approvesDiaperUse(false, MoodTier.CUSTOM, MoodTier.WARDEN));
        assertFalse(PunishmentFacts.approvesDiaperUse(false, MoodTier.STRICT, null));
        assertFalse(PunishmentFacts.approvesDiaperUse(false, MoodTier.CUSTOM, MoodTier.CARING));
    }

    @Test
    void laxCheckAngleOnlyWhenSoiled() {
        assertTrue(PunishmentFacts.laxCheckAngle(true).contains("expected"));
        assertEquals("", PunishmentFacts.laxCheckAngle(false));
    }
}
