package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link TidyPolicy}: which group an item key names, which chest a thing in
 * her bag belongs in, and the tidy plan (what moves, and that it always ends).
 */
public class TidyPolicyTest {

    private static final TidyPolicy.Group FOOD = TidyPolicy.Group.FOOD;
    private static final TidyPolicy.Group FARM = TidyPolicy.Group.FARM;

    private static TidyPolicy.Chest chest(int x, int y, int z, double dist, int free,
                                          Map<String, Integer> contents) {
        return new TidyPolicy.Chest(x, y, z, dist, free, contents);
    }

    private static Map<String, Integer> contents(Object... keyCountPairs) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < keyCountPairs.length; i += 2) {
            out.put((String) keyCountPairs[i], (Integer) keyCountPairs[i + 1]);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // groupOf
    // ------------------------------------------------------------------

    @Test
    public void groupOfFoodAndFarm() {
        for (String k : new String[] {"BREAD", "COOKED_BEEF", "MUSHROOM_STEW", "SUSPICIOUS_STEW", "SUGAR",
                "SALMON", "APPLE", "MILK_BUCKET", "PUMPKIN_PIE"}) {
            assertEquals(FOOD, TidyPolicy.groupOf(k), k);
        }
        for (String k : new String[] {"WHEAT", "WHEAT_SEEDS", "OAK_SAPLING", "BONE_MEAL", "PUMPKIN", "BAMBOO",
                "SWEET_BERRIES", "CARROT", "POTATO", "OAK_LEAVES", "RED_TULIP", "BROWN_MUSHROOM"}) {
            assertEquals(FARM, TidyPolicy.groupOf(k), k);
        }
    }

    @Test
    public void groupOfDiaperSuppliesAndCustomItems() {
        for (String k : new String[] {"WHITE_WOOL", "PAPER", "SLIME_BALL", "DIAPER_WET", "DIAPER_STUFFER",
                "DUCT_TAPE", "SHEARS", "SUGAR_CANE", "HONEY_BOTTLE", "GLASS_BOTTLE"}) {
            assertEquals(TidyPolicy.Group.DIAPER_SUPPLIES, TidyPolicy.groupOf(k), k);
        }
        assertEquals(TidyPolicy.Group.DIAPER_SUPPLIES, TidyPolicy.groupOf("SLIME_BALL#626009"),
                "a custom item built on a diaper supply stays a diaper supply");
        assertEquals(TidyPolicy.Group.CUSTOM, TidyPolicy.groupOf("BREAD#626009"),
                "the plugin's own items never mix with the vanilla ones");
        assertEquals(TidyPolicy.Group.CUSTOM, TidyPolicy.groupOf("STICK#12"));
    }

    @Test
    public void groupOfWood() {
        for (String k : new String[] {"OAK_LOG", "OAK_PLANKS", "STRIPPED_BIRCH_LOG", "SPRUCE_WOOD", "OAK_SLAB",
                "DARK_OAK_STAIRS", "CHERRY_FENCE_GATE", "ACACIA_DOOR", "JUNGLE_TRAPDOOR", "OAK_SIGN", "OAK_BOAT",
                "CRIMSON_STEM", "BAMBOO_PLANKS", "STICK", "OAK_BUTTON"}) {
            assertEquals(TidyPolicy.Group.WOOD, TidyPolicy.groupOf(k), k);
        }
        assertEquals(FARM, TidyPolicy.groupOf("OAK_SAPLING"), "a sapling is not wood");
    }

    @Test
    public void groupOfStoneOresRedstone() {
        for (String k : new String[] {"COBBLESTONE", "STONE", "DEEPSLATE", "STONE_BRICKS", "DIRT", "GRAVEL",
                "RED_TERRACOTTA", "WHITE_CONCRETE", "GLASS", "STAINED_GLASS", "SANDSTONE_STAIRS", "ANDESITE"}) {
            assertEquals(TidyPolicy.Group.STONE, TidyPolicy.groupOf(k), k);
        }
        for (String k : new String[] {"IRON_ORE", "DEEPSLATE_IRON_ORE", "RAW_COPPER", "IRON_INGOT", "GOLD_NUGGET",
                "COAL", "DIAMOND", "LAPIS_LAZULI", "REDSTONE_ORE", "NETHERITE_SCRAP", "IRON_BLOCK"}) {
            assertEquals(TidyPolicy.Group.ORES, TidyPolicy.groupOf(k), k);
        }
        for (String k : new String[] {"REDSTONE", "REPEATER", "PISTON", "HOPPER", "STONE_BUTTON", "STONE_PRESSURE_PLATE",
                "REDSTONE_TORCH", "RAIL", "TNT", "OBSERVER"}) {
            assertEquals(TidyPolicy.Group.REDSTONE, TidyPolicy.groupOf(k), k);
        }
    }

    @Test
    public void groupOfToolsMobsDecorAndOther() {
        for (String k : new String[] {"DIAMOND_PICKAXE", "IRON_AXE", "STONE_SWORD", "IRON_HELMET", "BOW", "ARROW",
                "TORCH", "WATER_BUCKET", "FISHING_ROD", "COMPASS", "SHIELD"}) {
            assertEquals(TidyPolicy.Group.TOOLS_GEAR, TidyPolicy.groupOf(k), k);
        }
        for (String k : new String[] {"ROTTEN_FLESH", "BONE", "STRING", "GUNPOWDER", "ENDER_PEARL", "LEATHER",
                "FEATHER", "SKELETON_SKULL"}) {
            assertEquals(TidyPolicy.Group.MOB_DROPS, TidyPolicy.groupOf(k), k);
        }
        for (String k : new String[] {"RED_WOOL", "BLUE_CARPET", "RED_BED", "WHITE_BANNER", "RED_DYE", "PAINTING"}) {
            assertEquals(TidyPolicy.Group.DECOR, TidyPolicy.groupOf(k), k);
        }
        assertEquals(TidyPolicy.Group.OTHER, TidyPolicy.groupOf("NETHER_STAR"));
        assertEquals(TidyPolicy.Group.OTHER, TidyPolicy.groupOf("ENCHANTED_BOOK"));
        assertEquals(TidyPolicy.Group.OTHER, TidyPolicy.groupOf(null));
        assertEquals(TidyPolicy.Group.OTHER, TidyPolicy.groupOf(""));
        assertEquals(TidyPolicy.Group.OTHER, TidyPolicy.groupOf("   "));
    }

    @Test
    public void groupOfIgnoresTheSuffixOnAKey() {
        assertEquals(FARM, TidyPolicy.groupOf("WHEAT|x"));
        assertEquals(TidyPolicy.Group.DIAPER_SUPPLIES, TidyPolicy.groupOf("SLIME_BALL@7"));
        assertEquals(FARM, TidyPolicy.groupOf("wheat_seeds|1"));
    }

    // ------------------------------------------------------------------
    // choose
    // ------------------------------------------------------------------

    @Test
    public void choosePicksTheChestThatAlreadyHoldsTheItem() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)),
                chest(9, 9, 9, 100.0, 5, contents("BREAD", 7)),
                chest(5, 5, 5, 4.0, 5, contents("WHEAT", 3)));
        assertEquals(1, TidyPolicy.choose("BREAD", chests), "the chest with the most bread");
    }

    @Test
    public void chooseBreaksATieOnTheSameCountByDistance() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(9, 9, 9, 100.0, 5, contents("BREAD", 4)),
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 4)));
        assertEquals(1, TidyPolicy.choose("BREAD", chests), "the nearer one");
    }

    @Test
    public void choosePicksTheChestOfTheSameGroupWithTheMost() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("WHEAT", 2, "CARROT", 1)),
                chest(9, 9, 9, 100.0, 5, contents("COOKED_BEEF", 6)),
                chest(5, 5, 5, 4.0, 0, contents("STONE", 9)));
        assertEquals(1, TidyPolicy.choose("BREAD", chests),
                "the far chest holds food; the near one holds farm things");
    }

    @Test
    public void chooseSendsLogsToTheWoodChestNotTheNearerStoneChest() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("COBBLESTONE", 200, "OAK_PLANKS", 1)),
                chest(9, 9, 9, 100.0, 5, contents("SPRUCE_PLANKS", 64, "BIRCH_LOG", 10)));
        assertEquals(1, TidyPolicy.choose("OAK_LOG", chests), "wood things go together");
    }

    @Test
    public void chooseTakesAnEmptyChestBeforeANearerMixedOne() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("STONE", 3)),
                chest(9, 9, 9, 100.0, 27, contents("@free", 27)));
        assertEquals(1, TidyPolicy.choose("BREAD", chests), "the empty chest, not the stone one");
    }

    @Test
    public void chooseFallsBackToTheNearestChestWithRoom() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(9, 9, 9, 100.0, 5, contents("STONE", 3)),
                chest(0, 0, 0, 1.0, 5, contents("DIRT", 3)),
                chest(5, 5, 5, 4.0, 0, contents("WHEAT", 3)));
        assertEquals(1, TidyPolicy.choose("BREAD", chests), "nearest chest with room");
    }

    @Test
    public void chooseUsesAChestThatIsFullButHoldsTheItem() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(9, 9, 9, 100.0, 0, contents("BREAD", 3)),
                chest(0, 0, 0, 1.0, 0, contents("STONE", 3)));
        assertEquals(0, TidyPolicy.choose("BREAD", chests), "full, but it is her bread");
    }

    @Test
    public void chooseSkipsFullChestsWithoutTheItem() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 0, contents("STONE", 3)),
                chest(9, 9, 9, 100.0, 0, contents("WHEAT", 3)));
        assertEquals(-1, TidyPolicy.choose("BREAD", chests), "nowhere to put it");
    }

    @Test
    public void chooseIsNullAndEmptyLists() {
        assertEquals(-1, TidyPolicy.choose("BREAD", null));
        assertEquals(-1, TidyPolicy.choose("BREAD", Collections.emptyList()));
    }

    @Test
    public void chooseTreatsNullContentsAsEmpty() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(9, 9, 9, 100.0, 5, null),
                chest(0, 0, 0, 1.0, 5, null));
        assertEquals(1, TidyPolicy.choose("BREAD", chests), "the nearer one");
    }

    @Test
    public void chooseIgnoresTheFreeSlotEntryWhenCountingGroups() {
        Map<String, Integer> c = contents("WHEAT", 2, "@free", 4);
        List<TidyPolicy.Chest> chests = Collections.singletonList(chest(0, 0, 0, 1.0, 4, c));
        assertEquals(0, TidyPolicy.choose("CARROT", chests), "wheat is a farm thing, so it goes here");
    }

    // ------------------------------------------------------------------
    // homeGroup
    // ------------------------------------------------------------------

    @Test
    public void homeGroupIsTheGroupWithTheMostSlots() {
        TidyPolicy.Chest c = chest(0, 0, 0, 1.0, 5,
                contents("OAK_PLANKS", 100, "OAK_LOG", 64, "WHEAT", 64, "NETHER_STAR", 1, "@free", 5));
        assertEquals(TidyPolicy.Group.WOOD, TidyPolicy.homeGroup(c), "three wood slots beat one farm slot");
    }

    @Test
    public void homeGroupBreaksATieOnTheGroupOrder() {
        TidyPolicy.Chest c = chest(0, 0, 0, 1.0, 5, contents("WHEAT", 2, "OAK_PLANKS", 2));
        assertEquals(FARM, TidyPolicy.homeGroup(c), "FARM comes before WOOD");
    }

    @Test
    public void homeGroupIsNullWhenThereIsNoItem() {
        assertNull(TidyPolicy.homeGroup(null));
        assertNull(TidyPolicy.homeGroup(chest(0, 0, 0, 1.0, 5, null)));
        assertNull(TidyPolicy.homeGroup(chest(0, 0, 0, 1.0, 5, contents())));
        assertNull(TidyPolicy.homeGroup(chest(0, 0, 0, 1.0, 27, contents("@free", 27))));
    }

    // ------------------------------------------------------------------
    // nextMove
    // ------------------------------------------------------------------

    @Test
    public void nextMoveGathersASplitItemIntoTheChestWithTheMost() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)),
                chest(9, 9, 9, 100.0, 5, contents("BREAD", 7)),
                chest(5, 5, 5, 4.0, 5, contents("WHEAT", 3)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals(0, move.from(), "taken from the chest with the less bread");
        assertEquals(1, move.to(), "gathered into the chest with the most bread");
        assertEquals("BREAD", move.itemKey());
    }

    @Test
    public void nextMoveSplitIsSkippedWhenTheHomeIsFull() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 0, contents("BREAD", 64)),
                chest(9, 9, 9, 100.0, 0, contents("BREAD", 2, "STONE", 64)),
                chest(5, 5, 5, 4.0, 0, contents("WHEAT", 3)));
        assertNull(TidyPolicy.nextMove(chests), "no chest has room for the bread");
    }

    @Test
    public void nextMoveMovesAnItemAmongTheWrongGroup() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("OAK_PLANKS", 90, "BREAD", 1)),
                chest(9, 9, 9, 100.0, 5, contents("COOKED_BEEF", 3, "COOKED_PORKCHOP", 2)),
                chest(5, 5, 5, 4.0, 5, contents("STONE", 3)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals(0, move.from(), "the bread sits among the planks");
        assertEquals(1, move.to(), "it goes to the chest of food");
        assertEquals("BREAD", move.itemKey());
    }

    @Test
    public void aGroupWithNoChestUsesAnEmptyChest() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("OAK_PLANKS", 90, "IRON_INGOT", 10)),
                chest(9, 9, 9, 100.0, 27, contents("@free", 27)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals("IRON_INGOT", move.itemKey());
        assertEquals(1, move.to(), "the empty chest becomes the metal chest");
    }

    @Test
    public void aGroupWithNoChestAndNoEmptyChestStaysPut() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("OAK_PLANKS", 90, "IRON_INGOT", 10)),
                chest(9, 9, 9, 100.0, 5, contents("COBBLESTONE", 200)));
        assertNull(TidyPolicy.nextMove(chests), "no chest of its own and none empty");
    }

    @Test
    public void aSmallChestIsDrainedIntoAFullerChestOfTheSameGroup() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 26, contents("BREAD", 3, "@free", 26)),
                chest(9, 9, 9, 100.0, 12, contents("COOKED_BEEF", 64, "COOKED_PORKCHOP", 64, "APPLE", 64,
                        "@free", 12)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals("BREAD", move.itemKey());
        assertEquals(0, move.from());
        assertEquals(1, move.to());
    }

    @Test
    public void neverTheLastOfADedicatedChest() {
        // chest 0 is clearly the bread chest (13 slots); chest 1 holds a little more bread and other food.
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 14, contents("BREAD", 64 * 13, "@free", 14)),
                chest(9, 9, 9, 100.0, 20, contents("BREAD", 64 * 14, "APPLE", 64, "@free", 20)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        // Chest 0 is dedicated, so its bread is never taken out; the other chest gives instead.
        assertTrue(move == null || move.from() == 1, "she does not empty a chest the owner dedicated to bread");
    }

    @Test
    public void nextMoveIsNullWhenEverythingIsTidy() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("OAK_PLANKS", 9)),
                chest(9, 9, 9, 100.0, 5, contents("WHEAT", 3)),
                chest(5, 5, 5, 4.0, 5, contents("DIAMOND_PICKAXE", 1)));
        assertNull(TidyPolicy.nextMove(chests));
    }

    @Test
    public void nextMoveIsNullAndSingleChestLists() {
        assertNull(TidyPolicy.nextMove(null));
        assertNull(TidyPolicy.nextMove(Collections.emptyList()));
        assertNull(TidyPolicy.nextMove(Collections.singletonList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)))));
    }

    @Test
    public void chestsNotLookedIntoAreLeftOutButKeepTheirIndex() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 1, null),
                chest(1, 0, 0, 1.0, 5, contents("OAK_PLANKS", 90, "BREAD", 1)),
                chest(2, 0, 0, 1.0, 1, null),
                chest(3, 0, 0, 1.0, 5, contents("COOKED_BEEF", 3)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals(1, move.from(), "indexes are those of the list she was given");
        assertEquals(3, move.to());
    }

    // ------------------------------------------------------------------
    // convergence
    // ------------------------------------------------------------------

    /** Applies a plan move to the plain lists, the way the world would change (whole item moved). */
    private static void apply(List<TidyPolicy.Chest> chests, TidyPolicy.Move m) {
        TidyPolicy.Chest from = chests.get(m.from());
        TidyPolicy.Chest to = chests.get(m.to());
        Map<String, Integer> f = new LinkedHashMap<>(from.contents());
        Map<String, Integer> t = new LinkedHashMap<>(to.contents());
        int n = f.remove(m.itemKey());
        int before = (t.getOrDefault(m.itemKey(), 0) + 63) / 64;
        t.merge(m.itemKey(), n, Integer::sum);
        int after = (t.get(m.itemKey()) + 63) / 64;
        int fromFree = from.freeSlots() + (n + 63) / 64;
        int toFree = to.freeSlots() - (after - before);
        f.put("@free", fromFree);
        t.put("@free", toFree);
        chests.set(m.from(), chest(from.x(), from.y(), from.z(), from.distanceSquared(), fromFree, f));
        chests.set(m.to(), chest(to.x(), to.y(), to.z(), to.distanceSquared(), toFree, t));
    }

    private static int runToFixedPoint(List<TidyPolicy.Chest> chests) {
        int moves = 0;
        TidyPolicy.Move m;
        while ((m = TidyPolicy.nextMove(chests)) != null) {
            apply(chests, m);
            moves++;
            assertTrue(moves < 500, "she must reach a fixed point, not shuffle for ever");
        }
        return moves;
    }

    private static List<TidyPolicy.Chest> messyRoom() {
        List<TidyPolicy.Chest> chests = new ArrayList<>();
        chests.add(chest(0, 0, 0, 1.0, 10, contents("OAK_LOG", 128, "COBBLESTONE", 64, "BREAD", 12,
                "WHEAT_SEEDS", 30, "@free", 10)));
        chests.add(chest(1, 0, 3, 2.0, 12, contents("COBBLESTONE", 500, "OAK_PLANKS", 64, "IRON_INGOT", 20,
                "@free", 12)));
        chests.add(chest(2, 0, 6, 3.0, 15, contents("WHEAT", 90, "CARROT", 20, "OAK_LOG", 20, "COOKED_BEEF", 8,
                "@free", 15)));
        chests.add(chest(3, 0, 9, 4.0, 27, contents("@free", 27)));
        chests.add(chest(4, 0, 12, 5.0, 20, contents("BONE", 40, "STRING", 10, "COBBLESTONE", 30, "@free", 20)));
        chests.add(chest(5, 0, 15, 6.0, 22, contents("DIAMOND_PICKAXE", 1, "IRON_AXE", 1, "BREAD", 5, "@free", 22)));
        chests.add(chest(6, 0, 18, 7.0, 3, contents("COOKED_BEEF", 200, "APPLE", 100, "OAK_LOG", 3, "@free", 3)));
        chests.add(chest(7, 0, 21, 8.0, 0, contents("PAPER", 100, "WHITE_WOOL", 60, "RED_WOOL", 20, "@free", 0)));
        return chests;
    }

    @Test
    public void aMessyRoomReachesAFixedPointAndASecondRunMovesNothing() {
        List<TidyPolicy.Chest> chests = messyRoom();
        int moves = runToFixedPoint(chests);
        assertTrue(moves > 0, "the room was messy");
        assertTrue(moves < 60, "and takes a sensible number of moves: " + moves);
        assertNull(TidyPolicy.nextMove(chests), "a second run makes no moves");
        assertEquals(0, TidyPolicy.remainingMoves(chests, 100));

        // items are all still there
        int logs = 0;
        for (TidyPolicy.Chest c : chests) logs += c.countOf("OAK_LOG");
        assertEquals(128 + 20 + 3, logs);
        // each kind of item ends up in one chest where it can
        int chestsWithLogs = 0;
        int chestsWithCobble = 0;
        for (TidyPolicy.Chest c : chests) {
            if (c.countOf("OAK_LOG") > 0) chestsWithLogs++;
            if (c.countOf("COBBLESTONE") > 0) chestsWithCobble++;
        }
        assertEquals(1, chestsWithLogs, "the logs are gathered");
        assertEquals(1, chestsWithCobble, "the cobblestone is gathered");
    }

    @Test
    public void thePlanIsTheSameAsMakingTheMovesOneByOne() {
        List<TidyPolicy.Chest> chests = messyRoom();
        List<TidyPolicy.Move> plan = TidyPolicy.plan(chests, 500);
        assertTrue(plan.size() > 0);
        assertEquals(plan.size(), TidyPolicy.remainingMoves(chests, 500));
        List<TidyPolicy.Chest> walked = messyRoom();
        for (TidyPolicy.Move expected : plan) {
            TidyPolicy.Move got = TidyPolicy.nextMove(walked);
            assertNotNull(got);
            assertEquals(expected, got);
            apply(walked, got);
        }
        assertNull(TidyPolicy.nextMove(walked));
        assertEquals(plan.subList(0, 3), TidyPolicy.plan(chests, 3), "a short plan is a prefix");
    }

    @Test
    public void randomRoomsAlwaysTerminateAndStayTerminated() {
        String[] keys = {"BREAD", "COOKED_BEEF", "WHEAT", "OAK_LOG", "OAK_PLANKS", "COBBLESTONE", "DIRT", "IRON_INGOT",
                "COAL", "BONE", "STRING", "DIAMOND_PICKAXE", "REDSTONE", "PISTON", "PAPER", "RED_WOOL", "NETHER_STAR",
                "SLIME_BALL#626009", "APPLE", "ARROW"};
        Random rnd = new Random(20261218L);
        for (int round = 0; round < 60; round++) {
            int n = 2 + rnd.nextInt(7);
            List<TidyPolicy.Chest> chests = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Map<String, Integer> c = new LinkedHashMap<>();
                int kinds = rnd.nextInt(6);
                int used = 0;
                for (int k = 0; k < kinds; k++) {
                    int count = 1 + rnd.nextInt(200);
                    String key = keys[rnd.nextInt(keys.length)];
                    c.merge(key, count, Integer::sum);
                }
                for (int count : c.values()) used += (count + 63) / 64;
                int free = Math.max(0, 27 - used);
                c.put("@free", free);
                chests.add(chest(i, 0, 0, i, free, c));
            }
            runToFixedPoint(chests);
            assertNull(TidyPolicy.nextMove(chests), "round " + round + " stays put");
        }
    }

    // ------------------------------------------------------------------
    // double chests, and why she is not tidying
    // ------------------------------------------------------------------

    @Test
    public void doubleChestCountsOnce() {
        Map<String, Integer> same = contents("COBBLESTONE", 128, "DIRT", 10, "@free", 30);
        List<TidyPolicy.Chest> merged = TidyPolicy.mergeDoubleChests(Arrays.asList(
                chest(10, 64, 5, 1.0, 30, same),
                chest(10, 64, 6, 1.0, 30, same),
                chest(20, 64, 5, 4.0, 10, contents("BREAD", 4, "@free", 10))));
        assertEquals(2, merged.size());
        assertEquals(5, merged.get(0).z());
        assertEquals(20, merged.get(1).x());
    }

    @Test
    public void touchingChestsWithDifferentContentsStayTwo() {
        List<TidyPolicy.Chest> merged = TidyPolicy.mergeDoubleChests(Arrays.asList(
                chest(10, 64, 5, 1.0, 5, contents("BREAD", 4, "@free", 5)),
                chest(10, 64, 6, 1.0, 5, contents("DIRT", 4, "@free", 5))));
        assertEquals(2, merged.size());
    }

    @Test
    public void chestsAboveEachOtherOrNotLookedIntoAreNotMerged() {
        Map<String, Integer> same = contents("BREAD", 4, "@free", 5);
        assertEquals(2, TidyPolicy.mergeDoubleChests(Arrays.asList(
                chest(10, 64, 5, 1.0, 5, same), chest(10, 65, 5, 1.0, 5, same))).size());
        assertEquals(2, TidyPolicy.mergeDoubleChests(Arrays.asList(
                chest(10, 64, 5, 1.0, 1, null), chest(10, 64, 6, 1.0, 1, null))).size());
        assertEquals(0, TidyPolicy.mergeDoubleChests(null).size());
    }

    @Test
    public void twoStackedDoubleChestsAreFourBlocksAndTwoChests() {
        // The owner's home: two double chests, one on top of the other (y 98 and 99), each half remembered
        // with its own double's contents.
        Map<String, Integer> low = contents("COBBLESTONE", 400, "@free", 30);
        Map<String, Integer> high = contents("OAK_LOG", 200, "@free", 40);
        List<TidyPolicy.Chest> merged = TidyPolicy.mergeDoubleChests(Arrays.asList(
                chest(-3476, 98, -1743, 1.0, 30, low), chest(-3475, 98, -1743, 1.0, 30, low),
                chest(-3476, 99, -1743, 1.0, 40, high), chest(-3475, 99, -1743, 1.0, 40, high)));
        assertEquals(2, merged.size(), "one chest per double, the upper one is not lost");
        assertEquals(98, merged.get(0).y());
        assertEquals(99, merged.get(1).y());
    }

    @Test
    public void aDoubleChestAloneHasNothingToTidyButRealMovesAreFoundOnceMerged() {
        Map<String, Integer> dbl = contents("ARROW", 64, "COBBLESTONE", 128, "@free", 20);
        Map<String, Integer> other = contents("COBBLESTONE", 64, "@free", 20);
        List<TidyPolicy.Chest> raw = Arrays.asList(
                chest(1, 64, 1, 1.0, 20, dbl), chest(1, 64, 2, 1.0, 20, dbl),
                chest(9, 64, 9, 9.0, 20, other));
        TidyPolicy.Move real = TidyPolicy.nextMove(TidyPolicy.mergeDoubleChests(raw));
        // The two cobblestone lots are gathered (the real move); the arrows are never "split from themselves".
        assertEquals("COBBLESTONE", real.itemKey());
        assertTrue(real.from() != real.to());
    }

    @Test
    public void blockerGivesTheFirstReasonInOrder() {
        assertNull(TidyPolicy.blocker(false, false, false, false));
        assertEquals(TidyPolicy.Why.SWITCHED_OFF, TidyPolicy.blocker(true, true, true, true));
        assertEquals(TidyPolicy.Why.NO_CHEST_USE, TidyPolicy.blocker(false, true, true, true));
        assertEquals(TidyPolicy.Why.BUILDING, TidyPolicy.blocker(false, false, true, true));
        assertEquals(TidyPolicy.Why.BAG_FULL, TidyPolicy.blocker(false, false, false, true));
    }

    @Test
    public void whyNoMoveTellsFewChestsFromNotLookedInFromAllTidy() {
        assertEquals(TidyPolicy.Why.FEW_CHESTS, TidyPolicy.whyNoMove(null));
        assertEquals(TidyPolicy.Why.FEW_CHESTS, TidyPolicy.whyNoMove(Collections.singletonList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)))));
        assertEquals(TidyPolicy.Why.NOT_LOOKED_IN, TidyPolicy.whyNoMove(Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)), chest(1, 0, 0, 1.0, 5, null))));
        assertEquals(TidyPolicy.Why.ALL_TIDY, TidyPolicy.whyNoMove(Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)), chest(5, 0, 0, 1.0, 5, contents("DIRT", 2)))));
        assertEquals(2, TidyPolicy.lookedInto(Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 2)), chest(1, 0, 0, 1.0, 5, null),
                chest(5, 0, 0, 1.0, 5, contents("DIRT", 2)))));
    }

    @Test
    public void whyTextsAreFilledAndOnlyBlockersAreBlocked() {
        for (TidyPolicy.Why why : TidyPolicy.Why.values()) {
            assertEquals(false, why.text().isBlank(), why.name());
        }
        assertEquals(false, TidyPolicy.Why.TIDYING.isBlocked());
        assertEquals(false, TidyPolicy.Why.LOOKING_FIRST.isBlocked());
        assertEquals(true, TidyPolicy.Why.FOLLOWING.isBlocked());
        assertTrue(TidyPolicy.Why.ALL_TIDY.text().contains("everything is where it belongs"));
    }
}
