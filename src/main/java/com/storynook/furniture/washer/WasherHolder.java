package com.storynook.furniture.washer;

import java.util.UUID;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Marks a virtual furnace inventory as belonging to one washer. */
public final class WasherHolder implements InventoryHolder {

    private final UUID washerId;
    private Inventory inventory;

    public WasherHolder(UUID washerId) {
        this.washerId = washerId;
    }

    public UUID washerId() {
        return washerId;
    }

    void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
