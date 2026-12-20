package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.items.CustomItemCheck;

/**
 * Game side of the two locks (see {@link LockReport}, {@link LockingPants}).
 *
 * <ul>
 *   <li>The diaper lock lives in her saved data: the "BINDING_LEGGINGS" order in her persistent punishments for that
 *       little. It stands while she may still bind. The mark and lore line on the worn diaper item
 *       ({@link BindingMark}) is only shown, and is put on silently whenever the diaper item is built.</li>
 *   <li>The locking pants are an item in the leggings slot over the diaper (the diaper then exists only in the
 *       little's stats), with their own mark so they can be told from the diaper punishment's cursed pants. Her saved
 *       "LOCKING_PANTS" order says she wants them on; the check-up puts them back silently if they go missing.</li>
 * </ul>
 */
public final class LockWiring {

    private LockWiring() {}

    static final String PANTS_KEY = "nanny_locking_pants";

    private static NamespacedKey pantsKey(Plugin plugin) { return new NamespacedKey(plugin, PANTS_KEY); }

    // ------------------------------------------------------------------ the saved orders

    public static boolean ordered(NannyData data, UUID little, String action) {
        if (data == null || little == null) return false;
        List<String> l = data.getActivePersistentPunishments().get(little);
        return l != null && l.contains(action);
    }

    /** The diaper lock is on: the order is saved and she may still bind. */
    public static boolean bindingOn(NannyData data, UUID little) {
        return LockReport.orderStands(ordered(data, little, LockingPants.BINDING),
                NannyPolicy.allows(data, Capability.BINDING_LEGGINGS));
    }

    /** The locking pants are on: the order is saved and she may still use them. */
    public static boolean pantsOn(NannyData data, UUID little) {
        return LockReport.orderStands(ordered(data, little, LockingPants.ACTION),
                NannyPolicy.allows(data, Capability.LOCKING_PANTS));
    }

    /** The Nanny whose diaper lock is on this little, or null. */
    public static NannyData bindingNanny(Plugin plugin, UUID little) {
        return nannyWith(plugin, little, false);
    }

    /** The Nanny whose locking pants are ordered on this little, or null. */
    public static NannyData pantsNanny(Plugin plugin, UUID little) {
        return nannyWith(plugin, little, true);
    }

    private static NannyData nannyWith(Plugin plugin, UUID little, boolean pants) {
        if (plugin == null || little == null) return null;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return null;
        for (NannyData d : mgr.getAllNannies().values()) {
            if (pants ? pantsOn(d, little) : bindingOn(d, little)) return d;
        }
        return null;
    }

    /** Saves an order for the little (once). Returns true when it was new. */
    public static boolean order(NannyData data, UUID little, String action) {
        if (data == null || little == null || ordered(data, little, action)) return false;
        data.getActivePersistentPunishments().computeIfAbsent(little, k -> new ArrayList<>()).add(action);
        data.markDirty();
        return true;
    }

    /** Forgets an order. Returns true when there was one. */
    public static boolean clearOrder(NannyData data, UUID little, String action) {
        if (data == null || little == null) return false;
        List<String> l = data.getActivePersistentPunishments().get(little);
        if (l == null || !l.remove(action)) return false;
        if (l.isEmpty()) data.getActivePersistentPunishments().remove(little);
        data.markDirty();
        return true;
    }

    // ------------------------------------------------------------------ the diaper's display mark

    /**
     * Marks the diaper item silently when the little has the diaper lock (for the little to read, never for the code
     * to decide). Called wherever the worn diaper item is built: no speech, no event, no log. Returns the item.
     */
    public static ItemStack markIfBound(Plugin plugin, Player little, ItemStack diaperItem) {
        if (plugin == null || little == null || diaperItem == null) return diaperItem;
        NannyData d = bindingNanny(plugin, little.getUniqueId());
        if (d != null) BindingMark.mark(plugin, diaperItem, d.getNannyUUID(), d.getName());
        return diaperItem;
    }

    /** The check-up's silent re-mark of the shown diaper item. True when it was marked now. */
    public static boolean remarkWornDiaper(Plugin plugin, Player little) {
        ItemStack worn = little.getInventory().getLeggings();
        if (!CustomItemCheck.isDiaper(worn) || BindingMark.isMarked(plugin, worn)) return false;
        NannyData d = bindingNanny(plugin, little.getUniqueId());
        if (d == null) return false;
        BindingMark.mark(plugin, worn, d.getNannyUUID(), d.getName());
        little.getInventory().setLeggings(worn);
        return true;
    }

    // ------------------------------------------------------------------ the locking pants item

