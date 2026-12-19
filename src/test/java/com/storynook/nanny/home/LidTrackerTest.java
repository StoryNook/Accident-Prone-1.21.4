package com.storynook.nanny.home;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The pure bookkeeping of which chest lids are open and when each closes. */
public class LidTrackerTest {

    @Test
    public void aFirstTouchOpensAndASecondOnlyExtends() {
        LidTracker t = new LidTracker();
        assertTrue(t.touch("w:1,2,3", 1000, 1200), "shut, so open it");
        assertFalse(t.touch("w:1,2,3", 1500, 1200), "already open");
        assertTrue(t.due(2300).isEmpty(), "pushed out to 2700");
        assertEquals(List.of("w:1,2,3"), t.due(2700));
        assertFalse(t.isOpen("w:1,2,3"));
    }

    @Test
    public void aLidIsDueOnlyOnceAndNeverBeforeItsTime() {
        LidTracker t = new LidTracker();
        t.touch("a", 0, 1200);
        assertTrue(t.due(1199).isEmpty());
        assertEquals(List.of("a"), t.due(1200));
        assertTrue(t.due(99999).isEmpty(), "closed once, not again");
        assertTrue(t.touch("a", 5000, 1200), "after closing it opens afresh");
    }

    @Test
    public void drainReturnsEveryOpenLidWhateverItsTime() {
        LidTracker t = new LidTracker();
        t.touch("b", 0, 1200);
        t.touch("a", 0, 60000);
        assertEquals(2, t.size());
        assertEquals(List.of("a", "b"), t.drain());
        assertEquals(0, t.size());
        assertTrue(t.drain().isEmpty());
    }

    @Test
    public void forgetDropsALid() {
        LidTracker t = new LidTracker();
        t.touch("a", 0, 1200);
        t.forget("a");
        assertTrue(t.due(5000).isEmpty());
    }
}
