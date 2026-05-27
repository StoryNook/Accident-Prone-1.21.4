package com.storynook.hypermess;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.persistence.PersistentDataContainer;

import java.util.UUID;

public final class HypermessListener implements Listener {

    private final Plugin plugin;
    private final HypermessManager manager;
    private final HypermessPdcKeys pdc;

    public HypermessListener(Plugin plugin, HypermessManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.pdc = manager.getPdcKeys();
    }

    // ---- re-stick on join / respawn / world change ----

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        scheduleRestick(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        scheduleRestick(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        scheduleRestick(e.getPlayer());
    }

    private void scheduleRestick(Player player) {
        if (!manager.isEnabled()) return; // pinned — see HypermessManager.FEATURE_ENABLED
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player == null || !player.isOnline()) return;
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
            if (stats == null) return;
            if (!stats.getHypermessStuck()) return;
            if (manager.isStuck(player)) return; // already mounted
            HypermessSeat seat = HypermessSeat.spawn(player, pdc);
            if (seat != null) {
                manager.registerExistingSeat(player.getUniqueId(), seat);
            }
        }, 1L);
    }

    // ---- logout cleanup ----

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        HypermessSeat seat = manager.getSeat(e.getPlayer().getUniqueId());
        if (seat != null) {
            seat.dispose();
            manager.removeSeatOnly(e.getPlayer().getUniqueId());
        }
    }

    // ---- prevent dismount ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        if (!hasRole(e.getDismounted(), HypermessPdcKeys.ROLE_SEAT)) return;
        UUID owner = readOwner(e.getDismounted());
        if (owner == null || !owner.equals(e.getEntity().getUniqueId())) return;
        PlayerStats stats = plugin.getPlayerStats(owner);
        if (stats != null && stats.getHypermessStuck()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleExit(VehicleExitEvent e) {
        if (!(e.getExited() instanceof Player)) return;
        if (!hasRole(e.getVehicle(), HypermessPdcKeys.ROLE_SEAT)) return;
        UUID owner = readOwner(e.getVehicle());
        if (owner == null || !owner.equals(e.getExited().getUniqueId())) return;
        PlayerStats stats = plugin.getPlayerStats(owner);
        if (stats != null && stats.getHypermessStuck()) {
            e.setCancelled(true);
        }
    }

    // ---- anti-grief: cancel damage and interact on tagged entities ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (isHypermessEntity(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent e) {
        if (isHypermessEntity(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (isHypermessEntity(e.getRightClicked())) {
            e.setCancelled(true);
        }
    }

    // ---- helpers ----

    private boolean isHypermessEntity(Entity e) {
        if (e == null) return false;
        PersistentDataContainer pdcEnt = e.getPersistentDataContainer();
        return pdcEnt.has(pdc.ownerUuid, HypermessPdcKeys.STRING);
    }

    private boolean hasRole(Entity e, String role) {
        if (e == null) return false;
        String r = e.getPersistentDataContainer().get(pdc.role, HypermessPdcKeys.STRING);
        return role.equals(r);
    }

    private UUID readOwner(Entity e) {
        if (e == null) return null;
        String s = e.getPersistentDataContainer().get(pdc.ownerUuid, HypermessPdcKeys.STRING);
        if (s == null) return null;
        try { return UUID.fromString(s); } catch (IllegalArgumentException x) { return null; }
    }
}
