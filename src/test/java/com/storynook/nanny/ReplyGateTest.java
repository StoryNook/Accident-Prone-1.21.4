package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.ReplyGate.Decision;
import com.storynook.nanny.ReplyGate.Input;
import com.storynook.nanny.ReplyGate.Reason;
import com.storynook.nanny.ReplyGate.Settings;

class ReplyGateTest {

    private static final Settings S = Settings.defaults();

    /** Quiet baseline: nothing special, a statement, roll high so chance never wins. */
    private static Input in(String msg, boolean ownerOrLittle, boolean global, int heard,
                            long msSince, boolean someoneElse, int replies, int nearby,
                            double roll) {
        return new Input(msg, "Waterford", ownerOrLittle, global, heard, msSince,
                someoneElse, replies, nearby, roll);
    }

    private static Input plain(String msg, boolean ownerOrLittle, double roll) {
        return in(msg, ownerOrLittle, false, 1, Long.MAX_VALUE, false, 0, 2, roll);
    }

    @Test
    void defaultsMatchBrief() {
        assertTrue(S.enabled);
        assertEquals(0.25, S.ambientChance);
        assertEquals(0.10, S.visitorChance);
        assertEquals(0.0, S.globalChance);
        assertEquals(6, S.busyMessages);
        assertEquals(30, S.busyWindowSeconds);
        assertEquals(45, S.followUpSeconds);
        assertEquals(6, S.maxRepliesPerMinute);
    }

    @Test
    void a_disabledAlwaysReplies() {
        Settings off = new Settings(false, 0, 0, 0, 6, 30, 45, 6);
        Decision d = ReplyGate.decide(in("hello there", false, true, 99, Long.MAX_VALUE,
                false, 99, 5, 0.99), off);
        assertTrue(d.reply);
        assertEquals(Reason.AMBIENT, d.reason);
    }

    @Test
    void b_addressedAlwaysReplies() {
        Decision d = ReplyGate.decide(plain("Waterford are you there", false, 0.99), S);
        assertTrue(d.reply);
        assertEquals(Reason.ADDRESSED, d.reason);
    }

    @Test
    void b_addressedBeatsOverBudgetAndBusyChat() {
        Decision d = ReplyGate.decide(in("hey nanny look", false, true, 50, Long.MAX_VALUE,
                true, 50, 5, 0.99), S);
        assertTrue(d.reply);
        assertEquals(Reason.ADDRESSED, d.reason);
    }

    @Test
    void c_overBudgetBlocks() {
        Decision d = ReplyGate.decide(in("what a day", true, false, 1, Long.MAX_VALUE,
                false, 6, 1, 0.0), S);
        assertFalse(d.reply);
        assertEquals(Reason.OVER_BUDGET, d.reason);
    }

    @Test
    void c_overBudgetBeatsFollowUp() {
        Decision d = ReplyGate.decide(in("and then what", true, false, 1, 1000,
                false, 6, 1, 0.0), S);
        assertFalse(d.reply);
        assertEquals(Reason.OVER_BUDGET, d.reason);
    }

    @Test
    void d_followUpWithinWindow() {
        Decision d = ReplyGate.decide(in("and then what", false, false, 9, 45_000,
                false, 0, 3, 0.99), S);
        assertTrue(d.reply);
        assertEquals(Reason.FOLLOW_UP, d.reason);
    }

    @Test
    void d_followUpNotAfterWindowOrWhenSomeoneElseSpoke() {
        Decision late = ReplyGate.decide(in("and then what", false, false, 1, 45_001,
                false, 0, 3, 0.99), S);
        assertFalse(late.reply);
        assertEquals(Reason.NOT_CHOSEN, late.reason);
        Decision other = ReplyGate.decide(in("and then what", false, false, 1, 1000,
                true, 0, 3, 0.99), S);
        assertFalse(other.reply);
        assertEquals(Reason.NOT_CHOSEN, other.reason);
    }

    @Test
    void d_globalNeverFollowsUp() {
        Decision d = ReplyGate.decide(in("and then what", true, true, 1, 1000,
                false, 0, 1, 0.99), S);
        assertFalse(d.reply);
        assertEquals(Reason.QUIET_GLOBAL, d.reason);
    }

    @Test
    void e_directQuestion() {
        Decision d = ReplyGate.decide(in("is it lunch yet?", true, false, 1, Long.MAX_VALUE,
                false, 0, 1, 0.99), S);
        assertTrue(d.reply);
        assertEquals(Reason.DIRECT_QUESTION, d.reason);
    }

