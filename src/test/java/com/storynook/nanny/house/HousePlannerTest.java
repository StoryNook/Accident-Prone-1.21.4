package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeMap.FurnaceState;
import com.storynook.nanny.home.HomeMap.Kind;
import com.storynook.nanny.home.HomeMap.Pos;

/**
 * Plain-Java coverage for {@link HousePlanner}: the decision layer is pure, so
 * every rule is exercised without a Bukkit server.
 */
public class HousePlannerTest {

    private static SmeltBook book() {
        SmeltBook book = new SmeltBook();
        book.add(SmeltBook.Station.FURNACE, "COBBLESTONE", "STONE");
        book.add(SmeltBook.Station.FURNACE, "STONE", "SMOOTH_STONE");
        book.add(SmeltBook.Station.FURNACE, "BEEF", "COOKED_BEEF");
        book.add(SmeltBook.Station.SMOKER, "BEEF", "COOKED_BEEF");
        return book;
    }

    private static HomeMap.FurnaceState emptyFurnace(String station) {
        return new FurnaceState(station, null, 0, null, 0, null, 0, 100L, 0L);
    }

    /**
     * A map with one chest at (5,0,0) and one FURNACE at (2,0,0) whose state
     * is seen and empty.
     */
    private static HomeMap home() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 5, 0, 0);
        map.put(Kind.FURNACE, 2, 0, 0);
        map.rememberFurnace(2, 0, 0, emptyFurnace("FURNACE"));
        return map;
    }

    private static HousePlanner.Input input(HomeMap map, SmeltBook book,
                                            Map<String, Integer> bag, int bagFreeItems,
                                            String output, int remaining, boolean forSelf) {
        HousePlanner.Input in = new HousePlanner.Input();
        in.map = map;
        in.book = book;
        in.bag = bag;
        in.bagFreeItems = bagFreeItems;
        in.output = output;
        in.remaining = remaining;
        in.forSelf = forSelf;
        in.px = 0.5;
        in.py = 0.5;
        in.pz = 0.5;
        in.nowMs = 1000L;
        return in;
    }

    private static Map<String, Integer> bag(Object... pairs) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return map;
    }

    @Test
    public void emptyBagAndChestOfCobblestoneFetchesInput() {
        HomeMap map = home();
        Map<String, Integer> chest = bag("COBBLESTONE", 200, "COAL", 10);
        map.rememberContents(5, 0, 0, chest, 100L);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.FETCH_INPUT, step.action);
        assertEquals(new Pos(5, 0, 0), step.pos);
        assertEquals("COBBLESTONE", step.item);
        assertEquals(64, step.count);
        assertEquals(HousePlanner.Reason.NONE, step.reason);
    }

    @Test
    public void cobblestoneInBagButNoFuelFetchesFuelFromChest() {
        HomeMap map = home();
        Map<String, Integer> chest = bag("COAL", 10);
        map.rememberContents(5, 0, 0, chest, 100L);

        // 64 cobblestone needs 8 coal; the furnace has none and the bag has none.
        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("COBBLESTONE", 64), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.FETCH_FUEL, step.action);
        assertEquals(new Pos(5, 0, 0), step.pos);
        assertEquals("COAL", step.item);
        assertEquals(8, step.count);
    }

    @Test
    public void cobblestoneAndCoalInBagLoadsTheFurnace() {
        HomeMap map = home();
        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("COBBLESTONE", 64, "COAL", 8), 64,
                        "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.LOAD, step.action);
        assertEquals(new Pos(2, 0, 0), step.pos);
        assertEquals("COBBLESTONE", step.item);
        assertEquals(64, step.count);
        assertEquals("COAL", step.fuel);
        assertEquals(8, step.fuelCount);
    }

    @Test
    public void finishedInputCollectsTheProduct() {
        HomeMap map = home();
        FurnaceState busy = new FurnaceState("FURNACE", "COBBLESTONE", 64,
                "COAL", 8, null, 0, 100L, 500L);
        map.rememberFurnace(2, 0, 0, busy);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.COLLECT, step.action);
        assertEquals(new Pos(2, 0, 0), step.pos);
        assertEquals("STONE", step.item);
        assertEquals(64, step.count);
    }

    @Test
    public void busyFurnaceWithFutureDoneAtWaits() {
        HomeMap map = home();
        FurnaceState busy = new FurnaceState("FURNACE", "COBBLESTONE", 64,
                "COAL", 8, null, 0, 100L, 5000L);
        map.rememberFurnace(2, 0, 0, busy);

        // The one furnace is busy, so nothing can be fetched or loaded.
        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.WAIT, step.action);
    }

    @Test
    public void stoneInBagLoadsTheFurnace() {
        HomeMap map = home();
        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("STONE", 64, "COAL", 8), 64,
                        "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.LOAD, step.action);
        assertEquals(new Pos(2, 0, 0), step.pos);
        assertEquals("STONE", step.item);
        assertEquals(64, step.count);
        assertEquals("COAL", step.fuel);
        assertEquals(8, step.fuelCount);
    }

    @Test
    public void smoothStoneInBagDeliversToAChest() {
        HomeMap map = home();
        Map<String, Integer> chest = bag(HousePlanner.FREE_KEY, 10);
        map.rememberContents(5, 0, 0, chest, 100L);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("SMOOTH_STONE", 3), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.DELIVER, step.action);
        assertEquals(new Pos(5, 0, 0), step.pos);
        assertEquals("SMOOTH_STONE", step.item);
        assertEquals(3, step.count);
    }

    @Test
    public void smoothStoneForSelfDeliveresNowhere() {
        HomeMap map = home();
        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("SMOOTH_STONE", 3), 64, "SMOOTH_STONE", 100, true));
        assertEquals(HousePlanner.Action.DELIVER, step.action);
        assertNull(step.pos);
        assertEquals("SMOOTH_STONE", step.item);
        assertEquals(3, step.count);
    }

    @Test
    public void smoothStoneWithNowhereToPutItBlocks() {
        HomeMap map = home();
        // The chest is remembered (seen) but holds no smooth stone and no free
        // slots.
        map.rememberContents(5, 0, 0, bag("COBBLESTONE", 1), 100L);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("SMOOTH_STONE", 3), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.BLOCKED, step.action);
        assertEquals(HousePlanner.Reason.NO_ROOM, step.reason);
    }

    @Test
    public void nothingAnywhereBlocksNoInput() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        map.rememberFurnace(2, 0, 0, emptyFurnace("FURNACE"));

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.BLOCKED, step.action);
        assertEquals(HousePlanner.Reason.NO_INPUT, step.reason);
    }

    @Test
    public void unseenChestIsLookedAt() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        map.rememberFurnace(2, 0, 0, emptyFurnace("FURNACE"));
        map.put(Kind.STORAGE, 5, 0, 0);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.LOOK, step.action);
        assertEquals(new Pos(5, 0, 0), step.pos);
    }

    @Test
    public void noFurnaceBlocksNoFurnace() {
        HomeMap map = new HomeMap();
        map.put(Kind.STORAGE, 5, 0, 0);
        map.rememberContents(5, 0, 0, bag("COBBLESTONE", 200), 100L);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.BLOCKED, step.action);
        assertEquals(HousePlanner.Reason.NO_FURNACE, step.reason);
    }

    @Test
    public void furnaceWithoutStateIsLookedAt() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.LOOK, step.action);
        assertEquals(new Pos(2, 0, 0), step.pos);
    }

    @Test
    public void smokerLoadsBeef() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        map.rememberFurnace(2, 0, 0, emptyFurnace("SMOKER"));

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("BEEF", 5, "COAL", 1), 64, "COOKED_BEEF", 10, false));
        assertEquals(HousePlanner.Action.LOAD, step.action);
        assertEquals(new Pos(2, 0, 0), step.pos);
        assertEquals("BEEF", step.item);
        assertEquals(5, step.count);
        assertEquals("COAL", step.fuel);
        assertEquals(1, step.fuelCount);
    }

    @Test
    public void smokerCannotSmeltCobblestone() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        map.rememberFurnace(2, 0, 0, emptyFurnace("SMOKER"));

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("COBBLESTONE", 64), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.BLOCKED, step.action);
        assertEquals(HousePlanner.Reason.NO_FURNACE, step.reason);
    }

    @Test
    public void allowedPredicateRejectingTheOnlyChestBlocks() {
        HomeMap map = home();
        map.rememberContents(5, 0, 0, bag("COBBLESTONE", 200), 100L);

        HousePlanner.Input in = input(map, book(), bag(), 64, "SMOOTH_STONE", 100, false);
        in.allowed = p -> false;
        HousePlanner.Step step = HousePlanner.next(in);
        // Not a FETCH from the rejected chest: the input is nowhere allowed.
        assertEquals(HousePlanner.Action.BLOCKED, step.action);
        assertEquals(HousePlanner.Reason.NO_INPUT, step.reason);
    }

    @Test
    public void remainingCoveredByBagAndFurnacesWaits() {
        HomeMap map = home();
        FurnaceState busy = new FurnaceState("FURNACE", "COBBLESTONE", 64,
                "COAL", 8, null, 0, 100L, 5000L);
        map.rememberFurnace(2, 0, 0, busy);

        // 64 in the bag + 64 cooking covers the 100 owed; nothing to fetch.
        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("COBBLESTONE", 64), 64, "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.WAIT, step.action);
    }

    @Test
    public void unknownStationNameIsTreatedAsAFurnace() {
        HomeMap map = new HomeMap();
        map.put(Kind.FURNACE, 2, 0, 0);
        map.rememberFurnace(2, 0, 0, emptyFurnace("NOT_A_STATION"));

        HousePlanner.Step step = HousePlanner.next(
                input(map, book(), bag("COBBLESTONE", 64, "COAL", 8), 64,
                        "SMOOTH_STONE", 100, false));
        assertEquals(HousePlanner.Action.LOAD, step.action);
        assertNotNull(step.pos);
    }
}
