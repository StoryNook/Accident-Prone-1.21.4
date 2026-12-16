package com.storynook.nanny.mining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class OreSpotterTest {
    @Test
    void rareOreComesFirstAndNetherOreCounts() {
        assertTrue(OreSpotter.value("ANCIENT_DEBRIS") > OreSpotter.value("DEEPSLATE_DIAMOND_ORE"));
        assertTrue(OreSpotter.value("DIAMOND_ORE") > OreSpotter.value("IRON_ORE"));
        assertTrue(OreSpotter.value("IRON_ORE") > OreSpotter.value("COAL_ORE"));
        assertTrue(OreSpotter.value("NETHER_QUARTZ_ORE") > 0);
        assertTrue(OreSpotter.value("NETHER_GOLD_ORE") > 0);
        assertEquals(0, OreSpotter.value("STONE"));
        assertEquals(OreSpotter.value("DIAMOND_ORE"), OreSpotter.value("DEEPSLATE_DIAMOND_ORE"));
        assertTrue(OreSpotter.gapMs("COAL_ORE") > OreSpotter.gapMs("IRON_ORE"));
        assertTrue(OreSpotter.gapMs("IRON_ORE") > OreSpotter.gapMs("ANCIENT_DEBRIS"));
    }

    @Test
    void names() {
        assertEquals("diamond ore", OreSpotter.name("DEEPSLATE_DIAMOND_ORE"));
        assertEquals("ancient debris", OreSpotter.name("ANCIENT_DEBRIS"));
        assertEquals("nether quartz ore", OreSpotter.name("NETHER_QUARTZ_ORE"));
    }

    @Test
    void sameVeinIsMentionedOnce() {
        List<OreSpotter.Told> told = List.of(new OreSpotter.Told("IRON_ORE", 10, 20, 30));
        assertTrue(OreSpotter.alreadyTold(told, "DEEPSLATE_IRON_ORE", 12, 21, 33));
        assertFalse(OreSpotter.alreadyTold(told, "IRON_ORE", 20, 20, 30));
        assertFalse(OreSpotter.alreadyTold(told, "GOLD_ORE", 10, 20, 30));
    }

    @Test
    void directionsFromThePlayersPointOfView() {
        // yaw 0 faces +Z; the player's right is then -X
        assertEquals("ahead of you, about 6 blocks away", OreSpotter.direction(0, 0, 0, 6));
        assertEquals("behind you, about 6 blocks away", OreSpotter.direction(0, 0, 0, -6));
        assertEquals("to your right, about 5 blocks away", OreSpotter.direction(0, -5, 0, 0));
        assertEquals("to your left, about 5 blocks away", OreSpotter.direction(0, 5, 0, 0));
        // yaw 90 faces -X
        assertEquals("ahead of you, about 5 blocks away", OreSpotter.direction(90, -5, 0, 0));
        assertEquals("ahead on your left, above you, about 6 blocks away", OreSpotter.direction(0, 4, 3, 4));
        assertEquals("right above you", OreSpotter.direction(0, 0.5, 4, 0.5));
        assertEquals("right below you", OreSpotter.direction(0, 0, -3, 1));
    }

    @Test
    void sentences() {
        assertEquals("I can see some iron ore, to your left, about 5 blocks away.",
                OreSpotter.sentence("IRON_ORE", "to your left, about 5 blocks away", 0));
        assertTrue(OreSpotter.sentence("ANCIENT_DEBRIS", "ahead of you, about 4 blocks away", 0)
                .contains("ancient debris"));
    }
}
