package com.storynook.Integrations;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import com.storynook.Plugin;
import com.storynook.nanny.NannyRoom;

import mineverse.Aust1n46.chat.api.events.VentureChatEvent;

/**
 * Keeps a line said in the Nanny chat room inside that Nanny's room.
 *
 * <p>How it works (checked against VentureChat 3.7.1's {@code ChatListener}): VentureChat builds the
 * recipient set, wraps it in a {@link VentureChatEvent}, calls the event, and only <em>afterwards</em>
 * delivers the line to whoever is still in {@link VentureChatEvent#getRecipients()} (the same live,
 * mutable set; VentureChat itself removes players from it for permissions, range, ignores and muted
 * channels). So a handler that runs before VentureChat's own delivery (here HIGHEST) and removes players
 * from that set decides who receives the line. The Hypno and Nanny listeners run at MONITOR, after this,
 * so they see the narrowed set.
 *
 * <p>The event fires on an asynchronous thread. The Nanny data is main-thread data, so the narrowing runs
 * on the main thread and this thread waits for it (bounded). If anything goes wrong the line is held back
 * from everyone but the speaker: it must never leak to the wrong people.
 *
 * <p>Registered only when VentureChat is present.
 */
public final class NannyVentureChatRoomFilter implements Listener {

    private static final long WAIT_MS = 2000L;

    private final Plugin plugin;

    public NannyVentureChatRoomFilter(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVentureChat(VentureChatEvent e) {
        if (e == null || e.getChannel() == null || e.getMineverseChatPlayer() == null) return;
        NannyRoom room = plugin.getNannyRoom();
        if (room == null || !room.isRoomChannel(e.getChannel().getName()) || !room.isAvailable()) return;
        final Player speaker = e.getMineverseChatPlayer().getPlayer();
        Set<Player> recipients = e.getRecipients();
        if (recipients == null) return;
        if (speaker == null) {
            recipients.clear();
            return;
        }
        final List<Player> snapshot = new ArrayList<>(recipients);
        Set<UUID> keep = null;
        try {
            if (Bukkit.isPrimaryThread()) {
                keep = narrowOnMain(room, speaker, snapshot);
            } else {
                keep = Bukkit.getScheduler().callSyncMethod(plugin,
                        () -> narrowOnMain(room, speaker, snapshot)).get(WAIT_MS, TimeUnit.MILLISECONDS);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[NannyChat] Could not work out who is in the Nanny room ("
                    + t.getClass().getSimpleName() + "); the line was held back.");
        }
        final Set<UUID> allowed = keep;
        // Fail closed: when unsure, nobody (not even the speaker) receives it.
        recipients.removeIf(p -> allowed == null || p == null || !allowed.contains(p.getUniqueId()));
    }

    private Set<UUID> narrowOnMain(NannyRoom room, Player speaker, List<Player> recipients) {
        Set<UUID> keep = room.narrow(speaker, recipients);
        if (room.roomNannyOf(speaker.getUniqueId()) == null) {
            speaker.sendMessage(ChatColor.LIGHT_PURPLE + "You have no Nanny to talk to here.");
        }
        return keep;
    }
}
