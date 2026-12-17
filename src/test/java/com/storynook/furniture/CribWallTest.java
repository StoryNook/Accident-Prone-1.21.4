package com.storynook.furniture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

public class CribWallTest {

    // a crib over x 10..12, z 5..6, up to y 66
    private static double[] held(double x, double y, double z) {
        return Crib.heldInside(10, 5, 12, 66, 6, x, y, z);
    }

    @Test
    public void insideIsLeftAlone() {
        assertNull(held(11.0, 64.6, 5.5));
    }

    @Test
    public void aStepOverTheEdgeStopsAtTheEdgeAndKeepsTheSlide() {
        // walking out over the east side while moving along z: x is held, z carries on
        assertArrayEquals(new double[] {12 - Crib.WALL_INSET, 64.6, 5.7}, held(12.3, 64.6, 5.7), 1e-9);
        assertArrayEquals(new double[] {11.0, 64.6, 5 + Crib.WALL_INSET}, held(11.0, 64.6, 4.8), 1e-9);
    }

    @Test
    public void jumpingOverTheTopIsHeldToo() {
        assertArrayEquals(new double[] {11.0, 66 - Crib.WALL_INSET, 5.5}, held(11.0, 66.4, 5.5), 1e-9);
    }
}
