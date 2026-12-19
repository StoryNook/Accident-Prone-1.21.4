package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.ReplyGate.Decision;
import com.storynook.nanny.ReplyGate.Input;
import com.storynook.nanny.ReplyGate.Reason;
import com.storynook.nanny.ReplyGate.Settings;

/** The reply gate for her private Nanny chat room: a direct conversation, so she answers. */
class ReplyGateRoomTest {

    private static final Settings S = Settings.defaults();

    private static Input in(String msg, int replies, int nearby, boolean busy) {
        return new Input(msg, "Waterford", true, false, busy ? 50 : 0, Long.MAX_VALUE, false, replies, nearby, 0.99);
    }

    @Test
    void sheAnswersAnythingSaidInTheRoom() {
        // a statement, not addressed, a crowded area, a high roll: the normal gate would stay quiet
        Input quiet = in("i went to get some wood", 0, 5, true);
        assertFalse(ReplyGate.decide(quiet, S).reply);
        Decision d = ReplyGate.decideRoom(quiet, S);
        assertTrue(d.reply);
        assertEquals(Reason.ROOM, d.reason);
    }

    @Test
    void addressedStillCountsAsAddressed() {
        assertEquals(Reason.ADDRESSED, ReplyGate.decideRoom(in("hi Nanny", 0, 1, false), S).reason);
    }

    @Test
    void theSpamBudgetStillApplies() {
        Decision d = ReplyGate.decideRoom(in("what is that", S.maxRepliesPerMinute, 1, false), S);
        assertFalse(d.reply);
        assertEquals(Reason.OVER_BUDGET, d.reason);
    }

    @Test
    void gateSwitchedOffAnswersEverything() {
        Settings off = new Settings(false, 0.25, 0.10, 0.0, 6, 30, 45, 6);
        assertTrue(ReplyGate.decideRoom(in("hmm", 99, 9, true), off).reply);
    }
}
