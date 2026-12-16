package com.storynook.PlayerStatsManagement;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AutosaveQueueTest {
    @Test
    void drainsInOrderAndRefusesSecondRound() {
        AutosaveQueue q = new AutosaveQueue();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertFalse(q.isRunning());
        assertTrue(q.start(List.of(a, b)));
        assertTrue(q.isRunning());
        assertFalse(q.start(List.of(UUID.randomUUID())));
        assertEquals(a, q.next());
        assertEquals(b, q.next());
        assertFalse(q.isRunning());
        assertNull(q.next());
        assertTrue(q.start(List.of(a)));
    }

    @Test
    void emptyRoundDoesNotRun() {
        AutosaveQueue q = new AutosaveQueue();
        assertFalse(q.start(List.of()));
        assertFalse(q.isRunning());
        assertNull(q.next());
    }
}
