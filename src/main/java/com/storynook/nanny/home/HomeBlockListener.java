package com.storynook.nanny.home;

import com.storynook.nanny.NannyData;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.Collection;
import java.util.function.Supplier;

/**
 * Keeps the Nanny's home maps in sync with the world: a placed or broken block
 * inside a home area updates that Nanny's {@link HomeMap} immediately.
 * Registered by the Nanny manager.
 */
public final class HomeBlockListener implements Listener {

    private final HomeScanner scanner;
    private final Supplier<Collection<NannyData>> nannies;

    public HomeBlockListener(HomeScanner scanner, Supplier<Collection<NannyData>> nannies) {
        this.scanner = scanner;
        this.nannies = nannies;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        // The block overload lets the scanner run its washer/toilet/water
        // checks on the placed block itself.
        scanner.onBlockChanged(nannies.get(), event.getBlockPlaced());
        used(event.getPlayer(), event.getBlockPlaced());
    }

    /** Opening a chest or door, sleeping, working a field: using a place makes it part of home too. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUse(org.bukkit.event.player.PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        used(event.getPlayer(), event.getClickedBlock());
    }

    /** Opening a washer (its click box is an entity, so no block interaction is fired) counts as using that place. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUseWasher(org.bukkit.event.player.PlayerInteractAtEntityEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        org.bukkit.entity.Entity e = event.getRightClicked();
        if (!(e instanceof org.bukkit.entity.Interaction)
                || !e.getScoreboardTags().contains(com.storynook.furniture.washer.WasherPdcKeys.SCOREBOARD_TAG)) return;
        used(event.getPlayer(), e.getLocation().getBlock());
    }

    /** Her owner or one of her littles was active here: a square next to her home joins it. */
    private void used(org.bukkit.entity.Player player, org.bukkit.block.Block block) {
        if (player == null || block == null || block.getWorld() == null) return;
        Collection<NannyData> all = nannies.get();
        if (all == null) return;
        java.util.UUID who = player.getUniqueId();
        long now = System.currentTimeMillis();
        for (NannyData data : all) {
            if (data == null || !data.isHomeAuto()) continue;
            boolean household = who.equals(data.getOwnerUUID())
                    || (data.getLittles() != null && data.getLittles().contains(who));
            if (!household) continue;
            try {
                if (scanner.noteUse(data, block.getWorld().getName(), block.getX(), block.getZ(), now)
                        && com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_home_grew", data.getName(),
                            "at", block.getX() + "," + block.getZ(),
                            "squares", String.valueOf(scanner.areaFor(data).size()));
                }
            } catch (RuntimeException e) {
                // Home growth must never get in the way of the player's own action.
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        scanner.onBlockChanged(nannies.get(), event.getBlock().getWorld().getName(),
                event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ(),
                Material.AIR);
        used(event.getPlayer(), event.getBlock());
    }
}