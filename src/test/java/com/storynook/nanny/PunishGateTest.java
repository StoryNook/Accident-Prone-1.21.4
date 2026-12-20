package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class PunishGateTest {
    private static final List<String> RUDE = List.of("shut up", "i hate you");

    @Test void eventReactionNeverPunishes() {
        assertFalse(PunishGate.decide(false, false, -5).allowed());
        assertFalse(PunishGate.decide(false, true, -5).allowed());
    }

    @Test void harmlessLineDropsTheTag() {
        assertFalse(PunishGate.decide(true, false, -1).allowed());
        assertFalse(PunishGate.decide(true, false, 0).allowed());
        assertFalse(PunishGate.decide(true, false, null).allowed());
        assertTrue(PunishGate.decide(true, false, -1).why().contains("harmless"));
    }

    @Test void rudeLineAllowsIt() {
        assertTrue(PunishGate.decide(true, true, null).allowed());
        assertTrue(PunishGate.decide(true, true, 0).allowed());
    }

    @Test void lowScoreAllowsIt() {
        assertTrue(PunishGate.decide(true, false, -2).allowed());
        assertTrue(PunishGate.decide(true, false, -6).allowed());
    }

    @Test void laxativeQuestionIsDropped() {
        // "Ugh! did you give me a laxative?" with <SCORE:-1><PUNISH:laxative>
        String msg = "Ugh! did you give me a laxative?";
        int judged = AiScoreJudge.judge(-1, 2, 6, null, false, false, false,
                AiScoreJudge.isRude(msg, RUDE), AiScoreJudge.isPlea(msg));
        assertEquals(0, judged);
        assertFalse(PunishGate.decide(true, AiScoreJudge.isRude(msg, RUDE), judged).allowed());
    }

    @Test void vetoedPleaCannotCarryAPunishmentEvenAtMinusFive() {
        String msg = "can i please go to the potty?";
        int judged = AiScoreJudge.judge(-5, 2, 6, null, false, false, false, false, AiScoreJudge.isPlea(msg));
        assertEquals(0, judged);
        assertFalse(PunishGate.decide(true, false, judged).allowed());
    }

    @Test void plainStatementAtMinusTwoIsBelievedOnlyAtMinusTwo() {
        int judged = AiScoreJudge.judge(-2, 2, 6, null, false, false, false, false, false);
        assertTrue(PunishGate.decide(true, false, judged).allowed());
    }

    @Test void lowest() {
        assertNull(PunishGate.lowest(null));
        assertNull(PunishGate.lowest(List.of()));
        assertEquals(-3, PunishGate.lowest(Arrays.asList(0, -3, 1)));
    }
}
