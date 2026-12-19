package com.storynook.Integrations;

import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;

import com.storynook.Plugin;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;

import mineverse.Aust1n46.chat.api.MineverseChatAPI;
import mineverse.Aust1n46.chat.api.MineverseChatPlayer;
import mineverse.Aust1n46.chat.channel.ChatChannel;
import mineverse.Aust1n46.chat.utilities.Format;

/**
 * VentureChat audience routing for Nanny lines — delivers the line to every
 * player listening to the configured local channel within VC's configured
 * channel distance, plus the {@code primary} speaker directly.
 *
 * <p>This lives outside {@code NannyChatEngine} on purpose: that class is a
 * Bukkit {@link org.bukkit.event.Listener}, and Bukkit reflects over every
 * declared method of a listener at registration time. Any method signature or
 * body referencing a {@code mineverse.Aust1n46...} type there would make the
 * whole listener fail to register on servers without VentureChat installed
 * ({@code NoClassDefFoundError: mineverse/Aust1n46/chat/channel/ChatChannel}).
 * Keeping the VentureChat-specific code in this plain, non-listener class means
 * the listener class itself never mentions VentureChat, and this class is only
 * ever instantiated from inside {@code if (plugin.VentureChat)}.
 *
 * <p>The output is formatted to look like a real channel message
 * ({@code [<channel_alias>] <name>: <line>}) using the channel's own color
 * code from {@link ChatChannel#getColor()}, plus a configurable Nanny-name
 * color from {@code Nanny_Chat_VC_Name_Color}. VC itself has no public API
 * for posting as a non-player into a channel — its full
 * format/JSON/broadcast pipeline runs only when a real player chats — so
 * the audience filtering uses VC channel state but the actual send is via
 * spigot {@link BaseComponent} chat (VC's {@link Format#convertPlainTextToJson}
 * does the hex/legacy color rendering).
 */
public final class NannyVentureChatBroadcaster {

    /**
     * VentureChat channel-name → reason string. Tracks which (channel, failure-reason)
     * pairs have already produced a console warning this session, so a misconfigured
     * server doesn't flood the log every time a Nanny tries to speak. Static so the
     * warn-once behaviour survives the per-call instances created by the caller.
     */
    private static final java.util.Set<String> warnedVcChannels =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private final Plugin plugin;

