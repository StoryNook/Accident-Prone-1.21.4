package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link FuelBook}: burn ticks per fuel, how many of a
 * fuel are needed, and which fuel to pick from what is available.
 */
public class FuelBookTest {

    @Test
    public void burnTicks_coals() {
        assertEquals(1600, FuelBook.burnTicks("COAL"));
        assertEquals(1600, FuelBook.burnTicks("CHARCOAL"));
        assertEquals(1600, FuelBook.burnTicks("coal"), "case-insensitive");
        assertEquals(16000, FuelBook.burnTicks("COAL_BLOCK"));
    }

    @Test
    public void burnTicks_specialFuels() {
        assertEquals(4000, FuelBook.burnTicks("DRIED_KELP_BLOCK"));
        assertEquals(2400, FuelBook.burnTicks("BLAZE_ROD"));
        assertEquals(300, FuelBook.burnTicks("BAMBOO_BLOCK"));
    }

    @Test
    public void burnTicks_woodSuffixes() {
        assertEquals(300, FuelBook.burnTicks("OAK_PLANKS"));
        assertEquals(300, FuelBook.burnTicks("SPRUCE_LOG"));
        assertEquals(300, FuelBook.burnTicks("CRIMSON_STEM"));
        assertEquals(300, FuelBook.burnTicks("OAK_WOOD"));
        assertEquals(300, FuelBook.burnTicks("CRIMSON_HYPHAE"));
        assertEquals(300, FuelBook.burnTicks("oak_planks"), "case-insensitive");
    }

    @Test
    public void burnTicks_notFuel() {
        assertEquals(0, FuelBook.burnTicks("STICK"));
        assertEquals(0, FuelBook.burnTicks("LAVA_BUCKET"));
        assertEquals(0, FuelBook.burnTicks("WOODEN_DOOR"));
        assertEquals(0, FuelBook.burnTicks("SAPLING"));
        assertEquals(0, FuelBook.burnTicks("DIAMOND_SWORD"));
        assertEquals(0, FuelBook.burnTicks("NOT_AN_ITEM"));
        assertEquals(0, FuelBook.burnTicks(null));
        assertEquals(0, FuelBook.burnTicks(""));
    }

    @Test
    public void isFuel_matchesBurnTicks() {
        assertTrue(FuelBook.isFuel("COAL"));
        assertTrue(FuelBook.isFuel("coal"));
        assertTrue(FuelBook.isFuel("OAK_PLANKS"));
        assertTrue(FuelBook.isFuel("BLAZE_ROD"));
        assertFalse(FuelBook.isFuel("STICK"));
        assertFalse(FuelBook.isFuel("LAVA_BUCKET"));
        assertFalse(FuelBook.isFuel(null));
    }

    @Test
    public void fuelNeeded_oneItemPer200Ticks() {
        // COAL burns 1600 ticks: 8 items = 1600 ticks exactly -> 1.
        assertEquals(1, FuelBook.fuelNeeded("COAL", 8));
        // 9 items = 1800 ticks -> 2 coals.
        assertEquals(2, FuelBook.fuelNeeded("COAL", 9));
        // OAK_PLANKS burns 300: 3 items = 600 ticks -> 2 planks.
        assertEquals(2, FuelBook.fuelNeeded("OAK_PLANKS", 3));
        // COAL_BLOCK burns 16000: 80 items = 16000 ticks exactly -> 1.
        assertEquals(1, FuelBook.fuelNeeded("COAL_BLOCK", 80));
        // Nothing to smelt -> 0.
        assertEquals(0, FuelBook.fuelNeeded("COAL", 0));
        assertEquals(0, FuelBook.fuelNeeded("COAL", -5));
        // Not a fuel -> 0.
        assertEquals(0, FuelBook.fuelNeeded("STICK", 5));
        assertEquals(0, FuelBook.fuelNeeded(null, 5));
    }

