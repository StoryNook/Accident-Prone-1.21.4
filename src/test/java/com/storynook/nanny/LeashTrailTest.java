package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class LeashTrailTest {
    @Test
    public void addsPointsOnlyAfterAFullBlockOfMovement() {
        LeashTrail t = new LeashTrail();
        assertTrue(t.offer(0, 64, 0));
        assertFalse(t.offer(0.5, 64, 0));
        assertFalse(t.offer(0.99, 64, 0));
        assertTrue(t.offer(1.0, 64, 0));
        assertEquals(2, t.size());
    }

    @Test
    public void keepsOnlyTheNewestPoints() {
        LeashTrail t = new LeashTrail();
        for (int i = 0; i < 100; i++) t.offer(i * 2, 64, 0);
        assertEquals(LeashTrail.MAX_POINTS, t.size());
        assertEquals(99, t.newest());
        assertEquals(99 - LeashTrail.MAX_POINTS + 1, t.oldest());
        assertEquals(198, t.x(99), 1e-9);
    }

    @Test
    public void aTeleportStartsTheTrailOver() {
        LeashTrail t = new LeashTrail();
        for (int i = 0; i < 5; i++) t.offer(i, 64, 0);
        t.offer(500, 64, 0);
        assertEquals(1, t.size());
        assertEquals(500, t.x(t.newest()), 1e-9);
    }

    @Test
    public void clearEmptiesButNumbersKeepCounting() {
        LeashTrail t = new LeashTrail();
        for (int i = 0; i < 5; i++) t.offer(i, 64, 0);
        int old = t.newest();
        t.clear();
        assertTrue(t.isEmpty());
        t.offer(0, 64, 0);
        assertTrue(t.newest() > old);
        assertEquals(t.oldest(), t.clamp(old));
    }

    @Test
    public void pathLengthFollowsTheBendNotTheStraightLine() {
        LeashTrail t = new LeashTrail();
        // along x to (4,0), then along z to (4,4)
        for (int i = 0; i <= 4; i++) t.offer(i, 64, 0);
        for (int i = 1; i <= 4; i++) t.offer(4, 64, i);
        double path = t.pathLengthFrom(t.oldest(), 4, 64, 4, 0, 64, 0);
        assertEquals(8.0, path, 1e-9);
        // from the corner point it is only the second leg
        assertEquals(4.0, t.pathLengthFrom(t.oldest() + 4, 4, 64, 4, 4, 64, 0), 1e-9);
    }

    @Test
    public void pathLengthIncludesTheLastLegToHer() {
        LeashTrail t = new LeashTrail();
        t.offer(0, 64, 0);
        t.offer(1, 64, 0);
        assertEquals(1.5, t.pathLengthFrom(t.newest(), 2.5, 64, 0, 0, 0, 0), 1e-9);
    }

    @Test
    public void emptyTrailPathIsTheStraightDistance() {
        assertEquals(5.0, new LeashTrail().pathLengthFrom(0, 3, 0, 0, 0, 0, 4), 1e-9);
    }

    @Test
    public void behindHerIsTheNewestPointAtLeastThatFarBack() {
        LeashTrail t = new LeashTrail();
        for (int i = 0; i <= 9; i++) t.offer(i, 64, 0);
        int s = t.seqBehind(2.0, 9, 64, 0);
        assertEquals(7, s);
        assertEquals(t.oldest(), t.seqBehind(100, 9, 64, 0));
        assertEquals(-1, new LeashTrail().seqBehind(2, 0, 0, 0));
    }
}
