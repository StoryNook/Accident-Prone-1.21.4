package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link TidyPolicy}: which kind an item key names, and
 * which chest a thing in her bag belongs in.
 */
public class TidyPolicyTest {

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
    // kindOf
    // ------------------------------------------------------------------

    @Test
    public void kindOfFood() {
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("BREAD"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("WHEAT"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("COOKED_BEEF"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("MUSHROOM_STEW"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("SUSPICIOUS_STEW"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("SUGAR"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("SALMON"));
    }

    @Test
    public void kindOfDiaperSupplies() {
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("WHITE_WOOL"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("PAPER"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("SLIME_BALL"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("DIAPER_WET"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("DIAPER_STUFFER"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("DUCT_TAPE"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("SHEARS"));
    }

    @Test
    public void kindOfFarm() {
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("WHEAT_SEEDS"));
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("OAK_SAPLING"));
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("BONE_MEAL"));
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("PUMPKIN"));
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("BAMBOO"));
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("RED_WOOL"));
    }

    @Test
    public void kindOfTools() {
        assertEquals(TidyPolicy.Kind.TOOLS, TidyPolicy.kindOf("DIAMOND_PICKAXE"));
        assertEquals(TidyPolicy.Kind.TOOLS, TidyPolicy.kindOf("IRON_AXE"));
        assertEquals(TidyPolicy.Kind.TOOLS, TidyPolicy.kindOf("TORCH"));
        assertEquals(TidyPolicy.Kind.TOOLS, TidyPolicy.kindOf("WATER_BUCKET"));
        assertEquals(TidyPolicy.Kind.TOOLS, TidyPolicy.kindOf("FISHING_ROD"));
        assertEquals(TidyPolicy.Kind.TOOLS, TidyPolicy.kindOf("COMPASS"));
    }

    @Test
    public void kindOfBuilding() {
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.kindOf("OAK_PLANKS"));
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.kindOf("COBBLESTONE"));
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.kindOf("STONE_BRICKS"));
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.kindOf("DIRT"));
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.kindOf("STAINED_GLASS"));
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.kindOf("DEEPSLATE"));
    }

    @Test
    public void kindOfOther() {
        assertEquals(TidyPolicy.Kind.OTHER, TidyPolicy.kindOf("NETHER_STAR"));
        assertEquals(TidyPolicy.Kind.OTHER, TidyPolicy.kindOf("ENCHANTED_BOOK"));
        assertEquals(TidyPolicy.Kind.OTHER, TidyPolicy.kindOf(null));
        assertEquals(TidyPolicy.Kind.OTHER, TidyPolicy.kindOf(""));
        assertEquals(TidyPolicy.Kind.OTHER, TidyPolicy.kindOf("   "));
    }

    @Test
    public void kindOfIgnoresTheSuffixOnAKey() {
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("WHEAT|x"));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("BREAD#626009"));
        assertEquals(TidyPolicy.Kind.DIAPER_SUPPLIES, TidyPolicy.kindOf("SLIME_BALL@7"));
        assertEquals(TidyPolicy.Kind.FARM, TidyPolicy.kindOf("wheat_seeds|1"));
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
    public void choosePicksTheChestWithTheMostOfTheSameKind() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("WHEAT", 2, "CARROT", 1)),
                chest(9, 9, 9, 100.0, 5, contents("COOKED_BEEF", 6)),
                chest(5, 5, 5, 4.0, 0, contents("STONE", 9)));
        assertEquals(1, TidyPolicy.choose("BREAD", chests),
                "the far chest holds more food than the near one");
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
    public void chooseIgnoresTheFreeSlotEntryWhenCountingKinds() {
        Map<String, Integer> c = contents("WHEAT", 2, "@free", 4);
        List<TidyPolicy.Chest> chests = Collections.singletonList(chest(0, 0, 0, 1.0, 4, c));
        assertEquals(0, TidyPolicy.choose("CARROT", chests), "wheat is food, so it goes here");
    }

    // ------------------------------------------------------------------
    // mainKind
    // ------------------------------------------------------------------

    @Test
    public void mainKindPicksTheKindWithTheMostItems() {
        TidyPolicy.Chest c = chest(0, 0, 0, 1.0, 5,
                contents("OAK_PLANKS", 3, "OAK_LOG", 2, "WHEAT", 1, "NETHER_STAR", 9));
        assertEquals(TidyPolicy.Kind.BUILDING, TidyPolicy.mainKind(c),
                "planks and logs are both building, and @ keys and OTHER do not count");
    }

    @Test
    public void mainKindBreaksATieOnTheEnumOrder() {
        TidyPolicy.Chest c = chest(0, 0, 0, 1.0, 5, contents("WHEAT", 2, "OAK_PLANKS", 2));
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.mainKind(c), "FOOD comes before BUILDING");
    }

    @Test
    public void mainKindIsNullWhenThereIsNothingToCount() {
        assertNull(TidyPolicy.mainKind(null), "null chest");
        assertNull(TidyPolicy.mainKind(chest(0, 0, 0, 1.0, 5, null)), "null contents");
        assertNull(TidyPolicy.mainKind(chest(0, 0, 0, 1.0, 5, contents())), "no contents");
        assertNull(TidyPolicy.mainKind(chest(0, 0, 0, 1.0, 5,
                contents("NETHER_STAR", 4, "@free", 3))), "only OTHER items and @ keys");
    }

    // ------------------------------------------------------------------
    // nextMove
    // ------------------------------------------------------------------

    @Test
    public void nextMoveRule1GathersASplitItemIntoTheChestWithTheMost() {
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
    public void nextMoveRule1BreaksATieOnTheLowestIndex() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("BREAD", 4)),
                chest(9, 9, 9, 100.0, 5, contents("BREAD", 4)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals(1, move.from(), "the later chest gives");
        assertEquals(0, move.to(), "the lower index is the home");
    }

    @Test
    public void nextMoveRule1IsSkippedWhenTheHomeIsFull() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 0, contents("BREAD", 7)),
                chest(9, 9, 9, 100.0, 5, contents("BREAD", 2)),
                chest(5, 5, 5, 4.0, 5, contents("WHEAT", 3)));
        assertNull(TidyPolicy.nextMove(chests), "nowhere to gather the bread");
    }

    @Test
    public void nextMoveRule2MovesAnItemAmongTheWrongKind() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("OAK_PLANKS", 9, "WHEAT", 1)),
                chest(9, 9, 9, 100.0, 5, contents("CARROT", 3, "BREAD", 2)),
                chest(5, 5, 5, 4.0, 5, contents("STONE", 3)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals(0, move.from(), "the wheat sits among the planks");
        assertEquals(1, move.to(), "it goes to the chest of food");
        assertEquals("WHEAT", move.itemKey());
    }

    @Test
    public void nextMoveRule2IsNotUsedWhileARule1MoveExists() {
        List<TidyPolicy.Chest> chests = Arrays.asList(
                chest(0, 0, 0, 1.0, 5, contents("OAK_PLANKS", 9, "WHEAT", 1)),
                chest(9, 9, 9, 100.0, 5, contents("BREAD", 2)),
                chest(5, 5, 5, 4.0, 5, contents("BREAD", 7)));
        TidyPolicy.Move move = TidyPolicy.nextMove(chests);
        assertEquals(1, move.from(), "the bread split over two chests comes first");
        assertEquals(2, move.to());
        assertEquals("BREAD", move.itemKey());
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
    public void aDoubleChestAloneHasNothingToTidyButRealMovesAreFoundOnceMerged() {
        Map<String, Integer> dbl = contents("ARROW", 64, "COBBLESTONE", 128, "@free", 20);
        Map<String, Integer> other = contents("COBBLESTONE", 64, "@free", 20);
        List<TidyPolicy.Chest> raw = Arrays.asList(
                chest(1, 64, 1, 1.0, 20, dbl), chest(1, 64, 2, 1.0, 20, dbl),
                chest(9, 64, 9, 9.0, 20, other));
        // Unmerged, the first "move" is the double chest's own arrows from one half to the other.
        TidyPolicy.Move silly = TidyPolicy.nextMove(raw);
        assertEquals("ARROW", silly.itemKey());
        // Merged, the real move is found: the 64 cobblestone join the 128.
        TidyPolicy.Move real = TidyPolicy.nextMove(TidyPolicy.mergeDoubleChests(raw));
        assertEquals("COBBLESTONE", real.itemKey());
        assertEquals(1, real.from());
        assertEquals(0, real.to());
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
    }

    @Test
    public void whyTextsAreFilledAndOnlyBlockersAreBlocked() {
        for (TidyPolicy.Why why : TidyPolicy.Why.values()) {
            assertEquals(false, why.text().isBlank(), why.name());
        }
        assertEquals(false, TidyPolicy.Why.TIDYING.isBlocked());
        assertEquals(false, TidyPolicy.Why.LOOKING_FIRST.isBlocked());
        assertEquals(true, TidyPolicy.Why.FOLLOWING.isBlocked());
    }

    @Test
    public void sweetBerriesAreFood() {
        assertEquals(TidyPolicy.Kind.FOOD, TidyPolicy.kindOf("SWEET_BERRIES"));
    }
}
