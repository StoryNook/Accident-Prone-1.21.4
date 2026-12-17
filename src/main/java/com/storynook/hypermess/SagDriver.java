package com.storynook.hypermess;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * Shows the sagging diaper from a player's own numbers. Once a second, for every player online:
 * <ul>
 *   <li>mess at 100 or more: the mess models, level 0 at 100 up to level 7 at
 *       {@code Hypermess_Threshold}, where the player is lifted and cannot walk, then 8 to 10;</li>
 *   <li>otherwise wet: one of three smaller wet sags that follow the diaper's wet states, the
 *       biggest when it leaks. Wetness never lifts the player.</li>
 * </ul>
 * Only for players who switched "Sagging Diaper" on in their settings, wearing a diaper or thick
 * diaper. "/debug bulge" keeps control of any bulge it made.
 */
public final class SagDriver {
    private static final long PERIOD_TICKS = 20L;

    private final Plugin plugin;
    private final BulgePreview preview;
    private final Map<UUID, Integer> warned = new HashMap<>();
    private BukkitTask task;

    public SagDriver(Plugin plugin, BulgePreview preview) {
        this.plugin = plugin;
        this.preview = preview;
    }

    public void start() {
        // Walking sags can be switched off by each viewer; a lifted one is always shown (see BulgePreview).
        preview.setViewerRule((viewer, owner) -> {
            PlayerStats v = plugin.getPlayerStats(viewer.getUniqueId());
            return v == null || v.getSeeSagging();
        });
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::run, 40L, PERIOD_TICKS);
    }

    public void shutdown() {
        if (task != null) task.cancel();
    }

    private void run() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            try {
                tick(p);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[Sag] " + p.getName() + ": " + e);
            }
        }
    }

    private int threshold() {
        Object v = plugin.getGlobalConfig().getOrDefault("Hypermess_Threshold", 0);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    /** The fullness at which the diaper lifts its wearer (0 = the feature is off). */
    public static int threshold(Plugin plugin) {
        Object v = plugin.getGlobalConfig().getOrDefault("Hypermess_Threshold", 0);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    /** True when this player's diaper may sag at all (the same test the driver uses), for other code. */
    public static boolean on(Plugin plugin, PlayerStats stats) {
        return plugin != null && stats != null && threshold(plugin) > 0
                && Boolean.TRUE.equals(plugin.getGlobalConfig().get("Accidents"))
                && stats.getOptin() && stats.getSaggingDiaper()
                && stats.getUnderwearType() >= 2;
    }

    /** True when this player's diaper may sag at all. */
    boolean wanted(Player p, PlayerStats stats) {
        return threshold() > 0
                && Boolean.TRUE.equals(plugin.getGlobalConfig().get("Accidents"))
                && stats.getOptin() && stats.getSaggingDiaper()
                && stats.getUnderwearType() >= 2;
    }

    public void tick(Player p) {
        PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
        if (stats == null || preview.isManual(p)) return;
        int level = -1;
        String model = null;
        if (wanted(p, stats)) {
            int mess = BulgeMath.messLevel(stats.getDiaperFullness(), threshold());
            if (mess >= 0) {
                level = mess;
                model = BulgeMath.modelName(mess);
            } else {
                int wet = BulgeMath.wetStage(stats.getDiaperWetness());
                if (wet > 0) {
                    level = BulgeMath.wetGeometry(wet);
                    model = BulgeMath.wetModelName(wet);
                }
            }
        }
        // Never lift someone off a changing table, out of a crib or out of a carry: until they are
        // set down it stays at the biggest size that can still walk.
        // In a high chair the chair is the seat: they are not lifted off it, but they are every bit as
        // stuck (not let out, not carried, changed where they sit) until the change.
        boolean chair = false;
        int full = level;
        if (model != null && BulgeMath.lifted(level) && !preview.isLifted(p) && p.getVehicle() != null) {
            chair = inHighchair(p);
            level = BulgeMath.LIFT_LEVEL - 1;
            model = BulgeMath.modelName(level);
        }
        if (chair) chairStuck.add(p.getUniqueId()); else chairStuck.remove(p.getUniqueId());
        if (model != null && !BulgeMath.lifted(level) && bodyHidden(p)) model = null;
        Location seat = chair ? chairSeat(p) : null;
        if (seat != null) {
            // Bursting out of the chair: the full size, set down under them (they are not lifted).
            preview.showInChair(p, full, BulgeMath.modelName(full), seat);
        } else if (model == null) {
            preview.hide(p);
        } else {
            preview.show(p, level, model);
        }

        boolean stuck = chair || (model != null && BulgeMath.lifted(level));
        if (stuck && !stats.getHypermessStuck()) {
            stats.setHypermessStuck(true);
            p.sendMessage(ChatColor.DARK_RED + (chair
                    ? "You can't hold anything more. You're stuck in the chair until you are changed."
                    : "You can't hold anything more. You're stuck on the mess until you are changed."));
            fire(p, stats, com.storynook.Integrations.events.ActionId.HYPERMESS_TRIGGERED);
        } else if (!stuck && stats.getHypermessStuck()) {
            stats.setHypermessStuck(false);
            fire(p, stats, com.storynook.Integrations.events.ActionId.HYPERMESS_RESOLVED);
        }

        // Two warnings on the way up, each said once.
        UUID id = p.getUniqueId();
        if (chair || model == null || !model.equals(BulgeMath.modelName(level)) || level < BulgeMath.LIFT_LEVEL - 2) {
            warned.remove(id);
        } else if (level < BulgeMath.LIFT_LEVEL && !Integer.valueOf(level).equals(warned.get(id))) {
            warned.put(id, level);
            p.sendMessage(level == BulgeMath.LIFT_LEVEL - 1
                    ? ChatColor.RED + "Your diaper is dragging. Any more and you won't be able to move until you are changed."
                    : ChatColor.GOLD + "Your diaper is sagging heavily. Much more and you won't be able to walk.");
        }
    }

    private void fire(Player p, PlayerStats stats, String action) {
        try {
            Map<String, Object> ctx = new HashMap<>();
            ctx.put("fullness", stats.getDiaperFullness());
            ctx.put("threshold", threshold());
            ctx.put("underwearType", stats.getUnderwearType());
            plugin.getIntegrationsBus().fire(p, action, p, ctx);
        } catch (Throwable t) {
            plugin.getLogger().warning("[Sag] fire(" + action + ") failed: " + t);
        }
    }

    /** A change happened: the sag goes at once (the numbers are reset by the change itself). */
    public void release(Player p) {
        warned.remove(p.getUniqueId());
        chairStuck.remove(p.getUniqueId());
        preview.hide(p);
    }

    /** Lifted off the ground by the mess and unable to walk. */
    public boolean isStuck(Player p) {
        return (preview.isLifted(p) && !preview.isManual(p)) || chairStuck.contains(p.getUniqueId());
    }

    public void forget(UUID id) {
        warned.remove(id);
        chairStuck.remove(id);
    }

    /** Players whose diaper would lift them, were they not sitting in a high chair. */
    private final java.util.Set<UUID> chairStuck = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Where a little sits in their high chair, facing the way the chair faces; null when not in one. */
    private Location chairSeat(Player p) {
        com.storynook.furniture.highchair.HighchairRegistry r = plugin.getHighchairRegistry();
        if (r == null) return null;
        UUID chairId = r.highchairIdForLittle(p.getUniqueId());
        com.storynook.furniture.highchair.Highchair h = chairId == null ? null : r.findById(chairId);
        if (h == null || h.world() == null || !h.world().equals(p.getWorld())) return null;
        return new Location(h.world(), h.originX() + 0.5,
                h.originY() + com.storynook.furniture.highchair.HighchairPlacementService.SEAT_TOP, h.originZ() + 0.5,
                com.storynook.furniture.highchair.HighchairPlacementService.facingYaw(h.yaw()), 0f);
    }

    private boolean inHighchair(Player p) {
        return plugin.getHighchairRegistry() != null
                && plugin.getHighchairRegistry().highchairIdForLittle(p.getUniqueId()) != null;
    }

    private static boolean bodyHidden(Player p) {
        return p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR
                || p.isSwimming() || p.isGliding() || p.isSleeping();
    }
}
