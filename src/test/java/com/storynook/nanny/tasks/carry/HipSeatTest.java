package com.storynook.nanny.tasks.carry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class HipSeatTest {

    private static final double E = 1e-9;

    @Test
    public void facingSouthRightIsMinusX() {            // yaw 0 faces +Z, her right is -X
        HipSeat.Pos p = HipSeat.hipPosition(10, 64, 20, 0f, 0.75);
        assertEquals(10 - 0.40, p.x(), E);
        assertEquals(20 + HipSeat.FORWARD, p.z(), E);
        assertEquals(0f, p.yaw());
    }

    @Test
    public void cardinalYawsPutTheSeatOnHerRight() {
        // yaw 90 faces -X, right is -Z; yaw 180 faces -Z, right is +X; yaw 270 faces +X, right is +Z
        HipSeat.Pos east = HipSeat.hipPosition(0, 0, 0, 90f, 0.75);
        assertEquals(-HipSeat.FORWARD, east.x(), E);
        assertEquals(-0.40, east.z(), E);
        HipSeat.Pos north = HipSeat.hipPosition(0, 0, 0, 180f, 0.75);
        assertEquals(0.40, north.x(), E);
        assertEquals(-HipSeat.FORWARD, north.z(), E);
        HipSeat.Pos west = HipSeat.hipPosition(0, 0, 0, 270f, 0.75);
        assertEquals(HipSeat.FORWARD, west.x(), E);
        assertEquals(0.40, west.z(), E);
    }

    @Test
    public void sideOffsetIsPerpendicularToFacingAtAnyYaw() {
        for (float yaw = -180f; yaw <= 360f; yaw += 17f) {
            HipSeat.Pos p = HipSeat.hipPosition(0, 0, 0, yaw, 0.75);
            double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
            double along = p.x() * fx + p.z() * fz;
            double across = Math.hypot(p.x() - along * fx, p.z() - along * fz);
            assertEquals(HipSeat.FORWARD, along, 1e-9, "forward part at yaw " + yaw);
            assertEquals(0.40, across, 1e-9, "sideways part at yaw " + yaw);
        }
    }

    @Test
    public void heightIsConstantAboveHerFeetWhateverTheScale() {
        for (double scale : new double[] {0.3, 0.75, 1.0, 2.0}) {
            assertEquals(70 + HipSeat.SEAT_HEIGHT, HipSeat.hipPosition(1, 70, 2, 33f, scale).y(), E);
        }
    }

    @Test
    public void biggerLittlesAreHeldFurtherOutAndScaleIsClamped() {
        double small = Math.abs(HipSeat.hipPosition(0, 0, 0, 0f, 0.5).x());
        double big = Math.abs(HipSeat.hipPosition(0, 0, 0, 0f, 1.0).x());
        assertTrue(big > small);
        assertEquals(HipSeat.hipPosition(0, 0, 0, 0f, HipSeat.SCALE_MAX).x(),
                HipSeat.hipPosition(0, 0, 0, 0f, 99).x(), E);
        assertEquals(HipSeat.hipPosition(0, 0, 0, 0f, 0.75).x(),
                HipSeat.hipPosition(0, 0, 0, 0f, Double.NaN).x(), E);
    }

    @Test
    public void helperOnlyMovesWhenSheMovedOrTurned() {
        HipSeat.Pos a = HipSeat.hipPosition(0, 0, 0, 10f, 0.75);
        assertTrue(HipSeat.shouldMove(null, a));
        assertFalse(HipSeat.shouldMove(a, HipSeat.hipPosition(0.001, 0, 0, 10f, 0.75)));
        assertTrue(HipSeat.shouldMove(a, HipSeat.hipPosition(0.05, 0, 0, 10f, 0.75)));
        assertFalse(HipSeat.shouldMove(a, HipSeat.hipPosition(0, 0, 0, 10.5f, 0.75)));
        assertTrue(HipSeat.shouldMove(a, HipSeat.hipPosition(0, 0, 0, 20f, 0.75)));
        // turning across the 360 seam is a small turn, not a big one
        assertFalse(HipSeat.shouldMove(HipSeat.hipPosition(0, 0, 0, 359.8f, 0.75),
                HipSeat.hipPosition(0, 0, 0, 0.2f, 0.75)));
    }
}
