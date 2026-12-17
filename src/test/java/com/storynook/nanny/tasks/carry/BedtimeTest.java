package com.storynook.nanny.tasks.carry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class BedtimeTest {
    @Test
    public void nightIsWhenAPlayerCanSleep() {
        assertFalse(CribDestination.isNightTime(1000));
        assertFalse(CribDestination.isNightTime(12541));
        assertTrue(CribDestination.isNightTime(12542));
        assertTrue(CribDestination.isNightTime(18000));
        assertFalse(CribDestination.isNightTime(23460));
        assertTrue(CribDestination.isNightTime(24000 + 13000));
    }
}
