package com.storynook.debug;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import com.storynook.Plugin;

/**
 * Skins on an offline-mode server (a test server): such a server gives everyone the default skin.
 * When the plugin folder holds a {@code skins.yml} with an entry for the joining player's name
 * (a signed texture: {@code value} and {@code signature}), that skin is put on them. Does nothing
 * on an online-mode server, without the file, or on a server that is not Paper.
 */
public final class OfflineSkins implements Listener {

    private final Plugin plugin;

    public OfflineSkins(Plugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (Bukkit.getOnlineMode()) return;
        File file = new File(plugin.getDataFolder(), "skins.yml");
        if (!file.isFile()) return;
        Player player = event.getPlayer();
        try {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
            String value = yml.getString(player.getName() + ".value");
            String signature = yml.getString(player.getName() + ".signature");
            if (value == null || value.isEmpty() || signature == null || signature.isEmpty()) return;
            Bukkit.getScheduler().runTaskLater(plugin, () -> apply(player, value, signature), 10L);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[OfflineSkins] could not read skins.yml: " + e.getMessage());
        }
    }

    /**
     * A named skin from {@code skins.yml} as {value, signature}, or null when there is no such
     * entry. A Nanny whose skin setting is one of these names wears it (on any server).
     */
    public static String[] named(Plugin plugin, String name) {
        if (plugin == null || name == null || name.isEmpty()) return null;
        File file = new File(plugin.getDataFolder(), "skins.yml");
        if (!file.isFile()) return null;
        try {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
            String value = yml.getString(name + ".value");
            String signature = yml.getString(name + ".signature");
            if (value == null || value.isEmpty() || signature == null || signature.isEmpty()) return null;
            return new String[] {value, signature};
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Paper only, reached by name so the plugin still builds against the plain API. */
    private void apply(Player player, String value, String signature) {
        if (!player.isOnline()) return;
        try {
            Object profile = player.getClass().getMethod("getPlayerProfile").invoke(player);
            Class<?> propertyClass = Class.forName("com.destroystokyo.paper.profile.ProfileProperty");
            Constructor<?> make = propertyClass.getConstructor(String.class, String.class, String.class);
            Object property = make.newInstance("textures", value, signature);
            Class<?> profileClass = Class.forName("com.destroystokyo.paper.profile.PlayerProfile");
            profileClass.getMethod("setProperty", propertyClass).invoke(profile, property);
            Method set = player.getClass().getMethod("setPlayerProfile", profileClass);
            set.invoke(player, profile);
            plugin.getLogger().info("[OfflineSkins] skin set for " + player.getName());
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().info("[OfflineSkins] skins are not available on this server ("
                    + e.getClass().getSimpleName() + ")");
        }
    }
}
