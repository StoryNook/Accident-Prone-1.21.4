package com.storynook.nanny;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Cancels fall damage caused by the leash (see {@link LeashFallGuard}). Sits beside the carry damage shield. */
public final class LeashFallListener implements Listener {
    private static final LeashFallGuard GUARD = new LeashFallGuard();

    public static LeashFallGuard guard() { return GUARD; }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player little)) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (LeashFallGuard.cancels(event.getCause(), GUARD.covers(little.getUniqueId(), System.currentTimeMillis()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { GUARD.forget(event.getPlayer().getUniqueId()); }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) { GUARD.forget(event.getEntity().getUniqueId()); }
}
