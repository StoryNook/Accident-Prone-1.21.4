package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.NannyNavigator;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Background task: refill empty glass bottles from a water source.
 * Priority 40 — runs only when no care task (60+) is needed.
 *
 * <p>Extracted from {@code NannyCareEngine.tryRefillBottles}. Scans within 4
 * blocks of the Nanny for WATER_CAULDRON or WATER blocks (toilet cauldrons
 * excluded); when there is none nearby she walks to a water source she
 * remembers in her home map, the way a player would. Stays within
 * {@code data.getHomeRadius()} of the little so she doesn't wander off —
 * refill is opportunistic, not a quest.
 *
 * <p>act() handles both the navigation issue and the fill itself: when not at
 * the water source it issues nav and returns CONTINUE; once adjacent it fills
 * one bottle per tick and returns CONTINUE while bottles remain, DONE when
 * out of empty bottles or water. Phase E will move nav issuance to the arbiter
 * and let this act() become a pure "fill one bottle" loop.
 */
public final class RefillBottleTask implements NannyTask {

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    /**
     * The water block chosen in {@link #evaluate}, per Nanny, so {@link #act}
     * can fall back to it when the water has moved out of scan range between
     * ticks (a remembered home source may be far away).
     */
    private final ConcurrentHashMap<UUID, int[]> waterTargets = new ConcurrentHashMap<>();

    /** She keeps this many water bottles ready (hers and in her chests); beyond it she leaves empty bottles alone. */
    public static final int WATER_BOTTLES_KEPT = 6;

