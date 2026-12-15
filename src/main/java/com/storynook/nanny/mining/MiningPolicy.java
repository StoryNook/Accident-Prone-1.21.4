package com.storynook.nanny.mining;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure decision: what counts as an ore, which blocks belong to the same vein,
 * which pickaxe can break it, when to place a torch and what is dangerous
 * nearby. No Bukkit imports so it is unit-testable directly.
 *
 * <p>Material and entity type names are written out here as literals (upper
 * case, as in the game) so this class stays free of any Bukkit dependency.
 */
public final class MiningPolicy {

    private MiningPolicy() {}

    /** How far from the broken block the vein search may reach, per axis. */
    private static final int VEIN_REACH = 6;

    /** The one block that is an ore by name but not by suffix. */
    private static final String ANCIENT_DEBRIS = "ANCIENT_DEBRIS";

    /** Looks up what block sits at a position; may return null. */
    public interface BlockLookup {
        /** The material name at (x, y, z), or null when unknown/air. */
        String typeAt(int x, int y, int z);
    }

    /** How bad the situation is; worse beats better. */
    public enum Threat { NONE, HOSTILE, CREEPER }

    /** True for names ending in {@code _ORE} and for ANCIENT_DEBRIS. */
    public static boolean isOre(String material) {
        if (material == null) return false;
        String name = material.toUpperCase(Locale.ROOT);
        return name.endsWith("_ORE") || ANCIENT_DEBRIS.equals(name);
    }

    /**
     * True when both names are ores of the same vein: equal once a leading
     * {@code DEEPSLATE_} is removed, so IRON_ORE and DEEPSLATE_IRON_ORE are one
     * vein but IRON_ORE and GOLD_ORE are not.
     */
    public static boolean sameVein(String a, String b) {
        if (!isOre(a) || !isOre(b)) return false;
        return stripDeepslate(a.toUpperCase(Locale.ROOT))
                .equals(stripDeepslate(b.toUpperCase(Locale.ROOT)));
    }

