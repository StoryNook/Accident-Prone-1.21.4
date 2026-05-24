package com.storynook.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

public class CribRegistryFindNearestAvailableTest {

    private ServerMock server;
    private WorldMock world;
    private CribRegistry registry;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        world = new WorldMock();
        world.setName("world");
        server.addWorld(world);
        registry = new CribRegistry();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    private static Crib crib(int x, int y, int z) {
        return new Crib(
            UUID.randomUUID(),
            "world", x, y, z,
            0.0f, 0,
            x, y - 1, z,
            x, y, z + 1,
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    public void findNearestAvailableCrib_returnsNullWhenEmpty() {
        assertNull(registry.findNearestAvailableCrib(new Location(world, 0, 64, 0), 50.0));
    }

    @Test
    public void findNearestAvailableCrib_picksNearestUnoccupied() {
        Crib near = crib(5, 64, 0);
        Crib far  = crib(40, 64, 0);
        registry.register(near);
        registry.register(far);

        Crib hit = registry.findNearestAvailableCrib(new Location(world, 0, 64, 0), 50.0);
        assertEquals(near.id(), hit.id());
    }

    @Test
    public void findNearestAvailableCrib_skipsOccupied() {
        Crib near = crib(5, 64, 0);
        Crib far  = crib(40, 64, 0);
        registry.register(near);
        registry.register(far);
        registry.containLittle(UUID.randomUUID(), near.id());

        Crib hit = registry.findNearestAvailableCrib(new Location(world, 0, 64, 0), 50.0);
        assertEquals(far.id(), hit.id());
    }

    @Test
    public void findNearestAvailableCrib_respectsRadius() {
        registry.register(crib(100, 64, 0));
        assertNull(registry.findNearestAvailableCrib(new Location(world, 0, 64, 0), 50.0));
    }

    @Test
    public void findNearestAvailableCrib_filtersByWorld() {
        registry.register(crib(5, 64, 0));            // worldName "world"
        WorldMock nether = new WorldMock();
        nether.setName("nether");
        server.addWorld(nether);
        assertNull(registry.findNearestAvailableCrib(new Location(nether, 0, 64, 0), 50.0));
    }
}
