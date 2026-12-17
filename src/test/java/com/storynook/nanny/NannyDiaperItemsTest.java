package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.DesignRegistry;
import com.storynook.items.underwear;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/**
 * The Nanny must only craft, take and equip diaper items the plugin itself recognises
 * (the items built by items.underwear), never hand-built leggings with an unregistered
 * CustomModelData such as 626006.
 */
public class NannyDiaperItemsTest {

    private ServerMock server;
    private NannyInventoryManager inv;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        inv = new NannyInventoryManager(null);
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    private static ItemStack item(Material mat, int cmd, int amount) {
        ItemStack s = new ItemStack(mat, amount);
        ItemMeta m = s.getItemMeta();
        m.setCustomModelData(cmd);
        s.setItemMeta(m);
        return s;
    }

    private static int cmdOf(ItemStack s) { return s.getItemMeta().getCustomModelData(); }

    // ---------------- isCleanDiaper ----------------

    @Test
    public void pluginsOwnCleanItemsAreCleanDiapers() {
        assertTrue(NannyInventoryManager.isCleanDiaper(underwear.Diaper()));
        assertTrue(NannyInventoryManager.isCleanDiaper(underwear.ThickDiaper()));
        assertTrue(NannyInventoryManager.isCleanDiaper(underwear.Pullup()));
        assertTrue(NannyInventoryManager.isCleanDiaper(underwear.Underwear()));
    }

