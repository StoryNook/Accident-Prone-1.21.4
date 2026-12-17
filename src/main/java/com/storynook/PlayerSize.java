package com.storynook;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * The size a player chose for themselves in the Settings menu, applied with the game's own scale
 * attribute (so the hitbox, eye height and reach change with it, as the game defines).
 */
public final class PlayerSize implements Listener {

    public static final double MIN = 0.1;
    public static final double MAX = 2.0;
    private static final double[] DEFAULT_CHOICES = {0.25, 0.5, 0.75, 1.0, 1.25};

    private final Plugin plugin;

    public PlayerSize(Plugin plugin) { this.plugin = plugin; }

    /** Whether the server lets players pick a size (Settings_Menu.Player_Size). */
    public static boolean allowed(Plugin plugin) {
        return plugin != null && plugin.getConfig().getBoolean("Settings_Menu.Player_Size", true);
    }

    /** The sizes on offer (Settings_Menu.Player_Sizes), smallest first; never empty. */
    public static List<Double> choices(Plugin plugin) {
        List<Double> raw = plugin == null ? null : plugin.getConfig().getDoubleList("Settings_Menu.Player_Sizes");
        return clean(raw);
    }

    /** Sorted, within the limits and without repeats; the defaults when nothing usable is given. */
    public static List<Double> clean(List<Double> raw) {
        List<Double> out = new ArrayList<>();
        if (raw != null) {
            for (Double d : raw) {
                if (d == null || d.isNaN() || d < MIN || d > MAX) continue;
                double v = Math.round(d * 100.0) / 100.0;
                if (!out.contains(v)) out.add(v);
            }
        }
        if (out.isEmpty()) for (double d : DEFAULT_CHOICES) out.add(d);
        java.util.Collections.sort(out);
        return out;
    }

    /** The next (or previous) size after the current one, going round at the ends. */
    public static double next(List<Double> choices, double current, boolean forward) {
        if (choices == null || choices.isEmpty()) return 1.0;
        int at = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < choices.size(); i++) {
            double d = Math.abs(choices.get(i) - current);
            if (d < best) { best = d; at = i; }
        }
        int n = choices.size();
        return choices.get(((at + (forward ? 1 : -1)) % n + n) % n);
    }

    /** "0.75x" */
    public static String label(double size) {
        String s = String.valueOf(Math.round(size * 100.0) / 100.0);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s + "x";
    }

    /** The player's size as the game has it now (1.0 when the game has no such attribute). */
    public static double of(Player player) {
        try {
            AttributeInstance a = player == null ? null : player.getAttribute(Attribute.SCALE);
            return a == null ? 1.0 : a.getValue();
        } catch (RuntimeException | LinkageError e) {
            return 1.0;
        }
    }

    public static void apply(Player player, double size) {
        try {
            AttributeInstance a = player == null ? null : player.getAttribute(Attribute.SCALE);
            if (a != null) a.setBaseValue(Math.max(MIN, Math.min(MAX, size)));
        } catch (RuntimeException | LinkageError e) {
            // a server without the attribute simply keeps everyone at normal size
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
            if (stats == null) return;
            double wanted = allowed(plugin) ? stats.getPlayerSize() : 1.0;
            // Only touch the attribute when this plugin has something to say: a size chosen here,
            // or one left over from here after the server switched the setting off.
            if (Math.abs(wanted - 1.0) > 0.001 || Math.abs(stats.getPlayerSize() - 1.0) > 0.001) apply(player, wanted);
        }, 30L);
    }
}
