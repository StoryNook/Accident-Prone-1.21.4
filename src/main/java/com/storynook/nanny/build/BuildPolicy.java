package com.storynook.nanny.build;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure decision: which blocks count as an ordinary building block, what is still
 * short of a build, how she says it out loud and which way round a plan should be
 * turned for the way the player is looking. No Bukkit imports so it is
 * unit-testable directly.
 *
 * <p>Material names are written out here as literals (upper case, as in the
 * game) so this class stays free of any Bukkit dependency.
 */
public final class BuildPolicy {

    private BuildPolicy() {}

    /**
     * The blocks that will do for a {@link Blueprint#FILLER} step, in the order
     * she prefers to use them.
     */
    public static final List<String> FILLERS = List.of(
            "COBBLESTONE", "STONE", "COBBLED_DEEPSLATE", "DEEPSLATE", "STONE_BRICKS",
            "ANDESITE", "DIORITE", "GRANITE", "DIRT", "OAK_PLANKS", "SPRUCE_PLANKS",
            "BIRCH_PLANKS");

    /** True when the item will do for a {@link Blueprint#FILLER} step. */
    public static boolean isFiller(String item) {
        if (item == null) return false;
        return FILLERS.contains(item.toUpperCase(Locale.ROOT));
    }

    /**
     * The first building block she has, in {@link #FILLERS} order, or null when
     * she has none of them (and for a null map).
     */
    public static String pickFiller(Map<String, Integer> have) {
        if (have == null) return null;
        for (String name : FILLERS) {
            Integer count = have.get(name);
            if (count != null && count > 0) return name;
        }
        return null;
    }

    /**
     * What is still short: the needs that the stock cannot cover, in a
     * {@link LinkedHashMap} in {@code needed} order, only the entries with a
     * shortage. A {@link Blueprint#FILLER} need is satisfied by the sum of all
     * the building blocks in {@code have}; exact needs are satisfied first, so a
     * {@code DIRT} need draws on the dirt before any of it counts towards a
     * {@code FILLER} need. Null maps count as empty.
     */
    public static Map<String, Integer> missing(Map<String, Integer> needed,
                                               Map<String, Integer> have) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (needed == null || needed.isEmpty()) return out;

        // How much of the building-block stock the exact needs take first.
        int fillerLeft = fillerStock(have);
        for (Map.Entry<String, Integer> e : needed.entrySet()) {
            String item = e.getKey();
            if (item == null || Blueprint.FILLER.equals(item)) continue;
            int want = e.getValue() == null ? 0 : e.getValue();
            int haveCount = count(have, item);
            int shortBy = Math.max(0, want - haveCount);
            if (shortBy > 0) out.put(item, shortBy);
            // An exact need that is itself a building block (dirt) uses up that much
            // of the stock before anything counts towards "any building block".
            if (isFiller(item)) fillerLeft -= Math.min(want, haveCount);
        }

        Integer fillerNeed = needed.get(Blueprint.FILLER);
        if (fillerNeed != null && fillerNeed > 0) {
            int shortBy = Math.max(0, fillerNeed - Math.max(0, fillerLeft));
            if (shortBy > 0) out.put(Blueprint.FILLER, shortBy);
        }
        return out;
    }

    /** How many building blocks are in stock. */
    private static int fillerStock(Map<String, Integer> have) {
        if (have == null) return 0;
        int total = 0;
        for (String name : FILLERS) {
            total += Math.max(0, count(have, name));
        }
        return total;
    }

    /** How many of {@code item} are in stock; 0 for a null map or entry. */
    private static int count(Map<String, Integer> have, String item) {
        if (have == null || item == null) return 0;
        Integer n = have.get(item);
        return n == null ? 0 : n;
    }

    /**
     * How she says an item out loud: lower case with spaces ("sticky pistons"),
     * "building block" for {@link Blueprint#FILLER}, and plural when the count is
     * not one.
     */
    public static String pretty(String item, int count) {
        if (item == null) return "";
        if (Blueprint.FILLER.equalsIgnoreCase(item)) {
            return count == 1 ? "building block" : "building blocks";
        }
        String name = item.toLowerCase(Locale.ROOT).replace('_', ' ');
        if (count == 1 || staysSingular(name)) return name;
        if (name.endsWith("ch") || name.endsWith("s") || name.endsWith("x")) {
            return name + "es";
        }
        return name + "s";
    }

    /** True for the names that keep their shape in the plural. */
    private static boolean staysSingular(String name) {
        return name.endsWith("redstone")
                || name.endsWith("dirt")
                || name.endsWith("cobblestone")
                || name.endsWith("stone")
                || name.endsWith("sugar cane")
                || name.endsWith("bamboo")
                || name.endsWith("seeds")
                || name.endsWith("wheat");
    }

    /**
     * What she says when a player asks what the build still needs:
     * "I still need 8 sticky pistons, 2 water buckets and 12 building blocks.",
     * or "I have everything I need." when nothing is short.
     */
    public static String shoppingSentence(Map<String, Integer> missing) {
        if (missing == null || missing.isEmpty()) return "I have everything I need.";
        StringBuilder sb = new StringBuilder("I still need ");
        int i = 0;
        int last = missing.size() - 1;
        for (Map.Entry<String, Integer> e : missing.entrySet()) {
            int n = e.getValue() == null ? 0 : e.getValue();
            sb.append(String.format(Locale.ROOT, "%,d", n)).append(' ')
              .append(pretty(e.getKey(), n));
            if (i < last) {
                sb.append(i == last - 1 ? " and " : ", ");
            }
            i++;
        }
        sb.append('.');
        return sb.toString();
    }

    /**
     * How many quarter turns to turn a plan by so that its front (EAST, +x)
     * points the way the player is looking: 1 when they face SOUTH, 2 for WEST,
     * 3 for NORTH and 0 for EAST.
     */
    public static int quarterTurnsFor(float yaw) {
        double y = ((yaw % 360.0) + 360.0) % 360.0;
        if (y >= 315.0 || y < 45.0) return 1;
        if (y < 135.0) return 2;
        if (y < 225.0) return 3;
        return 0;
    }
}