package com.storynook.PlayerStatsManagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.PlayerStatsManagement.LaxInconBoost.Step;

public class LaxInconBoostTest {
    private static final long W = 10 * 60_000L;

    private static Step s(boolean lax, int c, long last, long now) {
        return LaxInconBoost.step(lax, c, last, now, W, 2.0, 3.0);
    }

    @Test
    public void firstMessIsNormal() {
        Step a = s(true, 0, 0, 1_000_000);
        assertEquals(1, a.count());
        assertEquals(1.0, a.multiplier());
    }

    @Test
    public void secondWithinWindowDoublesThirdTriples() {
        long t = 5_000_000;
        Step b = s(true, 1, t, t + 60_000);
        assertEquals(2, b.count());
        assertEquals(2.0, b.multiplier());
        Step c = s(true, 2, t + 60_000, t + 120_000);
        assertEquals(3, c.count());
        assertEquals(3.0, c.multiplier());
        assertEquals(3.0, s(true, 7, t, t + 1000).multiplier(), "fourth and later stay x3");
    }

    @Test
    public void windowIsMeasuredFromThePreviousMess() {
        long t = 5_000_000;
        assertEquals(2.0, s(true, 1, t, t + W).multiplier(), "exactly the window still counts");
        Step late = s(true, 3, t, t + W + 1);
        assertEquals(1, late.count());
        assertEquals(1.0, late.multiplier(), "a longer gap starts again");
    }

    @Test
    public void noLaxativeWorkingMeansNothingAndResets() {
        Step n = s(false, 2, 1000, 2000);
        assertEquals(0, n.count());
        assertEquals(1.0, n.multiplier());
        assertEquals(1, s(true, n.count(), 2000, 3000).count(), "after it ended the next starts at one");
    }

    @Test
    public void pendingLaxativeIsNotWorking() {
        assertFalse(LaxInconBoost.working(10, 30));
        assertFalse(LaxInconBoost.working(0, 0));
        assertTrue(LaxInconBoost.working(0, 1));
    }

    @Test
    public void lockGivesNoGainAndMultipliersOfOneSwitchItOff() {
        assertEquals(0.0, LaxInconBoost.gain(0.1, 3.0, true));
        assertEquals(0.3, LaxInconBoost.gain(0.1, 3.0, false), 1e-9);
        assertEquals(1.0, LaxInconBoost.step(true, 5, 1000, 2000, W, 1.0, 1.0).multiplier());
    }

    private static double punished(boolean lax, int c, boolean pun, double f) {
        return LaxInconBoost.step(lax, c, 1000, 2000, W, 2.0, 3.0, pun, f).multiplier();
    }

    @Test
    public void punishmentDoublesAgain() {
        assertEquals(2.0, punished(true, 0, true, 2.0), "first mess");
        assertEquals(4.0, punished(true, 1, true, 2.0));
        assertEquals(6.0, punished(true, 2, true, 2.0));
        assertEquals(6.0, punished(true, 9, true, 2.0));
    }

    @Test
    public void notPunishedIsUnchangedAndOneSwitchesOff() {
        assertEquals(1.0, punished(true, 0, false, 2.0));
        assertEquals(3.0, punished(true, 2, false, 2.0));
        assertEquals(1.0, punished(true, 0, true, 1.0));
        assertEquals(3.0, punished(true, 2, true, 1.0));
    }

    @Test
    public void noLaxativeMeansNoBoostEvenIfPunished() {
        Step n = LaxInconBoost.step(false, 2, 1000, 2000, W, 2.0, 3.0, true, 2.0);
        assertEquals(0, n.count());
        assertEquals(1.0, n.multiplier());
    }

    @Test
    public void punishedGainStillLockedAndClamped() {
        assertEquals(0.0, LaxInconBoost.gain(1.0, 6.0, true));
        double inc = Math.min(8.0 + LaxInconBoost.gain(1.0, 6.0, false), 10);
        assertEquals(10.0, inc, 1e-9);
    }

    @Test
    public void thickDiaperExampleClampsAtTen() {
        // thick diaper base 0.1: x1, x2, x3 = 0.1, 0.2, 0.3 per mess; the stat itself clamps to 10 (PlayerStats).
        double inc = 9.9;
        inc = Math.min(inc + LaxInconBoost.gain(0.1, 3.0, false), 10);
        assertEquals(10.0, inc, 1e-9);
    }
}
