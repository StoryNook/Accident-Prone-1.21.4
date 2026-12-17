package com.storynook.nanny.farm;

import java.util.Locale;

/**
 * The rules for working a farm BY HAND at home, the way a player would: pick a
 * ripe crop and replant it, take honey from a full hive with an empty bottle.
 *
 * <p>Pure Java (no Bukkit) so it is unit-testable; the task that uses it lives
 * in {@code com.storynook.nanny.tasks.HandWorkTask}.
 */
public final class HandWork {

    /** How many crops she may pick in one visit. */
    public static final int CROPS_PER_VISIT = 6;
    /** How close she must be to work a block. */
    public static final double REACH = 2.5;
    /** How long she waits before looking for work again when there is none. */
    public static final long LOOK_AGAIN_MS = 60_000L;

    private HandWork() {
    }

    /** True for the crops she can pick and replant by hand. */
    public static boolean isCrop(String blockName) {
        return produce(blockName) != null;
    }

    /**
     * The item she keeps when she picks {@code blockName}; null for anything
     * she does not farm by hand.
     */
    public static String produce(String blockName) {
        if (blockName == null) return null;
        String m = blockName.toUpperCase(Locale.ROOT);
        switch (m) {
            case "WHEAT":
                return "WHEAT";
            case "CARROTS":
                return "CARROT";
            case "POTATOES":
                return "POTATO";
            case "BEETROOTS":
                return "BEETROOT";
            default:
                return null;
        }
    }

    /**
     * How many of the produce she keeps after replanting one plant: the seed
     * goes back in the ground, the rest goes in her bag.
     */
    public static int amount(String blockName) {
        if (blockName == null) return 0;
        String m = blockName.toUpperCase(Locale.ROOT);
        switch (m) {
            case "WHEAT":
                return 1;
            case "CARROTS":
                return 2;
            case "POTATOES":
                return 2;
            case "BEETROOTS":
                return 1;
            default:
                return 0;
        }
    }

    /** True when the crop has reached its maximum age. */
    public static boolean ripe(int age, int maxAge) {
        return maxAge > 0 && age >= maxAge;
    }

    /** Sugar cane is cut when it stands this tall; the bottom piece is always left to grow again. */
    public static final int CANE_FULL = 3;

    /** How many pieces she takes from a cane of this height (0 when it is not grown yet). */
    public static int caneTaken(int height) {
        return height >= CANE_FULL ? height - 1 : 0;
    }
}
