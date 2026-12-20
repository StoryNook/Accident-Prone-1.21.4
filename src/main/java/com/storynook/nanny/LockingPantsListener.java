package com.storynook.nanny;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;

import com.storynook.Plugin;

/**
 * Keeps the little in their Locking Pants (see {@link LockWiring}): the leggings slot cannot be clicked, swapped (hotbar
 * key, shift-click, a cursor item, a creative edit), right-click equipped over, filled by a dispenser or emptied by
 * dying (the pants never drop, and are put back on at the respawn). Cursed-binding alone cannot do this: creative mode
 * and some plugins ignore it. The little is told why, naming the pants and the Nanny.
 */
public class LockingPantsListener implements Listener {

    private final Plugin plugin;

    public LockingPantsListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!LockingPants.slotIsFrozen(LockWiring.wearsLockingPants(plugin, player))) return;
        // The slot holding the worn pants, whatever its index in this view (creative numbers it differently): any click,
        // shift-click, hotbar key, drop key or cursor swap on it. Shift-clicking another item cannot replace worn armour.
        boolean wornPants = event.getSlotType() == InventoryType.SlotType.ARMOR
                && LockWiring.isLockingPants(plugin, event.getCurrentItem());
        if (!wornPants) return;
        event.setCancelled(true);
        LockWiring.tell(plugin, player, true);
    }

    /** Right-clicking leggings in hand would swap them onto the worn pair. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        ItemStack hand = event.getItem();
        if (hand == null || !hand.getType().name().endsWith("_LEGGINGS")) return;
        if (!event.getAction().name().startsWith("RIGHT_CLICK")) return;
        if (!LockingPants.slotIsFrozen(LockWiring.wearsLockingPants(plugin, player))) return;
        event.setCancelled(true);
        LockWiring.tell(plugin, player, true);
    }

    /** A dispenser cannot swap the worn pants (it does not replace worn armour; this is for any server variant that does). */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDispenseArmor(org.bukkit.event.block.BlockDispenseArmorEvent event) {
        if (!(event.getTargetEntity() instanceof Player player)) return;
        if (LockingPants.slotIsFrozen(LockWiring.wearsLockingPants(plugin, player))
                && event.getItem().getType().name().endsWith("_LEGGINGS")) {
            event.setCancelled(true);
        }
    }

    /** Dying never drops or destroys the pants: they are put back at the respawn (and by the check-up). */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(i -> LockWiring.isLockingPants(plugin, i));
    }

    /**
     * A little who logs in wearing locking pants with no order behind them (her Nanny was deleted or reset while they were
     * away) would be stuck in them for ever, with no Nanny left to run the check-up: the pants come off.
     */
    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline() || plugin.getNannyManager() == null) return;
            if (LockingPants.strayPants(LockWiring.wearsLockingPants(plugin, p), LockWiring.pantsNanny(plugin, id) != null)
                    && LockWiring.takeOffPants(plugin, p)) {
                plugin.getLogger().info("[Discipline] " + p.getName() + ": Locking Pants without an order taken off at login");
            }
        }, 200L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline() || LockWiring.wearsLockingPants(plugin, p)) return;
            NannyData d = LockWiring.pantsNanny(plugin, id);
            if (d != null && NannyPolicy.allows(d, Capability.LOCKING_PANTS)) {
                LockWiring.putOnPants(plugin, d, p);
                plugin.getLogger().info("[Discipline] " + p.getName() + ": Locking Pants put back on at the respawn");
            }
        }, 2L);
    }
}
