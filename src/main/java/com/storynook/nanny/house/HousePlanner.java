package com.storynook.nanny.house;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.storynook.nanny.home.HomeMap;

/**
 * Pure decision: "what is the next thing the Nanny should do for this order?"
 * No Bukkit imports, so it is unit-testable directly.
 *
 * <p>The planner looks at one {@link Input} snapshot (what the order is for,
 * what she carries, where she stands, what her home map remembers) and answers
 * with a single {@link Step}. Rules are tried in a fixed order; the first one
 * that applies wins.
 */
public final class HousePlanner {

    private HousePlanner() {}

    /** What she should do next. */
    public enum Action { COLLECT, LOAD, DELIVER, FETCH_INPUT, FETCH_FUEL, LOOK, WAIT, BLOCKED }

    /** Why a step is BLOCKED. */
    public enum Reason { NONE, NO_INPUT, NO_FUEL, NO_FURNACE, NO_ROOM }

    /** One answer: the action plus whatever the caller needs to carry it out. */
    public static final class Step {
        public final Action action;
        public final HomeMap.Pos pos;
        public final String item;
        public final int count;
        public final String fuel;
        public final int fuelCount;
        public final Reason reason;

        public Step(Action action, HomeMap.Pos pos, String item, int count,
                    String fuel, int fuelCount, Reason reason) {
            this.action = action;
            this.pos = pos;
            this.item = item;
            this.count = count;
            this.fuel = fuel;
            this.fuelCount = fuelCount;
            this.reason = reason;
        }
    }

    /** Everything the planner is allowed to look at. Plain mutable fields. */
    public static final class Input {
        /** What the order is for, e.g. SMOOTH_STONE. */
        public String output;
        /** How many are still to deliver. */
        public int remaining;
        /** True: finished items go to her own supplies, no chest needed. */
        public boolean forSelf;
        /** Her memory of the home area. */
        public HomeMap map;
        /** Which item smelts into which. */
        public SmeltBook book;
        /** What she carries for work: item name -> count. */
        public Map<String, Integer> bag;
        /** How many more items the bag can take. */
        public int bagFreeItems;
        /** Where she stands. */
        public double px, py, pz;
        /** Current time in milliseconds. */
        public long nowMs;
        /** Which chests she may use; null = all. */
        public java.util.function.Predicate<HomeMap.Pos> allowed;
    }

    /** Pseudo item key: free slots remembered in a chest. */
    public static final String FREE_KEY = "@free";

