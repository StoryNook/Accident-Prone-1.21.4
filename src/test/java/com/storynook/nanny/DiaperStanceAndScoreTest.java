package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.NannyData.MoodTier;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The single rule for "she wants and expects diaper use now", the stance lines, the score reasons and the plea veto. */
class DiaperStanceAndScoreTest {

    private static boolean ex(MoodTier m, Band b, boolean setting) {
        return PottyAnswer.expectsDiaperUse(m, b, setting, false, false, false, false);
    }

    @Test
    void sweetNeverExpectsItUnlessSomethingForcesIt() {
        for (Band b : Band.values()) {
            assertFalse(ex(MoodTier.SWEET, b, true), "sweet " + b);
            assertFalse(ex(MoodTier.SWEET, b, false), "sweet " + b);
        }
        assertTrue(PottyAnswer.expectsDiaperUse(MoodTier.SWEET, Band.NONE, false, false, false, false, true), "locking pants");
    }

    @Test
    void caringNeedsTheSettingAndTheWorstBands() {
        for (Band b : Band.values()) {
            boolean worst = b == Band.SEVERE || b == Band.FLOOR;
            assertEquals(worst, ex(MoodTier.CARING, b, true), "caring on " + b);
            assertFalse(ex(MoodTier.CARING, b, false), "caring off " + b);
            assertEquals(ex(MoodTier.CARING, b, true), ex(MoodTier.CUSTOM, b, true), "custom counts as caring");
        }
        assertFalse(ex(null, Band.NONE, true));
    }

    @Test
    void strictExpectsItInTheWorstBandsOrWithTheSettingBelowGoodStanding() {
        assertFalse(ex(MoodTier.STRICT, Band.NONE, false));
        assertFalse(ex(MoodTier.STRICT, Band.NONE, true));
        assertFalse(ex(MoodTier.STRICT, Band.WARN, false));
        assertFalse(ex(MoodTier.STRICT, Band.SERIOUS, false));
        assertTrue(ex(MoodTier.STRICT, Band.WARN, true));
        assertTrue(ex(MoodTier.STRICT, Band.SEVERE, false));
        assertTrue(ex(MoodTier.STRICT, Band.FLOOR, false));
    }

    @Test
    void wardenExpectsItWithTheSettingOrAnyBandBelowGoodStanding() {
        assertFalse(ex(MoodTier.WARDEN, Band.NONE, false));
        assertTrue(ex(MoodTier.WARDEN, Band.NONE, true));
        assertTrue(ex(MoodTier.WARDEN, Band.WARN, false));
        assertTrue(ex(MoodTier.WARDEN, Band.FLOOR, false));
    }

    @Test
    void anOrderAPunishmentOrALockAlwaysMeansIt() {
        assertTrue(PottyAnswer.expectsDiaperUse(MoodTier.SWEET, Band.NONE, false, true, false, false, false));
        assertTrue(PottyAnswer.expectsDiaperUse(MoodTier.CARING, Band.NONE, false, false, true, false, false));
        assertTrue(PottyAnswer.expectsDiaperUse(MoodTier.STRICT, Band.NONE, false, false, false, true, false));
    }

    @Test
    void stanceLinesDiffer() {
        assertTrue(PunishmentFacts.stance(true).contains("never speak of it as something to prevent"));
        assertTrue(PunishmentFacts.stance(false).contains("never say you want them to"));
        assertTrue(PunishmentFacts.stance(false).contains("Never scold an accident"));
    }

    @Test
    void hintsAboutCleanAndDryFollowTheStance() {
        NannyChatEngine.HintContext yes = new NannyChatEngine.HintContext(false, false, true);
        NannyChatEngine.HintContext no = new NannyChatEngine.HintContext(false, false, false);
        for (String cat : new String[]{"changed_ward", "equipped_diaper", "diaper_check_dry"}) {
            assertTrue(NannyChatEngine.eventHint(cat, MoodTier.CARING, yes).contains("Never tell them to keep it clean or dry"), cat);
            String h = NannyChatEngine.eventHint(cat, MoodTier.CARING, no);
            assertFalse(h.contains("Never tell them to keep it clean or dry"), cat);
            assertTrue(h.contains("Do not nag"), cat);
        }
    }

