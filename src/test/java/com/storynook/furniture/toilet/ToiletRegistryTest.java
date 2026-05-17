package com.storynook.furniture.toilet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.function.Predicate;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

public class ToiletRegistryTest {

    private ServerMock server;
    private World world;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        WorldMock w = new WorldMock();
        w.setName("world");
        server.addWorld(w);
        world = w;
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    @Test
    public void emptyRegistry_findNearestReturnsNull() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }

    @Test
    public void register_thenFindNearestReturnsIt() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        ToiletEntry e = new ToiletEntry(world.getName(), 5, 64, 0);
        reg.register(e);
        ToiletEntry hit = reg.findNearestAvailable(new Location(world, 0, 64, 0), 50);
        assertNotNull(hit);
        assertEquals(e, hit);
    }

    @Test
    public void unregister_removesEntry() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        ToiletEntry e = new ToiletEntry(world.getName(), 5, 64, 0);
        reg.register(e);
        reg.unregister(e);
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }

    @Test
    public void findNearestAvailable_picksNearest() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        ToiletEntry near = new ToiletEntry(world.getName(), 5, 64, 0);
        ToiletEntry far  = new ToiletEntry(world.getName(), 40, 64, 0);
        reg.register(near);
        reg.register(far);
        assertEquals(near, reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }

    @Test
    public void findNearestAvailable_skipsOccupied() {
        ToiletEntry near = new ToiletEntry(world.getName(), 5, 64, 0);
        ToiletEntry far  = new ToiletEntry(world.getName(), 40, 64, 0);
        Predicate<ToiletEntry> occupied = e -> e.equals(near);
        ToiletRegistry reg = new ToiletRegistry(occupied);
        reg.register(near);
        reg.register(far);
        assertEquals(far, reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }

    @Test
    public void findNearestAvailable_respectsRadius() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        reg.register(new ToiletEntry(world.getName(), 100, 64, 0));
        assertNull(reg.findNearestAvailable(new Location(world, 0, 64, 0), 50));
    }

    @Test
    public void registeringSameKeyTwice_isIdempotent() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        ToiletEntry e = new ToiletEntry(world.getName(), 5, 64, 0);
        reg.register(e);
        reg.register(e);
        assertEquals(1, reg.size());
    }

    @Test
    public void findNearestAvailable_filtersByWorld() {
        ToiletRegistry reg = new ToiletRegistry(u -> false);
        reg.register(new ToiletEntry("world", 5, 64, 0));
        WorldMock nether = new WorldMock();
        nether.setName("nether");
        server.addWorld(nether);
        assertNull(reg.findNearestAvailable(new Location(nether, 0, 64, 0), 50));
    }
}
