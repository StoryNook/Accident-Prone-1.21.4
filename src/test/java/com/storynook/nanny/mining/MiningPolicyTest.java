package com.storynook.nanny.mining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link MiningPolicy}: ore veins, pickaxe tiers,
 * torches and threats.
 */
public class MiningPolicyTest {

    /** A lookup over a map keyed "x,y,z"; missing keys read as null. */
    private static MiningPolicy.BlockLookup lookup(Map<String, String> blocks) {
        return (x, y, z) -> blocks.get(x + "," + y + "," + z);
    }

    private static Map<String, String> blocks(Object... pairs) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], (String) pairs[i + 1]);
        }
        return map;
    }

    @Test
    public void isOre() {
        assertTrue(MiningPolicy.isOre("IRON_ORE"));
        assertTrue(MiningPolicy.isOre("DEEPSLATE_GOLD_ORE"));
        assertTrue(MiningPolicy.isOre("ANCIENT_DEBRIS"));
        assertTrue(MiningPolicy.isOre("coal_ore"), "case-insensitive");
        assertFalse(MiningPolicy.isOre("STONE"));
        assertFalse(MiningPolicy.isOre(null));
    }

    @Test
    public void sameVein() {
        assertTrue(MiningPolicy.sameVein("IRON_ORE", "DEEPSLATE_IRON_ORE"));
        assertTrue(MiningPolicy.sameVein("DEEPSLATE_IRON_ORE", "IRON_ORE"));
        assertFalse(MiningPolicy.sameVein("IRON_ORE", "GOLD_ORE"));
        assertFalse(MiningPolicy.sameVein("STONE", "STONE"), "not an ore");
        assertFalse(MiningPolicy.sameVein("IRON_ORE", null));
    }

    @Test
    public void vein_lineOfThree() {
        Map<String, String> map = blocks(
                "1,0,0", "IRON_ORE",
                "2,0,0", "IRON_ORE",
                "3,0,0", "IRON_ORE");
        List<int[]> vein = MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 10);
        assertEquals(3, vein.size());
        assertEquals(1, vein.get(0)[0], "nearest step first");
        assertEquals(2, vein.get(1)[0]);
        assertEquals(3, vein.get(2)[0]);
    }

    @Test
    public void vein_diagonalNeighbour() {
        Map<String, String> map = blocks("1,1,1", "IRON_ORE");
        List<int[]> vein = MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 10);
        assertEquals(1, vein.size());
        assertEquals(1, vein.get(0)[0]);
        assertEquals(1, vein.get(0)[1]);
        assertEquals(1, vein.get(0)[2]);
    }

    @Test
    public void vein_doesNotFollowOtherOre() {
        Map<String, String> map = blocks("1,0,0", "GOLD_ORE");
        assertTrue(MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 10).isEmpty());
    }

    @Test
    public void vein_followsDeepslateVariant() {
        Map<String, String> map = blocks("1,0,0", "DEEPSLATE_IRON_ORE");
        List<int[]> vein = MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 10);
        assertEquals(1, vein.size());
        assertEquals(1, vein.get(0)[0]);
    }

    @Test
    public void vein_capsAtMax() {
        Map<String, String> map = blocks(
                "1,0,0", "IRON_ORE",
                "2,0,0", "IRON_ORE",
                "3,0,0", "IRON_ORE");
        List<int[]> vein = MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 2);
        assertEquals(2, vein.size());
        assertEquals(1, vein.get(0)[0]);
        assertEquals(2, vein.get(1)[0]);
    }

    @Test
    public void vein_neverIncludesStart() {
        Map<String, String> map = blocks(
                "0,0,0", "IRON_ORE",
                "1,0,0", "IRON_ORE");
        List<int[]> vein = MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 10);
        assertEquals(1, vein.size());
        assertEquals(1, vein.get(0)[0]);
    }

    @Test
    public void vein_stopsAtSixBlocks() {
        Map<String, String> map = blocks("8,0,0", "IRON_ORE");
        assertTrue(MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 10).isEmpty(),
                "8 blocks away is out of reach");
    }

    @Test
    public void vein_emptyResults() {
        Map<String, String> map = blocks("1,0,0", "IRON_ORE");
        assertTrue(MiningPolicy.vein(0, 0, 0, "STONE", lookup(map), 10).isEmpty(),
                "not an ore");
        assertTrue(MiningPolicy.vein(0, 0, 0, "IRON_ORE", null, 10).isEmpty(),
                "null lookup");
        assertTrue(MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), 0).isEmpty());
        assertTrue(MiningPolicy.vein(0, 0, 0, "IRON_ORE", lookup(map), -1).isEmpty());
    }

    @Test
    public void pickTier() {
        assertEquals(0, MiningPolicy.pickTier("WOODEN_PICKAXE"));
        assertEquals(0, MiningPolicy.pickTier("GOLDEN_PICKAXE"));
        assertEquals(1, MiningPolicy.pickTier("STONE_PICKAXE"));
        assertEquals(2, MiningPolicy.pickTier("IRON_PICKAXE"));
        assertEquals(3, MiningPolicy.pickTier("DIAMOND_PICKAXE"));
        assertEquals(4, MiningPolicy.pickTier("NETHERITE_PICKAXE"));
        assertEquals(-1, MiningPolicy.pickTier("TORCH"));
        assertEquals(-1, MiningPolicy.pickTier(null));
    }

    @Test
    public void requiredTier() {
        assertEquals(0, MiningPolicy.requiredTier("COAL_ORE"));
        assertEquals(0, MiningPolicy.requiredTier("DEEPSLATE_NETHER_QUARTZ_ORE"));
        assertEquals(0, MiningPolicy.requiredTier("NETHER_GOLD_ORE"));
        assertEquals(1, MiningPolicy.requiredTier("IRON_ORE"));
        assertEquals(1, MiningPolicy.requiredTier("DEEPSLATE_IRON_ORE"));
        assertEquals(1, MiningPolicy.requiredTier("COPPER_ORE"));
        assertEquals(1, MiningPolicy.requiredTier("LAPIS_ORE"));
        assertEquals(2, MiningPolicy.requiredTier("GOLD_ORE"));
        assertEquals(2, MiningPolicy.requiredTier("REDSTONE_ORE"));
        assertEquals(2, MiningPolicy.requiredTier("DIAMOND_ORE"));
        assertEquals(2, MiningPolicy.requiredTier("EMERALD_ORE"));
        assertEquals(3, MiningPolicy.requiredTier("ANCIENT_DEBRIS"));
        assertEquals(2, MiningPolicy.requiredTier("RUBY_ORE"), "unknown ore");
        assertEquals(-1, MiningPolicy.requiredTier("STONE"));
        assertEquals(-1, MiningPolicy.requiredTier(null));
    }

    @Test
    public void canMine() {
        assertTrue(MiningPolicy.canMine("STONE_PICKAXE", "IRON_ORE"));
        assertFalse(MiningPolicy.canMine("STONE_PICKAXE", "DIAMOND_ORE"));
        assertTrue(MiningPolicy.canMine("WOODEN_PICKAXE", "COAL_ORE"));
        assertFalse(MiningPolicy.canMine("WOODEN_PICKAXE", "IRON_ORE"));
        assertTrue(MiningPolicy.canMine("NETHERITE_PICKAXE", "ANCIENT_DEBRIS"));
        assertFalse(MiningPolicy.canMine("IRON_PICKAXE", "ANCIENT_DEBRIS"));
        assertFalse(MiningPolicy.canMine("TORCH", "COAL_ORE"), "not a pickaxe");
        assertFalse(MiningPolicy.canMine("DIAMOND_PICKAXE", "STONE"));
        assertFalse(MiningPolicy.canMine(null, "COAL_ORE"));
    }

    @Test
    public void bestPick() {
        List<String> items = List.of("DIAMOND_PICKAXE", "STONE_PICKAXE", "TORCH");
        assertEquals("STONE_PICKAXE", MiningPolicy.bestPick(items, "COAL_ORE"),
                "do not wear out the diamond pickaxe on coal");
        assertEquals("DIAMOND_PICKAXE", MiningPolicy.bestPick(items, "DIAMOND_ORE"));
        // The brief also asks for null here, but that contradicts its own rules:
        // ANCIENT_DEBRIS needs tier 3 and DIAMOND_PICKAXE is tier 3, so it can
        // mine it and is the only pickaxe that can. Rule-consistent expectation:
        assertEquals("DIAMOND_PICKAXE", MiningPolicy.bestPick(items, "ANCIENT_DEBRIS"));
        assertNull(MiningPolicy.bestPick(List.of("STONE_PICKAXE"), "ANCIENT_DEBRIS"),
                "nothing in the list is strong enough");
        assertNull(MiningPolicy.bestPick(null, "COAL_ORE"));
    }

    @Test
    public void shouldPlaceTorch() {
        assertTrue(MiningPolicy.shouldPlaceTorch(5, 7.0, true));
        assertFalse(MiningPolicy.shouldPlaceTorch(6, 7.0, true), "too bright");
        assertTrue(MiningPolicy.shouldPlaceTorch(5, 7.0, true));
        assertFalse(MiningPolicy.shouldPlaceTorch(5, 6.9, true), "too soon");
        assertFalse(MiningPolicy.shouldPlaceTorch(0, 100.0, false), "no torch");
    }

    @Test
    public void isHostile() {
        assertTrue(MiningPolicy.isHostile("ZOMBIE"));
        assertTrue(MiningPolicy.isHostile("creeper"));
        assertTrue(MiningPolicy.isHostile("WARDEN"));
        assertFalse(MiningPolicy.isHostile("COW"));
        assertFalse(MiningPolicy.isHostile(null));
    }

    @Test
    public void threat() {
        assertEquals(MiningPolicy.Threat.CREEPER,
                MiningPolicy.threat("CREEPER", 7.0));
        assertEquals(MiningPolicy.Threat.HOSTILE,
                MiningPolicy.threat("CREEPER", 9.0));
        assertEquals(MiningPolicy.Threat.NONE,
                MiningPolicy.threat("CREEPER", 11.0));
        assertEquals(MiningPolicy.Threat.HOSTILE,
                MiningPolicy.threat("ZOMBIE", 9.0));
        assertEquals(MiningPolicy.Threat.NONE,
                MiningPolicy.threat("COW", 1.0));
    }

    @Test
    public void worse() {
        assertEquals(MiningPolicy.Threat.CREEPER,
                MiningPolicy.worse(MiningPolicy.Threat.CREEPER, MiningPolicy.Threat.HOSTILE));
        assertEquals(MiningPolicy.Threat.CREEPER,
                MiningPolicy.worse(MiningPolicy.Threat.HOSTILE, MiningPolicy.Threat.CREEPER));
        assertEquals(MiningPolicy.Threat.HOSTILE,
                MiningPolicy.worse(MiningPolicy.Threat.HOSTILE, MiningPolicy.Threat.NONE));
        assertEquals(MiningPolicy.Threat.NONE,
                MiningPolicy.worse(null, null));
        assertEquals(MiningPolicy.Threat.HOSTILE,
                MiningPolicy.worse(null, MiningPolicy.Threat.HOSTILE));
    }
}
