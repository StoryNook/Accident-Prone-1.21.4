package com.storynook;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

public class PlayerSizeTest {

    @Test
    public void cyclesThroughTheSizesBothWays() {
        List<Double> sizes = PlayerSize.clean(null);
        assertEquals(Arrays.asList(0.25, 0.5, 0.75, 1.0, 1.25), sizes);
        assertEquals(1.25, PlayerSize.next(sizes, 1.0, true));
        assertEquals(0.25, PlayerSize.next(sizes, 1.25, true));
        assertEquals(0.75, PlayerSize.next(sizes, 1.0, false));
        assertEquals(1.25, PlayerSize.next(sizes, 0.25, false));
        assertEquals(0.75, PlayerSize.next(sizes, 0.6, true), "an odd saved size starts from the nearest one");
    }

    @Test
    public void badConfigFallsBackAndStaysInRange() {
        assertEquals(Arrays.asList(0.5, 1.0, 2.0), PlayerSize.clean(Arrays.asList(2.0, 0.5, 1.0, 9.0, 0.01, null, 0.5)));
        assertEquals(5, PlayerSize.clean(Arrays.asList(50.0)).size());
        assertEquals("0.75x", PlayerSize.label(0.75));
        assertEquals("1x", PlayerSize.label(1.0));
    }
}
