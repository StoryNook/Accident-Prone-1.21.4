package com.storynook.nanny.house;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where a thing in her work bag belongs: with the same thing if a chest already
 * holds it, otherwise with the same KIND of thing, otherwise in the nearest chest
 * with room.
 *
 * <p>Pure Java (no Bukkit) so it is unit-testable; the task that uses it lives in
 * {@code com.storynook.nanny.tasks.HouseWorkTask}.
 */
public final class TidyPolicy {

    /** The kinds of thing she puts away, in the order she thinks about them. */
    public enum Kind { FOOD, DIAPER_SUPPLIES, FARM, BUILDING, TOOLS, OTHER }

    private TidyPolicy() {
    }

    /**
     * The kind of thing an item key names. Item keys may carry a suffix
     * ({@code WHEAT|x}, {@code SLIME_BALL#626009}); everything from the first
     * {@code |}, {@code #} or {@code @} is dropped before the name is looked at.
     * Null or blank is {@link Kind#OTHER}.
     */
    public static Kind kindOf(String itemKey) {
        String name = bare(itemKey);
        if (name == null) return Kind.OTHER;

        // Diaper supplies first: WHITE_WOOL is a diaper, not a building block.
        if (name.equals("WHITE_WOOL") || name.equals("PAPER") || name.equals("SUGAR_CANE")
                || name.equals("SLIME_BALL") || name.equals("HONEY_BOTTLE")
                || name.equals("GLASS_BOTTLE") || name.equals("SHEARS")
                || name.contains("DIAPER") || name.contains("STUFFER") || name.contains("TAPE")) {
            return Kind.DIAPER_SUPPLIES;
        }
        if (name.equals("BREAD") || name.equals("WHEAT") || name.equals("CARROT")
                || name.equals("POTATO") || name.equals("BAKED_POTATO") || name.equals("BEETROOT")
                || name.equals("APPLE") || name.equals("MELON_SLICE") || name.equals("POTION")
                || name.equals("MILK_BUCKET") || name.equals("COOKIE") || name.equals("PUMPKIN_PIE")
                || name.equals("CAKE") || name.equals("EGG") || name.equals("SUGAR")
                || name.equals("HONEYCOMB") || name.equals("BEEF") || name.equals("PORKCHOP")
                || name.equals("CHICKEN") || name.equals("MUTTON") || name.equals("RABBIT")
                || name.equals("COD") || name.equals("SALMON")
                || name.startsWith("COOKED_") || name.endsWith("_STEW") || name.endsWith("_SOUP")) {
            return Kind.FOOD;
        }
        if (name.endsWith("_SEEDS") || name.endsWith("_SAPLING")
                || name.equals("BONE_MEAL") || name.equals("PUMPKIN") || name.equals("MELON")
                || name.equals("COCOA_BEANS") || name.equals("NETHER_WART") || name.equals("BAMBOO")
                || name.equals("CACTUS") || name.equals("KELP")
                || (name.endsWith("_WOOL") && !name.equals("WHITE_WOOL"))) {
            return Kind.FARM;
        }
        if (name.endsWith("_PICKAXE") || name.endsWith("_AXE") || name.endsWith("_SHOVEL")
                || name.endsWith("_HOE") || name.endsWith("_SWORD")
                || name.equals("TORCH") || name.equals("BUCKET") || name.equals("WATER_BUCKET")
                || name.equals("FLINT_AND_STEEL") || name.equals("FISHING_ROD")
                || name.equals("LEAD") || name.equals("CLOCK") || name.equals("COMPASS")) {
            return Kind.TOOLS;
        }
        if (name.endsWith("_PLANKS") || name.endsWith("_LOG") || name.endsWith("_WOOD")
                || name.endsWith("_SLAB") || name.endsWith("_STAIRS") || name.endsWith("_FENCE")
                || name.endsWith("_FENCE_GATE") || name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR")
                || name.endsWith("_GLASS") || name.endsWith("_BRICKS")
                || name.equals("COBBLESTONE") || name.equals("STONE") || name.equals("DIRT")
                || name.equals("SAND") || name.equals("GRAVEL") || name.equals("GLASS")
                || name.equals("DEEPSLATE") || name.equals("COBBLED_DEEPSLATE")
                || name.equals("CLAY") || name.equals("BRICKS")) {
            return Kind.BUILDING;
        }
        return Kind.OTHER;
    }

