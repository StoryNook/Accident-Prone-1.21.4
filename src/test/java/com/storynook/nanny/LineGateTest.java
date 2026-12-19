package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class LineGateTest {

    @Test
    public void claimOpensOnlyOncePerWindow() {
        LineGate g = new LineGate();
        assertTrue(g.claim("a", 100, 1000));
        assertFalse(g.claim("a", 1099, 1000));
        assertTrue(g.claim("a", 1100, 1000));
    }

    @Test
    public void quietDoesNotRecord() {
        LineGate g = new LineGate();
        assertTrue(g.quiet("a", 0, 1000));
        assertTrue(g.quiet("a", 1, 1000));
        g.mark("a", 5);
        assertFalse(g.quiet("a", 500, 1000));
        assertEquals(495, g.since("a", 500));
        assertEquals(Long.MAX_VALUE, g.since("never", 500));
        g.forget("a");
        assertTrue(g.quiet("a", 500, 1000));
    }
}
