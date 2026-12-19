package com.storynook.furniture.washer;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;

import com.storynook.items.CustomItemCheck;

/**
 * What a wash makes: soiled pants (models 626016-626018) come out as clean pants (626015), soiled
 * undies (626019-626021) as clean undies (626002), anything else valid comes out unchanged. This is the
 * same rule as the old furnace washer's smelt handler ({@code Event_Listeners.washer}); keep the two in
 * step. One difference on purpose: the result is always ONE item (the old code copied the whole source stack).
 */
public final class WasherResults {

    private WasherResults() {}

    /** The washed item for {@code source} (one item), or null when it cannot be washed. */
    public static ItemStack washed(ItemStack source) {
        if (!CustomItemCheck.isValidSmeltingItem(source)) return null;
        ItemStack result = source.clone();
        result.setAmount(1);
        ItemMeta meta = result.getItemMeta();
        if (meta != null) {
            int cmd = meta.hasCustomModelData() ? meta.getCustomModelData() : 0;
            if (cmd == 626016 || cmd == 626017 || cmd == 626018) {
                meta.setCustomModelData(626015);
                EquippableComponent pantsEquip = meta.getEquippable();
                pantsEquip.setSlot(EquipmentSlot.LEGS);
                pantsEquip.setModel(NamespacedKey.minecraft("pants"));
                meta.setEquippable(pantsEquip);
                meta.setLore(null);
            } else if (cmd == 626019 || cmd == 626020 || cmd == 626021) {
                meta.setCustomModelData(626002);
                EquippableComponent undiesEquip = meta.getEquippable();
                undiesEquip.setSlot(EquipmentSlot.LEGS);
                undiesEquip.setModel(NamespacedKey.minecraft("undies"));
                meta.setEquippable(undiesEquip);
                meta.setDisplayName("Underwear");
                meta.setLore(null);
            }
            result.setItemMeta(meta);
        }
        return result;
    }
}
