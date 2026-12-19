package com.storynook.nanny;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * The few moments the check-up needs to tell whose doing a vanished state is (see {@link CheckUp#causeOf}):
 * when a player last logged in (a server restart clears much), last died, and last left a crib by
 * teleport. Memory only, three small maps.
 */
public final class CheckUpEvents implements Listener {

    private static final Map<UUID, Long> JOINED = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> DIED = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ESCAPED = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        JOINED.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        DIED.put(e.getEntity().getUniqueId(), System.currentTimeMillis());
    }

    /** The little left the crib by teleport (called by the crib containment listener). */
    public static void noteEscape(UUID little) {
        if (little != null) ESCAPED.put(little, System.currentTimeMillis());
    }

    private static long since(Map<UUID, Long> m, UUID id, long now) {
        Long t = m.get(id);
        return t == null ? Long.MAX_VALUE : now - t;
    }

    /** Milliseconds since login (a huge number when this server run never saw it: they were here before). */
    public static long sinceLogin(UUID id, long now) { return since(JOINED, id, now); }
    public static long sinceDeath(UUID id, long now) { return since(DIED, id, now); }

    /** True when the little left a crib by teleport after {@code afterMs}. */
    public static boolean escapedSince(UUID id, long afterMs) {
        Long t = ESCAPED.get(id);
        return t != null && t >= afterMs;
    }
}
