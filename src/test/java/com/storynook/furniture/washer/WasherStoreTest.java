package com.storynook.furniture.washer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.UUID;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;

public class WasherStoreTest {

    @TempDir Path dir;

    @BeforeEach public void setup() { MockBukkit.mock(); }
    @AfterEach public void teardown() { MockBukkit.unmock(); }

    private static ItemStack soiledPants() {
        ItemStack s = new ItemStack(Material.LEATHER_LEGGINGS);
        ItemMeta m = s.getItemMeta();
        m.setCustomModelData(626016);
        s.setItemMeta(m);
        return s;
    }

    @Test
    public void contentsAndTimerRoundTrip() throws Exception {
        WasherStore store = new WasherStore(dir.toFile());
        UUID id = UUID.randomUUID();
        WasherData d = new WasherData(soiledPants(), new ItemStack(Material.COAL, 7), new ItemStack(Material.SLIME_BALL, 3),
                new WashProgress(900, 1600, 120));
        store.save(id, d);
        assertTrue(store.exists(id));
        assertTrue(new File(dir.toFile(), "Washers/" + id + ".yml").isFile());

        WasherData back = store.load(id);
        assertEquals(Material.LEATHER_LEGGINGS, back.input.getType());
        assertEquals(626016, back.input.getItemMeta().getCustomModelData());
        assertEquals(new ItemStack(Material.COAL, 7), back.fuel);
        assertEquals(new ItemStack(Material.SLIME_BALL, 3), back.output);
        assertEquals(900, back.progress.burnTime());
        assertEquals(1600, back.progress.burnTotal());
        assertEquals(120, back.progress.cookTime());
    }

    @Test
    public void emptySlotsStayEmpty() throws Exception {
        WasherStore store = new WasherStore(dir.toFile());
        UUID id = UUID.randomUUID();
        store.save(id, new WasherData(null, new ItemStack(Material.COAL), null, new WashProgress()));
        WasherData back = store.load(id);
        assertNull(back.input);
        assertNotNull(back.fuel);
        assertNull(back.output);
        assertEquals(0, back.progress.burnTime());
    }

    @Test
    public void aMissingFileIsAnEmptyWasherAndDeleteIsFine() {
        WasherStore store = new WasherStore(dir.toFile());
        UUID id = UUID.randomUUID();
        WasherData d = store.load(id);
        assertNull(d.input);
        assertEquals(0, d.progress.cookTime());
        store.delete(id);
        assertFalse(store.exists(id));
    }

    @Test
    public void savingTwiceReplacesAndLeavesNoTempFile() throws Exception {
        WasherStore store = new WasherStore(dir.toFile());
        UUID id = UUID.randomUUID();
        store.save(id, new WasherData(null, new ItemStack(Material.COAL, 1), null, new WashProgress()));
        store.save(id, new WasherData(null, new ItemStack(Material.COAL, 2), null, new WashProgress(5, 5, 6)));
        assertEquals(2, store.load(id).fuel.getAmount());
        assertEquals(6, store.load(id).progress.cookTime());
        String[] files = new File(dir.toFile(), "Washers").list();
        assertEquals(1, files.length);
        store.delete(id);
        assertFalse(store.exists(id));
    }
}
