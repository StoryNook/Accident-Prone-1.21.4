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
    void puddleMergesWithinRadius() {
        List<P> list = List.of(new P(0, 64, 0), new P(5, 64, 5));
        assertEquals(0, EffectMath.findMerge(list, 1.1, 64, 0));
        assertEquals(-1, EffectMath.findMerge(list, 1.3, 64, 0));
        assertEquals(-1, EffectMath.findMerge(list, 0, 70, 0));
        assertEquals(1, EffectMath.findMerge(list, 4.5, 64, 5));
    }

    @Test
    void mergedWidthIsCapped() {
        double w = EffectMath.PUDDLE_BASE_WIDTH;
        for (int i = 0; i < 10; i++) w = EffectMath.mergedWidth(w);
        assertEquals(EffectMath.PUDDLE_MAX_WIDTH, w, EPS);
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
