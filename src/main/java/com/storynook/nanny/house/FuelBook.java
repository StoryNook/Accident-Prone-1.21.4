package com.storynook.nanny.house;

import java.util.Locale;
import java.util.Map;

/**
 * Pure knowledge: sensible furnace fuels only. No Bukkit imports so it is
 * unit-testable directly. Item names are Minecraft material names in upper
 * case, e.g. {@code COAL_BLOCK}; every lookup is case-insensitive.
 *
 * <p>Deliberately NOT fuel: lava buckets, tools, sticks, saplings, doors and
 * anything else that is not on the list below.
 */
public final class FuelBook {

    private FuelBook() {}

    /** Ticks one item of {@code name} burns; 0 when it is not a fuel. */
    public static int burnTicks(String name) {
        String n = clean(name);
        if (n == null) return 0;
        switch (n) {
            case "COAL":
            case "CHARCOAL":
                return 1600;
            case "COAL_BLOCK":
                return 16000;
            case "DRIED_KELP_BLOCK":
                return 4000;
            case "BLAZE_ROD":
                return 2400;
            case "BAMBOO_BLOCK":
                return 300;
            default:
                break;
        }
        if (n.endsWith("_PLANKS") || n.endsWith("_LOG") || n.endsWith("_WOOD")
                || n.endsWith("_STEM") || n.endsWith("_HYPHAE")) {
            return 300;
        }
        return 0;
    }

    /** True when {@code name} is a sensible furnace fuel. */
    public static boolean isFuel(String name) {
        return burnTicks(name) > 0;
    }

    /**
     * How many of {@code fuel} it takes to smelt {@code items} items (one item
     * takes 200 ticks): {@code ceil(items * 200 / burnTicks)}. Zero when
     * {@code items <= 0} or when it is not a fuel.
     */
    public static int fuelNeeded(String fuel, int items) {
        if (items <= 0) return 0;
        int ticks = burnTicks(fuel);
        if (ticks <= 0) return 0;
        return (int) ((items * 200L + ticks - 1) / ticks);
    }

    /**
     * The fuel to use from what is available. Entries with a count of zero or
     * less, or that are not fuels, are ignored; a null map gives null.
     *
     * <p>Preference order: CHARCOAL, COAL, DRIED_KELP_BLOCK, BLAZE_ROD, then
     * any {@code _PLANKS}, then BAMBOO_BLOCK, then any other wood
     * ({@code _LOG}, {@code _WOOD}, {@code _STEM}, {@code _HYPHAE}); within a
     * wood group the one with the largest count wins. COAL_BLOCK is chosen only
     * when {@code items >= 40} and nothing earlier in the order is available.
     * Null when nothing fits.
     */
    public static String pick(Map<String, Integer> available, int items) {
        if (available == null || available.isEmpty()) return null;
        String charcoal = bestOf(available, "CHARCOAL");
        if (charcoal != null) return charcoal;
        String coal = bestOf(available, "COAL");
        if (coal != null) return coal;
        String kelp = bestOf(available, "DRIED_KELP_BLOCK");
        if (kelp != null) return kelp;
        String rod = bestOf(available, "BLAZE_ROD");
        if (rod != null) return rod;
        String planks = bestWood(available, "_PLANKS");
        if (planks != null) return planks;
        String bamboo = bestOf(available, "BAMBOO_BLOCK");
        if (bamboo != null) return bamboo;
        String wood = bestWood(available, "_LOG");
        if (wood == null) wood = bestWood(available, "_WOOD");
        if (wood == null) wood = bestWood(available, "_STEM");
        if (wood == null) wood = bestWood(available, "_HYPHAE");
        if (wood != null) return wood;
        if (items >= 40) {
            String block = bestOf(available, "COAL_BLOCK");
            if (block != null) return block;
        }
        return null;
    }

    /** The count of exactly {@code name} when it is a fuel with stock, else null. */
    private static String bestOf(Map<String, Integer> available, String name) {
        Integer count = exactCount(available, name);
        return count == null ? null : name;
    }

    /**
     * The available fuel whose name ends with {@code suffix} and has the
     * largest count; null when none is available.
     */
    private static String bestWood(Map<String, Integer> available, String suffix) {
        String best = null;
        int bestCount = -1;
        for (Map.Entry<String, Integer> entry : available.entrySet()) {
            String key = clean(entry.getKey());
            Integer count = entry.getValue();
            if (key == null || count == null || count <= 0) continue;
            if (!key.endsWith(suffix)) continue;
            if (burnTicks(key) <= 0) continue;
            if (count > bestCount) {
                bestCount = count;
                best = key;
            }
        }
        return best;
    }

    /** The count stored under exactly {@code name} (case-insensitive), or null. */
    private static Integer exactCount(Map<String, Integer> available, String name) {
        for (Map.Entry<String, Integer> entry : available.entrySet()) {
            String key = clean(entry.getKey());
            Integer count = entry.getValue();
            if (name.equals(key) && count != null && count > 0 && burnTicks(name) > 0) {
                return count;
            }
        }
        return null;
    }

    /** Upper-cases and trims a name; null when it is null or blank. */
    private static String clean(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.toUpperCase(Locale.ROOT);
    }
}
