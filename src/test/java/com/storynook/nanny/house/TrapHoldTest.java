package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.home.HomeMap;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrapHoldTest {

    private static TrapHold sample(boolean noticed, List<HomeMap.Pos> cell) {
        return new TrapHold(UUID.fromString("11111111-2222-3333-4444-555555555555"), "world",
                10, -64, -3, true, false, 1_780_000_123_456L, noticed, cell);
    }

    @Test void roundTripWithCell() {
        TrapHold h = sample(false, List.of(new HomeMap.Pos(1, 2, 3), new HomeMap.Pos(1, 3, 3)));
        assertEquals(h, TrapHold.decode(h.encode()));
    }

    @Test void roundTripNoticedEmptyCell() {
        TrapHold h = sample(true, List.of());
        TrapHold back = TrapHold.decode(h.encode());
        assertEquals(h, back);
        assertTrue(back.noticed());
        assertTrue(back.cell().isEmpty());
    }

    @Test void bareWorldNameWithSemicolonStaysReadable() {
        TrapHold h = new TrapHold(UUID.randomUUID(), "a;b", 0, 0, 0, true, true, 5L, false, null);
        TrapHold back = TrapHold.decode(h.encode());
        assertEquals("a_b", back.world());
    }

    @Test void badLinesGiveNull() {
        assertNull(TrapHold.decode(null));
        assertNull(TrapHold.decode(""));
        assertNull(TrapHold.decode("nonsense"));
        assertNull(TrapHold.decode("not-a-uuid;w;1,2,3;L;1;5;O;"));
        assertNull(TrapHold.decode("11111111-2222-3333-4444-555555555555;w;1,2;L;1;5;O;"));
        assertNull(TrapHold.decode("11111111-2222-3333-4444-555555555555;w;1,2,3;X;1;5;O;"));
        assertNull(TrapHold.decode("11111111-2222-3333-4444-555555555555;w;1,2,3;L;1;soon;O;"));
        assertNull(TrapHold.decode("11111111-2222-3333-4444-555555555555;w;1,2,3;L;1;5;O;1,2"));
    }
}