    public RefillBottleTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "refill";
    }

    /** sqrt(4.0) — matches the existing {@code waterDistSq <= 4.0} adjacency check. */
    @Override
    public double actionRangeBlocks() {
        return 2.0;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null) return null;
        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv == null) return null;
        if (inv.countAvailable(data, NannyInventoryManager::isEmptyGlassBottle) <= 0) return null;
        if (inv.countAvailable(data, NannyInventoryManager::isWaterBottle) >= WATER_BOTTLES_KEPT) return null;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        if (!nannyLoc.getWorld().equals(little.getWorld())) return null;
        double homeR = data.getHomeRadius();
        if (nannyLoc.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        // Direct fill if she's literally standing in water (handles flowing water
        // the source-only scan would miss).
        Block atFeet = nannyLoc.getBlock();
        Block water;
        boolean fromMemory = false;
        if (atFeet.getType() == Material.WATER) {
            water = atFeet;
        } else {
            water = engine.findWaterRefillSource(nannyLoc, 4);
            if (water == null && !data.isAwayFollowing()) {
                // Nothing nearby: try a water source she remembers at home.
                water = rememberedWater(data, nannyLoc);
                fromMemory = water != null;
            }
        }
        if (water == null) return null;
        if (!fromMemory) {
            int dyToWater = water.getY() - nannyLoc.getBlockY();
            if (dyToWater < -1 || dyToWater > 1) return null;
        }

        // Target = water tile for cauldrons; for open WATER, an adjacent standable.
        Location target;
        if (water.getType() == Material.WATER) {
            Block adjacent = engine.findAdjacentStandable(water);
            if (adjacent == null) {
                // Source surrounded by water — direct fill if she's already at the
                // water block (same xz column); otherwise no usable approach.
                target = water.getLocation().add(0.5, 0, 0.5);
            } else {
                target = adjacent.getLocation().add(0.5, 0, 0.5);
            }
        } else {
            target = water.getLocation().add(0.5, 0, 0.5);
        }
        if (target.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        waterTargets.put(data.getNannyUUID(), new int[]{water.getX(), water.getY(), water.getZ()});
        return new Candidate(40, little, target, "refill");
    }

    /**
     * The nearest water source she remembers in her home map, or null when she
     * has no home map, is not in her home world, or remembers none. A position
     * that is no longer water is forgotten.
     */
    private Block rememberedWater(NannyData data, Location nannyLoc) {
        if (engine.getManager() == null) return null;
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (scanner == null) return null;
        HomeMap map = scanner.mapFor(data.getNannyUUID());
        if (map == null || !map.isScanned()) return null;
        String homeWorld = data.getHomeWorld();
        if (homeWorld == null || !homeWorld.equals(nannyLoc.getWorld().getName())) return null;
        HomeMap.Pos pos = map.nearest(HomeMap.Kind.WATER,
                nannyLoc.getX(), nannyLoc.getY(), nannyLoc.getZ());
        if (pos == null) return null;
        Block block = nannyLoc.getWorld().getBlockAt(pos.x, pos.y, pos.z);
        if (block.getType() != Material.WATER_CAULDRON && block.getType() != Material.WATER) {
            map.remove(pos.x, pos.y, pos.z);
            return null;
        }
        return block;
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv.countAvailable(data, NannyInventoryManager::isEmptyGlassBottle) <= 0) return Result.DONE;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || !nannyLoc.getWorld().equals(little.getWorld())) return Result.FAIL_RETRY;
        if (inv.countAvailable(data, NannyInventoryManager::isWaterBottle) >= WATER_BOTTLES_KEPT) return Result.DONE;

        // Re-scan: water can vanish between ticks.
        Block atFeet = nannyLoc.getBlock();
        Block water;
        boolean fromMemory = false;
        if (atFeet.getType() == Material.WATER) {
            water = atFeet;
        } else {
            water = engine.findWaterRefillSource(nannyLoc, 4);
            if (water == null) {
                // Fall back to the position evaluate() chose: it may be a
                // remembered home source that is out of scan range now.
                int[] remembered = waterTargets.get(data.getNannyUUID());
                if (remembered != null) {
                    Block b = nannyLoc.getWorld().getBlockAt(remembered[0], remembered[1], remembered[2]);
                    if (b.getType() == Material.WATER_CAULDRON || b.getType() == Material.WATER) {
                        water = b;
                        fromMemory = true;
                    }
                }
            }
        }
        if (water == null) return Result.FAIL_RETRY;

        double waterDistSq = water.getLocation().add(0.5, 0, 0.5).distanceSquared(nannyLoc);
        // A cauldron in a corner may leave her standing a little further off.
        boolean alreadyAtSource = fromMemory ? waterDistSq <= 9.0 : waterDistSq <= 4.0;

        if (!alreadyAtSource) {
            // Navigate toward the water tile. Phase E will hoist this to the
            // arbiter; for now act() owns the nav re-issuance to preserve the
            // pre-extraction behavior exactly.
            Location target;
            if (water.getType() == Material.WATER) {
                Block adjacent = engine.findAdjacentStandable(water);
                if (adjacent == null) return Result.FAIL_RETRY;
                target = adjacent.getLocation().add(0.5, 0, 0.5);
            } else {
                target = water.getLocation().add(0.5, 0, 0.5);
            }
            double homeR = data.getHomeRadius();
            if (target.distanceSquared(little.getLocation()) > homeR * homeR) return Result.DONE;
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav == null) return Result.FAIL_RETRY;
            if (!nav.isNavigatingToward(target, 3.0)) {
                nav.navigateToAllowWater(target);
            }
            return Result.CONTINUE;
        }

        // No bottle in her hand, no water bottle: never make one from nothing.
        if (inv.takeOne(data, NannyInventoryManager::isEmptyGlassBottle) == null) return Result.DONE;
        // Within reach — fill one bottle this tick.
        if (water.getType() == Material.WATER_CAULDRON) {
            org.bukkit.block.data.BlockData bd = water.getBlockData();
            if (bd instanceof org.bukkit.block.data.Levelled) {
                org.bukkit.block.data.Levelled lv = (org.bukkit.block.data.Levelled) bd;
                if (lv.getLevel() > 1) {
                    lv.setLevel(lv.getLevel() - 1);
                    water.setBlockData(lv);
                } else {
                    water.setType(Material.CAULDRON);
                }
            }
        }
        ItemStack waterBottle = new ItemStack(Material.POTION, 1);
        org.bukkit.inventory.meta.PotionMeta pm = (org.bukkit.inventory.meta.PotionMeta) waterBottle.getItemMeta();
        if (pm != null) {
            pm.setBasePotionType(org.bukkit.potion.PotionType.WATER);
            waterBottle.setItemMeta(pm);
        }
        inv.storeOrDrop(data, waterBottle, nanny.getLocation());
        nanny.faceLocation(water.getLocation().add(0.5, 0, 0.5));
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_refill", little.getName(), "at",
                    water.getX() + "," + water.getY() + "," + water.getZ());
        }

        // After filling, re-engage follow so she returns to the little rather than
        // standing idle at the water source.
        if (data.isAwayFollowing()) {
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav != null) nav.setFollowTarget(little);
        }

        // CONTINUE if she still has empty bottles AND water remains; DONE otherwise.
        if (inv.countAvailable(data, NannyInventoryManager::isEmptyGlassBottle) <= 0) return Result.DONE;
        // Re-check water: a cauldron we just emptied no longer counts.
        if (water.getType() != Material.WATER_CAULDRON && water.getType() != Material.WATER) return Result.DONE;
        return Result.CONTINUE;
    }
}