    @Test
    void e_directQuestionNeedsOwnerOrLittleAloneAndLocal() {
        // visitor
        assertFalse(ReplyGate.decide(in("is it lunch yet?", false, false, 1, Long.MAX_VALUE,
                false, 0, 1, 0.99), S).reply);
        // others nearby
        assertFalse(ReplyGate.decide(in("is it lunch yet?", true, false, 1, Long.MAX_VALUE,
                false, 0, 2, 0.99), S).reply);
        // no question mark (with the solo rule switched off; with it on she answers anyway)
        Settings noSolo = new Settings(true, 0.25, 0.10, 0.0, 6, 30, 45, 6, false);
        assertFalse(ReplyGate.decide(in("is it lunch yet", true, false, 1, Long.MAX_VALUE,
                false, 0, 1, 0.99), noSolo).reply);
        // global
        Decision g = ReplyGate.decide(in("is it lunch yet?", true, true, 1, Long.MAX_VALUE,
                false, 0, 1, 0.99), S);
        assertFalse(g.reply);
        assertEquals(Reason.QUIET_GLOBAL, g.reason);
    }

    @Test
    void f_globalChance() {
        Settings g = new Settings(true, 0.25, 0.10, 0.5, 6, 30, 45, 6);
        Decision yes = ReplyGate.decide(in("big news today", true, true, 1, Long.MAX_VALUE,
                false, 0, 1, 0.49), g);
        assertTrue(yes.reply);
        assertEquals(Reason.AMBIENT, yes.reason);
        Decision no = ReplyGate.decide(in("big news today", true, true, 1, Long.MAX_VALUE,
                false, 0, 1, 0.5), g);
        assertFalse(no.reply);
        assertEquals(Reason.QUIET_GLOBAL, no.reason);
    }

    @Test
    void f_globalDefaultIsQuiet() {
        Decision d = ReplyGate.decide(in("big news today", true, true, 99, Long.MAX_VALUE,
                false, 0, 1, 0.0), S);
        assertFalse(d.reply);
        assertEquals(Reason.QUIET_GLOBAL, d.reason);
    }

    @Test
    void g_busyChatBlocks() {
        Decision d = ReplyGate.decide(in("big news today", true, false, 6, Long.MAX_VALUE,
                false, 0, 3, 0.0), S);
        assertFalse(d.reply);
        assertEquals(Reason.BUSY_CHAT, d.reason);
        Decision ok = ReplyGate.decide(in("big news today", true, false, 5, Long.MAX_VALUE,
                false, 0, 3, 0.0), S);
        assertTrue(ok.reply);
    }

    @Test
    void h_ambientChanceOwnerOrLittle() {
        Decision yes = ReplyGate.decide(plain("nice weather today", true, 0.24), S);
        assertTrue(yes.reply);
        assertEquals(Reason.AMBIENT, yes.reason);
        Decision no = ReplyGate.decide(plain("nice weather today", true, 0.25), S);
        assertFalse(no.reply);
        assertEquals(Reason.NOT_CHOSEN, no.reason);
    }

    @Test
    void h_visitorChance() {
        Decision yes = ReplyGate.decide(plain("nice weather today", false, 0.09), S);
        assertTrue(yes.reply);
        assertEquals(Reason.AMBIENT, yes.reason);
        Decision no = ReplyGate.decide(plain("nice weather today", false, 0.10), S);
        assertFalse(no.reply);
        assertEquals(Reason.NOT_CHOSEN, no.reason);
    }

    @Test
    void isAddressed_matches() {
        assertTrue(ReplyGate.isAddressed("Nanny, can I have a snack", "Waterford"));
        assertTrue(ReplyGate.isAddressed("thanks waterford", "Waterford"));
        assertTrue(ReplyGate.isAddressed("yes ma'am", "Waterford"));
        assertTrue(ReplyGate.isAddressed("Miss?", "Waterford"));
        assertTrue(ReplyGate.isAddressed("mary where are you", "Mary Poppins"));
        assertTrue(ReplyGate.isAddressed("hi mary poppins", "Mary Poppins"));
        assertTrue(ReplyGate.isAddressed("yes maam", "Waterford"));
        assertTrue(ReplyGate.isAddressed("come here nana", "Waterford"));
        assertTrue(ReplyGate.isAddressed("Miss, may I go?", "Waterford"));
        assertTrue(ReplyGate.isAddressed("thank you mommy!", "Waterford"));
        assertTrue(ReplyGate.isAddressed("so I asked nanny about it", "Waterford"));
    }

    @Test
    void isAddressed_rejects() {
        assertFalse(ReplyGate.isAddressed("nannying is hard", "Waterford"));
        assertFalse(ReplyGate.isAddressed("I keep missing", "Waterford"));
        assertFalse(ReplyGate.isAddressed("banana", "Waterford"));
        assertFalse(ReplyGate.isAddressed("", "Waterford"));
        assertFalse(ReplyGate.isAddressed(null, "Waterford"));
        assertFalse(ReplyGate.isAddressed("hello", null));
        assertFalse(ReplyGate.isAddressed("waterfords", "Waterford"));
        assertFalse(ReplyGate.isAddressed("I miss my base", "Waterford"));
        assertFalse(ReplyGate.isAddressed("mama mia that was close", "Waterford"));
        assertFalse(ReplyGate.isAddressed("my mommy said no", "Waterford"));
        assertFalse(ReplyGate.isAddressed("oh ma'am what a day", "Waterford"));
    }
}
