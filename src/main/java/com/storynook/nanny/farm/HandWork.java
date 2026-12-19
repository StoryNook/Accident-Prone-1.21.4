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
            case "NETHER_WART":
                return "NETHER_WART";
            case "SWEET_BERRY_BUSH":
                return "SWEET_BERRIES";
            case "COCOA":
                return "COCOA_BEANS";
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
            case "NETHER_WART":
                return 2;   // 2 to 4 grow; one goes back in the soul sand
            case "SWEET_BERRY_BUSH":
                return 2;   // a bush gives 2 or 3
            case "COCOA":
                return 2;   // a ripe pod gives 3; one is planted again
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

    /** The most pieces of a stalk she counts when measuring it (bamboo grows tallest). */
    public static final int COLUMN_SCAN_CAP = 16;

    /** True for the stalks she cuts above the bottom piece: sugar cane, bamboo and cactus. */
    public static boolean isColumn(String blockName) {
        return columnProduce(blockName) != null;
    }

    /** The item a stalk gives, one per piece taken; null for anything else. */
    public static String columnProduce(String blockName) {
        if (blockName == null) return null;
        switch (blockName.toUpperCase(Locale.ROOT)) {
            case "SUGAR_CANE":
                return "SUGAR_CANE";
            case "BAMBOO":
                return "BAMBOO";
            case "CACTUS":
                return "CACTUS";
            default:
                return null;
        }
    }

    /** True for plants that grow on farmland; the others (wart, berries, cocoa) are found by their own block. */
    public static boolean needsFarmland(String blockName) {
        if (blockName == null) return false;
        switch (blockName.toUpperCase(Locale.ROOT)) {
            case "WHEAT":
            case "CARROTS":
            case "POTATOES":
            case "BEETROOTS":
                return true;
            default:
                return false;
        }
    }

    /** True for the plants she finds by their own block, not on farmland: wart, berry bush and cocoa. */
    public static boolean isOtherPlant(String blockName) {
        return isCrop(blockName) && !needsFarmland(blockName);
    }

    /**
     * The age a picked plant goes back to: a sweet berry bush stays and starts again at 1 (as when a
     * player right-clicks it); everything else is replanted at 0.
     */
    public static int replantAge(String blockName) {
        return blockName != null && blockName.equalsIgnoreCase("SWEET_BERRY_BUSH") ? 1 : 0;
    }

    /** True when picking this plant is a right-click on it (a berry bush stays standing), not a break. */
    public static boolean pickedByUse(String blockName) {
        return blockName != null && blockName.equalsIgnoreCase("SWEET_BERRY_BUSH");
    }

    /**
     * The fruit block an attached stem grows ("MELON" or "PUMPKIN"); null for anything that is not an
     * attached stem. A stem without a fruit beside it, a plain stem and a carved pumpkin never count.
     */
    public static String fruitOfAttachedStem(String blockName) {
        if (blockName == null) return null;
        switch (blockName.toUpperCase(Locale.ROOT)) {
            case "ATTACHED_MELON_STEM":
                return "MELON";
            case "ATTACHED_PUMPKIN_STEM":
                return "PUMPKIN";
            default:
                return null;
        }
    }

    /**
     * True when the block a stem points at is the fruit that stem grows. Only the exact block
     * counts: a carved pumpkin or a jack o'lantern beside a stem is never taken.
     */
    public static boolean isStemFruit(String stemName, String blockPointedAt) {
        String fruit = fruitOfAttachedStem(stemName);
        return fruit != null && blockPointedAt != null && fruit.equalsIgnoreCase(blockPointedAt);
    }

    /** The item and number she gets from breaking one fruit block (a melon gives 3 to 7 slices). */
    public static String fruitItem(String fruitName) {
        if (fruitName == null) return null;
        switch (fruitName.toUpperCase(Locale.ROOT)) {
            case "MELON":
                return "MELON_SLICE";
            case "PUMPKIN":
                return "PUMPKIN";
            default:
                return null;
        }
    }

    public static int fruitAmount(String fruitName) {
        return fruitName != null && fruitName.equalsIgnoreCase("MELON") ? 5 : 1;
    }

    /** Hand work that is left out on purpose, with the reason (shown in the notes). */
    public static final String KELP_SKIPPED = "kelp: it grows under water where she cannot stand to cut it";

    /** How many pieces she takes from a stalk of this height: everything above the bottom one, when grown. */
    public static int columnTaken(int height) {
        return caneTaken(height);
    }
}
