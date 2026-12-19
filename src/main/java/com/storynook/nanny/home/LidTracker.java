package com.storynook.nanny.home;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bookkeeping for the chest lids she opens: which containers are open and when each should close.
 * Pure (no Bukkit), so the rules are unit-tested; {@link ChestLids} does the Bukkit calls.
 *
 * <p>Touching an open container again only pushes its closing time further out, so a lid is never
 * closed under her while she is still at it, and every lid that was opened is returned by
 * {@link #due} or {@link #drain} exactly once, so none is ever left open.
 */
public final class LidTracker {

    private final Map<String, Long> closeAt = new HashMap<>();

    /**
     * She is at this container now. Returns true when the lid was shut and must be opened now;
     * false when it is already open (it then stays open until {@code now + holdMs} at least).
     */
    public synchronized boolean touch(String key, long now, long holdMs) {
        long until = now + Math.max(0L, holdMs);
        Long old = closeAt.get(key);
        closeAt.put(key, old == null ? until : Math.max(old, until));
        return old == null;
    }

    /** The lids whose time is up (removed from the open set, sorted for a stable order). */
    public synchronized List<String> due(long now) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : closeAt.entrySet()) {
            if (e.getValue() <= now) out.add(e.getKey());
        }
        Collections.sort(out);
        for (String k : out) closeAt.remove(k);
        return out;
    }

    /** Every open lid, whatever its time (removed from the open set): for shutdown, reload and despawn. */
    public synchronized List<String> drain() {
        List<String> out = new ArrayList<>(closeAt.keySet());
        Collections.sort(out);
        closeAt.clear();
        return out;
    }

    /** Forget one lid (it was closed by hand, or its container is gone). */
    public synchronized void forget(String key) {
        closeAt.remove(key);
    }

    public synchronized boolean isOpen(String key) {
        return closeAt.containsKey(key);
    }

    public synchronized int size() {
        return closeAt.size();
    }
}
