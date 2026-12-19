package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class PendingChatTest {
    private final UUID nanny = UUID.randomUUID();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private static final long WAIT = 20_000L;

    @Test
    void nothingHeldGivesNothing() {
        PendingChat p = new PendingChat();
        assertFalse(p.hasPending(nanny, 0, WAIT));
        assertNull(p.take(nanny, 0, WAIT));
    }

    @Test
    void oneMessageIsHandedBack() {
        PendingChat p = new PendingChat();
        p.hold(nanny, a, "general", "hello there", 1000);
        assertTrue(p.hasPending(nanny, 2000, WAIT));
        PendingChat.Batch b1 = p.take(nanny, 2000, WAIT);
        assertEquals(a, b1.speaker);
        assertEquals("hello there", b1.text);
        assertEquals(1, b1.count);
        assertNull(p.take(nanny, 2000, WAIT));
    }

    @Test
    void severalMessagesFromOneSpeakerComeTogetherInOrder() {
        PendingChat p = new PendingChat();
        p.hold(nanny, a, "general", "one", 1000);
        p.hold(nanny, a, "keyword_wet", "two", 2000);
        PendingChat.Batch r = p.take(nanny, 3000, WAIT);
        assertEquals("one\ntwo", r.text);
        assertEquals("keyword_wet", r.category);
        assertEquals(2, r.count);
    }

    @Test
    void onlyTheNewestFewAreKept() {
        PendingChat p = new PendingChat();
        for (int i = 1; i <= 5; i++) p.hold(nanny, a, "general", "m" + i, i * 100L);
        PendingChat.Batch r = p.take(nanny, 1000, WAIT);
        assertEquals(PendingChat.MAX_HELD_PER_SPEAKER, r.count);
        assertEquals("m3\nm4\nm5", r.text);
    }

    @Test
    void speakerWhoWaitedLongestGoesFirstAndOthersStay() {
        PendingChat p = new PendingChat();
        p.hold(nanny, b, "general", "from b", 1000);
        p.hold(nanny, a, "general", "from a", 2000);
        assertEquals(b, p.take(nanny, 3000, WAIT).speaker);
        assertTrue(p.hasPending(nanny, 3000, WAIT));
        assertEquals(a, p.take(nanny, 3000, WAIT).speaker);
    }

    @Test
    void messagesWaitingTooLongAreDropped() {
        PendingChat p = new PendingChat();
        p.hold(nanny, a, "general", "old", 0);
        p.hold(nanny, a, "general", "fresh", 15_000);
        PendingChat.Batch r = p.take(nanny, 21_000, WAIT);
        assertEquals("fresh", r.text);
        p.hold(nanny, a, "general", "gone", 0);
        assertFalse(p.hasPending(nanny, 25_000, WAIT));
    }

    @Test
    void nanniesAreSeparate() {
        PendingChat p = new PendingChat();
        UUID other = UUID.randomUUID();
        p.hold(nanny, a, "general", "x", 0);
        assertFalse(p.hasPending(other, 0, WAIT));
        p.forget(nanny);
        assertFalse(p.hasPending(nanny, 0, WAIT));
    }

    @Test
    void blankMessagesAreIgnored() {
        PendingChat p = new PendingChat();
        p.hold(nanny, a, "general", "   ", 0);
        assertFalse(p.hasPending(nanny, 0, WAIT));
    }

    @Test
    void perSpeakerCapPerMinute() {
        PendingChat p = new PendingChat();
        for (int i = 0; i < 3; i++) assertTrue(p.allowMessage(nanny, a, i * 1000L, 3));
        assertFalse(p.allowMessage(nanny, a, 4000, 3));
        assertTrue(p.allowMessage(nanny, b, 4000, 3)); // another speaker is not affected
        assertTrue(p.allowMessage(nanny, a, 61_000, 3)); // a minute later it is open again
        assertTrue(p.allowMessage(nanny, a, 5000, 0));   // 0 = no cap
    }
}
