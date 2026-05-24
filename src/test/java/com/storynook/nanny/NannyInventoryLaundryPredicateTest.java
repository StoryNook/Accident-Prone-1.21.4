package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class NannyInventoryLaundryPredicateTest {

    @BeforeEach public void setUp() { MockBukkit.mock(); }
    @AfterEach public void tearDown() { MockBukkit.unmock(); }

    private ItemStack item(Material mat, int cmd) {
        ItemStack s = new ItemStack(mat);
        ItemMeta m = s.getItemMeta();
        m.setCustomModelData(cmd);
        s.setItemMeta(m);
        return s;
    }

    @Test public void soiledPantsAreWashable() {
        assertTrue(NannyInventoryManager.isWashableSoiled(item(Material.LEATHER_LEGGINGS, 626016)));
        assertTrue(NannyInventoryManager.isWashableSoiled(item(Material.LEATHER_LEGGINGS, 626017)));
        assertTrue(NannyInventoryManager.isWashableSoiled(item(Material.LEATHER_LEGGINGS, 626018)));
    }

    @Test public void soiledUndiesAreWashable() {
        assertTrue(NannyInventoryManager.isWashableSoiled(item(Material.SLIME_BALL, 626019)));
        assertTrue(NannyInventoryManager.isWashableSoiled(item(Material.SLIME_BALL, 626020)));
        assertTrue(NannyInventoryManager.isWashableSoiled(item(Material.SLIME_BALL, 626021)));
    }

    @Test public void cleanItemsAreNotWashable() {
        assertFalse(NannyInventoryManager.isWashableSoiled(item(Material.LEATHER_LEGGINGS, 626015)));
        assertFalse(NannyInventoryManager.isWashableSoiled(item(Material.SLIME_BALL, 626002)));
        assertFalse(NannyInventoryManager.isWashableSoiled(null));
        assertFalse(NannyInventoryManager.isWashableSoiled(new ItemStack(Material.STONE)));
    }

    @Test public void washedOutputsDetected() {
        assertTrue(NannyInventoryManager.isWashedOutput(item(Material.LEATHER_LEGGINGS, 626015)));
        assertTrue(NannyInventoryManager.isWashedOutput(item(Material.SLIME_BALL, 626002)));
    }

    @Test public void soiledAndJunkAreNotWashedOutput() {
        assertFalse(NannyInventoryManager.isWashedOutput(item(Material.LEATHER_LEGGINGS, 626016)));
        assertFalse(NannyInventoryManager.isWashedOutput(item(Material.SLIME_BALL, 626019)));
        assertFalse(NannyInventoryManager.isWashedOutput(null));
        assertFalse(NannyInventoryManager.isWashedOutput(new ItemStack(Material.STONE)));
    }
}
