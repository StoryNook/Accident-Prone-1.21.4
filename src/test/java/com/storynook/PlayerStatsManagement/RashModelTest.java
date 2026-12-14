package com.storynook.PlayerStatsManagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.PlayerStatsManagement.RashModel.Settings;
import com.storynook.PlayerStatsManagement.RashModel.Stage;
import org.junit.jupiter.api.Test;

class RashModelTest {

    private static final Settings S = Settings.defaults();

    private static double run(double meter, int type, double wet, double mess, int seconds, Settings s) {
        for (int t = 0; t < seconds; t += 2) {
            meter = RashModel.advance(meter, type, wet, mess, 2.0, s);
        }
        return meter;
    }

    @Test
    void cleanDiaperNeverGains() {
        assertEquals(0.0, RashModel.advance(0, 2, 0, 0, 2.0, S));
        assertEquals(0.0, run(0, 2, 0, 0, 5000, S));
    }

    @Test
    void nothingBuildsBeforeTheDiaperLooksUsed() {
        assertEquals(0.0, RashModel.ratePerSecond(2, 24, 0, S));
        assertTrue(RashModel.ratePerSecond(2, 25, 0, S) > 0);
        assertEquals(0.0, RashModel.ratePerSecond(2, 0, 49, S));
        assertTrue(RashModel.ratePerSecond(2, 0, 50, S) > 0);
        assertEquals(0.0, RashModel.ratePerSecond(1, 0, 99, S));
        assertEquals(0.0, RashModel.ratePerSecond(0, 99, 99, S));
    }

    @Test
    void fullyWetTakesTwentyMinutesAndNeverGoesBad() {
        double m = run(0, 2, 100, 0, 1200, S);
        assertEquals(100.0, m, 1.0);
        assertEquals(Stage.RASH, RashModel.stageFor(run(0, 2, 100, 0, 1204, S), S));
        assertEquals(Stage.IRRITATED, RashModel.stageFor(run(0, 2, 100, 0, 1100, S), S));
        double later = run(m, 2, 100, 0, 20000, S);
        assertEquals(Stage.RASH, RashModel.stageFor(later, S));
        assertTrue(later < S.badAt);
    }

    @Test
    void fullyMessyTakesTenMinutesThenGoesBadAtTwenty() {
        assertEquals(100.0, run(0, 2, 0, 100, 600, S), 1.0);
        assertEquals(Stage.RASH, RashModel.stageFor(run(0, 2, 0, 100, 604, S), S));
        assertEquals(Stage.RASH, RashModel.stageFor(run(0, 2, 0, 100, 1190, S), S));
        assertEquals(Stage.BAD, RashModel.stageFor(run(0, 2, 0, 100, 1204, S), S));
    }

    @Test
    void halfWetTakesTwiceAsLong() {
        assertEquals(RashModel.ratePerSecond(2, 100, 0, S), 2 * RashModel.ratePerSecond(2, 50, 0, S), 1e-12);
    }

    @Test
    void recoversInFiveMinutesAndNeverGoesNegative() {
        assertTrue(run(100, 2, 0, 0, 290, S) > 0);
        assertEquals(0.0, run(100, 2, 0, 0, 304, S));
        assertEquals(0.0, run(100, 2, 0, 0, 5000, S));
        assertEquals(0.0, RashModel.advance(-5, 2, 0, 0, 2.0, S));
        assertEquals(0.0, RashModel.advance(Double.NaN, 2, 0, 0, 2.0, S));
    }

    @Test
    void wetOnlyFallsFromAboveTheCeilingAndStopsAtIt() {
        // 280 saved by an old version: 100% wet diaper, 300 s later it is at badAt - 1 = 199 (RASH)
        double m = run(280, 2, 100, 0, 300, S);
        assertEquals(199.0, m);
        assertEquals(Stage.RASH, RashModel.stageFor(m, S));
        // never below the ceiling while wet, however long
        assertEquals(199.0, run(280, 2, 100, 0, 5000, S));
        // it moves at the recovery rate: 10 s -> 280 - 100/300*10
        assertEquals(280 - 100.0 / 300 * 10, run(280, 2, 100, 0, 10, S), 1e-9);
    }

    @Test
    void wetOnlyCanGoBadWhenAllowed() {
        Settings s = new Settings(1200, 600, 300, 50, 100, 200, true);
        assertEquals(Stage.BAD, RashModel.stageFor(run(0, 2, 100, 0, 2404, s), s));
    }

    @Test
    void stageBoundariesAndCap() {
        assertEquals(Stage.NONE, RashModel.stageFor(49.9, S));
        assertEquals(Stage.IRRITATED, RashModel.stageFor(50, S));
        assertEquals(Stage.RASH, RashModel.stageFor(100, S));
        assertEquals(Stage.BAD, RashModel.stageFor(200, S));
        assertTrue(run(0, 3, 100, 100, 100000, S) <= RashModel.METER_CAP);
        // values saved by the old point system (which had no cap) are pulled back into range
        assertTrue(RashModel.advance(5000, 2, 100, 0, 2.0, S) <= RashModel.METER_CAP);
        assertTrue(RashModel.advance(5000, 2, 0, 0, 2.0, S) < RashModel.METER_CAP);
    }
}
