package com.storynook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import com.storynook.Commands.Give;

/**
 * Covers {@link Give#buildItem(String, String, int)} - the item-building half of
 * the {@code /debug nannygive} testing command.
 *
 * <p>Like the other Nanny tests we only initialise MockBukkit's static server
 * (no {@code MockBukkit.load(Plugin.class)}), because that triggers
 * Plugin.onEnable's recipe registration which hits MockBukkit's UnsafeValues
 * limitations.
 */
public class GiveBuildItemTest {

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void vanillaItemUsesRequestedAmount() {
        ItemStack stack = Give.buildItem("bread", "", 5);
        assertNotNull(stack);
        assertEquals(Material.BREAD, stack.getType());
        assertEquals(5, stack.getAmount());
        // The stack handed to the Nanny must be a fresh one, not the shared
        // static item the plugin uses elsewhere.
        ItemStack again = Give.buildItem("bread", "", 2);
        assertEquals(2, again.getAmount());
        assertEquals(5, stack.getAmount());
    }

    @Test
    public void vanillaItemIsCaseInsensitive() {
        ItemStack stack = Give.buildItem("Apple", null, 1);
        assertNotNull(stack);
        assertEquals(Material.APPLE, stack.getType());
        assertEquals(1, stack.getAmount());
    }

    @Test
    public void waterIsAPotion() {
        ItemStack stack = Give.buildItem("water", "", 1);
        assertNotNull(stack);
        assertEquals(Material.POTION, stack.getType());
        assertEquals(1, stack.getAmount());
        assertNotNull(stack.getItemMeta());
    }

    @Test
    public void unknownItemIsNull() {
        assertNull(Give.buildItem("definitely_not_an_item", "", 3));
    }

    @Test
    public void diaperBuildsAStack() {
        ItemStack stack = Give.buildItem("diaper", "", 1);
        assertNotNull(stack);
        assertEquals(1, stack.getAmount());
    }

    @Test
    public void simplePluginItemsBuild() {
        assertNotNull(Give.buildItem("thick_diaper", "", 2));
        assertNotNull(Give.buildItem("pullup", "", 1));
        assertNotNull(Give.buildItem("underwear", "", 1));
        assertNotNull(Give.buildItem("laxative", "", 4));
    }

    @Test
    public void amountIsCappedToMaxStackSize() {
        ItemStack stack = Give.buildItem("bread", "", 500);
        assertNotNull(stack);
        assertEquals(stack.getMaxStackSize(), stack.getAmount());
    }
}