package com.storynook.nanny.house;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Pure knowledge: which item smelts into which, per furnace station. No Bukkit
 * imports so it is unit-testable directly.
 *
 * <p>Item names are always Minecraft material names in upper case, e.g.
 * {@code SMOOTH_STONE}, {@code COOKED_BEEF}. The same input/output pair may be
 * added for several stations; the global lookups ({@link #inputsFor},
 * {@link #outputOf}) ignore which station a recipe came from, while
 * {@link #canSmelt} respects the station.
 *
 * <p>All methods are {@code synchronized} so the book can be shared safely
 * between the chat thread and the Nanny's task threads.
 */
public class SmeltBook {

    /** The furnace-ish stations a recipe can live at. */
    public enum Station { FURNACE, SMOKER, BLAST_FURNACE }

    /** output -> inputs that smelt into it, in the order first added, no repeats. */
    private final Map<String, List<String>> inputsByOutput = new LinkedHashMap<>();
    /** input -> the first output it was recorded with. */
    private final Map<String, String> outputByInput = new LinkedHashMap<>();
    /** station -> the inputs that can be smelt there. */
    private final Map<Station, Set<String>> inputsByStation = new EnumMap<>(Station.class);

    public SmeltBook() {
        for (Station station : Station.values()) {
            inputsByStation.put(station, new LinkedHashSet<>());
        }
    }

    /**
     * Records one recipe. Both names are upper-cased; a null or blank name
     * (or a null station) makes the call a no-op. The same input/output pair
     * may be added for several stations.
     */
    public synchronized void add(Station station, String input, String output) {
        if (station == null) return;
        String in = clean(input);
        String out = clean(output);
        if (in == null || out == null) return;
        inputsByStation.get(station).add(in);
        outputByInput.putIfAbsent(in, out);
        List<String> list = inputsByOutput.computeIfAbsent(out, k -> new ArrayList<>());
        if (!list.contains(in)) list.add(in);
    }

    /** Every output the book knows about (a copy). */
    public synchronized Set<String> outputs() {
        return new LinkedHashSet<>(inputsByOutput.keySet());
    }

    /** Every input the book knows about (a copy). */
    public synchronized Set<String> inputs() {
        return new LinkedHashSet<>(outputByInput.keySet());
    }

    /** True when {@code name} is a known output (null -> false, case-insensitive). */
    public synchronized boolean isOutput(String name) {
        String n = clean(name);
        return n != null && inputsByOutput.containsKey(n);
    }

    /** True when {@code name} is a known input (null -> false, case-insensitive). */
    public synchronized boolean isInput(String name) {
        String n = clean(name);
        return n != null && outputByInput.containsKey(n);
    }

    /**
     * Every input that smelts into {@code output}, in the order first added,
     * no repeats; empty when the output is unknown.
     */
    public synchronized List<String> inputsFor(String output) {
        String out = clean(output);
        if (out == null) return new ArrayList<>();
        List<String> list = inputsByOutput.get(out);
        return list == null ? new ArrayList<>() : new ArrayList<>(list);
    }

    /** What {@code input} smelts into (the first recipe added for it); null when unknown. */
    public synchronized String outputOf(String input) {
        String in = clean(input);
        return in == null ? null : outputByInput.get(in);
    }

    /** True when {@code input} can be smelt at {@code station}. */
    public synchronized boolean canSmelt(Station station, String input) {
        if (station == null) return false;
        String in = clean(input);
        if (in == null) return false;
        Set<String> set = inputsByStation.get(station);
        return set != null && set.contains(in);
    }

    /**
     * The route to {@code output}: starts as {@code [OUTPUT]} and repeatedly
     * appends the input of the last item with the largest {@code have} count
     * (the first one when they are all zero). Stops when the last item has no
     * inputs, when the chosen input is already in the list (no loops), or when
     * the list holds {@code maxDepth + 1} items. An unknown output is just
     * itself, upper-cased.
     *
     * @param output   the item she wants to end up with
     * @param have     how many of a given item is already around
     * @param maxDepth how many extra steps are allowed
     */
    public synchronized List<String> chain(String output, ToIntFunction<String> have, int maxDepth) {
        List<String> route = new ArrayList<>();
        String out = clean(output);
        if (out == null) return route;
        route.add(out);
        Set<String> seen = new LinkedHashSet<>();
        seen.add(out);
        while (route.size() < maxDepth + 1) {
            List<String> candidates = inputsFor(route.get(route.size() - 1));
            if (candidates.isEmpty()) break;
            String best = null;
            int bestHave = -1;
            for (String in : candidates) {
                int h = have == null ? 0 : have.applyAsInt(in);
                if (h > bestHave) {
                    bestHave = h;
                    best = in;
                }
            }            if (best == null || seen.contains(best)) break;
            seen.add(best);
            route.add(best);
        }
        return route;
    }

    /** Upper-cases and trims a name; null when it is null or blank. */
    private static String clean(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.toUpperCase(Locale.ROOT);
    }
}
