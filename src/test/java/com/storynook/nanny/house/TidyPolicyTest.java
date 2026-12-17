package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
