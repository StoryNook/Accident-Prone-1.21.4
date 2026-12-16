package com.storynook.menus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class SupplySlotsTest {

    @BeforeEach public void setUp() { MockBukkit.mock(); }
    @AfterEach public void tearDown() { MockBukkit.unmock(); }

    private Inventory supplies() {
        return Bukkit.createInventory(null, 54, "t");
    }

    @Test public void boundaries() {
        assertFalse(SupplySlots.isMenuSlot(18));
        assertFalse(SupplySlots.isMenuSlot(35));
        assertTrue(SupplySlots.isMenuSlot(36));
        assertTrue(SupplySlots.isMenuSlot(44));
        assertTrue(SupplySlots.isMenuSlot(45));
        assertTrue(SupplySlots.isMenuSlot(53));
        assertFalse(SupplySlots.isMenuSlot(54));
        assertFalse(SupplySlots.isMenuSlot(80));
        assertTrue(SupplySlots.isMenuSlot(0));
        assertTrue(SupplySlots.isMenuSlot(17));

        assertFalse(SupplySlots.isSupplySlot(17));
        assertTrue(SupplySlots.isSupplySlot(18));
        assertTrue(SupplySlots.isSupplySlot(35));
        assertFalse(SupplySlots.isSupplySlot(36));
        assertFalse(SupplySlots.isSupplySlot(53));

        assertTrue(SupplySlots.isDividerSlot(36));
        assertTrue(SupplySlots.isDividerSlot(44));
        assertFalse(SupplySlots.isDividerSlot(45));
        assertFalse(SupplySlots.isDividerSlot(35));
        assertFalse(SupplySlots.isBagSlot(44));
        assertTrue(SupplySlots.isBagSlot(45));
        assertTrue(SupplySlots.isBagSlot(53));
        assertFalse(SupplySlots.isBagSlot(54));

        assertFalse(SupplySlots.isPlayerSlot(53));
        assertTrue(SupplySlots.isPlayerSlot(54));
        assertTrue(SupplySlots.isPlayerSlot(89));
    }

    @Test public void shiftMoveNeverTouchesDividerOrBagRows() {
        Inventory inv = supplies();
        for (int slot = SupplySlots.FIRST; slot <= SupplySlots.LAST; slot++) {
            inv.setItem(slot, new ItemStack(Material.DIRT, 64));
        }
        int left = SupplySlots.moveInto(inv, new ItemStack(Material.BREAD, 5));

        assertEquals(5, left);
        for (int slot = 36; slot < 54; slot++) {
            assertNull(inv.getItem(slot));
        }
    }

    @Test public void firstStackLandsInFirstSupplySlot() {
        Inventory inv = supplies();
        int left = SupplySlots.moveInto(inv, new ItemStack(Material.BREAD, 10));

        assertEquals(0, left);
        assertEquals(10, inv.getItem(18).getAmount());
        assertNull(inv.getItem(19));
    }

    @Test public void secondStackMergesThenSpills() {
        Inventory inv = supplies();
        SupplySlots.moveInto(inv, new ItemStack(Material.BREAD, 10));
        int left = SupplySlots.moveInto(inv, new ItemStack(Material.BREAD, 60));

        assertEquals(0, left);
        assertEquals(64, inv.getItem(18).getAmount());
        assertEquals(6, inv.getItem(19).getAmount());
    }

    @Test public void sourceStackIsNotModified() {
        Inventory inv = supplies();
        ItemStack source = new ItemStack(Material.BREAD, 60);
        SupplySlots.moveInto(inv, source);

        assertEquals(60, source.getAmount());
    }

    @Test public void fullSuppliesReturnEverythingAndLeaveMenuSlotsAlone() {
        Inventory inv = supplies();
        inv.setItem(5, new ItemStack(Material.STONE, 3));
        for (int slot = SupplySlots.FIRST; slot <= SupplySlots.LAST; slot++) {
            inv.setItem(slot, new ItemStack(Material.DIRT, 64));
        }

        int left = SupplySlots.moveInto(inv, new ItemStack(Material.BREAD, 25));

        assertEquals(25, left);
        assertEquals(3, inv.getItem(5).getAmount());
        for (int slot = 0; slot < SupplySlots.FIRST; slot++) {
            if (slot == 5) continue;
            assertNull(inv.getItem(slot));
        }
        for (int slot = SupplySlots.FIRST; slot <= SupplySlots.LAST; slot++) {
            assertEquals(Material.DIRT, inv.getItem(slot).getType());
            assertEquals(64, inv.getItem(slot).getAmount());
        }
    }

    @Test public void decorationSlotIsNeverTouched() {
        Inventory inv = supplies();
        inv.setItem(5, new ItemStack(Material.STONE, 7));
        inv.setItem(16, new ItemStack(Material.OAK_LOG, 2));

        SupplySlots.moveInto(inv, new ItemStack(Material.BREAD, 5));

        assertEquals(Material.STONE, inv.getItem(5).getType());
        assertEquals(7, inv.getItem(5).getAmount());
        assertEquals(Material.OAK_LOG, inv.getItem(16).getType());
        assertEquals(2, inv.getItem(16).getAmount());
        assertEquals(5, inv.getItem(SupplySlots.FIRST).getAmount());
    }
}