package com.storynook.furniture.changingtable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

public class ChangingTableRegistryFindNearestTest {

    private ServerMock server;
    private World world;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        world = new WorldMock();
        server.addWorld((WorldMock) world);
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    private static ChangingTable table(World w, int x, int y, int z) {
        return new ChangingTable(
                UUID.randomUUID(),
                w.getName(),
                x, y, z,
                0f,
                0,
                UUID.randomUUID(),
                UUID.randomUUID(),
                null);
    }

    @Test
    public void findNearestAvailable_returnsNullWhenEmpty() {
        ChangingTableRegistry reg = new ChangingTableRegistry();
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }

    @Test
    public void findNearestAvailable_picksNearestUnoccupied() {
        ChangingTableRegistry reg = new ChangingTableRegistry();
        ChangingTable near = table(world, 5, 64, 0);
        ChangingTable far  = table(world, 40, 64, 0);
        reg.register(near);
        reg.register(far);

        ChangingTable hit = reg.findNearestAvailable(new Location(world, 0, 64, 0), 50);
        assertEquals(near.id(), hit.id());
    }

    @Test
    public void findNearestAvailable_skipsOccupied() {
        ChangingTableRegistry reg = new ChangingTableRegistry();
        ChangingTable near = table(world, 5, 64, 0);
        ChangingTable far  = table(world, 40, 64, 0);
        reg.register(near);
        reg.register(far);
        // Occupy the near table
        reg.recordOccupancy(UUID.randomUUID(), near.id(), UUID.randomUUID(), UUID.randomUUID());

        ChangingTable hit = reg.findNearestAvailable(new Location(world, 0, 64, 0), 50);
        assertEquals(far.id(), hit.id());
    }

    @Test
    public void findNearestAvailable_respectsRadius() {
        ChangingTableRegistry reg = new ChangingTableRegistry();
        reg.register(table(world, 100, 64, 0));
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }
}
