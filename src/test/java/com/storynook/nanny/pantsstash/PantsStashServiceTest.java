package com.storynook.nanny.pantsstash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.NannyData;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

public class PantsStashServiceTest {

    private ServerMock server;
    private PlayerMock little;
    private NannyData nanny;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        little = server.addPlayer();
        nanny = new NannyData();
        nanny.setNannyUUID(UUID.randomUUID());
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    @Test public void stash_storesAndRemovesLeggings() {
        PantsStashService svc = new PantsStashService();
        ItemStack pants = new ItemStack(Material.LEATHER_LEGGINGS);
        little.getInventory().setLeggings(pants);

        assertTrue(svc.stash(little, nanny, StashedPants.Reason.PANTS_BLOCK));
        assertTrue(svc.has(little.getUniqueId()));
        assertNull(little.getInventory().getLeggings());
        assertNotNull(svc.peek(little.getUniqueId()).original());
    }

    @Test public void stash_doubleStashRefuses() {
        PantsStashService svc = new PantsStashService();
        little.getInventory().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));
        assertTrue(svc.stash(little, nanny, StashedPants.Reason.PANTS_BLOCK));
        assertFalse(svc.stash(little, nanny, StashedPants.Reason.PANTS_BLOCK));
    }

    @Test public void clearWithoutRestore_drops_doesNotEquip() {
        PantsStashService svc = new PantsStashService();
        little.getInventory().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));
        svc.stash(little, nanny, StashedPants.Reason.PANTS_BLOCK);

        svc.clearWithoutRestore(little.getUniqueId());
        assertFalse(svc.has(little.getUniqueId()));
        assertNull(little.getInventory().getLeggings());   // NOT restored
    }

    @Test public void restorePlain_mercyBreak_putsBindingBack() {
        PantsStashService svc = new PantsStashService();
        ItemStack binding = new ItemStack(Material.LEATHER_LEGGINGS);
        little.getInventory().setLeggings(binding);
        svc.stash(little, nanny, StashedPants.Reason.MERCY_BREAK);
        assertNull(little.getInventory().getLeggings());   // stash removed it

        svc.restorePlain(little);
        assertNotNull(little.getInventory().getLeggings());
        assertFalse(svc.has(little.getUniqueId()));
    }

    @Test public void restorePlain_pantsBlock_putsOriginalBack() {
        PantsStashService svc = new PantsStashService();
        ItemStack pants = new ItemStack(Material.LEATHER_LEGGINGS);
        little.getInventory().setLeggings(pants);
        svc.stash(little, nanny, StashedPants.Reason.PANTS_BLOCK);

        svc.restorePlain(little);
        assertNotNull(little.getInventory().getLeggings());
        assertFalse(svc.has(little.getUniqueId()));
    }
}
