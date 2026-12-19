package com.storynook.nanny.tasks.carry;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * The one listener for {@link CarryDamageShield}: cancels the damage a Nanny's carry causes
 * (suffocation, cactus, fly-into-wall, cramming, the fall when set down) for a carried little.
 * The shared shield lives here so CarryTask and the dismount listener can reach it without
 * going through the plugin.
 */
public final class CarryDamageListener implements Listener {

    private static final CarryDamageShield SHIELD = new CarryDamageShield();

    /** The shield every part of the carry feature marks and releases through. */
    public static CarryDamageShield shield() { return SHIELD; }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player little)) return;
        if (!CarryDamageShield.cancels(event.getCause())) return;
        if (SHIELD.covers(little.getUniqueId(), System.currentTimeMillis())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        SHIELD.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        SHIELD.forget(event.getEntity().getUniqueId());
    }
}
