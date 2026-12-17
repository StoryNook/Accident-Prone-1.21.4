package com.storynook.furniture;

import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import com.storynook.Plugin;

/**
 * Wires Bukkit damage + teleport events into the soft-containment system.
 * EntityDamageEvent stamps {@link KnockbackTracker} for knockback-style
 * causes. PlayerTeleportEvent releases a contained little when their
 * destination is outside the crib's bounding box (rule A from spec).
 */
public class ContainmentEventListener implements Listener {

    private final Plugin plugin;
    private final CribRegistry registry;
    private final KnockbackTracker knockback;

    public ContainmentEventListener(Plugin plugin, CribRegistry registry, KnockbackTracker knockback) {
        this.plugin = plugin;
        this.registry = registry;
        this.knockback = knockback;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        if (!KnockbackTracker.isKnockbackCause(event.getCause())) return;
        knockback.stamp(p.getUniqueId(), System.currentTimeMillis());
    }

    /**
     * The crib's unseen wall. A held little who walks or jumps out is stopped at the edge, where
     * they were heading, instead of being thrown back onto the pillow. Nothing is placed in the
     * world, so everyone else can walk right up to the crib.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(org.bukkit.event.player.PlayerMoveEvent event) {
        Player p = event.getPlayer();
        UUID cribId = registry.cribIdForLittle(p.getUniqueId());
        if (cribId == null) return;
        var to = event.getTo();
        var from = event.getFrom();
        if (to == null || (to.getX() == from.getX() && to.getY() == from.getY() && to.getZ() == from.getZ())) return;
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        if (p.isInsideVehicle() || p.isSleeping()) return;
        // Knocked out of it: the containment loop lets them go.
        if (knockback.hitWithin(p.getUniqueId(), System.currentTimeMillis(), 500L)) return;
        Crib crib = registry.findById(cribId);
        if (crib == null || !crib.worldName().equals(to.getWorld() == null ? null : to.getWorld().getName())) return;
        double[] held = crib.heldInside(to.getX(), to.getY(), to.getZ());
        if (held == null) return;
        // Far outside is not a step over the edge; the loop brings them back to the bed.
        double dx = held[0] - to.getX(), dz = held[2] - to.getZ();
        if (dx * dx + dz * dz > 4.0) return;
        var stop = to.clone();
        stop.setX(held[0]);
        stop.setY(held[1]);
        stop.setZ(held[2]);
        event.setTo(stop);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        Player p = event.getPlayer();
        UUID cribId = registry.cribIdForLittle(p.getUniqueId());
        if (cribId == null) return;
        Crib crib = registry.findById(cribId);
        if (crib == null) return;
        if (event.getTo() == null) return;
        // Standing up from the bed or being set down moves the player too; that is not an escape
        // (the containment loop puts them back). Commands, pearls, portals and plugins still are.
        String cause = String.valueOf(event.getCause());
        if (cause.equals("UNKNOWN") || cause.equals("DISMOUNT")) return;
        org.bukkit.util.BoundingBox box = crib.containmentBox();
        var to = event.getTo();
        boolean inside = box.contains(to.getX(), to.getY(), to.getZ());
        if (!inside) {
            registry.releaseLittle(p.getUniqueId());
            var stats = plugin.getPlayerStats(p.getUniqueId());
            if (stats != null) stats.setContainedInCribId(null);
        }
    }
}