    /**
     * The next step for this order. Never null.
     */
    public static Step next(Input in) {
        // Storage totals come from one call; they feed the chain and the fuel
        // fallback.
        Map<String, Integer> storage = in.map == null
                ? new LinkedHashMap<>() : in.map.storageTotals();

        // The route to the output: [OUTPUT, input, input-of-input, ...].
        List<String> chain = in.book == null ? new ArrayList<>()
                : in.book.chain(in.output, key -> bagCount(in, key) + total(storage, key), 3);
        if (chain.size() <= 1) {
            // Nothing can make the output: one item means no recipe is known.
            return blocked(Reason.NO_INPUT);
        }
        Set<String> products = new LinkedHashSet<>(chain.subList(0, chain.size() - 1));
        Set<String> inputs = new LinkedHashSet<>(chain.subList(1, chain.size()));

        // Every FURNACE position with a remembered state, nearest first.
        List<HomeMap.Pos> furnaces = new ArrayList<>();
        if (in.map != null) furnaces.addAll(in.map.positions(HomeMap.Kind.FURNACE));
        furnaces.sort((a, b) -> Double.compare(
                a.distanceSquared(in.px, in.py, in.pz),
                b.distanceSquared(in.px, in.py, in.pz)));

        // 1. COLLECT: something finished is ready to pick up.
        if (in.bagFreeItems > 0) {
            for (HomeMap.Pos pos : furnaces) {
                HomeMap.FurnaceState s = in.map.furnaceAt(pos.x, pos.y, pos.z);
                if (s == null) continue;
                if (s.resultCount > 0 && products.contains(s.resultKey)
                        && (s.inputCount == 0 || s.resultCount >= 48)) {
                    return new Step(Action.COLLECT, pos, s.resultKey, s.resultCount,
                            null, 0, Reason.NONE);
                }
                if (s.inputCount > 0 && s.doneAtMs > 0 && in.nowMs >= s.doneAtMs) {
                    String out = in.book == null ? null : in.book.outputOf(s.inputKey);
                    if (out != null && products.contains(out)) {
                        return new Step(Action.COLLECT, pos, out, s.inputCount,
                                null, 0, Reason.NONE);
                    }
                }
            }
        }

        // 2. LOAD: she carries an input and an idle furnace can take it.
        for (String item : inputs) {
            if (bagCount(in, item) <= 0) continue;
            for (HomeMap.Pos pos : furnaces) {
                HomeMap.FurnaceState s = in.map.furnaceAt(pos.x, pos.y, pos.z);
                if (s == null) continue;
                if (!idle(s)) continue;
                SmeltBook.Station station = stationOf(s);
                if (!in.book.canSmelt(station, item)) continue;
                int n = Math.min(bagCount(in, item), 64);
                String fuel;
                int fuelCount;
                if (s.fuelCount > 0 && FuelBook.isFuel(s.fuelKey)) {
                    fuel = s.fuelKey;
                    int need = FuelBook.fuelNeeded(fuel, n) - s.fuelCount;
                    fuelCount = Math.max(0, Math.min(need, bagCount(in, fuel)));
                } else {
                    fuel = FuelBook.pick(in.bag, n);
                    if (fuel != null) {
                        fuelCount = Math.min(FuelBook.fuelNeeded(fuel, n), bagCount(in, fuel));
                    } else {
                        fuel = FuelBook.pick(storage, n);
                        HomeMap.Pos p = in.map == null ? null
                                : in.map.bestSource(fuel, in.px, in.py, in.pz, in.allowed);
                        if (fuel != null && p != null) {
                            if (in.bagFreeItems <= 0) return blocked(Reason.NO_ROOM);
                            return new Step(Action.FETCH_FUEL, p, fuel,
                                    Math.min(FuelBook.fuelNeeded(fuel, n), in.bagFreeItems),
                                    null, 0, Reason.NONE);
                        }
                        return blocked(Reason.NO_FUEL);
                    }
                }
                return new Step(Action.LOAD, pos, item, n, fuel, fuelCount, Reason.NONE);
            }
        }

        // 3. DELIVER: she carries the finished output.
        if (bagCount(in, in.output) > 0) {
            if (in.forSelf) {
                return new Step(Action.DELIVER, null, in.output, bagCount(in, in.output),
                        null, 0, Reason.NONE);
            }
            // Prefer a chest that already holds this item, but only one she
            // remembers as having a free slot (a full chest would bounce her for ever).
            final HomeMap m = in.map;
            java.util.function.Predicate<HomeMap.Pos> withRoom = p ->
                    (in.allowed == null || in.allowed.test(p))
                    && m.contentsAt(p.x, p.y, p.z).getOrDefault(FREE_KEY, 0) > 0;
            HomeMap.Pos chest = in.map == null ? null
                    : in.map.bestSource(in.output, in.px, in.py, in.pz, withRoom);
            if (chest == null && in.map != null) {
                chest = in.map.bestSource(FREE_KEY, in.px, in.py, in.pz, in.allowed);
            }
            if (chest != null) {
                return new Step(Action.DELIVER, chest, in.output, bagCount(in, in.output),
                        null, 0, Reason.NONE);
            }
            return blocked(Reason.NO_ROOM);
        }

        // 4. Furnace availability: is there any idle furnace that can smelt an
        //    input at all?
        int idleCount = 0;
        for (HomeMap.Pos pos : furnaces) {
            HomeMap.FurnaceState s = in.map.furnaceAt(pos.x, pos.y, pos.z);
            if (s == null || !idle(s)) continue;
            SmeltBook.Station station = stationOf(s);
            for (String item : inputs) {
                if (in.book.canSmelt(station, item)) {
                    idleCount++;
                    break;
                }
            }
        }
        if (idleCount == 0) {
            HomeMap.Pos unseen = in.map == null ? null : in.map.nearestUnseenFurnace(in.px, in.py, in.pz);
            if (unseen != null) {
                return new Step(Action.LOOK, unseen, null, 0, null, 0, Reason.NONE);
            }
            boolean anyCapable = false;
            for (HomeMap.Pos pos : furnaces) {
                HomeMap.FurnaceState s = in.map.furnaceAt(pos.x, pos.y, pos.z);
                SmeltBook.Station station = stationOf(s);
                for (String item : inputs) {
                    if (in.book.canSmelt(station, item)) {
                        anyCapable = true;
                        break;
                    }
                }
                if (anyCapable) break;
            }
            if (!anyCapable) return blocked(Reason.NO_FURNACE);
            return new Step(Action.WAIT, null, null, 0, null, 0, Reason.NONE);
        }

        // 5. FETCH_INPUT: the order needs more raw material than is around.
        int pipeline = 0;
        for (String item : chain) pipeline += bagCount(in, item);
        for (HomeMap.Pos pos : furnaces) {
            HomeMap.FurnaceState s = in.map.furnaceAt(pos.x, pos.y, pos.z);
            if (s == null) continue;
            if (s.inputCount > 0 && inputs.contains(s.inputKey)) pipeline += s.inputCount;
            if (s.resultCount > 0 && products.contains(s.resultKey)) pipeline += s.resultCount;
        }
        int toFetch = in.remaining - pipeline;
        if (toFetch <= 0) {
            return new Step(Action.WAIT, null, null, 0, null, 0, Reason.NONE);
        }
        if (in.bagFreeItems <= 0) return blocked(Reason.NO_ROOM);
        for (String item : inputs) {
            HomeMap.Pos p = in.map == null ? null
                    : in.map.bestSource(item, in.px, in.py, in.pz, in.allowed);
            if (p != null) {
                return new Step(Action.FETCH_INPUT, p, item,
                        Math.min(Math.min(toFetch, 64 * idleCount), in.bagFreeItems),
                        null, 0, Reason.NONE);
            }
        }
        HomeMap.Pos unseen = in.map == null ? null
                : in.map.nearestUnseenStorage(in.px, in.py, in.pz, in.allowed);
        if (unseen != null) {
            return new Step(Action.LOOK, unseen, null, 0, null, 0, Reason.NONE);
        }
        return blocked(Reason.NO_INPUT);
    }

    /** How many of {@code key} she carries; 0 when absent or null. */
    private static int bagCount(Input in, String key) {
        if (in.bag == null || key == null) return 0;
        Integer count = in.bag.get(key);
        return count == null ? 0 : count;
    }

    /** The total of {@code key} in the storage totals; 0 when absent. */
    private static int total(Map<String, Integer> totals, String key) {
        if (totals == null || key == null) return 0;
        Integer count = totals.get(key);
        return count == null ? 0 : count;
    }

    /** The station of a remembered furnace state; FURNACE for a bad or null name. */
    private static SmeltBook.Station stationOf(HomeMap.FurnaceState s) {
        if (s == null || s.station == null) return SmeltBook.Station.FURNACE;
        try {
            return SmeltBook.Station.valueOf(s.station);
        } catch (IllegalArgumentException e) {
            return SmeltBook.Station.FURNACE;
        }
    }

    /** True when the furnace has nothing in the input slot and nothing in the result slot. */
    private static boolean idle(HomeMap.FurnaceState s) {
        return s != null && s.inputCount == 0 && s.resultCount == 0;
    }

    private static Step blocked(Reason reason) {
        return new Step(Action.BLOCKED, null, null, 0, null, 0, reason);
    }
}
