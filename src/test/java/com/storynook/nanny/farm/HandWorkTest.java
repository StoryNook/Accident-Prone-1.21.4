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

    @Test
    public void otherPlantsAreFoundByTheirOwnBlock() {
        assertEquals("NETHER_WART", HandWork.produce("NETHER_WART"));
        assertEquals("SWEET_BERRIES", HandWork.produce("SWEET_BERRY_BUSH"));
        assertEquals("COCOA_BEANS", HandWork.produce("COCOA"));
        assertEquals(2, HandWork.amount("NETHER_WART"));
        assertEquals(2, HandWork.amount("SWEET_BERRY_BUSH"));
        assertEquals(2, HandWork.amount("COCOA"));
        assertTrue(HandWork.isOtherPlant("COCOA"));
        assertFalse(HandWork.isOtherPlant("WHEAT"));
        assertTrue(HandWork.needsFarmland("BEETROOTS"));
        assertFalse(HandWork.needsFarmland("NETHER_WART"));
    }

    @Test
    public void saplingsFlowersTreesAndMushroomsAreNeverPicked() {
        for (String name : new String[] {"OAK_SAPLING", "DANDELION", "OAK_LOG", "RED_MUSHROOM",
                "BROWN_MUSHROOM", "OAK_LEAVES", "KELP", "KELP_PLANT", "BAMBOO_SAPLING", "MELON_STEM"}) {
            assertFalse(HandWork.isCrop(name), name);
            assertFalse(HandWork.isColumn(name), name);
            assertNull(HandWork.fruitOfAttachedStem(name), name);
        }
    }

    @Test
    public void berryBushStaysAndStartsAgainAtOne() {
        assertEquals(1, HandWork.replantAge("SWEET_BERRY_BUSH"));
        assertEquals(0, HandWork.replantAge("NETHER_WART"));
        assertEquals(0, HandWork.replantAge("COCOA"));
        assertEquals(0, HandWork.replantAge("WHEAT"));
        assertTrue(HandWork.pickedByUse("SWEET_BERRY_BUSH"));
        assertFalse(HandWork.pickedByUse("COCOA"));
    }

    @Test
    public void ripeAgesOfTheNewPlants() {
        assertTrue(HandWork.ripe(3, 3));    // nether wart and sweet berries
        assertFalse(HandWork.ripe(2, 3));
        assertTrue(HandWork.ripe(2, 2));    // cocoa
        assertFalse(HandWork.ripe(1, 2));
    }

    @Test
    public void onlyTheFruitAnAttachedStemPointsAtIsTaken() {
        assertEquals("MELON", HandWork.fruitOfAttachedStem("ATTACHED_MELON_STEM"));
        assertEquals("PUMPKIN", HandWork.fruitOfAttachedStem("ATTACHED_PUMPKIN_STEM"));
        assertTrue(HandWork.isStemFruit("ATTACHED_MELON_STEM", "MELON"));
        assertTrue(HandWork.isStemFruit("ATTACHED_PUMPKIN_STEM", "PUMPKIN"));
        // a plain stem (nothing attached) never gives a fruit
        assertFalse(HandWork.isStemFruit("MELON_STEM", "MELON"));
        assertFalse(HandWork.isStemFruit("PUMPKIN_STEM", "PUMPKIN"));
        // the wrong or a made-up fruit beside a stem
        assertFalse(HandWork.isStemFruit("ATTACHED_MELON_STEM", "PUMPKIN"));
        assertFalse(HandWork.isStemFruit("ATTACHED_PUMPKIN_STEM", "CARVED_PUMPKIN"));
        assertFalse(HandWork.isStemFruit("ATTACHED_PUMPKIN_STEM", "JACK_O_LANTERN"));
        assertFalse(HandWork.isStemFruit("ATTACHED_PUMPKIN_STEM", null));
        assertFalse(HandWork.isStemFruit(null, "PUMPKIN"));
    }

    @Test
    public void fruitGivesItsItem() {
        assertEquals("MELON_SLICE", HandWork.fruitItem("MELON"));
        assertEquals("PUMPKIN", HandWork.fruitItem("PUMPKIN"));
        assertNull(HandWork.fruitItem("CARVED_PUMPKIN"));
        assertEquals(5, HandWork.fruitAmount("MELON"));
        assertEquals(1, HandWork.fruitAmount("PUMPKIN"));
    }

    @Test
    public void stalksAreCutAboveTheBottomPiece() {
        assertTrue(HandWork.isColumn("SUGAR_CANE"));
        assertTrue(HandWork.isColumn("BAMBOO"));
        assertTrue(HandWork.isColumn("CACTUS"));
        assertEquals("BAMBOO", HandWork.columnProduce("BAMBOO"));
        assertEquals("CACTUS", HandWork.columnProduce("CACTUS"));
        assertEquals(0, HandWork.columnTaken(2));
        assertEquals(2, HandWork.columnTaken(3));
        assertEquals(11, HandWork.columnTaken(12));
    }

    @Test
    public void kelpIsLeftOutAndSaysWhy() {
        assertFalse(HandWork.isCrop("KELP"));
        assertFalse(HandWork.isColumn("KELP"));
        assertTrue(HandWork.KELP_SKIPPED.startsWith("kelp"));
    }
}
