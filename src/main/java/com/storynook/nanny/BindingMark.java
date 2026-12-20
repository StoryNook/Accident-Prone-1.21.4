package com.storynook.nanny;

import java.util.UUID;

import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.Plugin;

/**
 * The mark that makes a worn diaper "her binding leggings". Every worn diaper item carries the vanilla Curse
 * of Binding (so it cannot be dragged out of the slot), which says nothing about her order; this mark (a
 * persistent-data entry holding the Nanny's id, plus a lore line the little can read) does.
 * The item is rebuilt from the player's stats at every change, so whoever changes the little must carry the
 * mark over (ChangeTask does) or the check-up puts it back.
 */
public final class BindingMark {

    private BindingMark() {}

    static final String KEY = "nanny_binding";

    private static NamespacedKey key(Plugin plugin) { return new NamespacedKey(plugin, KEY); }

    /** True when this item carries a Nanny's binding mark. */
    public static boolean isMarked(Plugin plugin, ItemStack item) {
        if (plugin == null || item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(key(plugin), PersistentDataType.STRING);
    }

    /** The Nanny whose mark the item carries, or null. */
    public static UUID markedBy(Plugin plugin, ItemStack item) {
        if (!isMarked(plugin, item)) return null;
        try {
            return UUID.fromString(item.getItemMeta().getPersistentDataContainer().get(key(plugin), PersistentDataType.STRING));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Marks the item in place (returns it). */
    public static ItemStack mark(Plugin plugin, ItemStack item, UUID nanny, String nannyName) {
        if (plugin == null || item == null || nanny == null) return item;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        meta.getPersistentDataContainer().set(key(plugin), PersistentDataType.STRING, nanny.toString());
        meta.setLore(java.util.Collections.singletonList(ChatColor.DARK_RED + "Locked on by "
                + (nannyName == null || nannyName.isBlank() ? "your Nanny" : nannyName)));
        item.setItemMeta(meta);
        return item;
    }

    /** Copies the mark (and its lore line) from one item onto another, when the first carries it (returns the second). */
    public static ItemStack carry(Plugin plugin, ItemStack from, ItemStack to) {
        if (to == null || !isMarked(plugin, from)) return to;
        ItemMeta old = from.getItemMeta();
        ItemMeta meta = to.getItemMeta();
        if (meta == null) return to;
        meta.getPersistentDataContainer().set(key(plugin), PersistentDataType.STRING,
                old.getPersistentDataContainer().get(key(plugin), PersistentDataType.STRING));
        meta.setLore(old.getLore());
        to.setItemMeta(meta);
        return to;
    }

    /** Takes the mark (and its lore line) off the item in place (returns it). */
    public static ItemStack unmark(Plugin plugin, ItemStack item) {
        if (!isMarked(plugin, item)) return item;
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().remove(key(plugin));
        meta.setLore(null);
        item.setItemMeta(meta);
        return item;
    }
}
