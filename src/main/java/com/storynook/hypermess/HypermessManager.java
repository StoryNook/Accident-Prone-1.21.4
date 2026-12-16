package com.storynook.hypermess;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import org.bukkit.entity.Player;

import java.util.HashMap;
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

    /**
     * TEMPORARY KILL SWITCH. The hypermess stuck-diaper visual is pinned
     * pending further geometry/visual tuning (see project memory note).
     * While false, no player can be stuck (tick is a no-op) and no
     * re-stick fires on login/respawn/world-change, regardless of the
     * Secret_Menu.Hypermess_Threshold config value. Flip to true to
     * re-enable the feature; all the underlying machinery is intact.
     */
    public static final boolean FEATURE_ENABLED = false;

    private final Plugin plugin;
    private final HypermessPdcKeys pdc;
    private final Map<UUID, HypermessSeat> seats = new ConcurrentHashMap<>();

    public HypermessManager(Plugin plugin, HypermessPdcKeys pdc) {
        this.plugin = plugin;
        this.pdc = pdc;
    }

    public HypermessPdcKeys getPdcKeys() { return pdc; }
    /** The sagging-diaper driver, which now does the lifting (the old block seat stays switched off). */
    private SagDriver sag;
    public void setSagDriver(SagDriver sag) { this.sag = sag; }

    /** Whether the feature is currently enabled (see {@link #FEATURE_ENABLED}). */
    public boolean isEnabled() { return FEATURE_ENABLED; }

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

    /**
     * 40-tick driver. Reads the gating chain from globalConfig and
     * spawns / mounts the seat on first crossing. Idempotent — safe to
     * call when the player is already stuck.
     */
    public void tick(Player player, PlayerStats stats) {
        if (!FEATURE_ENABLED) return; // pinned — see FEATURE_ENABLED
        if (player == null || stats == null) return;
        UUID id = player.getUniqueId();

        boolean alreadyStuck = seats.containsKey(id);
        if (alreadyStuck && stats.getHypermessStuck()) {
            // Optional fallback re-anchor; HypermessSeat.reanchor() is a
            // no-op unless Task 10 turned on per-tick teleport.
            HypermessSeat live = seats.get(id);
            if (live != null) live.reanchor();
            return;
        }
        if (alreadyStuck && !stats.getHypermessStuck()) {
            // Stale entry: seat is in the map but the persisted flag was
            // cleared out-of-band (e.g. /diaperreload flipped the Accidents
            // flag, defaulting hypermessStuck back to false). Dispose the
            // orphan entities and drop the map entry; if fullness is still
            // over threshold we'll re-spawn naturally below.
            HypermessSeat stale = seats.remove(id);
            if (stale != null) {
                try { stale.dispose(); } catch (Throwable ignored) {}
            }
            alreadyStuck = false;
        }

        Map<String, Object> gc = plugin.getGlobalConfig();
        int threshold = ((Number) gc.getOrDefault("Hypermess_Threshold", 0)).intValue();
        boolean accidents = Boolean.TRUE.equals(gc.get("Accidents"));

        if (!shouldTrigger(stats.getUnderwearType(), stats.getDiaperFullness(),
                           threshold, accidents, stats.getHypermessStuck())) {
            return;
        }

        // Crossed the threshold — engage.
        HypermessSeat seat = HypermessSeat.spawn(player, pdc);
        if (seat == null) {
            // spawn failed (no world, mount refused, etc.) — bail without
            // marking stuck so we retry next tick.
            return;
        }
        seats.put(id, seat);
        stats.setHypermessStuck(true);

        player.sendMessage(org.bukkit.ChatColor.DARK_RED
            + "You can't hold anything more. You're stuck on the mess until someone helps clean you up.");

        // Integration: fire HYPERMESS_TRIGGERED. Worker == the player.
        try {
            Map<String, Object> ctx = new HashMap<>();
            ctx.put("fullness", stats.getDiaperFullness());
            ctx.put("threshold", threshold);
            ctx.put("underwearType", stats.getUnderwearType());
            plugin.getIntegrationsBus().fire(player,
                com.storynook.Integrations.events.ActionId.HYPERMESS_TRIGGERED,
                player, ctx);
        } catch (Throwable t) {
            plugin.getLogger().warning("[Hypermess] fire(HYPERMESS_TRIGGERED) failed: " + t);
        }
    }

    /**
     * Release. Called from Changing.applyChange after a successful
     * change. Idempotent — no-op if the player isn't stuck.
     */
    public void unstick(Player player) {
        if (player == null) return;
        if (sag != null) sag.release(player);
        UUID id = player.getUniqueId();
        HypermessSeat seat = seats.remove(id);
        PlayerStats stats = plugin.getPlayerStats(id);
        boolean wasStuck = (seat != null) || (stats != null && stats.getHypermessStuck());

        if (seat != null) {
            try { seat.dispose(); } catch (Throwable ignored) {}
        }
        if (stats != null) {
            stats.setHypermessStuck(false);
        }

        if (wasStuck) {
            try {
                Map<String, Object> ctx = new HashMap<>();
                ctx.put("self", true);
                plugin.getIntegrationsBus().fire(player,
                    com.storynook.Integrations.events.ActionId.HYPERMESS_RESOLVED,
                    player, ctx);
            } catch (Throwable t) {
                plugin.getLogger().warning("[Hypermess] fire(HYPERMESS_RESOLVED) failed: " + t);
            }
        }
    }

    /** In-memory check — safe to call any time. */
    public boolean isStuck(Player player) {
        return player != null && (seats.containsKey(player.getUniqueId()) || (sag != null && sag.isStuck(player)));
    }

    /** Eject every passenger and remove every seat entity. Idempotent. */
    public void shutdown() {
        for (HypermessSeat seat : seats.values()) {
            try { seat.dispose(); } catch (Throwable ignored) {}
        }
        seats.clear();
    }

    // Used by HypermessListener to re-register a pre-built seat on
    // login/respawn/world-change without going through the full tick()
    // flow (which would re-fire HYPERMESS_TRIGGERED).
    void registerExistingSeat(UUID ownerUuid, HypermessSeat seat) {
        seats.put(ownerUuid, seat);
    }

    // Used by HypermessListener.onQuit to drop the in-memory seat without
    // clearing the persistent flag (so re-stick fires on next join).
    void removeSeatOnly(UUID ownerUuid) {
        seats.remove(ownerUuid);
    }

    // Package-private accessor for the listener to look up a seat by owner.
    HypermessSeat getSeat(UUID ownerUuid) {
        return seats.get(ownerUuid);
    }
}
