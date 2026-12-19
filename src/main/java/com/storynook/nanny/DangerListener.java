package com.storynook.nanny;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Remembers when each player last took damage from a mob or another player, so a Nanny can tell a
 * little in a hyper-mess diaper is being attacked (see {@link ChangeDelay#dangerOverride}).
 */
public final class DangerListener implements Listener {

    private static final Map<UUID, Long> LAST_HIT = new ConcurrentHashMap<>();

    /** Milliseconds since this player was last hit by a mob or another player (Long.MAX_VALUE: not lately). */
    public static long sinceHitMs(UUID id) {
        Long at = id == null ? null : LAST_HIT.get(id);
        return at == null ? Long.MAX_VALUE : System.currentTimeMillis() - at;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Entity d = event.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Entity shooter) d = shooter;
        if (d.getUniqueId().equals(victim.getUniqueId())) return;   // their own arrow or splash
        if (!(d instanceof org.bukkit.entity.LivingEntity)) return;  // mobs and players only
        LAST_HIT.put(victim.getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        LAST_HIT.remove(event.getPlayer().getUniqueId());
    }
}
