package com.storynook.Integrations;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyRoomBridge;

import mineverse.Aust1n46.chat.api.MineverseChatAPI;
import mineverse.Aust1n46.chat.api.MineverseChatPlayer;
import mineverse.Aust1n46.chat.api.events.ChannelJoinEvent;
import mineverse.Aust1n46.chat.channel.ChatChannel;

/**
 * VentureChat side of the private Nanny chat room. Created only when VentureChat is installed
 * (see {@code Plugin.onEnable}); shared classes only ever see {@link NannyRoomBridge}.
 *
 * <p>Joining goes through VentureChat's own {@link ChannelJoinEvent}, exactly like its
 * {@code /channel} command does: VentureChat's own listener then checks the channel permission, starts
 * listening and makes it the player's current channel.
 */
public final class NannyVentureChatRoom implements NannyRoomBridge {

    private final Plugin plugin;
    private final NannyVentureChatBroadcaster broadcaster;
    /** player -> the channel they spoke in before joining the room (so leaving can put them back). */
    private final Map<UUID, String> previousChannel = new HashMap<>();

    public NannyVentureChatRoom(Plugin plugin) {
        this.plugin = plugin;
        this.broadcaster = new NannyVentureChatBroadcaster(plugin);
    }

    @Override
    public boolean channelExists(String channel) {
        return channel != null && ChatChannel.getChannel(channel) != null;
    }

    @Override
    public boolean channelIsDistanceBound(String channel) {
        ChatChannel c = channel == null ? null : ChatChannel.getChannel(channel);
        return c != null && Boolean.TRUE.equals(c.hasDistance());
    }

    @Override
    public boolean isInChannel(UUID player, String channel) {
        MineverseChatPlayer mcp = player == null ? null : MineverseChatAPI.getMineverseChatPlayer(player);
        if (mcp == null || mcp.getCurrentChannel() == null) return false;
        return mcp.getCurrentChannel().getName().equalsIgnoreCase(channel);
    }

    @Override
    public boolean isListening(UUID player, String channel) {
        MineverseChatPlayer mcp = player == null ? null : MineverseChatAPI.getMineverseChatPlayer(player);
        ChatChannel c = channel == null ? null : ChatChannel.getChannel(channel);
        return mcp != null && c != null && mcp.isListening(c.getName());
    }

    @Override
    public boolean join(Player player, String channel) {
        ChatChannel c = channel == null ? null : ChatChannel.getChannel(channel);
        MineverseChatPlayer mcp = player == null ? null : MineverseChatAPI.getOnlineMineverseChatPlayer(player);
        if (c == null || mcp == null) return false;
        if (mcp.getCurrentChannel() != null && !mcp.getCurrentChannel().getName().equalsIgnoreCase(c.getName())) {
            previousChannel.put(player.getUniqueId(), mcp.getCurrentChannel().getName());
        }
        ChannelJoinEvent ev = new ChannelJoinEvent(player, c,
                ChatColor.LIGHT_PURPLE + "You are in your Nanny's private chat room. Only she and her other littles hear you.");
        plugin.getServer().getPluginManager().callEvent(ev);
        boolean ok = !ev.isCancelled() && mcp.getCurrentChannel() != null
                && mcp.getCurrentChannel().getName().equalsIgnoreCase(c.getName())
                && mcp.isListening(c.getName());
        if (!ok) previousChannel.remove(player.getUniqueId());
        return ok;
    }

    @Override
    public void leave(Player player, String channel) {
        ChatChannel c = channel == null ? null : ChatChannel.getChannel(channel);
        MineverseChatPlayer mcp = player == null ? null : MineverseChatAPI.getOnlineMineverseChatPlayer(player);
        if (c == null || mcp == null) return;
        String prevName = previousChannel.remove(player.getUniqueId());
        boolean wasCurrent = mcp.getCurrentChannel() != null
                && mcp.getCurrentChannel().getName().equalsIgnoreCase(c.getName());
        if (wasCurrent) {
            ChatChannel back = prevName == null ? null : ChatChannel.getChannel(prevName);
            if (back == null) back = ChatChannel.getDefaultChannel();
            if (back != null) {
                mcp.addListening(back.getName());
                mcp.setCurrentChannel(back);
            }
        }
        mcp.removeListening(c.getName());
        mcp.setModified(true);
    }

    @Override
    public Set<UUID> sendToRoom(String channel, NannyData data, String line, Collection<UUID> audience) {
        Set<UUID> sent = broadcaster.broadcastToAudience(channel, data, line, audience);
        return sent == null ? Collections.<UUID>emptySet() : sent;
    }

    @Override
    public Set<UUID> sendToChannel(String channel, NannyData data, String line, Player primary) {
        return broadcaster.broadcastToListeners(channel, data, line, primary);
    }
}