    @Test
    void theIgnoredOrderHintBlamesOnlyNotListening() {
        String h = NannyChatEngine.eventHint("diaper_order_ignored", MoodTier.WARDEN);
        assertTrue(h.contains("not listening") && h.contains("Never blame them for wetting or messing"));
    }

    @Test
    void driestAngleIsOutWhileALaxativeWorksOrAnOrderStands() {
        String drily = "Note, drily, that they did not even try to stop it.";
        assertTrue(List.of(NannyChatEngine.accidentAngles(false, false)).contains(drily));
        assertFalse(List.of(NannyChatEngine.accidentAngles(true, false)).contains(drily));
        assertFalse(List.of(NannyChatEngine.accidentAngles(true, true)).contains(drily));
        assertFalse(List.of(NannyChatEngine.accidentAngles(false, true)).contains(drily));
        String[] order = NannyChatEngine.accidentAngles(false, true);
        assertTrue(order[0].contains("exactly as you told them"));
    }

    // ---- score reasons ----

    @Test
    void aMinusOneFromTheModelRecordsNoReason() {
        ScoreReasons r = new ScoreReasons();
        UUID u = UUID.randomUUID();
        r.addSignal(u, 0, "ai_judgment", -1, "I would rather use the potty");
        assertEquals(List.of(), r.recent(u, 1000));
    }

    @Test
    void aWorseJudgmentRecordsWhatTheyActuallySaid() {
        ScoreReasons r = new ScoreReasons();
        UUID u = UUID.randomUUID();
        r.addSignal(u, 0, "ai_judgment", -2, "no   I won't\ndo it");
        assertEquals(List.of("said \"no I won't do it\""), r.recent(u, 1000));
    }

    @Test
    void aLongQuoteIsShortened() {
        String said = "x".repeat(200);
        String p = ScoreReasons.phraseFor("ai_judgment", -3, said);
        assertTrue(p.startsWith("said \"") && p.endsWith("...\""));
        assertEquals(6 + ScoreReasons.SAID_MAX + 1, p.length());
        assertEquals("talked back to you", ScoreReasons.phraseFor("ai_judgment", -3, null));
        assertNull(ScoreReasons.phraseFor("ai_judgment", -1, "anything"));
    }

    @Test
    void theOtherSignalsKeepTheirPhrases() {
        assertEquals("used rude or naughty words", ScoreReasons.phraseFor("chat_naughty", -3, "hi"));
        assertEquals(UseDiaperOrder.SCORE_REASON, ScoreReasons.phraseFor("diaper_order_ignored", -3, null));
        assertEquals("used the toilet after you said no", ScoreReasons.phraseFor("potty_disobeyed", -8, null));
    }

    // ---- plea veto ----

    @Test
    void pleasAndQuestionsAreRecognised() {
        assertTrue(AiScoreJudge.isPlea("I would rather use the potty"));
        assertTrue(AiScoreJudge.isPlea("I am trying!"));
        assertTrue(AiScoreJudge.isPlea("Why can't I go?"));
        assertTrue(AiScoreJudge.isPlea("please let me out"));
        assertFalse(AiScoreJudge.isPlea("no, I won't"));
        assertFalse(AiScoreJudge.isPlea(null));
    }

    @Test
    void aPleaNeverCostsPointsUnlessItIsAlsoRude() {
        assertEquals(0, AiScoreJudge.judge(-1, 2, 6, null, false, false, false, false, true));
        assertEquals(0, AiScoreJudge.judge(-2, 2, 6, null, false, false, false, false, true));
        assertEquals(-4, AiScoreJudge.judge(-4, 2, 6, null, false, false, false, true, true));
        assertEquals(-2, AiScoreJudge.judge(-5, 2, 6, null, false, false, false, false, false));
        assertEquals(1, AiScoreJudge.judge(1, 2, 6, null, false, false, false, false, true));
    }
}
