package com.storynook.nanny.home;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.home.HomeMap.Kind;
import com.storynook.nanny.home.HomeMap.Pos;

/**
 * Plain-Java coverage for {@link HomeMap}: the knowledge layer is pure, so
 * every branch is exercised without a Bukkit server.
 */
public class HomeMapTest {

    @Test
    public void kindOf_storageMaterials() {
        assertEquals(Kind.STORAGE, HomeMap.kindOf("CHEST"));
        assertEquals(Kind.STORAGE, HomeMap.kindOf("TRAPPED_CHEST"));
        assertEquals(Kind.STORAGE, HomeMap.kindOf("BARREL"));
    }

    @Test
    public void kindOf_furnaceMaterials() {
        assertEquals(Kind.FURNACE, HomeMap.kindOf("FURNACE"));
        assertEquals(Kind.FURNACE, HomeMap.kindOf("SMOKER"));
        assertEquals(Kind.FURNACE, HomeMap.kindOf("BLAST_FURNACE"));
    }

    @Test
    public void kindOf_craftingTable() {
        assertEquals(Kind.CRAFTING_TABLE, HomeMap.kindOf("CRAFTING_TABLE"));
    }

    @Test
    public void kindOf_beds() {
        assertEquals(Kind.BED, HomeMap.kindOf("RED_BED"));
        assertEquals(Kind.BED, HomeMap.kindOf("WHITE_BED"));
    }

    @Test
    public void kindOf_doors() {
        assertEquals(Kind.DOOR, HomeMap.kindOf("OAK_DOOR"));
        assertEquals(Kind.DOOR, HomeMap.kindOf("IRON_DOOR"));
    }

    @Test
    public void kindOf_trapdoorIsNotADoor() {
        assertEquals(Kind.TRAPDOOR, HomeMap.kindOf("OAK_TRAPDOOR"));
    }

    @Test
    public void kindOf_leverAndButtons() {
        assertEquals(Kind.LEVER, HomeMap.kindOf("LEVER"));
        assertEquals(Kind.BUTTON, HomeMap.kindOf("STONE_BUTTON"));
    }

    @Test
    public void kindOf_isCaseInsensitive() {
        assertEquals(Kind.STORAGE, HomeMap.kindOf("chest"));
    }

    @Test
    public void kindOf_unknownIsNothing() {
        assertNull(HomeMap.kindOf("STONE"));
        assertNull(HomeMap.kindOf(null));
    }

