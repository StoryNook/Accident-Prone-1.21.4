package com.storynook.nanny.farm;

import java.util.List;
import java.util.Locale;

/**
 * Pure decision: what counts as farm produce, which crop a seed plants and on
 * what soil, which blocks are ready to harvest and when it is worth looking at
 * a farm again. No Bukkit imports so it is unit-testable directly.
 *
 * <p>Material names are written out here as literals (upper case, as in the
 * game) so this class stays free of any Bukkit dependency.
 */
public final class FarmPolicy {

    private FarmPolicy() {}

    /** How long to wait after a run that gave nothing at all. */
    private static final long WAIT_EMPTY = 600000L;
    /** How long to wait after a run that gave something. */
    private static final long WAIT_GOOD = 180000L;
    /** How long to wait when the farm was not ready. */
    private static final long WAIT_NOT_READY = 60000L;

    /** True for the items a farm is worth running for. */
    public static boolean isProduce(String item) {
        if (item == null) return false;
        return switch (item.toUpperCase(Locale.ROOT)) {
            case "WHEAT", "WHEAT_SEEDS", "CARROT", "POTATO", "POISONOUS_POTATO",
                 "BEETROOT", "BEETROOT_SEEDS", "NETHER_WART", "SUGAR_CANE",
                 "BAMBOO", "CACTUS", "KELP", "PUMPKIN", "MELON_SLICE", "MELON",
                 "COCOA_BEANS", "SWEET_BERRIES", "EGG", "HONEYCOMB",
                 "HONEY_BOTTLE" -> true;
            default -> false;
        };
    }

    /**
     * The crop block a seed plants: wheat seeds grow wheat, a carrot carrots
     * and so on; null for anything that is not a seed (and for null).
     */
    public static String cropFor(String seed) {
        if (seed == null) return null;
        return switch (seed.toUpperCase(Locale.ROOT)) {
            case "WHEAT_SEEDS" -> "WHEAT";
            case "CARROT" -> "CARROTS";
            case "POTATO" -> "POTATOES";
            case "BEETROOT_SEEDS" -> "BEETROOTS";
            case "NETHER_WART" -> "NETHER_WART";
            default -> null;
        };
    }

    /**
     * The soil a crop block needs: nether wart wants soul sand, the rest want
     * farmland; null for anything else (and for null).
     */
    public static String soilFor(String cropBlock) {
        if (cropBlock == null) return null;
        return switch (cropBlock.toUpperCase(Locale.ROOT)) {
            case "NETHER_WART" -> "SOUL_SAND";
            case "WHEAT", "CARROTS", "POTATOES", "BEETROOTS" -> "FARMLAND";
            default -> null;
        };
    }

    /** True for the crops that are ready by their age. */
    public static boolean isAgeCrop(String block) {
        if (block == null) return false;
        return switch (block.toUpperCase(Locale.ROOT)) {
            case "WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "NETHER_WART",
                 "COCOA", "SWEET_BERRY_BUSH" -> true;
            default -> false;
        };
    }

    /**
     * True for the crops that are ready by their height: these are ready when
     * stacked two or more high.
     */
    public static boolean isStackCrop(String block) {
        if (block == null) return false;
        return switch (block.toUpperCase(Locale.ROOT)) {
            case "SUGAR_CANE", "BAMBOO", "CACTUS", "KELP_PLANT" -> true;
            default -> false;
        };
    }

    /** True for the blocks that grow as a fruit next to the crop. */
    public static boolean isFruitBlock(String block) {
        if (block == null) return false;
        return switch (block.toUpperCase(Locale.ROOT)) {
            case "PUMPKIN", "MELON" -> true;
            default -> false;
        };
    }

    /**
     * True when the farm is worth running: at least {@code minRipe} ripe blocks
     * and ripe blocks making up at least {@code fraction} of everything in the
     * field. Nothing planted at all is never ready.
     */
    public static boolean ready(int ripe, int growing, int minRipe, double fraction) {
        if (ripe + growing == 0) return false;
        return ripe >= minRipe && ripe >= fraction * (ripe + growing);
    }

    /**
     * How long to wait before looking at the farm again: ten minutes after a run
     * that gave nothing, three minutes after one that gave something, and a
     * minute when it was not ready.
     */
    public static long nextCheckMs(boolean ranNow, int lastYield) {
        if (!ranNow) return WAIT_NOT_READY;
        return lastYield <= 0 ? WAIT_EMPTY : WAIT_GOOD;
    }

    /**
     * The bounding box {@code {minX, minY, minZ, maxX, maxY, maxZ}} of the
     * points (each {@code {x, y, z}}), grown by {@code margin} on every side;
     * null for a null or empty list.
     */
    public static int[] box(List<int[]> points, int margin) {
        if (points == null || points.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        boolean any = false;
        for (int[] p : points) {
            if (p == null || p.length < 3) continue;
            any = true;
            minX = Math.min(minX, p[0]);
            minY = Math.min(minY, p[1]);
            minZ = Math.min(minZ, p[2]);
            maxX = Math.max(maxX, p[0]);
            maxY = Math.max(maxY, p[1]);
            maxZ = Math.max(maxZ, p[2]);
        }
        if (!any) return null;
        return new int[] {minX - margin, minY - margin, minZ - margin,
                maxX + margin, maxY + margin, maxZ + margin};
    }
}