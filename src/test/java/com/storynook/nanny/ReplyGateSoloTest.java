package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import com.storynook.nanny.ReplyGate.Input;
import com.storynook.nanny.ReplyGate.Reason;
import com.storynook.nanny.ReplyGate.Settings;
import org.junit.jupiter.api.Test;

class ReplyGateSoloTest {
    private static Input in(String msg, boolean ownerOrLittle, int replies, int nearby) {
        return new Input(msg, "Waterford", ownerOrLittle, false, 1, Long.MAX_VALUE, false, replies, nearby, 0.99);
    }

    @Test
    void aloneWithOnePersonEverythingIsForHer() {
        Settings s = Settings.defaults();
        assertTrue(s.soloReply);
        ReplyGate.Decision d = ReplyGate.decide(in("I would stick my tounge out at you if I could.", true, 0, 1), s);
        assertTrue(d.reply);
        assertEquals(Reason.SOLO, d.reason);
    }

    @Test
    void crowdsAndVisitorsKeepTheChanceRules() {
        Settings s = Settings.defaults();
        assertEquals(Reason.NOT_CHOSEN, ReplyGate.decide(in("nice weather", true, 0, 2), s).reason);
        assertEquals(Reason.NOT_CHOSEN, ReplyGate.decide(in("nice weather", false, 0, 1), s).reason);
    }

    @Test
    void theHourlyBudgetStillHolds() {
        Settings s = Settings.defaults();
        ReplyGate.Decision d = ReplyGate.decide(in("hmm", true, 6, 1), s);
        assertFalse(d.reply);
        assertEquals(Reason.OVER_BUDGET, d.reason);
    }

    @Test
    void canBeSwitchedOff() {
        Settings s = new Settings(true, 0.25, 0.10, 0.0, 6, 30, 45, 6, false);
        assertEquals(Reason.NOT_CHOSEN, ReplyGate.decide(in("hmm", true, 0, 1), s).reason);
    }
}
