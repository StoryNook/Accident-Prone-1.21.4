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
 * inside a home area updates that Nanny's {@link HomeMap} immediately. Not
 * registered anywhere yet — wiring it in is a later job.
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
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        scanner.onBlockChanged(nannies.get(), event.getBlock().getWorld().getName(),
                event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ(),
                Material.AIR);
    }
}