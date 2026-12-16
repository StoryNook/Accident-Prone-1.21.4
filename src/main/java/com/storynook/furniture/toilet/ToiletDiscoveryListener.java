package com.storynook.furniture.toilet;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;

/**
 * Passive discovery of toilets — water cauldron with an iron trapdoor
 * directly above. Registers on first right-click of a known toilet (covers
 * the case where a player just sat down on it), unregisters when either the
 * cauldron or its trapdoor is broken.
 *
 * <p>Deliberately does NOT scan on chunk-load — that would walk every water
 * cauldron in every loaded chunk on every load. The lazy register-on-
 * interact path is sufficient: the Nanny only needs to know about toilets
 * that are actually being used, and on a server restart the first little to
 * sit on a toilet re-registers it.
 */
public final class ToiletDiscoveryListener implements Listener {

    private final ToiletRegistry registry;

    public ToiletDiscoveryListener(ToiletRegistry registry) {
        this.registry = registry;
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        Block b = event.getClickedBlock();
        if (b == null) return;
        if (!isToilet(b)) return;
        registry.register(new ToiletEntry(
                b.getWorld().getName(), b.getX(), b.getY(), b.getZ()));
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        Block b = event.getBlock();
        if (b == null) return;
        if (b.getType() == Material.CAULDRON) {
            registry.unregister(new ToiletEntry(
                    b.getWorld().getName(), b.getX(), b.getY(), b.getZ()));
            return;
        }
        if (b.getType() == Material.IRON_TRAPDOOR) {
            Block below = b.getRelative(0, -1, 0);
            if (below.getType() == Material.CAULDRON) {
                registry.unregister(new ToiletEntry(
                        below.getWorld().getName(), below.getX(), below.getY(), below.getZ()));
            }
        }
    }

    // CAULDRON only: the plugin's custom toilet item places an empty CAULDRON
    // and the player-side sit handler (Toilet.onToiletInteract) matches only
    // that type. If a player fills the cauldron with water it stops being a
    // toilet, so the registry must forget it then (handled by the existing
    // unregister-on-replace flow once the cauldron's type changes via a
    // bottle-fill BlockBreakEvent + replacement, or by the next scan).
    private static boolean isToilet(Block cauldron) {
        if (cauldron.getType() != Material.CAULDRON) return false;
        Block above = cauldron.getRelative(0, 1, 0);
        return above.getType() == Material.IRON_TRAPDOOR;
    }
}
