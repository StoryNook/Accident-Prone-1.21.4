package com.storynook.PlayerStatsManagement;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.UUID;

/** Which players an autosave round still has to save, one at a time. No Bukkit types. */
public class AutosaveQueue {
    private final ArrayDeque<UUID> pending = new ArrayDeque<>();

    /** Starts a round; false (and nothing changes) if a round is still running or the list is empty. */
    public synchronized boolean start(Collection<UUID> players) {
        if (!pending.isEmpty() || players == null || players.isEmpty()) return false;
        pending.addAll(players);
        return true;
    }

    /** The next player to save, or null when the round is over. */
    public synchronized UUID next() {
        return pending.pollFirst();
    }

    public synchronized boolean isRunning() {
        return !pending.isEmpty();
    }
}
