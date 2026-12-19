package com.storynook.furniture.washer;

import org.bukkit.inventory.ItemStack;

/** Everything saved for one washer: the three slots and the wash timer. */
public final class WasherData {
    public ItemStack input;
    public ItemStack fuel;
    public ItemStack output;
    public WashProgress progress = new WashProgress();

    public WasherData() {}

    public WasherData(ItemStack input, ItemStack fuel, ItemStack output, WashProgress progress) {
        this.input = input;
        this.fuel = fuel;
        this.output = output;
        this.progress = progress == null ? new WashProgress() : progress;
    }
}
