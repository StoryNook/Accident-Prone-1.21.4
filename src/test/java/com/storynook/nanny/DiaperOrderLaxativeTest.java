package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.NannyData.MoodTier;
import org.junit.jupiter.api.Test;

/** Whether she doses a little who held it after she told them to use their diaper (pure decision). */
public class DiaperOrderLaxativeTest {

    private static DiaperOrderLaxative.Verdict d(MoodTier t, int scold) {
        return DiaperOrderLaxative.decide(t, scold, true, true, true, null);
    }

    @Test
    void wardenDosesAtTheFirstScolding() {
        assertTrue(d(MoodTier.WARDEN, 1).dose());
        assertTrue(d(MoodTier.WARDEN, 2).dose());
    }

    @Test
    void strictAndCaringDoseAtTheSecond() {
        for (MoodTier t : new MoodTier[] {MoodTier.STRICT, MoodTier.CARING}) {
            assertFalse(d(t, 1).dose(), t.name());
            assertTrue(d(t, 2).dose(), t.name());
        }
    }

    @Test
    void sweetNeverDoses() {
        assertFalse(d(MoodTier.SWEET, 1).dose());
        assertFalse(d(MoodTier.SWEET, 2).dose());
        assertFalse(d(MoodTier.SWEET, 5).dose());
    }

    @Test
    void customGoesByHerTone() {
        assertEquals(MoodTier.STRICT, DiaperOrderLaxative.tone(MoodTier.CUSTOM, MoodTier.STRICT));
        assertEquals(MoodTier.CARING, DiaperOrderLaxative.tone(MoodTier.CUSTOM, null));
        assertEquals(MoodTier.WARDEN, DiaperOrderLaxative.tone(MoodTier.WARDEN, MoodTier.SWEET));
        assertTrue(DiaperOrderLaxative.decide(DiaperOrderLaxative.tone(MoodTier.CUSTOM, MoodTier.WARDEN), 1, true, true, true, null).dose());
        assertFalse(DiaperOrderLaxative.decide(DiaperOrderLaxative.tone(MoodTier.CUSTOM, MoodTier.SWEET), 2, true, true, true, null).dose());
    }

    @Test
    void switchOffMeansNoDose() {
        DiaperOrderLaxative.Verdict v = DiaperOrderLaxative.decide(MoodTier.WARDEN, 2, false, true, true, null);
        assertFalse(v.dose());
        assertTrue(v.why().contains("config"));
    }

    @Test
    void withoutTheCapabilityNoDose() {
        assertFalse(DiaperOrderLaxative.decide(MoodTier.WARDEN, 2, true, false, true, null).dose());
    }

    @Test
    void messingOffMeansNoDose() {
        assertFalse(DiaperOrderLaxative.decide(MoodTier.WARDEN, 2, true, true, false, null).dose());
    }

    @Test
    void aDoseThatIsNotPossibleNowIsNotGiven() {
        DiaperOrderLaxative.Verdict v = DiaperOrderLaxative.decide(MoodTier.STRICT, 2, true, true, true, "too soon after her last dose");
        assertFalse(v.dose());
        assertTrue(v.why().contains("too soon"));
        assertFalse(DiaperOrderLaxative.decide(MoodTier.WARDEN, 1, true, true, true, "already at her limit").dose());
    }

    @Test
    void factsNameTheOrderAndNeverBlameTheDiaper() {
        String coy = DiaperOrderLaxative.facts(UseDiaperOrder.Need.POOP, 4, false);
        assertTrue(coy.contains("4 minutes ago") && coy.contains("needed to poop") && coy.contains("Be coy"));
        assertTrue(coy.contains("Never blame them for wetting or messing"));
        String open = DiaperOrderLaxative.facts(UseDiaperOrder.Need.EITHER, 0, true);
        assertTrue(open.contains("You may say openly that it is a laxative") && open.contains("a short while ago"));
    }

    @Test
    void theHintAndTheScoreReasonAlreadyCoverTheHeldOrder() {
        // the scolding that leads to a dose records this reason; the dose adds no second penalty of its own
        assertEquals(UseDiaperOrder.SCORE_REASON, ScoreReasons.phraseFor("diaper_order_ignored", -3, null));
        String h = NannyChatEngine.eventHint(UseDiaperOrderWiring.CATEGORY_DOSED, MoodTier.WARDEN);
        assertTrue(h.contains("Never blame them for wetting or messing") && h.contains("One short sentence"));
    }
}
