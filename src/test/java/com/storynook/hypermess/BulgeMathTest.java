package com.storynook.hypermess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BulgeMathTest {
    @Test
    void growsWithEveryLevel() {
        for (int l = 1; l <= BulgeMath.MAX_LEVEL; l++) {
            assertTrue(BulgeMath.radius(l) > BulgeMath.radius(l - 1));
            assertTrue(BulgeMath.halfHeight(l) > BulgeMath.halfHeight(l - 1));
        }
        assertEquals(BulgeMath.radius(10), BulgeMath.radius(99), 1e-9);
        assertEquals(BulgeMath.radius(0), BulgeMath.radius(-3), 1e-9);
    }

    @Test
    void neverSinksIntoTheGround() {
        for (int l = 0; l <= BulgeMath.MAX_LEVEL; l++) {
            assertTrue(BulgeMath.centreY(l) - BulgeMath.halfHeight(l) >= 0, "level " + l);
        }
    }

    @Test
    void liftsOnlyFromTheLiftLevel() {
        assertFalse(BulgeMath.lifted(BulgeMath.LIFT_LEVEL - 1));
        assertTrue(BulgeMath.lifted(BulgeMath.LIFT_LEVEL));
        // Once lifted the player is clearly off the ground, and higher with every level.
        assertTrue(BulgeMath.seatY(BulgeMath.LIFT_LEVEL) > 0.5);
        for (int l = BulgeMath.LIFT_LEVEL + 1; l <= BulgeMath.MAX_LEVEL; l++) {
            assertTrue(BulgeMath.seatY(l) > BulgeMath.seatY(l - 1));
        }
    }

    @Test
    void slicesMakeARoundShape() {
        int n = BulgeMath.SLICES;
        for (int i = 0; i < n; i++) {
            // symmetrical top to bottom, widest in the middle
            assertEquals(BulgeMath.sliceWidth(5, i), BulgeMath.sliceWidth(5, n - 1 - i), 1e-9);
            if (i < n / 2 - 1) assertTrue(BulgeMath.sliceWidth(5, i) < BulgeMath.sliceWidth(5, i + 1));
        }
        assertEquals(2 * BulgeMath.halfHeight(5), BulgeMath.sliceThickness(5) * n, 1e-9);
        assertEquals(BulgeMath.centreY(5) - BulgeMath.halfHeight(5) + BulgeMath.sliceThickness(5) / 2,
                BulgeMath.sliceCentreY(5, 0), 1e-9);
    }
}
