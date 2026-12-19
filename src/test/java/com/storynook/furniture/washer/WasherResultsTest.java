package com.storynook.furniture.washer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class WasherResultsTest {

    @BeforeEach public void setup() { MockBukkit.mock(); }
    @AfterEach public void teardown() { MockBukkit.unmock(); }

    private static ItemStack item(Material m, Integer cmd, int amount) {
        ItemStack s = new ItemStack(m, amount);
        if (cmd != null) {
            ItemMeta meta = s.getItemMeta();
            meta.setCustomModelData(cmd);
            s.setItemMeta(meta);
        }
        return s;
    }

    @Test
    public void soiledPantsComeOutCleanAndOnlyOne() {
        for (int cmd : new int[] {626016, 626017, 626018}) {
            ItemStack made = WasherResults.washed(item(Material.LEATHER_LEGGINGS, cmd, 1));
            assertEquals(626015, made.getItemMeta().getCustomModelData());
            assertEquals(1, made.getAmount());
        }
    }

    @Test
    public void soiledUndiesComeOutCleanAndOnlyOne() {
        for (int cmd : new int[] {626019, 626020, 626021}) {
            ItemStack made = WasherResults.washed(item(Material.SLIME_BALL, cmd, 5));
            assertEquals(626002, made.getItemMeta().getCustomModelData());
            assertEquals(1, made.getAmount());
            assertEquals(Material.SLIME_BALL, made.getType());
        }
    }

    @Test
    public void otherItemsAreNotWashable() {
        assertNull(WasherResults.washed(null));
        assertNull(WasherResults.washed(new ItemStack(Material.DIAMOND)));
        assertNull(WasherResults.washed(item(Material.SLIME_BALL, 626002, 1)));   // already clean undies
        assertNull(WasherResults.washed(item(Material.SLIME_BALL, null, 1)));
    }
}
