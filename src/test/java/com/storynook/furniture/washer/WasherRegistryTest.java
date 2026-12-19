package com.storynook.furniture.washer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

public class WasherRegistryTest {

    private static Washer washer(String world, int x, int y, int z) {
        return new Washer(UUID.randomUUID(), world, x, y, z, 0f, UUID.randomUUID(), UUID.randomUUID(), null);
    }

    @Test
    public void findsByBlockAndById() {
        WasherRegistry r = new WasherRegistry();
        Washer w = washer("w", 10, 64, -3);
        r.register(w);
        assertSame(w, r.findByBlock("w", 10, 64, -3));
        assertSame(w, r.findById(w.id()));
        assertNull(r.findByBlock("w", 10, 65, -3));
        assertNull(r.findByBlock("other", 10, 64, -3));
    }

    @Test
    public void unregisterRemovesEveryIndex() {
        WasherRegistry r = new WasherRegistry();
        Washer w = washer("w", 1, 2, 3);
        r.register(w);
        r.unregister(w.id());
        assertNull(r.findById(w.id()));
        assertNull(r.findByBlock("w", 1, 2, 3));
        assertTrue(r.inChunk("w", 0, 0).isEmpty());
        r.unregister(w.id());   // twice is fine
    }

    @Test
    public void chunkUnloadForgetsOnlyThatChunk() {
        WasherRegistry r = new WasherRegistry();
        Washer a = washer("w", 1, 64, 1);        // chunk 0,0
        Washer b = washer("w", 17, 64, 1);       // chunk 1,0
        Washer c = washer("w", -1, 64, -1);      // chunk -1,-1
        r.register(a);
        r.register(b);
        r.register(c);
        assertEquals(1, r.unregisterChunk("w", 0, 0).size());
        assertNull(r.findById(a.id()));
        assertSame(b, r.findById(b.id()));
        assertSame(c, r.findById(c.id()));
        assertEquals(2, r.size());
    }

    @Test
    public void reRegisteringAMovedRecordKeepsOneEntry() {
        WasherRegistry r = new WasherRegistry();
        Washer w = washer("w", 5, 5, 5);
        r.register(w);
        Washer renewed = w.withDisplay(UUID.randomUUID());
        r.register(renewed);
        assertEquals(1, r.size());
        assertSame(renewed, r.findByBlock("w", 5, 5, 5));
    }

    @Test
    public void nearestHonoursRadiusWorldAndFilter() {
        WasherRegistry r = new WasherRegistry();
        Washer near = washer("w", 10, 64, 10);
        Washer far = washer("w", 40, 64, 10);
        Washer elsewhere = washer("nether", 11, 64, 10);
        r.register(near);
        r.register(far);
        r.register(elsewhere);
        assertSame(near, r.findNearest("w", 12, 64, 10, 10, null));
        assertNull(r.findNearest("w", 12, 64, 10, 1, null));
        assertSame(far, r.findNearest("w", 12, 64, 10, 50, x -> x == far));
        assertSame(elsewhere, r.findNearest("nether", 0, 64, 10, 20, null));
    }
}
