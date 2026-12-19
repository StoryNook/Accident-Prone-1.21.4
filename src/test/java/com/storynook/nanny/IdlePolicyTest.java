package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Plain-Java coverage for {@link IdlePolicy#isNight}. */
public class IdlePolicyTest {

    @Test
    public void isNight_dayAndNightBoundaries() {
        assertEquals(false, IdlePolicy.isNight(0L), "dawn is day");
        assertEquals(false, IdlePolicy.isNight(12999L), "one tick before night");
        assertEquals(true, IdlePolicy.isNight(13000L), "night starts here");
        assertEquals(true, IdlePolicy.isNight(22999L), "last tick of night");
        assertEquals(false, IdlePolicy.isNight(23000L), "night is over");
    }

    @Test
    public void isNight_nextDayNight() {
        assertEquals(true, IdlePolicy.isNight(37000L), "37000 - 24000 = 13000, night again");
    }
}
