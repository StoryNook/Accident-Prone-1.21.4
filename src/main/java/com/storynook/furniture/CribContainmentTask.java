package com.storynook.furniture;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import com.storynook.Plugin;

/**
 * Soft-containment loop. Runs every 2 ticks. For each contained little:
 * release if knockback'd, exempt if creative/spectator, snap back if
 * outside the crib's bounding box.
 */
public class CribContainmentTask extends BukkitRunnable {

    private final Plugin plugin;
    private final CribRegistry registry;
    private final KnockbackTracker knockback;
    private long pruneCounter = 0L;

    /**
     * The unseen wall round a held little: barrier blocks shown to that player only. Their own game
     * stops them at it like any block; nobody else sees or touches it and nothing is put in the
     * world, so there is nothing to clean up after a crash. Kept here: where each player was shown one.
     */
    private final java.util.Map<UUID, java.util.List<Location>> walls = new java.util.HashMap<>();
    private final java.util.Map<UUID, UUID> wallCrib = new java.util.HashMap<>();
    private long wallCounter = 0L;
    /** The wall is shown again this often (task runs), in case the player's game dropped a piece. */
    private static final long WALL_RESEND_RUNS = 5L;

    /** Knockback grace window: 500ms (matches the 10-tick spec at 50ms/tick). */
    private static final long KNOCKBACK_GRACE_MILLIS = 500L;

    /** Prune cadence: every 100 task ticks (= 200 server ticks at 1-per-2-ticks scheduling = ~10s). */
    private static final long PRUNE_INTERVAL_TASK_TICKS = 100L;

    /** Prune max age: 1000ms (matches the 20-tick spec at 50ms/tick). */
    private static final long PRUNE_MAX_AGE_MILLIS = 1000L;

    public CribContainmentTask(Plugin plugin, CribRegistry registry, KnockbackTracker knockback) {
        this.plugin = plugin;
        this.registry = registry;
        this.knockback = knockback;
    }

    @Override
    public void run() {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;

        long nowMillis = System.currentTimeMillis();
        if (++pruneCounter >= PRUNE_INTERVAL_TASK_TICKS) {
            knockback.prune(nowMillis, PRUNE_MAX_AGE_MILLIS);
            pruneCounter = 0L;
        }

        boolean resendWalls = (++wallCounter % WALL_RESEND_RUNS) == 0L;
        java.util.Set<UUID> held = new java.util.HashSet<>();
        try {
            runContainment(nowMillis, resendWalls, held);
        } finally {
            // Anyone no longer held gets the real blocks back.
            for (UUID id : new java.util.ArrayList<>(walls.keySet())) {
                if (!held.contains(id)) hideWall(id);
            }
        }
    }

    private void showWall(Player little, Crib crib) {
        org.bukkit.World w = little.getWorld();
        if (!w.getName().equals(crib.worldName())) return;
        org.bukkit.block.data.BlockData barrier = org.bukkit.Material.BARRIER.createBlockData();
        java.util.List<Location> shown = new java.util.ArrayList<>();
        for (int[] c : crib.wallCells()) {
            // Only where there is nothing: a real block there already stops them.
            if (!w.getBlockAt(c[0], c[1], c[2]).getType().isAir()) continue;
            Location at = new Location(w, c[0], c[1], c[2]);
            little.sendBlockChange(at, barrier);
            shown.add(at);
        }
        // A cell that has since been built in is no longer ours to hand back as air.
        walls.put(little.getUniqueId(), shown);
        wallCrib.put(little.getUniqueId(), crib.id());
    }

    private void hideWall(UUID littleUuid) {
        java.util.List<Location> shown = walls.remove(littleUuid);
        wallCrib.remove(littleUuid);
        Player little = Bukkit.getPlayer(littleUuid);
        if (shown == null || little == null || !little.isOnline()) return;
        for (Location at : shown) {
            if (at.getWorld() == null || !at.getWorld().equals(little.getWorld())) continue;
            little.sendBlockChange(at, at.getBlock().getBlockData());
        }
    }

    /** Give every player their real blocks back (plugin stopping). */
    public void hideAllWalls() {
        for (UUID id : new java.util.ArrayList<>(walls.keySet())) hideWall(id);
    }

    private void runContainment(long nowMillis, boolean resendWalls, java.util.Set<UUID> held) {
        for (UUID littleUuid : registry.containedLittles()) {
            UUID cribId = registry.cribIdForLittle(littleUuid);
            if (cribId == null) continue;

            Player little = Bukkit.getPlayer(littleUuid);
            if (little == null) continue;        // offline; will resync on join

            Crib crib = registry.findById(cribId);
            if (crib == null) {
                releaseLittle(littleUuid, little);
                continue;
            }
            if (!crib.hasBed()) {
                releaseLittle(littleUuid, little);
                continue;
            }

            if (little.getGameMode() == GameMode.CREATIVE) continue;
            if (little.getGameMode() == GameMode.SPECTATOR) continue;

            if (knockback.hitWithin(littleUuid, nowMillis, KNOCKBACK_GRACE_MILLIS)) {
                releaseLittle(littleUuid, little);
                continue;
            }

            held.add(littleUuid);
            if (resendWalls || !cribId.equals(wallCrib.get(littleUuid))) {
                if (!cribId.equals(wallCrib.get(littleUuid))) hideWall(littleUuid);
                showWall(little, crib);
            }

            org.bukkit.util.BoundingBox box = crib.containmentBox();
            Location loc = little.getLocation();
            if (box.contains(loc.getX(), loc.getY(), loc.getZ())) continue;

            // Outside the box — snap back
            Location target = crib.bedHeadLocation();
            if (target != null) little.teleport(target);
        }
    }

    private void releaseLittle(UUID littleUuid, Player little) {
        registry.releaseLittle(littleUuid);
        var stats = plugin.getPlayerStats(littleUuid);
        if (stats != null) stats.setContainedInCribId(null);
    }
}
