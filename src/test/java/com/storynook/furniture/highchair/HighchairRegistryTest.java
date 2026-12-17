package com.storynook.furniture.highchair;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HighchairRegistryTest {

    @AfterEach
    public void reset() {
        HighchairRegistry.resetForTesting();
    }

    private static Highchair sample(int x, int y, int z) {
        return new Highchair(
            UUID.randomUUID(),
            "world",
            x, y, z,
            0.0f, 0,
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID()
        );
    }

    @Test
    public void registerThenFindById_returnsSame() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair h = sample(10, 64, 20);
        reg.register(h);
        assertSame(h, reg.findById(h.id()));
    }

    @Test
    public void findByOriginBlock_returnsRegisteredHighchair() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair h = sample(10, 64, 20);
        reg.register(h);
        assertSame(h, reg.findByOriginBlock("world", 10, 64, 20));
    }

    @Test
    public void findByOriginBlock_returnsNullForUnregistered() {
        HighchairRegistry reg = new HighchairRegistry();
        assertNull(reg.findByOriginBlock("world", 0, 0, 0));
    }

    @Test
    public void unregister_removesIt() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair h = sample(10, 64, 20);
        reg.register(h);
        reg.unregister(h.id());
        assertNull(reg.findById(h.id()));
        assertNull(reg.findByOriginBlock("world", 10, 64, 20));
    }

    @Test
    public void findByChunk_returnsAllInChunk() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair a = sample(10, 64, 20);
        Highchair b = sample(11, 64, 21);
        Highchair c = sample(50, 64, 50);
        reg.register(a);
        reg.register(b);
        reg.register(c);
        assertEquals(2, reg.findByChunk("world", 0, 1).size());
    }

    @Test
    public void unregisterChunk_clearsAllInChunk() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair a = sample(10, 64, 20);
        Highchair b = sample(11, 64, 21);
        reg.register(a);
        reg.register(b);
        reg.unregisterChunk("world", 0, 1);
        assertNull(reg.findById(a.id()));
        assertNull(reg.findById(b.id()));
    }

    @Test
    public void seatThenReleaseLittle_clearsOccupancy() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair h = sample(0, 64, 0);
        reg.register(h);
        UUID little = UUID.randomUUID();
        UUID placer = UUID.randomUUID();
        reg.recordSeating(little, h.id(), HighchairRegistry.LockMode.LOCKED, placer);

        assertEquals(h.id(), reg.highchairIdForLittle(little));
        assertEquals(HighchairRegistry.LockMode.LOCKED, reg.lockModeForLittle(little));
        assertEquals(placer, reg.placerForLittle(little));
        assertTrue(reg.containedLittles().contains(little));

        reg.clearSeating(little);

        assertNull(reg.highchairIdForLittle(little));
        assertNull(reg.lockModeForLittle(little));
        assertNull(reg.placerForLittle(little));
        assertFalse(reg.containedLittles().contains(little));
    }

    @Test
    public void unregisterHighchair_clearsOccupancyOfLittlesInIt() {
        HighchairRegistry reg = new HighchairRegistry();
        Highchair h = sample(0, 64, 0);
        reg.register(h);
        UUID little = UUID.randomUUID();
        reg.recordSeating(little, h.id(), HighchairRegistry.LockMode.SELF, null);

        reg.unregister(h.id());

        assertNull(reg.highchairIdForLittle(little));
    }

    @org.junit.jupiter.api.Test
    public void nearestFreeChairSkipsTakenAndFarOnes() {
        HighchairRegistry r = new HighchairRegistry();
        java.util.UUID near = java.util.UUID.randomUUID(), far = java.util.UUID.randomUUID();
        java.util.UUID o = java.util.UUID.randomUUID();
        r.register(new Highchair(near, "world", 5, 64, 5, 0f, 0, java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), o));
        r.register(new Highchair(far, "world", 15, 64, 5, 0f, 0, java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), o));
        org.junit.jupiter.api.Assertions.assertEquals(near, r.findNearestFree("world", 4, 64, 5, 20).id());
        java.util.UUID little = java.util.UUID.randomUUID();
        r.recordSeating(little, near, HighchairRegistry.LockMode.SELF, null);
        org.junit.jupiter.api.Assertions.assertEquals(far, r.findNearestFree("world", 4, 64, 5, 20).id());
        org.junit.jupiter.api.Assertions.assertNull(r.findNearestFree("world", 4, 64, 5, 5));
        org.junit.jupiter.api.Assertions.assertNull(r.findNearestFree("nether", 4, 64, 5, 20));
    }
}