    /**
     * The rest of the vein around the block that was just broken at
     * (x, y, z), breadth-first from that position (which is not part of the
     * result), stepping to all 26 neighbours and following blocks of the same
     * vein. Positions come in the order found (nearest steps first), each once,
     * at most {@code max} of them and never further than
     * {@value #VEIN_REACH} blocks per axis from the start. Empty when
     * {@code ore} is not an ore, {@code lookup} is null or {@code max <= 0}.
     */
    public static List<int[]> vein(int x, int y, int z, String ore,
                                   BlockLookup lookup, int max) {
        List<int[]> found = new ArrayList<>();
        if (!isOre(ore) || lookup == null || max <= 0) return found;

        Set<String> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        int[] start = {x, y, z};
        queue.add(start);
        seen.add(key(x, y, z));

        while (!queue.isEmpty() && found.size() < max) {
            int[] here = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        int nx = here[0] + dx;
                        int ny = here[1] + dy;
                        int nz = here[2] + dz;
                        if (Math.abs(nx - x) > VEIN_REACH
                                || Math.abs(ny - y) > VEIN_REACH
                                || Math.abs(nz - z) > VEIN_REACH) continue;
                        if (!seen.add(key(nx, ny, nz))) continue;
                        if (!sameVein(ore, lookup.typeAt(nx, ny, nz))) continue;
                        found.add(new int[] {nx, ny, nz});
                        queue.add(new int[] {nx, ny, nz});
                        if (found.size() >= max) return found;
                    }
                }
            }
        }
        return found;
    }

    /**
     * The pickaxe tier of an item: 0 wooden/golden, 1 stone, 2 iron, 3 diamond,
     * 4 netherite; -1 for anything else (and null).
     */
    public static int pickTier(String item) {
        if (item == null) return -1;
        return switch (item.toUpperCase(Locale.ROOT)) {
            case "WOODEN_PICKAXE", "GOLDEN_PICKAXE" -> 0;
            case "STONE_PICKAXE" -> 1;
            case "IRON_PICKAXE" -> 2;
            case "DIAMOND_PICKAXE" -> 3;
            case "NETHERITE_PICKAXE" -> 4;
            default -> -1;
        };
    }

    /**
     * The pickaxe tier an ore needs: 0 for coal, nether quartz and nether gold,
     * 1 for iron, copper and lapis, 2 for gold, redstone, diamond and emerald,
     * 3 for ancient debris, 2 for any other ore; -1 when it is not an ore.
     */
    public static int requiredTier(String ore) {
        if (!isOre(ore)) return -1;
        return switch (stripDeepslate(ore.toUpperCase(Locale.ROOT))) {
            case "COAL_ORE", "NETHER_QUARTZ_ORE", "NETHER_GOLD_ORE" -> 0;
            case "IRON_ORE", "COPPER_ORE", "LAPIS_ORE" -> 1;
            case "GOLD_ORE", "REDSTONE_ORE", "DIAMOND_ORE", "EMERALD_ORE" -> 2;
            case ANCIENT_DEBRIS -> 3;
            default -> 2;
        };
    }

    /** True when the pickaxe is known and strong enough for the ore. */
    public static boolean canMine(String pickaxe, String ore) {
        int have = pickTier(pickaxe);
        int need = requiredTier(ore);
        return have >= 0 && need >= 0 && have >= need;
    }

    /**
     * The lowest-tier pickaxe in {@code items} that can mine {@code ore}, so
     * the diamond pickaxe is not worn out on coal; null when none can (also for
     * a null collection).
     */
    public static String bestPick(Collection<String> items, String ore) {
        if (items == null) return null;
        String best = null;
        int bestTier = Integer.MAX_VALUE;
        for (String item : items) {
            if (!canMine(item, ore)) continue;
            int tier = pickTier(item);
            if (tier < bestTier) {
                best = item;
                bestTier = tier;
            }
        }
        return best;
    }

    /**
     * True when she should place a torch: she has one, it is dark where the
     * player is and enough blocks have passed since the last torch.
     */
    public static boolean shouldPlaceTorch(int lightAtPlayer,
                                           double blocksSinceLastTorch,
                                           boolean hasTorch) {
        return hasTorch && lightAtPlayer <= 5 && blocksSinceLastTorch >= 7.0;
    }

    /** True for the entity types that attack the player. */
    public static boolean isHostile(String entityType) {
        if (entityType == null) return false;
        return switch (entityType.toUpperCase(Locale.ROOT)) {
            case "ZOMBIE", "HUSK", "DROWNED", "ZOMBIE_VILLAGER", "SKELETON",
                 "STRAY", "BOGGED", "WITHER_SKELETON", "CREEPER", "SPIDER",
                 "CAVE_SPIDER", "WITCH", "SLIME", "MAGMA_CUBE", "PHANTOM",
                 "SILVERFISH", "PILLAGER", "VINDICATOR", "EVOKER", "RAVAGER",
                 "BLAZE", "GHAST", "HOGLIN", "PIGLIN_BRUTE", "GUARDIAN",
                 "BREEZE", "WARDEN" -> true;
            default -> false;
        };
    }

    /**
     * How dangerous something is: a creeper within 8.0 blocks is CREEPER, any
     * hostile within 10.0 blocks is HOSTILE, otherwise NONE.
     */
    public static Threat threat(String entityType, double distance) {
        if (!isHostile(entityType)) return Threat.NONE;
        if ("CREEPER".equalsIgnoreCase(entityType) && distance <= 8.0) {
            return Threat.CREEPER;
        }
        if (distance <= 10.0) return Threat.HOSTILE;
        return Threat.NONE;
    }

    /** The worse of two threats; null counts as NONE. */
    public static Threat worse(Threat a, Threat b) {
        Threat left = a == null ? Threat.NONE : a;
        Threat right = b == null ? Threat.NONE : b;
        return left.ordinal() >= right.ordinal() ? left : right;
    }

    /** The ore name without a leading {@code DEEPSLATE_}. */
    private static String stripDeepslate(String name) {
        return name.startsWith("DEEPSLATE_") ? name.substring("DEEPSLATE_".length()) : name;
    }

    /** A set key for a block position. */
    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }
}