    @Test
    public void pick_charcoalBeforeCoal() {
        Map<String, Integer> both = new LinkedHashMap<>();
        both.put("COAL", 5);
        both.put("CHARCOAL", 1);
        assertEquals("CHARCOAL", FuelBook.pick(both, 8));
    }

    @Test
    public void pick_planksBeforeLogs() {
        Map<String, Integer> both = new LinkedHashMap<>();
        both.put("OAK_LOG", 5);
        both.put("OAK_PLANKS", 1);
        assertEquals("OAK_PLANKS", FuelBook.pick(both, 8));
    }

    @Test
    public void pick_withinAWoodGroupTheBiggerPileWins() {
        Map<String, Integer> woods = new LinkedHashMap<>();
        woods.put("OAK_PLANKS", 2);
        woods.put("BIRCH_PLANKS", 7);
        assertEquals("BIRCH_PLANKS", FuelBook.pick(woods, 8));

        Map<String, Integer> logs = new LinkedHashMap<>();
        logs.put("SPRUCE_LOG", 3);
        logs.put("OAK_LOG", 9);
        assertEquals("OAK_LOG", FuelBook.pick(logs, 8));
    }

    @Test
    public void pick_coalBlockOnlyAt40PlusAndOnlyWhenNothingElse() {
        Map<String, Integer> blockOnly = new LinkedHashMap<>();
        blockOnly.put("COAL_BLOCK", 1);
        // 39 items: too few to bother with a whole block.
        assertNull(FuelBook.pick(blockOnly, 39));
        // 40 items and nothing else: the block goes.
        assertEquals("COAL_BLOCK", FuelBook.pick(blockOnly, 40));
        // 40 items but coal is available: coal wins, the block stays put.
        blockOnly.put("COAL", 1);
        assertEquals("COAL", FuelBook.pick(blockOnly, 40));
    }

    @Test
    public void pick_ignoresEmptyAndNonFuelEntries() {
        assertNull(FuelBook.pick(null, 8));
        assertNull(FuelBook.pick(new LinkedHashMap<>(), 8));
        Map<String, Integer> onlyNonFuels = new LinkedHashMap<>();
        onlyNonFuels.put("STICK", 64);
        onlyNonFuels.put("LAVA_BUCKET", 3);
        assertNull(FuelBook.pick(onlyNonFuels, 8));
        // Zero or negative counts are ignored too.
        Map<String, Integer> zeroCoal = new LinkedHashMap<>();
        zeroCoal.put("COAL", 0);
        assertNull(FuelBook.pick(zeroCoal, 8));
    }

    @Test
    public void pick_fullPreferenceOrder() {
        // Everything available at once: charcoal wins.
        Map<String, Integer> all = new LinkedHashMap<>();
        all.put("COAL_BLOCK", 1);
        all.put("COAL", 1);
        all.put("CHARCOAL", 1);
        all.put("DRIED_KELP_BLOCK", 1);
        all.put("BLAZE_ROD", 1);
        all.put("OAK_PLANKS", 1);
        all.put("BAMBOO_BLOCK", 1);
        all.put("OAK_LOG", 1);
        assertEquals("CHARCOAL", FuelBook.pick(all, 8));
        all.remove("CHARCOAL");
        assertEquals("COAL", FuelBook.pick(all, 8));
        all.remove("COAL");
        assertEquals("DRIED_KELP_BLOCK", FuelBook.pick(all, 8));
        all.remove("DRIED_KELP_BLOCK");
        assertEquals("BLAZE_ROD", FuelBook.pick(all, 8));
        all.remove("BLAZE_ROD");
        assertEquals("OAK_PLANKS", FuelBook.pick(all, 8));
        all.remove("OAK_PLANKS");
        assertEquals("BAMBOO_BLOCK", FuelBook.pick(all, 8));
        all.remove("BAMBOO_BLOCK");
        assertEquals("OAK_LOG", FuelBook.pick(all, 8));
        all.remove("OAK_LOG");
        assertNull(FuelBook.pick(all, 8));
    }
}
