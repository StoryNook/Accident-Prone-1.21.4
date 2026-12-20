package com.storynook.Event_Listeners;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.DiureticMath;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * The diuretic, the bladder's counterpart of {@link Laxative}: a Diuretic item (glowstone dust, model 626013) is
 * crafted into food or brewed into a potion, and whoever eats or drinks it fills their bladder faster for a while
 * ({@link DiureticMath}, UpdateStats). The food or potion carries the {@code diuretic_effect} tag, the same
 * {@code crafted_by} tag and lore as a laxative one (the crafter sees what it is, everybody else does not).
 */
public class Diuretic implements Listener {
    public static final int MODEL_DATA = 626013;
    public static final String TAG = "diuretic_effect";
    private static final String LAX_TAG = "laxative_effect";
    private static final String CRAFTED_BY = "crafted_by";

    private final Plugin plugin;

    public Diuretic(Plugin plugin) {
        this.plugin = plugin;
    }

    /** The one dose path: eaten or drunk, fed by a caregiver, or given by a Nanny. */
    public static void applyDose(Plugin plugin, Player player, int durationBoost) {
        PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
        if (stats == null || !isEnabled(plugin)) return;
        if (stats.getDurEffectDelay() == 0 && stats.getDurEffectDuration() == 0) {
            stats.setDurEffectDelay(DiureticMath.delayUnits(Math.random()));
        }
        stats.increaseDurEffectDuration(durationBoost);
    }

    /** Diuretic.Enabled (the wetting side has no per-player switch to respect). */
    public static boolean isEnabled(Plugin plugin) {
        return !Boolean.FALSE.equals(plugin.getGlobalConfig().get("Diuretic_Enabled"));
    }

    public static boolean hasTag(Plugin plugin, ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(new NamespacedKey(plugin, TAG), PersistentDataType.BYTE);
    }

    /** The lore a crafter sees: one red line per effect the item carries. Null when it carries neither. */
    public static List<String> loreLines(Plugin plugin, ItemMeta meta) {
        List<String> lines = new ArrayList<>();
        if (meta.getPersistentDataContainer().has(new NamespacedKey(plugin, LAX_TAG), PersistentDataType.BYTE)) {
            lines.add(ChatColor.RED + "Has Laxative");
        }
        if (meta.getPersistentDataContainer().has(new NamespacedKey(plugin, TAG), PersistentDataType.BYTE)) {
            lines.add(ChatColor.RED + "Has Diuretic");
        }
        return lines.isEmpty() ? null : lines;
    }

    private boolean isDiureticItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        return meta.hasCustomModelData() && meta.getCustomModelData() == MODEL_DATA;
    }

    @EventHandler
    public void onPlayerConsume(PlayerItemConsumeEvent event) {
        if (hasTag(plugin, event.getItem())) {
            applyDose(plugin, event.getPlayer(), DiureticMath.DOSE_ITEM);
        }
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inventory = event.getInventory();
        if (event.getRecipe() == null) return;
        ItemMeta resultMeta = event.getRecipe().getResult().getItemMeta();
        ItemStack[] matrix = inventory.getMatrix();

        boolean ourRecipe = resultMeta != null && resultMeta.getPersistentDataContainer()
                .has(new NamespacedKey(plugin, TAG), PersistentDataType.BYTE);
        if (!ourRecipe) {
            // The powder is for nothing but our recipes (the same rule as the laxative).
            for (ItemStack item : matrix) {
                if (isDiureticItem(item)) { inventory.setResult(null); return; }
            }
            return;
        }

        int powder = 0, foodCount = 0;
        Material foodType = null;
        ItemMeta foodMeta = null;
        for (ItemStack item : matrix) {
            if (item == null) continue;
            if (isDiureticItem(item)) {
                powder += item.getAmount();
            } else if (item.getType().isEdible()) {
                if (foodType == null) {
                    foodType = item.getType();
                    if (item.hasItemMeta()) foodMeta = item.getItemMeta();
                } else if (item.getType() != foodType) {
                    inventory.setResult(null);
                    return;
                }
                foodCount += item.getAmount();
            } else {
                inventory.setResult(null);
                return;
            }
        }
        if (foodType == null || powder < 1 || foodCount < 1) return;

        ItemStack result = new ItemStack(foodType);
        ItemMeta meta = foodMeta != null ? foodMeta : result.getItemMeta();
        if (meta == null) return;
        if (!inventory.getViewers().isEmpty()) {
            meta.getPersistentDataContainer().set(new NamespacedKey(plugin, CRAFTED_BY),
                    PersistentDataType.STRING, inventory.getViewers().get(0).getName());
        }
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, TAG), PersistentDataType.BYTE, (byte) 1);
        meta.setLore(loreLines(plugin, meta));
        result.setItemMeta(meta);
        inventory.setResult(result);
    }

    @EventHandler
    public void onBrew(BrewEvent event) {
        BrewerInventory inventory = event.getContents();
        ItemStack ingredient = inventory.getIngredient();
        if (ingredient == null || ingredient.getType() != Material.GLOWSTONE_DUST || !isDiureticItem(ingredient)) return;
        event.setCancelled(true);

        // BrewEvent can fire with no viewers (hopper-fed stands): no crafter then, but still consume the powder.
        String crafterName = null;
        if (!inventory.getViewers().isEmpty() && inventory.getViewers().get(0) instanceof Player) {
            crafterName = inventory.getViewers().get(0).getName();
        }
        for (int i = 0; i < 3; i++) {
            ItemStack potion = inventory.getItem(i);
            if (potion == null || potion.getType() != Material.POTION) continue;
            PotionMeta potionMeta = (PotionMeta) potion.getItemMeta();
            if (potionMeta == null) continue;
            if (crafterName != null) {
                potionMeta.getPersistentDataContainer().set(new NamespacedKey(plugin, CRAFTED_BY),
                        PersistentDataType.STRING, crafterName);
            }
            potionMeta.getPersistentDataContainer().set(new NamespacedKey(plugin, TAG), PersistentDataType.BYTE, (byte) 1);
            potionMeta.setLore(loreLines(plugin, potionMeta));
            ItemStack custom = potion.clone();
            custom.setItemMeta(potionMeta);
            inventory.setItem(i, custom);
        }
        if (ingredient.getAmount() > 1) {
            ingredient.setAmount(ingredient.getAmount() - 1);
        } else {
            inventory.setIngredient(null);
        }
    }
}
