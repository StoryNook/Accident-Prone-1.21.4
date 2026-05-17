package com.storynook.hypermess;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry + lifecycle for hypermess stuck-state. One instance held by
 * Plugin (constructor-injected; no static-plugin field). Live seats are
 * kept in an in-memory map; the source-of-truth boolean lives on
 * PlayerStats.hypermessStuck (persisted under the Accidents flag group).
 *
 * Public surface:
 *   - tick(player, stats)  : called every 40 ticks from Plugin.UpdateStats
 *                            and from join/respawn/world-change re-stick
 *                            handlers. Idempotent.
 *   - unstick(player)      : called from Changing.applyChange after a
 *                            successful change. Idempotent.
 *   - isStuck(player)      : called from Changing handlers to know
 *                            whether to apply the cast-time multiplier.
 *   - shutdown()           : called from Plugin.onDisable. Disposes all
 *                            live seats so we don't leak entities into
 *                            the world on /reload.
 *   - shouldTrigger(...)   : pure function used by tick(); also unit-tested.
 */
public final class HypermessManager {

    private final Plugin plugin;
    private final HypermessPdcKeys pdc;
    private final Map<UUID, HypermessSeat> seats = new ConcurrentHashMap<>();

    public HypermessManager(Plugin plugin, HypermessPdcKeys pdc) {
        this.plugin = plugin;
        this.pdc = pdc;
    }

    public HypermessPdcKeys getPdcKeys() { return pdc; }

    /**
     * Pure gating chain. No side effects. Unit-tested in
     * HypermessGatingTest.
     */
    public static boolean shouldTrigger(
            int underwearType,
            double fullness,
            int threshold,
            boolean accidentsFlag,
            boolean alreadyStuck) {
        if (threshold <= 0) return false;
        if (!accidentsFlag) return false;
        if (alreadyStuck) return false;
        if (underwearType < 2) return false;
        return fullness >= threshold;
    }

    /** Stub — full body lands in Task 9 once HypermessSeat exists. */
    public void tick(Player player, PlayerStats stats) {
        // TODO(task-9): implement
    }

    /** Stub — full body lands in Task 9 once HypermessSeat exists. */
    public void unstick(Player player) {
        // TODO(task-9): implement
    }

    /** In-memory check — safe to call any time. */
    public boolean isStuck(Player player) {
        return player != null && seats.containsKey(player.getUniqueId());
    }

    /** Eject every passenger and remove every seat entity. Idempotent. */
    public void shutdown() {
        for (HypermessSeat seat : seats.values()) {
            try { seat.dispose(); } catch (Throwable ignored) {}
        }
        seats.clear();
    }

    // Package-private accessor for the listener to look up a seat by owner.
    HypermessSeat getSeat(UUID ownerUuid) {
        return seats.get(ownerUuid);
    }
}
