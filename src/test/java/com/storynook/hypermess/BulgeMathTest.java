package com.storynook.hypermess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BulgeMathTest {
    @Test
    void growsWithEveryLevel() {
        for (int l = 1; l <= BulgeMath.MAX_LEVEL; l++) {
            assertTrue(BulgeMath.width(l) > BulgeMath.width(l - 1), "width " + l);
            assertTrue(BulgeMath.height(l) > BulgeMath.height(l - 1), "height " + l);
            assertTrue(BulgeMath.depth(l) > BulgeMath.depth(l - 1), "depth " + l);
        }
        assertEquals(BulgeMath.width(10), BulgeMath.width(99), 1e-9);
        assertEquals(BulgeMath.width(0), BulgeMath.width(-3), 1e-9);
    }

    @Test
    void whileWalkingItHangsFromTheWaistAndTheLegsShow() {
        for (int l = 0; l < BulgeMath.LIFT_LEVEL; l++) {
            double top = BulgeMath.centreY(l) + BulgeMath.height(l) / 2;
            double bottom = BulgeMath.centreY(l) - BulgeMath.height(l) / 2;
            assertEquals(BulgeMath.WAIST_Y, top, 1e-9);
            assertTrue(bottom > 0.15, "legs show below at level " + l);
            // the front stays just in front of the legs, everything else goes backwards
            assertEquals(BulgeMath.FRONT, BulgeMath.depth(l) / 2 - BulgeMath.back(l), 1e-9);
        }
    }

    @Test
    void liftedItRestsOnTheGroundAndRaisesThePlayer() {
        assertFalse(BulgeMath.lifted(BulgeMath.LIFT_LEVEL - 1));
        for (int l = BulgeMath.LIFT_LEVEL; l <= BulgeMath.MAX_LEVEL; l++) {
            assertTrue(BulgeMath.lifted(l));
            assertEquals(0.0, BulgeMath.centreY(l) - BulgeMath.height(l) / 2, 1e-9);
            assertTrue(BulgeMath.seatY(l) > 0.5);
        }
        assertTrue(BulgeMath.seatY(10) > BulgeMath.seatY(7));
    }

    @Test
    void scalesFollowTheModelSize() {
        assertEquals(BulgeMath.width(4), BulgeMath.scaleX(4) * BulgeMath.MODEL_W, 1e-9);
        assertEquals(BulgeMath.height(4), BulgeMath.scaleY(4) * BulgeMath.MODEL_H, 1e-9);
        assertEquals(BulgeMath.depth(4), BulgeMath.scaleZ(4) * BulgeMath.MODEL_D, 1e-9);
    }
}