    /** The upper-cased name of a key, with any {@code |}, {@code #} or {@code @} suffix gone. */
    private static String bare(String itemKey) {
        if (itemKey == null) return null;
        String name = itemKey;
        int cut = name.length();
        for (char c : new char[] {'|', '#', '@'}) {
            int at = name.indexOf(c);
            if (at >= 0 && at < cut) cut = at;
        }
        name = name.substring(0, cut).trim();
        if (name.isEmpty()) return null;
        return name.toUpperCase(Locale.ROOT);
    }

    /**
     * One chest she may put things in. {@code contents} is what she remembers in
     * it (item key -&gt; count, plus {@code @free} for the empty slots); it may be
     * null when she has not looked inside yet, which is treated as empty.
     */
    public record Chest(int x, int y, int z, double distanceSquared, int freeSlots,
                        Map<String, Integer> contents) {

        /** How many of {@code itemKey} this chest holds; 0 when unknown. */
        public int countOf(String itemKey) {
            if (contents == null || itemKey == null) return 0;
            Integer n = contents.get(itemKey);
            return n == null ? 0 : n;
        }

        /** How many items of the same kind as {@code itemKey} this chest holds. */
        public int countOfKind(Kind kind) {
            if (contents == null) return 0;
            int total = 0;
            for (Map.Entry<String, Integer> e : contents.entrySet()) {
                String key = e.getKey();
                if (key == null || key.startsWith("@")) continue;
                if (e.getValue() == null) continue;
                if (kindOf(key) == kind) total += e.getValue();
            }
            return total;
        }
    }

    /**
     * The index in {@code chests} of the chest this item belongs in, or -1 when
     * there is none: a chest qualifies when it has free slots or already holds
     * this exact item. Same item beats same kind beats nearest.
     */
    public static int choose(String itemKey, List<Chest> chests) {
        if (chests == null || chests.isEmpty()) return -1;
        Kind kind = kindOf(itemKey);

        int sameItem = -1;
        int sameItemCount = 0;
        double sameItemDist = Double.MAX_VALUE;
        int sameKind = -1;
        int sameKindCount = 0;
        double sameKindDist = Double.MAX_VALUE;
        int nearestRoom = -1;
        double nearestRoomDist = Double.MAX_VALUE;

        for (int i = 0; i < chests.size(); i++) {
            Chest chest = chests.get(i);
            if (chest == null) continue;
            int held = chest.countOf(itemKey);
            int free = chest.freeSlots;
            if (held <= 0 && free <= 0) continue; // no room and nothing of this kind here

            // a. a chest that already holds this exact item: the one with the most.
            if (held > 0 && better(held, chest.distanceSquared(), sameItemCount, sameItemDist)) {
                sameItem = i;
                sameItemCount = held;
                sameItemDist = chest.distanceSquared();
                continue;
            }
            // b. a chest with room that holds things of the same kind.
            if (free > 0) {
                int ofKind = chest.countOfKind(kind);
                if (ofKind > 0 && better(ofKind, chest.distanceSquared(), sameKindCount, sameKindDist)) {
                    sameKind = i;
                    sameKindCount = ofKind;
                    sameKindDist = chest.distanceSquared();
                }
                // c. otherwise the nearest chest with room.
                if (chest.distanceSquared() < nearestRoomDist) {
                    nearestRoomDist = chest.distanceSquared();
                    nearestRoom = i;
                }
            }
        }
        if (sameItem >= 0) return sameItem;
        if (sameKind >= 0) return sameKind;
        return nearestRoom;
    }

    /** True when {@code count} beats what is held so far, ties going to the nearer chest. */
    private static boolean better(int count, double dist, int bestCount, double bestDist) {
        if (bestCount < 0) return true;
        if (count != bestCount) return count > bestCount;
        return dist < bestDist;
    }
}
