package com.storynook;

import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.PlayerStatsManagement.SavePlayerStats;

/**
 * Single source of truth for "can this player equip this design today?".
 * Reads {@code design_availability.yml} from the plugin data folder. Pure
 * decision logic lives in {@link #canEquipBy} for testability; the
 * Player-facing {@link #canEquip} adds permission lookups.
 */
public final class DesignGate {

    private DesignGate() {}

    public static boolean canEquip(Plugin plugin, Player player, String giveKey) {
        if (giveKey == null || giveKey.isEmpty() || "default".equalsIgnoreCase(giveKey)) {
            return true;
        }
        Object enabled = plugin.getGlobalConfig().getOrDefault("Design_Gating_Enabled", true);
        if (!(enabled instanceof Boolean && (Boolean) enabled)) {
            return true;
        }
        // Per-design override -- granted node bypasses all gates.
        String overrideNode = "accidentprone.perk.design." + giveKey;
        if (player.hasPermission(overrideNode)) return true;

        ConfigurationSection entry = readEntry(plugin, giveKey);
        if (entry == null) return true; // ungated

        boolean supporterOnly = entry.getBoolean("supporter_only", false);
        String supporterPerk = entry.getString("supporter_perk",
                "accidentprone.perk.design.supporter");
        LocalDate release = parseDate(entry.getString("release_date", null));
        LocalDate today = LocalDate.now();

        return canEquipBy(supporterOnly, release, today,
                player.hasPermission(supporterPerk),
                player.hasPermission("accidentprone.perk.design.earlyaccess"));
    }

    /** Pure-logic gate used by {@link #canEquip} and tests. */
    public static boolean canEquipBy(boolean supporterOnly,
                                     LocalDate release,
                                     LocalDate today,
                                     boolean hasSupporterPerm,
                                     boolean hasEarlyAccessPerm) {
        if (supporterOnly) return hasSupporterPerm;
        if (release != null && today.isBefore(release)) return hasEarlyAccessPerm;
        return true;
    }

    /**
     * Resolve at equip time. Returns the original designId if allowed,
     * else 0 (and sends a chat hint).
     */
    public static int resolveDesignOnEquip(Plugin plugin, Player player,
                                            int category, int requestedDesignId,
                                            String giveKey) {
        if (canEquip(plugin, player, giveKey)) return requestedDesignId;
        // Pick a hint based on which gate blocked.
        ConfigurationSection entry = readEntry(plugin, giveKey);
        if (entry != null) {
            if (entry.getBoolean("supporter_only", false)) {
                player.sendMessage(plugin.getMessageOrDefault(
                        "Design_Gated_Supporter",
                        "&7That design is supporters-only. Equipped as default for now."));
            } else {
                String date = entry.getString("release_date", "soon");
                String tpl = plugin.getMessageOrDefault(
                        "Design_Gated_Early_Access",
                        "&7That design releases on &e{date}&7. Equipped as default for now.");
                player.sendMessage(tpl.replace("{date}", date));
            }
        }
        return 0;
    }

    /**
     * Re-validate the persisted UnderwearDesign on login. If the player no
     * longer qualifies, silently downgrade to 0 and persist.
     */
    public static void revalidate(Plugin plugin, PlayerStats stats, Player player) {
        int designId = stats.getUnderwearDesign();
        if (designId == 0) return;
        int category = stats.getUnderwearType();
        String giveKey = lookupGiveKey(category, designId);
        if (giveKey == null) return;
        if (!canEquip(plugin, player, giveKey)) {
            stats.applyUnderwear(category, 0);
            SavePlayerStats.savePlayerStats(player);
        }
    }

    private static String lookupGiveKey(int category, int designId) {
        for (DesignRegistry.DesignDef def : DesignRegistry.getDesignsForCategory(category)) {
            if (def.designId == designId) return def.giveKey;
        }
        return null;
    }

    private static ConfigurationSection readEntry(Plugin plugin, String giveKey) {
        File f = new File(plugin.getDataFolder(), "design_availability.yml");
        if (!f.exists()) return null;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        ConfigurationSection designs = y.getConfigurationSection("designs");
        if (designs == null) return null;
        return designs.getConfigurationSection(giveKey);
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isEmpty()) return null;
        try { return LocalDate.parse(s); }
        catch (DateTimeParseException e) { return null; }
    }
}
