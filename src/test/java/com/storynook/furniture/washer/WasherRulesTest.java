package com.storynook.furniture.washer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class WasherRulesTest {

    @Test
    public void snapYawGoesToTheNearestQuarter() {
        assertEquals(0f, WasherRules.snapYaw(0f));
        assertEquals(0f, WasherRules.snapYaw(44f));
        assertEquals(0f, WasherRules.snapYaw(-44f));
        assertEquals(90f, WasherRules.snapYaw(46f));
        assertEquals(180f, WasherRules.snapYaw(-180f));
        assertEquals(270f, WasherRules.snapYaw(-90f));
        assertEquals(0f, WasherRules.snapYaw(360f));
    }

    @Test
    public void theFrontFacesBackAtThePlacer() {
        // Placer looks south (yaw 0): front north. East 270 -> front west, as the vanilla furnace faced.
        assertArrayEquals(new int[] {0, -1}, WasherRules.frontOffset(0f));
        assertArrayEquals(new int[] {1, 0}, WasherRules.frontOffset(90f));
        assertArrayEquals(new int[] {0, 1}, WasherRules.frontOffset(180f));
        assertArrayEquals(new int[] {-1, 0}, WasherRules.frontOffset(270f));
    }

    @Test
    public void aFurnaceFacingGivesTheYawThatPutsTheFrontThere() {
        assertEquals(0f, WasherRules.yawForFacing("NORTH"));
        assertEquals(90f, WasherRules.yawForFacing("EAST"));
        assertEquals(180f, WasherRules.yawForFacing("SOUTH"));
        assertEquals(270f, WasherRules.yawForFacing("WEST"));
        assertTrue(WasherRules.yawForFacing("UP") < 0f);
        assertTrue(WasherRules.yawForFacing("SELF") < 0f);
        assertTrue(WasherRules.yawForFacing(null) < 0f);
        // Round trip: the front of that yaw is the furnace's facing again.
        assertArrayEquals(new int[] {0, -1}, WasherRules.frontOffset(WasherRules.yawForFacing("NORTH")));
        assertArrayEquals(new int[] {1, 0}, WasherRules.frontOffset(WasherRules.yawForFacing("EAST")));
        assertArrayEquals(new int[] {0, 1}, WasherRules.frontOffset(WasherRules.yawForFacing("SOUTH")));
        assertArrayEquals(new int[] {-1, 0}, WasherRules.frontOffset(WasherRules.yawForFacing("WEST")));
    }

    /** Turning the model's north-facing front by the display rotation (right-hand, about +Y) must land on the front offset. */
    @Test
    public void theDisplayRotationTurnsTheModelFrontOntoTheFrontOffset() {
        for (float yaw : new float[] {0f, 90f, 180f, 270f}) {
            double a = Math.toRadians(WasherRules.displayRotationDegrees(yaw) - WasherRules.DISPLAY_YAW_OFFSET_DEGREES);
            // model front = (0, -1) in (x, z); rotation about +Y: x' = x cos + z sin, z' = -x sin + z cos
            double x = -Math.sin(a), z = -Math.cos(a);
            int[] f = WasherRules.frontOffset(yaw);
            assertEquals(f[0], Math.round(x), "x for yaw " + yaw);
            assertEquals(f[1], Math.round(z), "z for yaw " + yaw);
        }
    }

    @Test
    public void theTranslationLiftsToTheCellMiddleAndNudgesForward() {
        float[] t = WasherRules.displayTranslation(0f);   // front north
        assertEquals(0f, t[0], 1e-6);
        assertEquals(WasherRules.DISPLAY_LIFT, t[1], 1e-6);
        assertEquals(-WasherRules.DISPLAY_FORWARD_SHIFT, t[2], 1e-6);
        float[] e = WasherRules.displayTranslation(90f);  // front east
        assertEquals(WasherRules.DISPLAY_FORWARD_SHIFT, e[0], 1e-6);
        assertEquals(0f, e[2], 1e-6);
    }

    @Test
    public void theOldFrameLookIsWhatTheConstantsSay() {
        // 2.15 (model fixed scale) * 0.5 (frame scale); 0.4375 + 16.89/16*0.5 from the frame cell centre, 1.0 to the furnace.
        assertEquals(2.15 * 0.5, WasherRules.DISPLAY_SCALE, 0.001);
        assertEquals(1.0 - (0.4375 + 16.89 / 16.0 * 0.5), WasherRules.DISPLAY_FORWARD_SHIFT, 0.001);
        assertEquals(0.5f, WasherRules.DISPLAY_LIFT);
    }

    @Test
    public void onlyAFurnaceWithTheMarkerIsAnOldWasher() {
        assertTrue(WasherRules.isOldWasher("FURNACE", 626014));
        assertFalse(WasherRules.isOldWasher("FURNACE", null));
        assertFalse(WasherRules.isOldWasher("FURNACE", 626015));
        assertFalse(WasherRules.isOldWasher("FURNACE", 0));
        assertFalse(WasherRules.isOldWasher("BLAST_FURNACE", 626014));
        assertFalse(WasherRules.isOldWasher("SMOKER", 626014));
        assertFalse(WasherRules.isOldWasher("BARRIER", 626014));
        assertFalse(WasherRules.isOldWasher(null, 626014));
    }

    @Test
    public void onlyAirAndSmallPlantsGiveWay() {
        assertTrue(WasherRules.isReplaceable("AIR"));
        assertTrue(WasherRules.isReplaceable("CAVE_AIR"));
        assertTrue(WasherRules.isReplaceable("SHORT_GRASS"));
        assertTrue(WasherRules.isReplaceable("VINE"));
        assertFalse(WasherRules.isReplaceable("WATER"));
        assertFalse(WasherRules.isReplaceable("LAVA"));
        assertFalse(WasherRules.isReplaceable("STONE"));
        assertFalse(WasherRules.isReplaceable("BARRIER"));
        assertFalse(WasherRules.isReplaceable("TALL_GRASS"));
        assertFalse(WasherRules.isReplaceable(null));
    }

    @Test
    public void placementChecksInOrder() {
        assertEquals(WasherRules.Placement.OK, WasherRules.placement(true, true, false));
        assertEquals(WasherRules.Placement.OUT_OF_WORLD, WasherRules.placement(false, true, false));
        assertEquals(WasherRules.Placement.NOT_REPLACEABLE, WasherRules.placement(true, false, false));
        assertEquals(WasherRules.Placement.ENTITY_IN_WAY, WasherRules.placement(true, true, true));
    }
}
