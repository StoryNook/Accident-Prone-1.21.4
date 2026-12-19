package com.storynook.nanny.tasks.carry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.Test;

public class CarryShieldTest {

    private final UUID little = UUID.randomUUID();

    @Test
    public void coveredWhileCarriedAndForTheGracePeriodAfter() {
        CarryDamageShield s = new CarryDamageShield();
        assertFalse(s.covers(little, 0));
        s.carried(little, 1_000);
        assertTrue(s.covers(little, 1_500));
        s.released(little, 5_000);
        assertTrue(s.covers(little, 5_000 + CarryDamageShield.GRACE_MS - 1));
        assertFalse(s.covers(little, 5_000 + CarryDamageShield.GRACE_MS));
        assertEquals(0, s.size(), "the expired mark is dropped");
    }

    @Test
    public void aCarryNobodyRefreshesEndsByItself() {
        CarryDamageShield s = new CarryDamageShield();
        s.carried(little, 0);
        assertTrue(s.covers(little, CarryDamageShield.CARRY_MARK_MS - 1));
        assertFalse(s.covers(little, CarryDamageShield.CARRY_MARK_MS));
    }

    @Test
    public void refreshingKeepsTheCoverAlive() {
        CarryDamageShield s = new CarryDamageShield();
        s.carried(little, 0);
        s.carried(little, 9_000);
        assertTrue(s.covers(little, 15_000));
    }

    @Test
    public void releasingSomeoneNotCarriedGivesNoCover() {
        CarryDamageShield s = new CarryDamageShield();
        s.released(little, 0);
        assertFalse(s.covers(little, 1));
        assertEquals(0, s.size());
    }

    @Test
    public void releaseNeverExtendsAnAlreadyShorterCover() {
        CarryDamageShield s = new CarryDamageShield();
        s.carried(little, 0);
        s.released(little, 0);
        s.released(little, 1_500);   // a second release must not push the end out to 3500
        assertFalse(s.covers(little, CarryDamageShield.GRACE_MS));
    }

    @Test
    public void forgetEndsItAtOnce() {
        CarryDamageShield s = new CarryDamageShield();
        s.carried(little, 0);
        s.forget(little);
        assertFalse(s.covers(little, 1));
    }

    @Test
    public void onlyTheCausesOfTheCarryItselfAreCancelled() {
        assertTrue(CarryDamageShield.cancels(DamageCause.SUFFOCATION));
        assertTrue(CarryDamageShield.cancels(DamageCause.CONTACT));
        assertTrue(CarryDamageShield.cancels(DamageCause.FLY_INTO_WALL));
        assertTrue(CarryDamageShield.cancels(DamageCause.CRAMMING));
        assertTrue(CarryDamageShield.cancels(DamageCause.FALL));
        assertFalse(CarryDamageShield.cancels(DamageCause.ENTITY_ATTACK));
        assertFalse(CarryDamageShield.cancels(DamageCause.FIRE));
        assertFalse(CarryDamageShield.cancels(DamageCause.FIRE_TICK));
        assertFalse(CarryDamageShield.cancels(DamageCause.LAVA));
        assertFalse(CarryDamageShield.cancels(DamageCause.DROWNING));
        assertFalse(CarryDamageShield.cancels(DamageCause.VOID));
        assertFalse(CarryDamageShield.cancels(DamageCause.PROJECTILE));
        assertFalse(CarryDamageShield.cancels(null));
    }

    @Test
    public void headCellTimerStartsKeepsAndResets() {
        assertEquals(0L, CarryComfort.blockedSince(0L, false, 100));
        assertEquals(100L, CarryComfort.blockedSince(0L, true, 100));
        assertEquals(100L, CarryComfort.blockedSince(100L, true, 900));
        assertEquals(0L, CarryComfort.blockedSince(100L, false, 900));
    }

    @Test
    public void stuckOnlyAfterTheLimitThenRepathOnceThenSetDown() {
        long start = 10_000L;
        assertEquals(CarryComfort.Action.NONE, CarryComfort.decide(0L, 99_999, 0));
        assertEquals(CarryComfort.Action.NONE,
                CarryComfort.decide(start, start + CarryComfort.HEAD_BLOCKED_LIMIT_MS - 1, 0));
        assertEquals(CarryComfort.Action.REPATH,
                CarryComfort.decide(start, start + CarryComfort.HEAD_BLOCKED_LIMIT_MS, 0));
        assertEquals(CarryComfort.Action.SET_DOWN,
                CarryComfort.decide(start, start + CarryComfort.HEAD_BLOCKED_LIMIT_MS, CarryComfort.MAX_REPATHS));
    }
}
