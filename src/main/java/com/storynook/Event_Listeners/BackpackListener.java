package com.storynook.Event_Listeners;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import com.storynook.BackpackHolder;
import com.storynook.Plugin;

public final class BackpackListener implements Listener {

    private final Plugin plugin;

    public BackpackListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof BackpackHolder h) {
            plugin.getBackpackManager().saveOnClose(h.getOwnerUuid(), e.getInventory());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.getBackpackManager().flush(e.getPlayer().getUniqueId());
    }
}
