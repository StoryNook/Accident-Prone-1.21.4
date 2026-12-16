package com.storynook.effects;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class EffectMathTest {
    private static final double EPS = 1e-9;

    @Test
    void behindFollowsYaw() {
        double[] a = EffectMath.behind(0, 1);
        assertEquals(0, a[0], EPS);
        assertEquals(-1, a[1], EPS);
        double[] b = EffectMath.behind(90, 1);
        assertEquals(1, b[0], EPS);
        assertEquals(0, b[1], EPS);
        double[] c = EffectMath.behind(180, 1);
        assertEquals(0, c[0], EPS);
        assertEquals(1, c[1], EPS);
    }

    @Test
    void stinkLineClimbsAndRestarts() {
        double prev = -1;
        for (double t = 0; t < 1.15; t += 0.1) {
            double h = EffectMath.stinkHeight(0, t);
            assertTrue(h > prev, "height should climb at t=" + t);
            assertTrue(h < EffectMath.STINK_RISE + EPS);
            prev = h;
        }
        assertTrue(EffectMath.stinkHeight(0, 1.15) > 0.8);
        assertTrue(EffectMath.stinkHeight(0, 1.21) < 0.1, "restarts after one period");
    }

    @Test
    void stinkLinesDiffer() {
        double[] a = EffectMath.stinkOffset(0, 0.5, 0, 0.75);
        double[] b = EffectMath.stinkOffset(1, 0.5, 0, 0.75);
        double[] c = EffectMath.stinkOffset(2, 0.5, 0, 0.75);
        assertNotEquals(a[0], b[0], 1e-6);
        assertNotEquals(b[0], c[0], 1e-6);
        assertNotEquals(a[1], b[1], 1e-6);
        // behind the player at yaw 0 means negative z
        assertTrue(a[2] < 0 && b[2] < 0 && c[2] < 0);
        assertTrue(a[1] >= 0.75);
    }

    private record P(double x, double y, double z) implements EffectMath.Spot {}

    @Test
    void puddleGrowsOnlyWithinGrowRadius() {
        // Grow radius is now 0.45 (was 1.2): further away makes a new, overlapping puddle.
        List<P> list = List.of(new P(0, 64, 0), new P(5, 64, 5));
        assertEquals(0, EffectMath.findMerge(list, 0.4, 64, 0));
        assertEquals(-1, EffectMath.findMerge(list, 0.5, 64, 0));
        assertEquals(-1, EffectMath.findMerge(list, 1.1, 64, 0));
        assertEquals(-1, EffectMath.findMerge(list, 0, 70, 0));
        assertEquals(1, EffectMath.findMerge(list, 4.8, 64, 5));
    }

    @Test
    void mergedWidthIsCapped() {
        double w = EffectMath.PUDDLE_BASE_WIDTH;
        for (int i = 0; i < 10; i++) w = EffectMath.mergedWidth(w);
        assertEquals(EffectMath.PUDDLE_MAX_WIDTH, w, EPS);
    }

    @Test
    void puddleHeightStepsCycleThroughEight() {
        assertEquals(0.002, EffectMath.puddleHeightOffset(0), EPS);
        assertEquals(0.016, EffectMath.puddleHeightOffset(7), EPS);
        assertEquals(0.002, EffectMath.puddleHeightOffset(8), EPS);
        for (int i = 0; i < 40; i++) {
            assertNotEquals(EffectMath.puddleHeightOffset(i), EffectMath.puddleHeightOffset(i + 1), EPS);
        }
        assertEquals(5, EffectMath.PUDDLES_PER_PLAYER);
    }

    @Test
    void lineOffsetsCycleAndSwayAlternates() {
        assertEquals(-0.18, EffectMath.lineSide(0), EPS);
        assertEquals(0.0, EffectMath.lineSide(1), EPS);
        assertEquals(0.18, EffectMath.lineSide(2), EPS);
        assertEquals(-0.18, EffectMath.lineSide(3), EPS);
        assertEquals(0.08, EffectMath.lineSway(0), EPS);
        assertEquals(-0.08, EffectMath.lineSway(1), EPS);
        assertEquals(0.08, EffectMath.lineSway(2), EPS);
    }

    @Test
    void nextLineIsDueEightTicksLater() {
        assertEquals(108, EffectMath.nextLineDue(100));
    }

    @Test
    void lineOpacityFadesInThreeStepsThenExpires() {
        assertEquals(255, EffectMath.lineOpacity(0));
        assertEquals(255, EffectMath.lineOpacity(19));
        assertEquals(170, EffectMath.lineOpacity(20));
        assertEquals(170, EffectMath.lineOpacity(23));
        assertEquals(90, EffectMath.lineOpacity(24));
        assertEquals(30, EffectMath.lineOpacity(28));
        assertEquals(30, EffectMath.lineOpacity(31));
        assertEquals(-1, EffectMath.lineOpacity(32));
        for (int a = 0; a < 32; a++) assertTrue(EffectMath.lineOpacity(a) >= 26);
    }

    @Test
    void stillnessNeedsGroundAndLittleMovement() {
        assertTrue(EffectMath.isStill(0.0, true));
        assertTrue(EffectMath.isStill(0.029, true));
        assertFalse(EffectMath.isStill(0.03, true));
        assertFalse(EffectMath.isStill(0.0, false));
        assertFalse(EffectMath.isStill(Double.MAX_VALUE, true));
    }

    @Test
    void rainNeedsStormOpenSkyAndARainyBiome() {
        assertTrue(EffectMath.rainReaches(true, 63, 64.01, 0.8));   // the floor block is the top block
        assertFalse(EffectMath.rainReaches(false, 63, 64.01, 0.8)); // no storm
        assertFalse(EffectMath.rainReaches(true, 67, 64.01, 0.8));  // a roof
        assertFalse(EffectMath.rainReaches(true, 63, 64.01, 2.0));  // desert
        assertFalse(EffectMath.rainReaches(true, 63, 64.01, 0.0));  // snow
    }

    @Test
    void rainShrinksAPuddleUntilItIsGone() {
        double w = EffectMath.PUDDLE_BASE_WIDTH;
        int checks = 0;
        while (w >= 0) {
            double next = EffectMath.rainedWidth(w);
            assertTrue(next < w);
            w = next;
            checks++;
        }
        assertTrue(checks >= 9 && checks <= 12, "about 20 seconds for a fresh puddle, was " + checks);
    }

    @Test
    void spongeReachIsLimited() {
        assertTrue(EffectMath.spongeReaches(0.5, 64, 0.5, 2.0, 64.01, 0.5));
        assertFalse(EffectMath.spongeReaches(0.5, 64, 0.5, 4.0, 64.01, 0.5));
        assertFalse(EffectMath.spongeReaches(0.5, 64, 0.5, 0.5, 68.01, 0.5));
    }

    @Test
    void capDropsOldest() {
        List<Integer> list = new ArrayList<>(List.of(1, 2, 3)); // oldest first
        for (int n = EffectMath.evictCount(list.size(), 3); n > 0; n--) list.remove(0);
        list.add(4);
        assertEquals(List.of(2, 3, 4), list);
        assertEquals(0, EffectMath.evictCount(2, 3));
    }
}
