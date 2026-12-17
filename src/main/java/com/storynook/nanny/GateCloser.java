package com.storynook.nanny;

import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.block.data.Openable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import com.storynook.Plugin;

import net.citizensnpcs.api.event.NPCOpenDoorEvent;
import net.citizensnpcs.api.event.NPCOpenGateEvent;

/**
 * Makes sure a door or fence gate an NPC opened on her way is shut again shortly after, so animals
 * are not let out of a pen. Citizens closes it itself once she is through; this is the second check
 * in case her walk was cut short with the gate still open.
 */
public final class GateCloser implements Listener {

    private static final long CLOSE_AFTER_TICKS = 50L;

    private final Plugin plugin;

    public GateCloser(Plugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDoor(NPCOpenDoorEvent event) { later(event.getDoor()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGate(NPCOpenGateEvent event) { later(event.getGate()); }

    private void later(Block block) {
        if (block == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                if (block.getBlockData() instanceof Openable open && open.isOpen()) {
                    open.setOpen(false);
                    block.setBlockData(open);
                }
            } catch (RuntimeException e) {
                // the block changed meanwhile
            }
        }, CLOSE_AFTER_TICKS);
    }
}
