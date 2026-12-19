package com.storynook.Integrations;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import com.storynook.Plugin;
import com.storynook.Event_Listeners.Hypno;

import mineverse.Aust1n46.chat.api.MineverseChatAPI;
import mineverse.Aust1n46.chat.api.MineverseChatPlayer;
import mineverse.Aust1n46.chat.api.events.VentureChatEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.UUID;

public class VentureChatHook implements Listener {
    private static Plugin plugin;
    public static Map<UUID, String> playerCurrentRoom = new HashMap<>();

    public VentureChatHook(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVentureChat(VentureChatEvent e) {
        // VentureChatEvent fires on an async scheduler thread. Hypno.fireTriggers
        // ultimately routes into HandleAccident which calls getNearbyEntities and
        // other main-thread-only APIs, so the work is bounced to the main thread.
        // The set of players who heard the line is worked out here, on the event's own data.
        if (e == null) return;
        final String message = e.getChat();
        if (message == null) return;
        final Set<UUID> hearers = hearers(e);
        final UUID speaker = e.getMineverseChatPlayer() == null ? null : e.getMineverseChatPlayer().getUUID();
        Bukkit.getScheduler().runTask(plugin, () -> Hypno.fireTriggers(message, hearers, speaker));
    }

    /**
     * Who received the line: VentureChat's own recipient set for the event (it already holds only the
     * players in range who listen to the channel), narrowed once more to players who still list the
     * channel as one they listen to. A player who left the channel is never in the result.
     */
    static Set<UUID> hearers(VentureChatEvent e) {
        Set<UUID> out = new HashSet<>();
        try {
            Set<Player> recipients = e.getRecipients();
            if (recipients == null) return out;
            String channel = e.getChannel() == null ? null : e.getChannel().getName();
            for (Player p : recipients) {
                if (p == null) continue;
                if (channel != null) {
                    MineverseChatPlayer mcp = MineverseChatAPI.getMineverseChatPlayer(p);
                    if (mcp != null && !mcp.isListening(channel)) continue;
                }
                out.add(p.getUniqueId());
            }
        } catch (RuntimeException ex) {
            out.clear();   // when in doubt, nobody heard it
        }
        return out;
    }
}
