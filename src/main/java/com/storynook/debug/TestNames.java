package com.storynook.debug;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Testing aid: resolves a player name for the {@link TestEvents} log without
 * ever throwing. A UUID that is not (yet) known to the server logs as its raw
 * UUID string; a null id logs as {@code -}.
 */
public final class TestNames {

    private TestNames() {}

    /**
     * @param id the player's UUID (may be null)
     * @return the offline player's name, the UUID string, or {@code -} when null
     */
    public static String of(UUID id) {
        if (id == null) {
            return "-";
        }
        try {
            String name = Bukkit.getOfflinePlayer(id).getName();
            if (name != null) {
                return name;
            }
        } catch (Throwable ignored) {
            // Fall through to the raw UUID.
        }
        return id.toString();
    }

    /**
     * @param p the player (may be null)
     * @return the player's name, or {@code -} when null
     */
    public static String of(Player p) {
        if (p == null) {
            return "-";
        }
        return p.getName();
    }
}