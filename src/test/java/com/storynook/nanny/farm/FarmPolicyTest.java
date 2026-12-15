package com.storynook.nanny.farm;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link FarmPolicy}: what counts as produce, what a
 * seed grows and when a farm is worth running.
 */
public class FarmPolicyTest {

    @Test
    public void isProduce() {
        assertTrue(FarmPolicy.isProduce("WHEAT"));
        assertTrue(FarmPolicy.isProduce("WHEAT_SEEDS"));
        assertTrue(FarmPolicy.isProduce("CARROT"));
        assertTrue(FarmPolicy.isProduce("POTATO"));
        assertTrue(FarmPolicy.isProduce("POISONOUS_POTATO"));
        assertTrue(FarmPolicy.isProduce("BEETROOT"));
        assertTrue(FarmPolicy.isProduce("BEETROOT_SEEDS"));
        assertTrue(FarmPolicy.isProduce("NETHER_WART"));
        assertTrue(FarmPolicy.isProduce("SUGAR_CANE"));
        assertTrue(FarmPolicy.isProduce("BAMBOO"));
        assertTrue(FarmPolicy.isProduce("CACTUS"));
        assertTrue(FarmPolicy.isProduce("KELP"));
        assertTrue(FarmPolicy.isProduce("PUMPKIN"));
        assertTrue(FarmPolicy.isProduce("MELON_SLICE"));
        assertTrue(FarmPolicy.isProduce("MELON"));
        assertTrue(FarmPolicy.isProduce("COCOA_BEANS"));
        assertTrue(FarmPolicy.isProduce("SWEET_BERRIES"));
        assertTrue(FarmPolicy.isProduce("EGG"));
        assertTrue(FarmPolicy.isProduce("HONEYCOMB"));
        assertTrue(FarmPolicy.isProduce("HONEY_BOTTLE"));

        assertFalse(FarmPolicy.isProduce("STONE"));
        assertFalse(FarmPolicy.isProduce("DIRT"));
        assertFalse(FarmPolicy.isProduce("FARMLAND"));
        assertFalse(FarmPolicy.isProduce(null));
    }

    @Test
    public void isProduceIsCaseInsensitive() {
        assertTrue(FarmPolicy.isProduce("wheat"));
        assertTrue(FarmPolicy.isProduce("Sugar_Cane"));
        assertFalse(FarmPolicy.isProduce("cobblestone"));
    }

    @Test
    public void cropFor() {
        assertEquals("WHEAT", FarmPolicy.cropFor("WHEAT_SEEDS"));
        assertEquals("CARROTS", FarmPolicy.cropFor("CARROT"));
        assertEquals("POTATOES", FarmPolicy.cropFor("POTATO"));
        assertEquals("BEETROOTS", FarmPolicy.cropFor("BEETROOT_SEEDS"));
        assertEquals("NETHER_WART", FarmPolicy.cropFor("NETHER_WART"));
        assertEquals("WHEAT", FarmPolicy.cropFor("wheat_seeds"));

        assertNull(FarmPolicy.cropFor("SUGAR_CANE"), "not a seed");
        assertNull(FarmPolicy.cropFor("STONE"));
        assertNull(FarmPolicy.cropFor(null));
    }

    @Test
    public void soilFor() {
        assertEquals("SOUL_SAND", FarmPolicy.soilFor("NETHER_WART"));
        assertEquals("FARMLAND", FarmPolicy.soilFor("WHEAT"));
        assertEquals("FARMLAND", FarmPolicy.soilFor("CARROTS"));
        assertEquals("FARMLAND", FarmPolicy.soilFor("POTATOES"));
        assertEquals("FARMLAND", FarmPolicy.soilFor("BEETROOTS"));
        assertEquals("FARMLAND", FarmPolicy.soilFor("wheat"));

        assertNull(FarmPolicy.soilFor("SUGAR_CANE"));
        assertNull(FarmPolicy.soilFor("STONE"));
        assertNull(FarmPolicy.soilFor(null));
    }

    @Test
    public void blockKinds() {
        assertTrue(FarmPolicy.isAgeCrop("WHEAT"));
        assertTrue(FarmPolicy.isAgeCrop("CARROTS"));
        assertTrue(FarmPolicy.isAgeCrop("POTATOES"));
        assertTrue(FarmPolicy.isAgeCrop("BEETROOTS"));
        assertTrue(FarmPolicy.isAgeCrop("NETHER_WART"));
        assertTrue(FarmPolicy.isAgeCrop("COCOA"));
        assertTrue(FarmPolicy.isAgeCrop("SWEET_BERRY_BUSH"));
        assertFalse(FarmPolicy.isAgeCrop("SUGAR_CANE"));
        assertFalse(FarmPolicy.isAgeCrop("STONE"));
        assertFalse(FarmPolicy.isAgeCrop(null));

        assertTrue(FarmPolicy.isStackCrop("SUGAR_CANE"));
        assertTrue(FarmPolicy.isStackCrop("BAMBOO"));
        assertTrue(FarmPolicy.isStackCrop("CACTUS"));
        assertTrue(FarmPolicy.isStackCrop("KELP_PLANT"));
        assertFalse(FarmPolicy.isStackCrop("KELP"));
        assertFalse(FarmPolicy.isStackCrop("WHEAT"));
        assertFalse(FarmPolicy.isStackCrop(null));

        assertTrue(FarmPolicy.isFruitBlock("PUMPKIN"));
        assertTrue(FarmPolicy.isFruitBlock("MELON"));
        assertFalse(FarmPolicy.isFruitBlock("MELON_SLICE"));
        assertFalse(FarmPolicy.isFruitBlock("STONE"));
        assertFalse(FarmPolicy.isFruitBlock(null));
    }

    @Test
    public void ready() {
        assertTrue(FarmPolicy.ready(8, 2, 4, 0.7), "8 of 10 ripe, at least 4");
        assertFalse(FarmPolicy.ready(3, 0, 4, 0.7), "too few ripe");
        assertFalse(FarmPolicy.ready(5, 5, 4, 0.7), "only half the field is ripe");
        assertFalse(FarmPolicy.ready(0, 0, 0, 0.0), "nothing planted");
        assertTrue(FarmPolicy.ready(4, 0, 4, 0.5), "exactly the minimum");
    }

    @Test
    public void nextCheckMs() {
        assertEquals(600000L, FarmPolicy.nextCheckMs(true, 0), "a run that gave nothing");
        assertEquals(600000L, FarmPolicy.nextCheckMs(true, -1));
        assertEquals(180000L, FarmPolicy.nextCheckMs(true, 12), "a run that gave something");
        assertEquals(60000L, FarmPolicy.nextCheckMs(false, 0), "not ready");
        assertEquals(60000L, FarmPolicy.nextCheckMs(false, 12));
    }

    @Test
    public void boxGrownByTheMargin() {
        List<int[]> points = new ArrayList<>();
        points.add(new int[] {0, 60, 0});
        points.add(new int[] {4, 64, -2});
        assertArrayEquals(new int[] {-2, 58, -4, 6, 66, 2}, FarmPolicy.box(points, 2));
        assertArrayEquals(new int[] {0, 60, -2, 4, 64, 0}, FarmPolicy.box(points, 0));
    }

    @Test
    public void boxOfNothingIsNull() {
        assertNull(FarmPolicy.box(null, 2));
        assertNull(FarmPolicy.box(new ArrayList<>(), 2));
    }
}