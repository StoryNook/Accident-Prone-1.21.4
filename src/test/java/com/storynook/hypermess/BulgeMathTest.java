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
    void messLevelsFollowTheThreshold() {
        assertEquals(-1, BulgeMath.messLevel(99.9, 400));
        assertEquals(0, BulgeMath.messLevel(100, 400));
        assertEquals(6, BulgeMath.messLevel(399, 400));
        assertEquals(7, BulgeMath.messLevel(400, 400));
        assertEquals(8, BulgeMath.messLevel(500, 400));
        assertEquals(9, BulgeMath.messLevel(600, 400));
        assertEquals(10, BulgeMath.messLevel(800, 400));
        assertEquals(10, BulgeMath.messLevel(99999, 400));
        assertEquals(-1, BulgeMath.messLevel(5000, 0));
        int last = -1;
        for (int f = 100; f < 1000; f += 10) {
            int l = BulgeMath.messLevel(f, 1000);
            assertTrue(l >= last && l < BulgeMath.LIFT_LEVEL, "never lifted under the threshold: " + f);
            last = l;
        }
        assertEquals(6, last);
        assertEquals(7, BulgeMath.messLevel(100, 100));
    }

    @Test
    void wetSagsFollowTheDiaperStatesAndNeverLift() {
        assertEquals(0, BulgeMath.wetStage(0));
        assertEquals(1, BulgeMath.wetStage(20));
        assertEquals(2, BulgeMath.wetStage(51));
        assertEquals(3, BulgeMath.wetStage(100));
        assertEquals(3, BulgeMath.wetStage(900));
        for (int s = 1; s <= 3; s++) {
            assertFalse(BulgeMath.lifted(BulgeMath.wetGeometry(s)));
            String name = BulgeMath.wetModelName(s);
            for (String file : new String[] {"items/" + name + ".json", "models/item/" + name + ".json"}) {
                assertTrue(new java.io.File("src/main/resources/StoryNook1.2.4/assets/storynook/" + file).isFile(), file);
            }
        }
    }

    @Test
    void everyLevelHasItsOwnModelInThePack() {
        assertEquals("bulge_0", BulgeMath.modelName(-2));
        assertEquals("bulge_10", BulgeMath.modelName(40));
        for (int l = 0; l <= BulgeMath.MAX_LEVEL; l++) {
            String name = BulgeMath.modelName(l);
            for (String file : new String[] {"items/" + name + ".json", "models/item/" + name + ".json"}) {
                assertTrue(new java.io.File("src/main/resources/StoryNook1.2.4/assets/storynook/" + file).isFile(), file);
            }
        }
    }

    @org.junit.jupiter.api.Test
    void bodyTurnsTowardsTravelAndStaysNearTheHead() {
        // Standing still, looking the same way: nothing changes.
        org.junit.jupiter.api.Assertions.assertEquals(0f, BulgeMath.nextBodyYaw(0f, 0f, 0, 0), 0.001f);
        // Walking south (+Z, yaw 0) while the body was turned 40 degrees: it swings back towards 0.
        float body = 40f;
        for (int i = 0; i < 30; i++) body = BulgeMath.nextBodyYaw(body, 0f, 0, 0.2);
        org.junit.jupiter.api.Assertions.assertEquals(0f, body, 0.5f);
        // Strafing west-ish while looking south: the body follows the travel but stays within 50 of the head.
        body = 0f;
        for (int i = 0; i < 30; i++) body = BulgeMath.nextBodyYaw(body, 0f, -0.2, 0);
        org.junit.jupiter.api.Assertions.assertEquals(50f, Math.abs(body), 0.5f);
        // Walking backwards: the body keeps facing the way the head looks.
        body = 0f;
        for (int i = 0; i < 30; i++) body = BulgeMath.nextBodyYaw(body, 0f, 0, -0.2);
        org.junit.jupiter.api.Assertions.assertEquals(0f, body, 0.5f);
        // Looking round while standing still drags the body once past the limit.
        org.junit.jupiter.api.Assertions.assertEquals(40f, BulgeMath.nextBodyYaw(0f, 90f, 0, 0), 0.001f);
    }

    @org.junit.jupiter.api.Test
    public void aSaggingDiaperTakesMoreOfEachMess() {
        org.junit.jupiter.api.Assertions.assertEquals(0.5, BulgeMath.messShare(2, false));
        org.junit.jupiter.api.Assertions.assertEquals(0.25, BulgeMath.messShare(3, false));
        org.junit.jupiter.api.Assertions.assertEquals(1.0, BulgeMath.messShare(2, true));
        org.junit.jupiter.api.Assertions.assertEquals(0.5, BulgeMath.messShare(3, true));
        org.junit.jupiter.api.Assertions.assertEquals(1.0, BulgeMath.messShare(1, true));
    }

    @org.junit.jupiter.api.Test
    public void slownessBuildsWithTheSag() {
        org.junit.jupiter.api.Assertions.assertEquals(0, BulgeMath.sagSlowness(49, 300));
        org.junit.jupiter.api.Assertions.assertEquals(1, BulgeMath.sagSlowness(50, 300));
        org.junit.jupiter.api.Assertions.assertEquals(1, BulgeMath.sagSlowness(100, 300));
        int last = 1;
        for (int f = 100; f < 300; f += 5) {
            int now = BulgeMath.sagSlowness(f, 300);
            org.junit.jupiter.api.Assertions.assertTrue(now >= last && now <= 4, "never drops, never past IV");
            last = now;
        }
        org.junit.jupiter.api.Assertions.assertEquals(4, BulgeMath.sagSlowness(299, 300));
        org.junit.jupiter.api.Assertions.assertEquals(4, BulgeMath.sagSlowness(300, 300));
    }
}
