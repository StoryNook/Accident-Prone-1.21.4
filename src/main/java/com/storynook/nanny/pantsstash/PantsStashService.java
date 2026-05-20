package com.storynook.nanny.pantsstash;

import com.storynook.nanny.NannyData;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Session-only per-ward leggings stash service. The Nanny calls
 * {@link #stash(Player, NannyData, StashedPants.Reason)} just before seating a ward
 * on a toilet whose leggings would otherwise block. After the carry's rise step,
 * {@code restore(...)} (added in a later task) decides what goes back on.
 *
 * <p>One entry per ward at a time. Concurrent carries to the same ward refuse
 * cleanly via {@link #has(UUID)}.
 */
public final class PantsStashService {

    private final Map<UUID, StashedPants> stashes = new ConcurrentHashMap<>();

    public boolean has(UUID wardId) {
        return wardId != null && stashes.containsKey(wardId);
    }

    /**
     * Stash the ward's current leggings (if any). Returns false if the ward
     * already has a stash (do not double-stash; the second carry should bail).
     * Removes the leggings from the ward via {@code setLeggings(null)} on success.
     */
    public boolean stash(Player ward, NannyData nanny, StashedPants.Reason reason) {
        if (ward == null || nanny == null || reason == null) return false;
        if (stashes.containsKey(ward.getUniqueId())) return false;
        ItemStack current = ward.getInventory().getLeggings();
        // Allow stash even when leggings == null — needed by mercy break where
        // the binding diaper might already be missing for some reason.
        StashedPants entry = new StashedPants(
                current == null ? null : current.clone(),
                nanny.getNannyUUID(),
                reason,
                System.currentTimeMillis());
        stashes.put(ward.getUniqueId(), entry);
        ward.getInventory().setLeggings(null);
        return true;
    }

    /** Peek at the current stash for tests/diagnostics. Null if none. */
    public StashedPants peek(UUID wardId) {
        return wardId == null ? null : stashes.get(wardId);
    }

    /**
     * Drop the stash without applying it — used by cleanup paths where we
     * can't safely restore (ward offline, Nanny invalid, server shutdown).
     */
    public void clearWithoutRestore(UUID wardId) {
        if (wardId != null) stashes.remove(wardId);
    }
}