    @Test
    public void putKindAtPositionsSize() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 2, 3);
        map.put(Kind.BED, 10, 20, 30);
        map.put(Kind.BED, 11, 20, 30);

        assertEquals(Kind.STORAGE, map.kindAt(1, 2, 3));
        assertEquals(Kind.BED, map.kindAt(10, 20, 30));
        assertNull(map.kindAt(5, 5, 5));
        assertEquals(3, map.size());

        List<Pos> beds = map.positions(Kind.BED);
        assertEquals(2, beds.size());
        assertTrue(beds.contains(new Pos(10, 20, 30)));
        assertTrue(beds.contains(new Pos(11, 20, 30)));
        // positions() returns a copy: changing it must not affect the map.
        beds.clear();
        assertEquals(2, map.positions(Kind.BED).size());
    }

    @Test
    public void putOfADifferentKindReplaces() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 1, 1);
        assertEquals(Kind.STORAGE, map.kindAt(1, 1, 1));
        map.put(Kind.BED, 1, 1, 1);
        assertEquals(Kind.BED, map.kindAt(1, 1, 1));
        assertEquals(1, map.size());
        assertTrue(map.positions(Kind.STORAGE).isEmpty());
    }

    @Test
    public void removeAlsoDropsRememberedContents() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 1, 1);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 3);
        map.rememberContents(1, 1, 1, items, 100L);
        assertEquals(3, map.contentsAt(1, 1, 1).get("BREAD"));

        assertTrue(map.remove(1, 1, 1));
        assertNull(map.kindAt(1, 1, 1));
        assertTrue(map.contentsAt(1, 1, 1).isEmpty());
        assertEquals(0L, map.contentsSeenMs(1, 1, 1));
        assertFalse(map.remove(1, 1, 1), "removing twice reports nothing removed");
    }

    @Test
    public void nearestPicksTheCloserAndNullForUnknownKind() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 10, 0, 0);
        map.put(Kind.STORAGE, 20, 0, 0);
        map.put(Kind.BED, 15, 0, 0);

        Pos near = map.nearest(Kind.STORAGE, 11.0, 0.5, 0.5);
        assertEquals(new Pos(10, 0, 0), near);
        Pos fromFar = map.nearest(Kind.STORAGE, 21.0, 0.5, 0.5);
        assertEquals(new Pos(20, 0, 0), fromFar);
        assertNull(map.nearest(Kind.FURNACE, 11.0, 0.5, 0.5));
    }

    @Test
    public void clearResetsEverything() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 1, 1);
        map.markScanComplete(500L);
        assertTrue(map.isScanned());
        assertEquals(500L, map.lastScanMs());

        map.clear();
        assertEquals(0, map.size());
        assertFalse(map.isScanned());
        assertEquals(0L, map.lastScanMs());
    }

    @Test
    public void rememberContentsIgnoredForCraftingTableAndUnknownPositions() {
        HomeMap map = new HomeMap();
        map.put(Kind.CRAFTING_TABLE, 1, 1, 1);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 2);
        map.rememberContents(1, 1, 1, items, 100L);
        assertTrue(map.contentsAt(1, 1, 1).isEmpty());
        assertEquals(0L, map.contentsSeenMs(1, 1, 1));

        // Unknown position (never put): nothing remembered either.
        map.rememberContents(9, 9, 9, items, 100L);
        assertTrue(map.contentsAt(9, 9, 9).isEmpty());
        assertEquals(0L, map.contentsSeenMs(9, 9, 9));
    }

    @Test
    public void contentsAtIsACopy() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 1, 1);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 3);
        map.rememberContents(1, 1, 1, items, 100L);

        Map<String, Integer> copy = map.contentsAt(1, 1, 1);
        assertNotSame(items, copy);
        copy.put("BREAD", 99);
        copy.remove("BREAD");
        assertEquals(3, map.contentsAt(1, 1, 1).get("BREAD"));
    }

    @Test
    public void zeroAndNegativeCountsAreDropped() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 1, 1);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 3);
        items.put("STONE", 0);
        items.put("DIRT", -5);
        map.rememberContents(1, 1, 1, items, 100L);

        Map<String, Integer> remembered = map.contentsAt(1, 1, 1);
        assertEquals(1, remembered.size());
        assertEquals(3, remembered.get("BREAD"));
        assertFalse(remembered.containsKey("STONE"));
        assertFalse(remembered.containsKey("DIRT"));
    }

    @Test
    public void whereIsOrdersByCount() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        map.put(Kind.STORAGE, 3, 0, 0);
        Map<String, Integer> a = new LinkedHashMap<>();
        a.put("BREAD", 2);
        Map<String, Integer> b = new LinkedHashMap<>();
        b.put("BREAD", 7);
        Map<String, Integer> c = new LinkedHashMap<>();
        c.put("BREAD", 5);
        c.put("STONE", 1);
        map.rememberContents(1, 0, 0, a, 100L);
        map.rememberContents(2, 0, 0, b, 100L);
        map.rememberContents(3, 0, 0, c, 100L);

        List<Pos> where = map.whereIs("BREAD");
        assertEquals(3, where.size());
        assertEquals(new Pos(2, 0, 0), where.get(0));
        assertEquals(new Pos(3, 0, 0), where.get(1));
        assertEquals(new Pos(1, 0, 0), where.get(2));
        assertTrue(map.whereIs("STONE").equals(List.of(new Pos(3, 0, 0))));
        assertTrue(map.whereIs("NOTHING").isEmpty());
    }

    @Test
    public void rememberedCountSumsAcrossContainers() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.FURNACE, 2, 0, 0);
        Map<String, Integer> a = new LinkedHashMap<>();
        a.put("BREAD", 2);
        Map<String, Integer> b = new LinkedHashMap<>();
        b.put("BREAD", 5);
        b.put("STONE", 4);
        map.rememberContents(1, 0, 0, a, 100L);
        map.rememberContents(2, 0, 0, b, 100L);

        assertEquals(7, map.rememberedCount("BREAD"));
        assertEquals(4, map.rememberedCount("STONE"));
        assertEquals(0, map.rememberedCount("NOTHING"));
    }

    @Test
    public void stalestStorageNeverSeenWinsOverSeen() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 1);
        map.rememberContents(2, 0, 0, items, 500L);

        // olderThanMs = 1000: the seen one (500) qualifies, the never-seen one
        // counts as 0 and is the stalest.
        Pos stalest = map.stalestStorage(0.5, 0.5, 0.5, 100.0, 1000L);
        assertEquals(new Pos(1, 0, 0), stalest);
    }

    @Test
    public void stalestStorageIgnoresOutOfRange() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 100, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        Pos stalest = map.stalestStorage(0.5, 0.5, 0.5, 5.0, 1000L);
        assertEquals(new Pos(2, 0, 0), stalest);
    }

    @Test
    public void stalestStorageIgnoresRecentlySeen() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 1);
        map.rememberContents(1, 0, 0, items, 1500L);

        // olderThanMs = 1000: seen at 1500, which is not before 1000.
        assertNull(map.stalestStorage(0.5, 0.5, 0.5, 100.0, 1000L));
    }

    @Test
    public void stalestStorageNullWhenNone() {
        HomeMap map = new HomeMap();
        // No containers at all.
        assertNull(map.stalestStorage(0.5, 0.5, 0.5, 100.0, 1000L));

        // Only a bed: not a container.
        HomeMap beds = new HomeMap();
        beds.put(Kind.BED, 1, 0, 0);
        assertNull(beds.stalestStorage(0.5, 0.5, 0.5, 100.0, 1000L));
    }

    @Test
    public void nearestUnseenStorageSkipsSeenContainers() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        map.put(Kind.STORAGE, 3, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 1);
        // 1 and 3 have been looked into; 2 has not.
        map.rememberContents(1, 0, 0, items, 500L);
        map.rememberContents(3, 0, 0, items, 500L);

        assertEquals(new Pos(2, 0, 0), map.nearestUnseenStorage(0.5, 0.5, 0.5));
    }

    @Test
    public void nearestUnseenStoragePicksTheNearestOfSeveral() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 10, 0, 0);
        map.put(Kind.STORAGE, 20, 0, 0);
        map.put(Kind.STORAGE, 30, 0, 0);

        assertEquals(new Pos(10, 0, 0), map.nearestUnseenStorage(11.0, 0.5, 0.5));
        assertEquals(new Pos(30, 0, 0), map.nearestUnseenStorage(31.0, 0.5, 0.5));
    }

    @Test
    public void nearestUnseenStorageIgnoresFurnacesAndNullWhenAllSeen() {
        HomeMap map = new HomeMap();
        // A furnace is a container but not STORAGE.
        map.put(Kind.FURNACE, 1, 0, 0);
        assertNull(map.nearestUnseenStorage(0.5, 0.5, 0.5));

        map.put(Kind.STORAGE, 2, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 1);
        map.rememberContents(2, 0, 0, items, 500L);
        assertNull(map.nearestUnseenStorage(0.5, 0.5, 0.5), "every container has been looked into");
    }

    @Test
    public void bestSourceIsTheNearestHolderOfTheItem() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        map.put(Kind.STORAGE, 3, 0, 0);
        Map<String, Integer> a = new LinkedHashMap<>();
        a.put("BREAD", 2);
        Map<String, Integer> b = new LinkedHashMap<>();
        b.put("BREAD", 7);
        Map<String, Integer> c = new LinkedHashMap<>();
        c.put("STONE", 5);
        map.rememberContents(1, 0, 0, a, 100L);
        map.rememberContents(2, 0, 0, b, 100L);
        map.rememberContents(3, 0, 0, c, 100L);

        // Nearest to x=0.5 is 1, even though 2 holds more.
        assertEquals(new Pos(1, 0, 0), map.bestSource("BREAD", 0.5, 0.5, 0.5));
        assertEquals(new Pos(2, 0, 0), map.bestSource("BREAD", 2.5, 0.5, 0.5));
        // From x=3.5 the nearest bread holder is still 2 (3 holds no bread).
        assertEquals(new Pos(2, 0, 0), map.bestSource("BREAD", 3.5, 0.5, 0.5));
        assertNull(map.bestSource("NOTHING", 0.5, 0.5, 0.5));
        assertNull(map.bestSource(null, 0.5, 0.5, 0.5));

        // A map where nothing holds bread at all.
        HomeMap empty = new HomeMap();
        empty.put(Kind.STORAGE, 1, 0, 0);
        Map<String, Integer> stone = new LinkedHashMap<>();
        stone.put("STONE", 5);
        empty.rememberContents(1, 0, 0, stone, 100L);
        assertNull(empty.bestSource("BREAD", 0.5, 0.5, 0.5));
    }

    @Test
    public void bestSourceFindsCategoriesAndForgetsRemovedBlocks() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 4, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 3);
        items.put(HomeScanner.CAT_FOOD, 3);
        map.rememberContents(4, 0, 0, items, 100L);

        assertEquals(new Pos(4, 0, 0), map.bestSource(HomeScanner.CAT_FOOD, 0.5, 0.5, 0.5));
        assertTrue(map.remove(4, 0, 0));
        assertNull(map.bestSource(HomeScanner.CAT_FOOD, 0.5, 0.5, 0.5));
    }

    @Test
    public void kindOf_waterCauldronIsWaterAndOpenWaterIsNothing() {
        assertEquals(Kind.WATER, HomeMap.kindOf("WATER_CAULDRON"));
        // Open water is decided by the scanner, not by the material name.
        assertNull(HomeMap.kindOf("WATER"));
    }

    @Test
    public void countCountsPositionsOfAKind() {
        HomeMap map = new HomeMap();
        assertEquals(0, map.count(Kind.WATER));
        map.put(Kind.WATER, 1, 0, 0);
        map.put(Kind.WATER, 2, 0, 0);
        map.put(Kind.STORAGE, 3, 0, 0);
        assertEquals(2, map.count(Kind.WATER));
        assertEquals(1, map.count(Kind.STORAGE));
        assertEquals(0, map.count(Kind.BED));

        assertTrue(map.remove(1, 0, 0));
        assertEquals(1, map.count(Kind.WATER));
        // Re-placing the same position does not add a second one.
        map.put(Kind.WATER, 1, 0, 0);
        assertEquals(2, map.count(Kind.WATER), "1 and 2 are water again");
        map.remove(2, 0, 0);
        assertEquals(1, map.count(Kind.WATER));
        map.remove(1, 0, 0);
        assertEquals(0, map.count(Kind.WATER));
    }

    @Test
    public void bestSourceNeverReturnsAFurnace() {
        HomeMap map = new HomeMap();
        // The furnace is nearer to x=0.5 than the chest, but holds the item too.
        map.put(Kind.FURNACE, 1, 0, 0);
        map.put(Kind.STORAGE, 3, 0, 0);
        Map<String, Integer> furnaceItems = new LinkedHashMap<>();
        furnaceItems.put("BREAD", 1);
        Map<String, Integer> chestItems = new LinkedHashMap<>();
        chestItems.put("BREAD", 2);
        map.rememberContents(1, 0, 0, furnaceItems, 100L);
        map.rememberContents(3, 0, 0, chestItems, 100L);

        assertEquals(new Pos(3, 0, 0), map.bestSource("BREAD", 0.5, 0.5, 0.5));

        // A washer is a furnace to the map, so it is not a source either.
        HomeMap washers = new HomeMap();
        washers.put(Kind.WASHER, 1, 0, 0);
        Map<String, Integer> washerItems = new LinkedHashMap<>();
        washerItems.put("BREAD", 9);
        washers.rememberContents(1, 0, 0, washerItems, 100L);
        assertNull(washers.bestSource("BREAD", 0.5, 0.5, 0.5));
    }

    @Test
    public void bestSourceNullWhenOnlyAFurnaceHoldsTheItem() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 1, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 3);
        map.rememberContents(1, 0, 0, items, 100L);

        assertNull(map.bestSource("BREAD", 0.5, 0.5, 0.5));
        // The contents are still remembered; only the source lookup skips it.
        assertEquals(3, map.contentsAt(1, 0, 0).get("BREAD"));
    }

    @Test
    public void rememberFurnaceIgnoredForStorageAndUnknownPositions() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        HomeMap.FurnaceState state = new HomeMap.FurnaceState(
                "FURNACE", "COBBLESTONE", 64, "COAL", 8, "STONE", 64, 100L, 200L);
        map.rememberFurnace(1, 0, 0, state);
        assertNull(map.furnaceAt(1, 0, 0), "a chest never holds a furnace state");
        // Unknown position: nothing remembered either.
        map.rememberFurnace(9, 9, 9, state);
        assertNull(map.furnaceAt(9, 9, 9));
    }

    @Test
    public void rememberFurnaceAndFurnaceAtRoundTrip() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        assertNull(map.furnaceAt(2, 0, 0), "never seen");

        HomeMap.FurnaceState state = new HomeMap.FurnaceState(
                "FURNACE", "COBBLESTONE", 64, "COAL", 8, "STONE", 64, 100L, 200L);
        map.rememberFurnace(2, 0, 0, state);
        HomeMap.FurnaceState seen = map.furnaceAt(2, 0, 0);
        assertEquals("FURNACE", seen.station);
        assertEquals("COBBLESTONE", seen.inputKey);
        assertEquals(64, seen.inputCount);
        assertEquals("COAL", seen.fuelKey);
        assertEquals(8, seen.fuelCount);
        assertEquals("STONE", seen.resultKey);
        assertEquals(64, seen.resultCount);
        assertEquals(100L, seen.seenMs);
        assertEquals(200L, seen.doneAtMs);

        // A null state forgets it again.
        map.rememberFurnace(2, 0, 0, null);
        assertNull(map.furnaceAt(2, 0, 0));
    }

    @Test
    public void removeAndClearDropFurnaceStates() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        map.put(Kind.FURNACE, 3, 0, 0);
        HomeMap.FurnaceState state = new HomeMap.FurnaceState(
                "FURNACE", null, 0, null, 0, null, 0, 100L, 0L);
        map.rememberFurnace(2, 0, 0, state);
        map.rememberFurnace(3, 0, 0, state);

        assertTrue(map.remove(2, 0, 0));
        assertNull(map.furnaceAt(2, 0, 0));
        assertNotNull(map.furnaceAt(3, 0, 0));

        map.clear();
        assertNull(map.furnaceAt(3, 0, 0));
    }

    @Test
    public void nearestUnseenFurnaceSkipsSeenOnes() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 10, 0, 0);
        map.put(Kind.FURNACE, 20, 0, 0);
        map.put(Kind.FURNACE, 30, 0, 0);
        map.put(Kind.STORAGE, 5, 0, 0);
        HomeMap.FurnaceState state = new HomeMap.FurnaceState(
                "FURNACE", null, 0, null, 0, null, 0, 100L, 0L);
        map.rememberFurnace(10, 0, 0, state);

        assertEquals(new Pos(20, 0, 0), map.nearestUnseenFurnace(11.0, 0.5, 0.5));
        assertEquals(new Pos(30, 0, 0), map.nearestUnseenFurnace(31.0, 0.5, 0.5));
        map.rememberFurnace(20, 0, 0, state);
        map.rememberFurnace(30, 0, 0, state);
        assertNull(map.nearestUnseenFurnace(0.5, 0.5, 0.5), "every furnace has been seen");
    }

    @Test
    public void storageTotalsSumsChestsAndIgnoresFurnaceContents() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        map.put(Kind.FURNACE, 3, 0, 0);
        Map<String, Integer> a = new LinkedHashMap<>();
        a.put("BREAD", 2);
        a.put("STONE", 4);
        Map<String, Integer> b = new LinkedHashMap<>();
        b.put("BREAD", 5);
        Map<String, Integer> furnaceItems = new LinkedHashMap<>();
        furnaceItems.put("STONE", 64);
        furnaceItems.put("COBBLESTONE", 64);
        map.rememberContents(1, 0, 0, a, 100L);
        map.rememberContents(2, 0, 0, b, 100L);
        map.rememberContents(3, 0, 0, furnaceItems, 100L);

        Map<String, Integer> totals = map.storageTotals();
        assertEquals(7, totals.get("BREAD"));
        assertEquals(4, totals.get("STONE"), "furnace contents are not a supply");
        assertFalse(totals.containsKey("COBBLESTONE"));
    }

    @Test
    public void bestSourceWithPredicateSkipsDisallowedChests() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);
        map.put(Kind.STORAGE, 3, 0, 0);
        Map<String, Integer> items = new LinkedHashMap<>();
        items.put("BREAD", 3);
        map.rememberContents(1, 0, 0, items, 100L);
        map.rememberContents(2, 0, 0, items, 100L);
        map.rememberContents(3, 0, 0, items, 100L);

        // 1 is nearest but disallowed, so 2 wins.
        assertEquals(new Pos(2, 0, 0),
                map.bestSource("BREAD", 0.5, 0.5, 0.5, p -> !p.equals(new Pos(1, 0, 0))));
        // A null predicate behaves like the three-argument method.
        assertEquals(map.bestSource("BREAD", 0.5, 0.5, 0.5),
                map.bestSource("BREAD", 0.5, 0.5, 0.5, null));
        // Rejecting everything finds nothing.
        assertNull(map.bestSource("BREAD", 0.5, 0.5, 0.5, p -> false));
    }

    @Test
    public void nearestUnseenStorageWithPredicateSkipsDisallowedChests() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 1, 0, 0);
        map.put(Kind.STORAGE, 2, 0, 0);

        assertEquals(new Pos(2, 0, 0),
                map.nearestUnseenStorage(0.5, 0.5, 0.5, p -> !p.equals(new Pos(1, 0, 0))));
        assertEquals(map.nearestUnseenStorage(0.5, 0.5, 0.5),
                map.nearestUnseenStorage(0.5, 0.5, 0.5, null));
        assertNull(map.nearestUnseenStorage(0.5, 0.5, 0.5, p -> false));
    }

    @Test
    public void kindOf_handWork() {
        assertEquals(Kind.FARMLAND, HomeMap.kindOf("FARMLAND"));
        assertEquals(Kind.HIVE, HomeMap.kindOf("BEEHIVE"));
        assertEquals(Kind.HIVE, HomeMap.kindOf("BEE_NEST"));
    }

    @Test
    public void kindOf_sugarCane() {
        assertEquals(Kind.CANE, HomeMap.kindOf("SUGAR_CANE"));
    }

    @Test
    public void kindOf_otherHandWorkPlants() {
        assertEquals(Kind.WART, HomeMap.kindOf("NETHER_WART"));
        assertEquals(Kind.BERRY, HomeMap.kindOf("SWEET_BERRY_BUSH"));
        assertEquals(Kind.COCOA, HomeMap.kindOf("COCOA"));
        assertEquals(Kind.BAMBOO, HomeMap.kindOf("BAMBOO"));
        assertEquals(Kind.CACTUS, HomeMap.kindOf("CACTUS"));
        assertEquals(null, HomeMap.kindOf("KELP"));
        assertEquals(null, HomeMap.kindOf("OAK_SAPLING"));
    }
}
