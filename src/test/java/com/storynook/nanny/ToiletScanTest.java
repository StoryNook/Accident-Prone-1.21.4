package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.storynook.furniture.toilet.ToiletRegistry;
import com.storynook.nanny.tasks.carry.ToiletDestination;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

public class ToiletScanTest {

    private ServerMock server;
    private WorldMock world;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        world = new WorldMock();
        world.setName("world");
        server.addWorld(world);
        // The scan only visits loaded chunks; load the region the tests touch.
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -2; cz <= 2; cz++) {
                world.loadChunk(cx, cz);
            }
        }
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    @Test
    public void scan_findsCauldronWithTrapdoorAbove() {
        ToiletRegistry reg = new ToiletRegistry(e -> false);
        world.getBlockAt(5, 64, 0).setType(Material.CAULDRON);
        world.getBlockAt(5, 65, 0).setType(Material.IRON_TRAPDOOR);
        int found = ToiletDestination.scanRegion(reg, new Location(world, 0, 64, 0), 12);
        assertEquals(1, found);
        assertNotNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 12));
    }

    @Test
    public void scan_ignoresCauldronWithoutTrapdoor() {
        ToiletRegistry reg = new ToiletRegistry(e -> false);
        world.getBlockAt(5, 64, 0).setType(Material.CAULDRON); // no trapdoor above
        int found = ToiletDestination.scanRegion(reg, new Location(world, 0, 64, 0), 12);
        assertEquals(0, found);
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 12));
    }

    @Test
    public void scan_respectsRadiusCap() {
        ToiletRegistry reg = new ToiletRegistry(e -> false);
        world.getBlockAt(30, 64, 0).setType(Material.CAULDRON);
        world.getBlockAt(30, 65, 0).setType(Material.IRON_TRAPDOOR);
        ToiletDestination.scanRegion(reg, new Location(world, 0, 64, 0), 12);
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 12));
    }

    @Test
    public void scan_ignoresWaterFilledCauldron() {
        // A water-filled cauldron is NOT a toilet — the player-side sit handler
        // matches Material.CAULDRON exclusively. The scan must skip it.
        ToiletRegistry reg = new ToiletRegistry(e -> false);
        world.getBlockAt(5, 64, 0).setType(Material.WATER_CAULDRON);
        world.getBlockAt(5, 65, 0).setType(Material.IRON_TRAPDOOR);
        int found = ToiletDestination.scanRegion(reg, new Location(world, 0, 64, 0), 12);
        assertEquals(0, found);
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 12));
    }
}