    public NannyVentureChatBroadcaster(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @return the ids of the players the line was delivered to (so the caller skips the
     * direct fallback path and knows who heard it), or {@code null} when the named channel doesn't
     * exist or isn't distance-bounded — both indicate a misconfigured admin,
     * and we'd rather fall back than broadcast server-wide.
     */
    @SuppressWarnings("unused") // 'nanny' is held in the signature for symmetry with directBroadcast and for future per-Nanny channel selection if that restriction is ever lifted.
    public java.util.Set<UUID> broadcast(NannyEntity nanny, NannyData data,
                             String line, Player primary, Location here) {
        String channelName = configString("Nanny_Chat_VC_Channel_Name", "Local");
        ChatChannel channel = ChatChannel.getChannel(channelName);
        if (channel == null) {
            if (warnedVcChannels.add(channelName + ":missing")) {
                plugin.getLogger().warning("[NannyChat] VentureChat channel '" + channelName
                        + "' not found — falling back to direct send. Set Nanny.Chat.VC_Channel_Name "
                        + "in config.yml to a channel that exists in VentureChat's channels.yml. "
                        + "(This warning fires once per session per channel.)");
            }
            return null;
        }
        Boolean hasDist = channel.hasDistance();
        if (hasDist == null || !hasDist) {
            if (warnedVcChannels.add(channelName + ":no_distance")) {
                plugin.getLogger().warning("[NannyChat] VentureChat channel '" + channelName
                        + "' is not distance-bounded — refusing to broadcast Nanny lines server-wide. "
                        + "Configure the channel with a distance value or point VC_Channel_Name at a "
                        + "local channel. (This warning fires once per session per channel.)");
            }
            return null;
        }
        Double distBoxed = channel.getDistance();
        if (distBoxed == null) {
            if (warnedVcChannels.add(channelName + ":null_distance")) {
                plugin.getLogger().warning("[NannyChat] VentureChat channel '" + channelName
                        + "' reports hasDistance=true but getDistance() is null — inconsistent VC "
                        + "state, falling back to direct send. (This warning fires once per session per channel.)");
            }
            return null;
        }
        double dist = distBoxed;
        double d2 = dist * dist;

        String formatted = buildChannelLine(channel, data, line);

        java.util.Set<UUID> alreadySent = new java.util.HashSet<>();
        for (MineverseChatPlayer mcp : MineverseChatAPI.getOnlineMineverseChatPlayers()) {
            if (mcp == null) continue;
            Player p = mcp.getPlayer();
            if (p == null || !p.isOnline()) continue;
            if (!mcp.isListening(channelName)) continue;
            if (p.getWorld() != here.getWorld()) continue;
            if (p.getLocation().distanceSquared(here) > d2) continue;
            sendComponent(p, formatted);
            alreadySent.add(p.getUniqueId());
        }

        // Primary may be tuned to a different channel (they were addressed
        // directly via /msg-style chat, or just listening to global). Send
        // anyway — they're the conversational target.
        if (primary != null && primary.isOnline()
                && !alreadySent.contains(primary.getUniqueId())) {
            sendComponent(primary, formatted);
            alreadySent.add(primary.getUniqueId());
        }
        return alreadySent;
    }

    /**
     * Sends the line, formatted like the named channel, to exactly the players in {@code audience}
     * (the private Nanny chat room). Nobody else receives it.
     *
     * @return the ids that received it, or {@code null} when the channel does not exist
     */
    public java.util.Set<UUID> broadcastToAudience(String channelName, NannyData data, String line,
                                                   java.util.Collection<UUID> audience) {
        ChatChannel channel = channelName == null ? null : ChatChannel.getChannel(channelName);
        if (channel == null || audience == null) return null;
        String formatted = buildChannelLine(channel, data, line);
        java.util.Set<UUID> sent = new java.util.HashSet<>();
        for (UUID id : audience) {
            Player p = org.bukkit.Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            sendComponent(p, formatted);
            sent.add(id);
        }
        return sent;
    }

    /**
     * Sends the line, formatted like the named channel, to every player listening to it (a channel without
     * a distance, such as Global) plus {@code primary}.
     *
     * @return the ids that received it, or {@code null} when the channel does not exist
     */
    public java.util.Set<UUID> broadcastToListeners(String channelName, NannyData data, String line,
                                                     Player primary) {
        ChatChannel channel = channelName == null ? null : ChatChannel.getChannel(channelName);
        if (channel == null) return null;
        String formatted = buildChannelLine(channel, data, line);
        java.util.Set<UUID> sent = new java.util.HashSet<>();
        for (MineverseChatPlayer mcp : MineverseChatAPI.getOnlineMineverseChatPlayers()) {
            if (mcp == null) continue;
            Player p = mcp.getPlayer();
            if (p == null || !p.isOnline()) continue;
            if (!mcp.isListening(channel.getName())) continue;
            sendComponent(p, formatted);
            sent.add(p.getUniqueId());
        }
        if (primary != null && primary.isOnline() && !sent.contains(primary.getUniqueId())) {
            sendComponent(primary, formatted);
            sent.add(primary.getUniqueId());
        }
        return sent;
    }

    /**
     * Builds the channel-formatted Nanny line: {@code [<channel_alias>] <nanny>: <line>}
     * with the channel's color leading the prefix, the configured name color
     * leading the Nanny's name, and a reset before the message body. Returned
     * string still contains {@code &}-prefixed color codes — call
     * {@link #sendComponent} to convert + send.
     */
    private String buildChannelLine(ChatChannel channel, NannyData data, String line) {
        String chColor = channel.getColor() == null ? "" : channel.getColor();
        String chLabel = channel.getAlias();
        if (chLabel == null || chLabel.isEmpty()) chLabel = channel.getName();
        if (chLabel == null) chLabel = "";
        String nameColor = configString("Nanny_Chat_VC_Name_Color", "&d");
        String nannyName = data.getName() == null ? "Nanny" : data.getName();
        return chColor + "[" + chLabel + "] " + nameColor + nannyName + "&r: " + line;
    }

    /**
     * Renders {@code raw} (which may contain legacy {@code &}-codes and hex
     * {@code &#RRGGBB} codes) and delivers it to {@code recipient} as a spigot
     * {@link BaseComponent} message. VC's {@link Format#FormatStringAll}
     * converts both legacy {@code &} codes and hex {@code &#RRGGBB} codes to
     * Bukkit's {@code §}-prefixed format, which Spigot's
     * {@link TextComponent#fromLegacyText(String)} then parses into components.
     */
    private void sendComponent(Player recipient, String raw) {
        String processed = Format.FormatStringAll(raw);
        try {
            BaseComponent[] components = TextComponent.fromLegacyText(processed);
            recipient.spigot().sendMessage(components);
        } catch (Throwable t) {
            recipient.sendMessage(processed);
        }
    }

    private int configInt(String key, int def) {
        Object o = plugin.getGlobalConfig().get(key);
        if (o instanceof Number) return ((Number) o).intValue();
        return def;
    }

    private String configString(String key, String def) {
        Object o = plugin.getGlobalConfig().get(key);
        return (o instanceof String) ? (String) o : def;
    }
}