    @Test
    public void registeredDesignCleanCmdIsCleanDiaper() {
        DesignRegistry.register(1, 91, 999101, 999111, 999121, 999131, "test-clean-91", "Test Clean");
        assertTrue(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 999101, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 999111, 1)));
    }

    @Test
    public void unregisteredOrNonDiaperItemsAreNotCleanDiapers() {
        // The old hand-built leggings, the stuffer, the tape and used (wet / stinky) items.
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.LEATHER_LEGGINGS, 626006, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.BARRIER, 626007, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 626008, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 626004, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 626005, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 626010, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.SLIME_BALL, 626011, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(item(Material.LEATHER_LEGGINGS, 626015, 1)));
        assertFalse(NannyInventoryManager.isCleanDiaper(null));
        assertFalse(NannyInventoryManager.isCleanDiaper(new ItemStack(Material.STONE)));
    }

    @Test
    public void stuffersAndTapeAreStillUsableItems() {
        // They stay pick-up-able (needed as crafting ingredients) even though they are not diapers.
        assertTrue(NannyInventoryManager.isUsableItem(item(Material.BARRIER, 626007, 1)));
        assertTrue(NannyInventoryManager.isUsableItem(item(Material.SLIME_BALL, 626008, 1)));
    }

    @Test
    public void nannyItemsResolveToARegisteredDesign() {
        // Changing.applyChange sets the little's underwear from DesignRegistry.findByCleanCmd(cmd);
        // an item without a design leaves them counted as wearing nothing.
        DesignRegistry.init();
        assertNotNull(DesignRegistry.findByCleanCmd(cmdOf(underwear.Diaper())));
        assertNotNull(DesignRegistry.findByCleanCmd(cmdOf(underwear.ThickDiaper())));
        assertNull(DesignRegistry.findByCleanCmd(626006));
    }

    // ---------------- tryCraftDiaper ----------------

    private NannyData craftingNanny(NannyData.CraftingMode mode) {
        World world = server.addSimpleWorld("craftworld");
        world.getBlockAt(0, 64, 0).setType(Material.CRAFTING_TABLE);
        NannyData data = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "TN", null);
        data.setHomeWorld("craftworld");
        data.setHomeRadius(4);
        data.setHomeX(0);
        data.setHomeY(64);
        data.setHomeZ(0);
        data.setChestMode(NannyData.ChestMode.INVENTORY_ONLY);
        data.setCraftingMode(mode);
        return data;
    }

    private static void stock(NannyData data, int stuffers, int tape, int paper) {
        ItemStack[] slots = data.getPersonalInventory();
        int i = 0;
        if (stuffers > 0) slots[i++] = item(Material.BARRIER, 626007, stuffers);
        if (tape > 0) slots[i++] = item(Material.SLIME_BALL, 626008, tape);
        if (paper > 0) slots[i++] = new ItemStack(Material.PAPER, paper);
        slots[i++] = new ItemStack(Material.LEATHER_LEGGINGS, 1); // not an ingredient any more
    }

    private static int count(NannyData data, Material mat) {
        int n = 0;
        for (ItemStack s : data.getPersonalInventory()) if (s != null && s.getType() == mat) n += s.getAmount();
        return n;
    }

    @Test
    public void craftsThePluginsOwnDiaperFromThePlayerRecipeIngredients() {
        NannyData data = craftingNanny(NannyData.CraftingMode.ALL);
        stock(data, 3, 2, 2);
        ItemStack out = inv.tryCraftDiaper(data);
        assertNotNull(out);
        assertEquals(Material.SLIME_BALL, out.getType());
        assertEquals(626009, cmdOf(out));
        assertTrue(NannyInventoryManager.isCleanDiaper(out));
        assertFalse(out.getItemMeta().hasEnchant(Enchantment.BINDING_CURSE));
        // Ingredients used up; the spare leggings are untouched.
        assertEquals(0, count(data, Material.BARRIER));
        assertEquals(0, count(data, Material.SLIME_BALL));
        assertEquals(0, count(data, Material.PAPER));
        assertEquals(1, count(data, Material.LEATHER_LEGGINGS));
    }

    @Test
    public void craftsNothingAndKeepsEverythingWhenAnIngredientIsShort() {
        NannyData data = craftingNanny(NannyData.CraftingMode.ALL);
        stock(data, 2, 2, 2); // one stuffer short
        assertNull(inv.tryCraftDiaper(data));
        assertEquals(2, count(data, Material.BARRIER));
        assertEquals(2, count(data, Material.SLIME_BALL));
        assertEquals(2, count(data, Material.PAPER));

        NannyData noPaper = craftingNanny(NannyData.CraftingMode.ALL);
        stock(noPaper, 3, 2, 1);
        assertNull(inv.tryCraftDiaper(noPaper));
        assertEquals(3, count(noPaper, Material.BARRIER));
    }

    @Test
    public void legacyLeggingsAloneNoLongerCraftADiaper() {
        NannyData data = craftingNanny(NannyData.CraftingMode.ALL);
        data.getPersonalInventory()[0] = item(Material.BARRIER, 626007, 1);
        data.getPersonalInventory()[1] = item(Material.SLIME_BALL, 626008, 1);
        data.getPersonalInventory()[2] = new ItemStack(Material.LEATHER_LEGGINGS, 1);
        assertNull(inv.tryCraftDiaper(data));
    }

    @Test
    public void evilModeCraftsAPlainDiaperAndTheCurseIsPutOnSeparately() {
        NannyData data = craftingNanny(NannyData.CraftingMode.EVIL);
        stock(data, 3, 2, 2);
        ItemStack out = inv.tryCraftDiaper(data);
        assertNotNull(out);
        assertFalse(out.getItemMeta().hasEnchant(Enchantment.BINDING_CURSE), "crafted plain, also in evil mode");
        assertTrue(NannyInventoryManager.isCleanDiaper(out));
        ItemStack cursed = NannyInventoryManager.withCurse(out);
        assertTrue(cursed.getItemMeta().hasEnchant(Enchantment.BINDING_CURSE));
        assertTrue(NannyInventoryManager.isCleanDiaper(cursed));
        ItemStack plain = NannyInventoryManager.withoutCurse(cursed);
        assertFalse(plain.getItemMeta().hasEnchant(Enchantment.BINDING_CURSE));
        assertFalse(plain.getItemMeta().hasLore());
    }

    @Test
    public void noCraftingWhenModeIsNoneOrNoTable() {
        NannyData none = craftingNanny(NannyData.CraftingMode.NONE);
        stock(none, 3, 2, 2);
        assertNull(inv.tryCraftDiaper(none));

        NannyData data = craftingNanny(NannyData.CraftingMode.ALL);
        data.setHomeX(500); // table out of range
        data.setHomeZ(500);
        stock(data, 3, 2, 2);
        assertNull(inv.tryCraftDiaper(data));
    }

    // ---------------- punishment leggings ----------------

    @Test
    public void punishmentLeggingsStillRecogniseTheLegacy626006Item() {
        ItemStack legacy = item(Material.LEATHER_LEGGINGS, 626006, 1);
        ItemMeta m = legacy.getItemMeta();
        m.addEnchant(Enchantment.BINDING_CURSE, 1, true);
        legacy.setItemMeta(m);
        assertTrue(DiaperPunishment.isPunishmentLeggings(legacy));
        assertTrue(DiaperPunishment.isPunishmentLeggings(DiaperPunishment.buildCursedPants()));
        // Without the curse a plain 626006 leather item is not removed.
        assertFalse(DiaperPunishment.isPunishmentLeggings(item(Material.LEATHER_LEGGINGS, 626006, 1)));
        assertFalse(DiaperPunishment.isPunishmentLeggings(new ItemStack(Material.LEATHER_LEGGINGS)));
        assertFalse(DiaperPunishment.isPunishmentLeggings(null));
    }
}
