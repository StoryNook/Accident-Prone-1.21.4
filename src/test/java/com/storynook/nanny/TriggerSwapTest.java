package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.TriggerSwap.Decision;

class TriggerSwapTest {

    @Test void swapsAnEventReplyWithoutTheWord() {
        assertEquals(Decision.SWAP, TriggerSwap.decide("still", "Good job, sweetheart.", "diaper_check_dry", false, false));
    }

    @Test void keepsAReplyWithTheWord() {
        assertEquals(Decision.KEEP_HAS_WORD, TriggerSwap.decide("still", "Stay still for me.", "diaper_check_dry", false, false));
        assertEquals(Decision.KEEP_HAS_WORD, TriggerSwap.decide("still", "Still, still, still.", "diaper_check_dry", false, false));
    }

    @Test void wholeWordOnly() {
        assertEquals(Decision.SWAP, TriggerSwap.decide("still", "You are stillborn.", "idle_remark", false, false));
    }

    @Test void chatReplyIsNeverSwapped() {
        assertEquals(Decision.KEEP_CHAT, TriggerSwap.decide("still", "That sounds fun.", null, false, false));
    }

    @Test void noWordDue() {
        assertEquals(Decision.KEEP_NO_WORD, TriggerSwap.decide(null, "Hello.", "idle_remark", false, false));
        assertEquals(Decision.KEEP_NO_WORD, TriggerSwap.decide(" ", "Hello.", "idle_remark", false, false));
    }

    @Test void stateTagOrGuardKeepsTheReply() {
        assertEquals(Decision.KEEP_TAG, TriggerSwap.decide("still", "Naughty.", "accident_reaction", true, false));
        assertEquals(Decision.KEEP_GUARD, TriggerSwap.decide("still", "Accidents happen.", "accident_reaction", false, true));
    }

    @Test void denyListKeepsTheReply() {
        assertEquals(Decision.KEEP_DENIED, TriggerSwap.decide("still", "Hold it.", "potty_answer_hold", false, false));
        assertEquals(Decision.KEEP_DENIED, TriggerSwap.decide("still", "Not yet.", "change_refused", false, false));
        assertEquals(Decision.KEEP_DENIED, TriggerSwap.decide("still", "Mind the lava.", "lava_warning", false, false));
    }

    @Test void emptyOrSkipIsLeftAlone() {
        assertEquals(Decision.KEEP_EMPTY, TriggerSwap.decide("still", "", "idle_remark", false, false));
        assertEquals(Decision.KEEP_EMPTY, TriggerSwap.decide("still", null, "idle_remark", false, false));
        assertEquals(Decision.KEEP_EMPTY, TriggerSwap.decide("still", "<SKIP>", "idle_remark", false, false));
    }
}
