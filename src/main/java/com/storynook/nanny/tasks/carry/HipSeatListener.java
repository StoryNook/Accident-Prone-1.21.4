package com.storynook.nanny.tasks.carry;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;

/** Lifecycle hooks for {@link HipSeat}: nothing is left behind when a little or a chunk goes away. */
public final class HipSeatListener implements Listener {

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { HipSeat.removeFor(e.getPlayer().getUniqueId()); }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { HipSeat.removeFor(e.getEntity().getUniqueId()); }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) { HipSeat.removeFor(e.getPlayer().getUniqueId()); }

    /** A real teleport of the little (not the seat moving them along) ends the carry seat. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (HipSeat.isMoving()) return;
        org.bukkit.Location from = e.getFrom(), to = e.getTo();
        if (to == null || from.getWorld() != to.getWorld() || from.distanceSquared(to) > 16.0) {
            HipSeat.removeFor(e.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent e) {
        HipSeat.removeInChunk(e.getWorld(), e.getChunk().getX(), e.getChunk().getZ());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) { HipSeat.sweep(e.getEntities()); }
}
