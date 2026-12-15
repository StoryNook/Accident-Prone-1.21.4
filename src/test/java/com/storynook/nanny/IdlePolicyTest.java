package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link IdlePolicy}: when it is night, what she
 * decides to do with herself at home, and how long she pauses afterwards.
 */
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

    @Test
    public void choose_nightSettledBedIsSleep() {
        assertEquals(IdlePolicy.Choice.SLEEP,
                IdlePolicy.choose(true, true, true, false, 12.0, 1));
    }

    @Test
    public void choose_nightWithoutBedIsNotSleep() {
        assertNotEquals(IdlePolicy.Choice.SLEEP,
                IdlePolicy.choose(true, true, false, false, 12.0, 1));
    }

    @Test
    public void choose_nightWithLittlesAwakeIsNotSleep() {
        assertNotEquals(IdlePolicy.Choice.SLEEP,
                IdlePolicy.choose(true, false, true, false, 12.0, 1));
    }

    @Test
    public void choose_staleStorageOnTwoOfThreeRolls() {
        assertEquals(IdlePolicy.Choice.CHECK_STORAGE,
                IdlePolicy.choose(false, false, true, true, 12.0, 1));
        assertNotEquals(IdlePolicy.Choice.CHECK_STORAGE,
                IdlePolicy.choose(false, false, true, true, 12.0, 3),
                "roll 3 is divisible by 3: not a chest trip");
    }

    @Test
    public void choose_farLittleIsKeepCompany() {
        assertEquals(IdlePolicy.Choice.KEEP_COMPANY,
                IdlePolicy.choose(false, false, true, false, 12.0, 1));
    }

    @Test
    public void choose_noLittleAroundNeverKeepsCompany() {
        // -1 means "no little around": she cannot walk to them.
        for (int roll = 0; roll < 6; roll++) {
            assertNotEquals(IdlePolicy.Choice.KEEP_COMPANY,
                    IdlePolicy.choose(false, false, true, false, -1.0, roll));
        }
    }

    @Test
    public void choose_nearLittlePottersOrStays() {
        assertEquals(IdlePolicy.Choice.POTTER,
                IdlePolicy.choose(false, false, true, false, 3.0, 2));
        assertEquals(IdlePolicy.Choice.STAY,
                IdlePolicy.choose(false, false, true, false, 3.0, 1));
    }

    @Test
    public void pauseMs_sleepIsImmediate() {
        assertEquals(0L, IdlePolicy.pauseMs(IdlePolicy.Choice.SLEEP, 7));
    }

    @Test
    public void pauseMs_stayIsTwentySeconds() {
        assertEquals(20_000L, IdlePolicy.pauseMs(IdlePolicy.Choice.STAY, 7));
    }

    @Test
    public void pauseMs_othersAreFifteenToThirtyFourSeconds() {
        for (int roll = -5; roll <= 40; roll++) {
            long potter = IdlePolicy.pauseMs(IdlePolicy.Choice.POTTER, roll);
            long check = IdlePolicy.pauseMs(IdlePolicy.Choice.CHECK_STORAGE, roll);
            long company = IdlePolicy.pauseMs(IdlePolicy.Choice.KEEP_COMPANY, roll);
            assertTrue(potter >= 15_000L && potter <= 34_000L, "POTTER roll " + roll + " = " + potter);
            assertTrue(check >= 15_000L && check <= 34_000L, "CHECK_STORAGE roll " + roll + " = " + check);
            assertTrue(company >= 15_000L && company <= 34_000L, "KEEP_COMPANY roll " + roll + " = " + company);
        }
    }
}