    public static boolean isLockingPants(Plugin plugin, ItemStack item) {
        if (plugin == null || item == null || item.getType() != Material.LEATHER_LEGGINGS || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(pantsKey(plugin), PersistentDataType.STRING);
    }

    public static boolean wearsLockingPants(Plugin plugin, Player little) {
        return little != null && isLockingPants(plugin, little.getInventory().getLeggings());
    }

    /** The Nanny whose mark the pants carry, or null. */
    public static UUID pantsMarkedBy(Plugin plugin, ItemStack item) {
        if (!isLockingPants(plugin, item)) return null;
        try {
            return UUID.fromString(item.getItemMeta().getPersistentDataContainer().get(pantsKey(plugin), PersistentDataType.STRING));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The Nanny's name for the little's locking pants (for what the little is told), "your Nanny" when unknown. */
    public static String pantsNannyName(Plugin plugin, Player little) {
        UUID by = pantsMarkedBy(plugin, little.getInventory().getLeggings());
        NannyData d = by == null || plugin.getNannyManager() == null ? null : plugin.getNannyManager().getAllNannies().get(by);
        if (d == null) d = pantsNanny(plugin, little.getUniqueId());
        return d == null ? null : d.getName();
    }

    static String equipModelFor(int cmd) {
        switch (cmd) {
            case 626016: return "pants_wet";
            case 626017: return "pants_mess";
            case 626018: return "pants_wetmess";
            default:     return "pants";
        }
    }

    /**
     * A fresh pair of locking pants for this Nanny, looking as the little's diaper is now (wet, messy). It reuses the
     * diaper punishment's pants builder, with its own name, lore and mark so the two can be told apart.
     */
    public static ItemStack buildPants(Plugin plugin, NannyData nanny, PlayerStats stats) {
        ItemStack pants = DiaperPunishment.buildCursedPants();
        ItemMeta meta = pants.getItemMeta();
        if (meta == null) return pants;
        String who = nanny == null || nanny.getName() == null || nanny.getName().isBlank() ? "your Nanny" : nanny.getName();
        meta.setDisplayName(ChatColor.DARK_RED + LockingPants.DISPLAY_NAME);
        meta.setLore(List.of(ChatColor.DARK_RED + "Locked on by " + who,
                ChatColor.GRAY + "You cannot change or use the toilet."));
        if (stats != null) {
            int cmd = LockingPants.modelFor(stats.getDiaperWetness(), stats.getDiaperFullness());
            meta.setCustomModelData(cmd);
            try {
                org.bukkit.inventory.meta.components.EquippableComponent equip = meta.getEquippable();
                equip.setSlot(org.bukkit.inventory.EquipmentSlot.LEGS);
                equip.setModel(NamespacedKey.minecraft(equipModelFor(cmd)));
                meta.setEquippable(equip);
            } catch (Throwable ignored) { /* best effort, as in the builder */ }
        }
        if (nanny != null && plugin != null) {
            meta.getPersistentDataContainer().set(pantsKey(plugin), PersistentDataType.STRING, nanny.getNannyUUID().toString());
        }
        pants.setItemMeta(meta);
        return pants;
    }

    /**
     * Puts the locking pants on over the diaper. The little's diaper (type, wetness, fullness) is not touched. Whatever
     * else was in the slot (their own pants or armour) is handed back to them, at their feet when the inventory is full;
     * a shown diaper item is just replaced (the diaper stays in their stats and shows again when the pants come off).
     * Silent: the caller speaks.
     */
    public static void putOnPants(Plugin plugin, NannyData nanny, Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        ItemStack current = little.getInventory().getLeggings();
        boolean empty = current == null || current.getType() == Material.AIR;
        LockingPants.PriorSlot prior = LockingPants.priorSlot(empty, !empty && CustomItemCheck.isDiaper(current),
                !empty && isLockingPants(plugin, current));
        little.getInventory().setLeggings(buildPants(plugin, nanny, stats));
        if (prior == LockingPants.PriorSlot.HAND_BACK) {
            for (ItemStack drop : little.getInventory().addItem(current).values()) {
                little.getWorld().dropItemNaturally(little.getLocation(), drop);
            }
        }
    }

    private static final java.util.Map<UUID, Long> toldAt = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Tells the little (at most every few seconds) that their locking pants keep them off the toilet or keep them
     * from taking them off, naming the pants and the Nanny. {@code removal}: it was the pants they tried to take off.
     */
    public static void tell(Plugin plugin, Player little, boolean removal) {
        long now = System.currentTimeMillis();
        Long last = toldAt.get(little.getUniqueId());
        if (last != null && now - last < 4_000L) return;
        toldAt.put(little.getUniqueId(), now);
        String who = pantsNannyName(plugin, little);
        little.sendMessage(ChatColor.RED + (removal ? LockingPants.removeRefusal(who) : LockingPants.toiletRefusal(who)));
    }

    /** Takes the locking pants off (nothing else in the slot is touched) and shows the diaper again, marked. */
    public static boolean takeOffPants(Plugin plugin, Player little) {
        if (!wearsLockingPants(plugin, little)) return false;
        little.getInventory().setLeggings(null);
        com.storynook.Event_Listeners.PantsCrafting.equipDiaperArmor(little, false, false);
        return true;
    }
}
