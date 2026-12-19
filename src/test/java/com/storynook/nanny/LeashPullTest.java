package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class LeashPullTest {
    private static final double LEN = 6;

    @Test
    public void insideLengthDoesNothing() {
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(false, true, 0, LEN).action());
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(false, true, 6.0, LEN).action());
    }

    @Test
    public void justPastLengthIsAGentleTugTowardHer() {
        LeashPull.Decision d = LeashPull.decide(false, true, 6.5, LEN);
        assertEquals(LeashPull.Action.TUG, d.action());
        assertTrue(d.strength() > 0 && d.strength() < 0.25, "gentle: " + d.strength());
    }

    @Test
    public void tugGrowsWithDistanceButIsCapped() {
        double near = LeashPull.decide(false, true, 7, LEN).strength();
        double far = LeashPull.decide(false, true, 11, LEN).strength();
        assertTrue(far > near);
        assertEquals(LeashPull.TUG_CAP, LeashPull.tugStrength(1000), 1e-9);
        assertTrue(LeashPull.decide(false, true, 12, LEN).strength() <= LeashPull.TUG_CAP);
    }

    @Test
    public void farBeyondDoubleLengthSnapsBack() {
        assertEquals(LeashPull.Action.TUG, LeashPull.decide(false, true, 12.0, LEN).action());
        assertEquals(LeashPull.Action.SNAP_BACK, LeashPull.decide(false, true, 12.1, LEN).action());
        assertEquals(LeashPull.Action.SNAP_BACK, LeashPull.decide(false, true, 500, LEN).action());
    }

    @Test
    public void otherWorldSnapsBackWhateverTheDistance() {
        assertEquals(LeashPull.Action.SNAP_BACK, LeashPull.decide(false, false, 0, LEN).action());
    }

    @Test
    public void heldOrContainedDoesNothingEvenFarOrInAnotherWorld() {
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(true, true, 9, LEN).action());
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(true, true, 500, LEN).action());
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(true, false, 0, LEN).action());
    }

    @Test
    public void tinyLengthIsTreatedAsOneBlock() {
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(false, true, 1.0, 0).action());
        assertEquals(LeashPull.Action.TUG, LeashPull.decide(false, true, 1.5, -3).action());
    }

    @Test
    public void lineDrawnOnlyWhenCloseSameWorldAndNotHeld() {
        assertTrue(LeashPull.drawLine(false, true, 5, LEN));
        assertTrue(LeashPull.drawLine(false, true, 12, LEN));
        assertFalse(LeashPull.drawLine(false, true, 12.5, LEN));
        assertFalse(LeashPull.drawLine(false, false, 3, LEN));
        assertFalse(LeashPull.drawLine(true, true, 3, LEN));
    }

    @Test
    public void linePointsGrowWithDistanceAndAreCapped() {
        assertEquals(2, LeashPull.linePoints(0.5));
        assertEquals(5, LeashPull.linePoints(5));
        assertEquals(LeashPull.LINE_MAX_POINTS, LeashPull.linePoints(500));
    }

    @Test
    public void stuckNoticedWhenTuggedAWhileWithoutMoving() {
        LeashPull.Stuck s = new LeashPull.Stuck();
        boolean stuck = false;
        for (int t = 0; t < LeashPull.STUCK_TICKS; t += 2) stuck = s.tugged(10, 64, 10.2, 2);
        assertTrue(stuck);
    }

    @Test
    public void walkingAlongBehindHerIsNotStuckAndResetClears() {
        LeashPull.Stuck s = new LeashPull.Stuck();
        boolean stuck = false;
        double x = 0;
        for (int t = 0; t < LeashPull.STUCK_TICKS * 3; t += 2) { x += 0.3; stuck |= s.tugged(x, 64, 0, 2); }
        assertFalse(stuck);

        s.tugged(0, 64, 0, 2);
        s.reset();
        // after reset the window starts again: not stuck right away
        assertFalse(s.tugged(0, 64, 0, 2));
    }
}
