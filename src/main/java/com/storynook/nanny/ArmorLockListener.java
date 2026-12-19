package com.storynook.nanny;

import java.util.UUID;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

import com.storynook.Plugin;

/**
 * Cancels leggings-slot inventory interactions for littles whose armor is
 * locked by a Nanny with {@link Capability#ARMOR_LOCK} permission.
 *
 * <p>Locked state lives on {@link NannyData#getLockedArmor()} —
 * {@code littleUUID → true}. {@link NannyCareEngine} unlocks around its own
 * change action and re-locks afterwards so the Nanny can do her job.
 */
public class ArmorLockListener implements Listener {

    private final Plugin plugin;

    public ArmorLockListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        if (event.getView().getType() != InventoryType.CRAFTING
                && event.getView().getType() != InventoryType.PLAYER) return;

        // Leggings slot of the player's own inventory (index 37; raw slot 7 in the crafting view).
        // It used to compare the raw slot with 38, which is a hotbar slot, so nothing was locked.
        boolean leggingsSlot = event.getSlotType() == InventoryType.SlotType.ARMOR && event.getSlot() == 37;
        boolean shiftIntoLeggings = event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY
                && event.getCurrentItem() != null
                && isLeggings(event.getCurrentItem());

        if (!leggingsSlot && !shiftIntoLeggings) return;
        if (!isArmorLocked(player.getUniqueId())) return;

        event.setCancelled(true);
        long now = System.currentTimeMillis();
        Long last = told.get(player.getUniqueId());
        if (last == null || now - last > 15_000L) {   // the click used to fail without a word
            String why = SelfChangeWiring.refusalText(plugin, player);
            if (why != null) {
                told.put(player.getUniqueId(), now);
                player.sendMessage(org.bukkit.ChatColor.RED + why);
            }
        }
    }

    private final java.util.Map<UUID, Long> told = new java.util.concurrent.ConcurrentHashMap<>();

    /** A dispenser cannot put leggings on a locked little either. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDispenseArmor(org.bukkit.event.block.BlockDispenseArmorEvent event) {
        if (!(event.getTargetEntity() instanceof Player)) return;
        if (!isLeggings(event.getItem())) return;
        if (isArmorLocked(event.getTargetEntity().getUniqueId())) event.setCancelled(true);
    }

    private boolean isArmorLocked(UUID littleUUID) {
        return SelfChangeWiring.lockingNanny(plugin, littleUUID) != null;
    }

    private boolean isLeggings(ItemStack item) {
        if (item == null) return false;
        switch (item.getType()) {
            case LEATHER_LEGGINGS:
            case CHAINMAIL_LEGGINGS:
            case IRON_LEGGINGS:
            case GOLDEN_LEGGINGS:
            case DIAMOND_LEGGINGS:
            case NETHERITE_LEGGINGS:
                return true;
            default:
                return false;
        }
    }
}
