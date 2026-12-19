package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class AiScoreJudgeTest {
    private static int j(int raw, String ev, boolean punished, boolean need, boolean answer, boolean rude) {
        return AiScoreJudge.judge(raw, 2, 6, ev, punished, need, answer, rude);
    }

    @Test
    void ordinaryProtestIsClampedToTwo() {
        assertEquals(-2, j(-5, null, false, false, false, false));
        assertEquals(-2, j(-15, null, false, false, false, false));
        assertEquals(-1, j(-1, null, false, false, false, false));
    }

    @Test
    void rudeMessageMayCostUpToSixAndNoMore() {
        assertEquals(-5, j(-5, null, false, false, false, true));
        assertEquals(-6, j(-10, null, false, false, false, true));
        assertEquals(-6, j(-15, null, false, false, false, true));
    }

    @Test
    void aNeedOrAnAnswerNeverCosts() {
        assertEquals(0, j(-5, null, false, true, false, false));
        assertEquals(0, j(-3, null, false, false, true, false));
    }

    @Test
    void aNeedWithAnInsultStillCosts() {
        assertEquals(-6, j(-8, null, false, true, false, true));
        assertEquals(-4, j(-4, null, false, false, true, true));
    }

    @Test
    void praiseIsCappedAtTwoAndKeepsItsSign() {
        assertEquals(2, j(8, null, false, false, false, false));
        assertEquals(1, j(1, null, false, false, false, false));
        assertEquals(0, j(0, null, false, false, false, false));
    }

    @Test
    void herOwnEventRemarksNeverCost() {
        assertEquals(0, j(-3, "toilet_false_alarm", false, false, false, false));
        assertEquals(2, j(5, "toilet_success", false, false, false, false));
    }

    @Test
    void accidentsAndBedwettingAreTreatedAlike() {
        assertEquals(0, j(-3, "accident_reaction", true, false, false, false));
        assertEquals(0, j(-3, "accident_reaction_encouraging", true, false, false, false));
        assertEquals(0, j(-3, "bedwetting_reaction", true, false, false, false));
        assertEquals(0, j(-3, "bedwetting_reaction_encouraging", true, false, false, false));
        // asleep: never negative even outside a punishment
        assertEquals(0, j(-3, "bedwetting_reaction", false, false, false, false));
        assertEquals(-2, j(-5, "accident_reaction", false, false, false, false));
    }

    @Test
    void eventCategoryIsReadFromThePrompt() {
        assertEquals("bedwetting_reaction_encouraging",
                AiScoreJudge.eventCategory("*event: bedwetting_reaction_encouraging — react briefly in character*"));
        assertEquals("accident_reaction", AiScoreJudge.eventCategory("*event: accident_reaction"));
        assertNull(AiScoreJudge.eventCategory("I need to pee again"));
        assertNull(AiScoreJudge.eventCategory(null));
        assertTrue(AiScoreJudge.isAccidentCategory("bedwetting_reaction"));
        assertFalse(AiScoreJudge.isAccidentCategory("toilet_success"));
    }

    @Test
    void rudenessUsesTheWordList() {
        List<String> words = List.of("shut up", "i hate you", "stupid");
        assertTrue(AiScoreJudge.isRude("Shut up, Nanny!", words));
        assertTrue(AiScoreJudge.isRude("I hate you", words));
        assertFalse(AiScoreJudge.isRude("Hey! why'd you put me in a thick diaper!?", words));
        assertFalse(AiScoreJudge.isRude("I need to pee again", words));
        assertFalse(AiScoreJudge.isRude(null, words));
    }
}
