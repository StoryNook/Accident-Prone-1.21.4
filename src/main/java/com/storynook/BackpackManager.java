package com.storynook;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Lazy per-player backpack persistence. Each player gets one inventory
 * stored at &lt;dataFolder&gt;/backpacks/&lt;uuid&gt;.yml. Tier downgrade does not
 * delete data; out-of-bounds rows stay on disk and re-surface if the
 * player re-gains the tier.
 */
public final class BackpackManager {

    private final Plugin plugin;
    private final File dir;
    private final Map<UUID, Inventory> cache = new HashMap<>();

    public BackpackManager(Plugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "backpacks");
        if (!dir.exists()) dir.mkdirs();
    }

    /** Highest tier (1..MAX_ROWS) the player holds, or 0 if none. */
    public int tierFor(Player p) {
        int max = (int) plugin.getGlobalConfig().getOrDefault("Backpack_Max_Rows", 6);
        int held = 0;
        for (int i = 1; i <= 6; i++) {
            if (p.hasPermission("accidentprone.perk.backpack.t" + i)) held = i;
        }
        return Math.min(held, max);
    }

    /** Open the player's backpack; returns null and messages player if no tier. */
    public Inventory openFor(Player p) {
        int tier = tierFor(p);
        if (tier <= 0) {
            p.sendMessage(net.md_5.bungee.api.ChatColor.RED + "You don't have a backpack.");
            return null;
        }
        int slots = tier * 9;
        Inventory persisted = loadFromDisk(p.getUniqueId());
        BackpackHolder holder = new BackpackHolder(p.getUniqueId());
        Inventory view = Bukkit.createInventory(holder, slots, "Backpack");
        holder.setInventory(view);
        if (persisted != null) {
            for (int i = 0; i < slots && i < persisted.getSize(); i++) {
                view.setItem(i, persisted.getItem(i));
            }
        }
        cache.put(p.getUniqueId(), view);
        p.openInventory(view);
        return view;
    }

    /** Called on InventoryCloseEvent. */
    public void saveOnClose(UUID owner, Inventory view) {
        Inventory disk = loadFromDisk(owner);
        int maxSize = 54;
        Inventory merged = Bukkit.createInventory(null, maxSize);
        if (disk != null) {
            for (int i = 0; i < disk.getSize() && i < maxSize; i++) {
                merged.setItem(i, disk.getItem(i));
            }
        }
        for (int i = 0; i < view.getSize() && i < maxSize; i++) {
            merged.setItem(i, view.getItem(i));
        }
        saveToDisk(owner, merged);
        cache.remove(owner);
    }

    /** Forced save on quit / shutdown. */
    public void flush(UUID owner) {
        Inventory view = cache.remove(owner);
        if (view != null) saveOnClose(owner, view);
    }

    public void flushAll() {
        for (UUID u : new java.util.HashSet<>(cache.keySet())) flush(u);
    }

    private Inventory loadFromDisk(UUID owner) {
        File f = new File(dir, owner + ".yml");
        if (!f.exists()) return null;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        Inventory inv = Bukkit.createInventory(null, 54);
        for (int i = 0; i < 54; i++) {
            ItemStack stack = y.getItemStack("slot." + i);
            if (stack != null) inv.setItem(i, stack);
        }
        return inv;
    }

    private void saveToDisk(UUID owner, Inventory inv) {
        File f = new File(dir, owner + ".yml");
        YamlConfiguration y = new YamlConfiguration();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack != null) y.set("slot." + i, stack);
        }
        try { y.save(f); }
        catch (IOException e) {
            plugin.getLogger().warning("Backpack save failed for " + owner + ": " + e.getMessage());
        }
    }
}
