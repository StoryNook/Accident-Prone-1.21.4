package com.storynook.nanny.farm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link HandWork}: the hand-work rules are pure, so
 * every branch is exercised without a Bukkit server.
 */
public class HandWorkTest {

    @Test
    public void isCropKnowsTheFourCrops() {
        assertTrue(HandWork.isCrop("WHEAT"));
        assertTrue(HandWork.isCrop("CARROTS"));
        assertTrue(HandWork.isCrop("POTATOES"));
        assertTrue(HandWork.isCrop("BEETROOTS"));
    }

    @Test
    public void isCropRejectsEverythingElse() {
        assertFalse(HandWork.isCrop("STONE"));
        assertFalse(HandWork.isCrop("FARMLAND"));
        assertFalse(HandWork.isCrop(""));
        assertFalse(HandWork.isCrop(null));
    }

    @Test
    public void produceNamesTheItemSheKeeps() {
        assertEquals("WHEAT", HandWork.produce("WHEAT"));
        assertEquals("CARROT", HandWork.produce("CARROTS"));
        assertEquals("POTATO", HandWork.produce("POTATOES"));
        assertEquals("BEETROOT", HandWork.produce("BEETROOTS"));
    }

    @Test
    public void produceIsNullForAnythingElse() {
        assertNull(HandWork.produce("STONE"));
        assertNull(HandWork.produce(""));
        assertNull(HandWork.produce(null));
    }

    @Test
    public void amountIsWhatSheKeepsAfterReplanting() {
        assertEquals(1, HandWork.amount("WHEAT"));
        assertEquals(2, HandWork.amount("CARROTS"));
        assertEquals(2, HandWork.amount("POTATOES"));
        assertEquals(1, HandWork.amount("BEETROOTS"));
    }

    @Test
    public void amountIsZeroForAnythingElse() {
        assertEquals(0, HandWork.amount("STONE"));
        assertEquals(0, HandWork.amount(""));
        assertEquals(0, HandWork.amount(null));
    }

    @Test
    public void ripeNeedsAMaximumAgeAndAnAgeUpToIt() {
        assertTrue(HandWork.ripe(7, 7));
        assertTrue(HandWork.ripe(8, 7), "over-grown is still ripe");
        assertFalse(HandWork.ripe(6, 7));
        assertFalse(HandWork.ripe(0, 0), "no maximum age: never ripe");
        assertFalse(HandWork.ripe(3, -1));
    }

    @Test
    public void constantsMatchTheTask() {
        assertEquals(6, HandWork.CROPS_PER_VISIT);
        assertEquals(2.5, HandWork.REACH, 0.0);
        assertEquals(60_000L, HandWork.LOOK_AGAIN_MS);
    }

    @org.junit.jupiter.api.Test
    public void caneIsCutWhenGrownAndTheBottomStays() {
        org.junit.jupiter.api.Assertions.assertEquals(0, HandWork.caneTaken(1));
        org.junit.jupiter.api.Assertions.assertEquals(0, HandWork.caneTaken(2));
        org.junit.jupiter.api.Assertions.assertEquals(2, HandWork.caneTaken(3));
        org.junit.jupiter.api.Assertions.assertEquals(3, HandWork.caneTaken(4));
    }
}
