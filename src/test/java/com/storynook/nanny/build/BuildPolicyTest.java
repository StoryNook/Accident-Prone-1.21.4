package com.storynook.nanny.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link BuildPolicy}: what counts as a building block,
 * what is still short, how she says it and which way round to turn a plan.
 */
public class BuildPolicyTest {

    private static Map<String, Integer> map() {
        return new LinkedHashMap<>();
    }

    private static Map<String, Integer> named(String... namesAndCounts) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < namesAndCounts.length; i += 2) {
            out.put(namesAndCounts[i], Integer.parseInt(namesAndCounts[i + 1]));
        }
        return out;
    }

    @Test
    public void isFiller() {
        assertTrue(BuildPolicy.isFiller("COBBLESTONE"));
        assertTrue(BuildPolicy.isFiller("STONE"));
        assertTrue(BuildPolicy.isFiller("DIRT"));
        assertTrue(BuildPolicy.isFiller("BIRCH_PLANKS"));
        assertFalse(BuildPolicy.isFiller("WATER_BUCKET"));
        assertFalse(BuildPolicy.isFiller("LEVER"));
        assertFalse(BuildPolicy.isFiller(null));
    }

    @Test
    public void pickFiller() {
        assertEquals("COBBLESTONE",
                BuildPolicy.pickFiller(named("STONE", "3", "COBBLESTONE", "2")));
        assertEquals("STONE", BuildPolicy.pickFiller(named("STONE", "3")));
        assertEquals("DIRT", BuildPolicy.pickFiller(named("DIRT", "1")));
        assertNull(BuildPolicy.pickFiller(named("WATER_BUCKET", "4")));
        assertNull(BuildPolicy.pickFiller(map()));
        assertNull(BuildPolicy.pickFiller(null));
    }

    @Test
    public void missingPlainShortage() {
        Map<String, Integer> missing = BuildPolicy.missing(
                named("STICKY_PISTON", "8", "LEVER", "1"),
                named("STICKY_PISTON", "3"));
        assertEquals(List.of("STICKY_PISTON", "LEVER"), List.copyOf(missing.keySet()));
        assertEquals(5, missing.get("STICKY_PISTON"));
        assertEquals(1, missing.get("LEVER"));
    }

    @Test
    public void missingNothingShort() {
        assertTrue(BuildPolicy.missing(named("LEVER", "2"), named("LEVER", "5")).isEmpty());
        assertTrue(BuildPolicy.missing(map(), named("LEVER", "5")).isEmpty());
        assertTrue(BuildPolicy.missing(null, named("LEVER", "1")).isEmpty());
        assertTrue(BuildPolicy.missing(named("LEVER", "1"), null)
                .equals(named("LEVER", "1")), "a null stock is an empty stock");
    }

    @Test
    public void missingFillerIsSatisfiedByAnyBuildingBlock() {
        Map<String, Integer> missing = BuildPolicy.missing(
                named("FILLER", "10"),
                named("COBBLESTONE", "4", "STONE", "3"));
        assertEquals(1, missing.size());
        assertEquals(3, missing.get("FILLER"));
    }

    @Test
    public void missingExactNeedsDrawOnDirtFirst() {
        Map<String, Integer> missing = BuildPolicy.missing(
                named("DIRT", "5", "FILLER", "4"),
                named("DIRT", "7"));
        assertEquals(List.of("FILLER"), List.copyOf(missing.keySet()));
        assertEquals(2, missing.get("FILLER"));

        // The exact need is covered, so all seven dirt is left for the filler.
        assertTrue(BuildPolicy.missing(named("DIRT", "3", "FILLER", "4"),
                named("DIRT", "7")).isEmpty());
        // A filler need that is not a building block is still short in full.
        assertEquals(4, BuildPolicy.missing(named("FILLER", "4"),
                named("WATER_BUCKET", "9")).get("FILLER"));
    }

    @Test
    public void pretty() {
        assertEquals("sticky pistons", BuildPolicy.pretty("STICKY_PISTON", 2));
        assertEquals("torches", BuildPolicy.pretty("TORCH", 2));
        assertEquals("redstone", BuildPolicy.pretty("REDSTONE", 5));
        assertEquals("building block", BuildPolicy.pretty("FILLER", 1));
        assertEquals("building blocks", BuildPolicy.pretty("FILLER", 3));
        assertEquals("lever", BuildPolicy.pretty("LEVER", 1));
        assertEquals("water buckets", BuildPolicy.pretty("WATER_BUCKET", 2));
        assertEquals("wheat seeds", BuildPolicy.pretty("WHEAT_SEEDS", 3));
        assertEquals("sugar cane", BuildPolicy.pretty("SUGAR_CANE", 4));
        assertEquals("bamboo", BuildPolicy.pretty("BAMBOO", 4));
        assertEquals("dirt", BuildPolicy.pretty("DIRT", 4));
    }

    @Test
    public void shoppingSentence() {
        assertEquals("I have everything I need.",
                BuildPolicy.shoppingSentence(map()));
        assertEquals("I have everything I need.",
                BuildPolicy.shoppingSentence(null));
        assertEquals("I still need 3 levers.",
                BuildPolicy.shoppingSentence(named("LEVER", "3")));
        assertEquals("I still need 8 sticky pistons, 2 water buckets and 12 building blocks.",
                BuildPolicy.shoppingSentence(named("STICKY_PISTON", "8",
                        "WATER_BUCKET", "2", "FILLER", "12")));
    }

    @Test
    public void quarterTurnsFor() {
        assertEquals(1, BuildPolicy.quarterTurnsFor(0f));
        assertEquals(2, BuildPolicy.quarterTurnsFor(90f));
        assertEquals(3, BuildPolicy.quarterTurnsFor(180f));
        assertEquals(0, BuildPolicy.quarterTurnsFor(270f));
        assertEquals(0, BuildPolicy.quarterTurnsFor(-90f));
        assertEquals(1, BuildPolicy.quarterTurnsFor(44f));
        assertEquals(1, BuildPolicy.quarterTurnsFor(400f));
    }
}