package com.storynook.furniture.washer;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import com.storynook.items.ItemManager;

/** The washer's items: the one players carry, and the model shown over the barrier. */
public final class WasherItem {

    private WasherItem() {}

    /** The craftable "Washing Machine" item (a FURNACE with custom model data 626014). */
    public static boolean isWasherItem(ItemStack s) {
        if (s == null || s.getType() != Material.FURNACE || !s.hasItemMeta()) return false;
        ItemMeta m = s.getItemMeta();
        return m != null && m.hasCustomModelData() && m.getCustomModelData() == WasherRules.MODEL;
    }

    /** What a broken washer drops: the same item the recipe makes. */
    public static ItemStack dropStack() {
        return ItemManager.Washer();
    }

    /** What the display entity shows: the existing washer model (what the old item frame held). */
    public static ItemStack displayStack() {
        ItemStack s = new ItemStack(Material.FURNACE);
        ItemMeta m = s.getItemMeta();
        m.setCustomModelData(WasherRules.MODEL);
        m.setDisplayName("");
        s.setItemMeta(m);
        return s;
    }
}
