package com.storynook.nanny;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.bukkit.entity.Player;

/**
 * What the Nanny chat room needs from the chat plugin, without naming any VentureChat type, so shared
 * classes (the chat engine, the menus) can hold it. The only implementation is
 * {@code Integrations.NannyVentureChatRoom}, created when VentureChat is installed.
 *
 * <p>All methods are called on the main thread.
 */
public interface NannyRoomBridge {

    /** The chat plugin has a channel with this name. */
    boolean channelExists(String channel);

    /** The channel is limited by distance (members far apart would not hear each other). */
    boolean channelIsDistanceBound(String channel);

    /** The player's current (speaking) channel is this one. */
    boolean isInChannel(UUID player, String channel);

    /** The player listens to this channel. */
    boolean isListening(UUID player, String channel);

    /**
     * Makes this channel the player's current channel (and listens to it).
     * @return false when the chat plugin refused (for example no permission)
     */
    boolean join(Player player, String channel);

    /** Takes the player out of the channel and back to the channel they used before (or the default one). */
    void leave(Player player, String channel);

    /**
     * Sends the Nanny's line, formatted like the channel, to exactly these players.
     * @return the ids that received it
     */
    Set<UUID> sendToRoom(String channel, NannyData data, String line, Collection<UUID> audience);

    /**
     * Sends the Nanny's line, formatted like the channel, to everyone listening to it, plus {@code primary}.
     * @return the ids that received it
     */
    Set<UUID> sendToChannel(String channel, NannyData data, String line, Player primary);
}
