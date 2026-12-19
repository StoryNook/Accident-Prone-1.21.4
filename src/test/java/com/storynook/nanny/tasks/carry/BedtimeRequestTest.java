package com.storynook.nanny.tasks.carry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.tasks.carry.BedtimePlan.Blocker;
import com.storynook.nanny.tasks.carry.BedtimePlan.Cand;
import com.storynook.nanny.tasks.carry.BedtimePlan.Inputs;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public class BedtimeRequestTest {

    /** All clear: night, everything on, a crib found. Tests change one thing at a time. */
    private static Inputs base(boolean asked, boolean night) {
        return new Inputs(asked, night, true, true, true, true, false, false, false, false, false, false,
                Blocker.NONE);
    }

    private static Inputs with(Inputs i, java.util.function.UnaryOperator<InputsBuilder> f) {
        return f.apply(new InputsBuilder(i)).build();
    }

    /** Small helper so a test can flip single fields of the record. */
    private static final class InputsBuilder {
        boolean asked, night, carry, bed, nap, mood, cool, chair, stuck, veh, asleep, outside;
        Blocker crib;

        InputsBuilder(Inputs i) {
            asked = i.asked(); night = i.night(); carry = i.carryEnabled(); bed = i.bedtimeOn();
            nap = i.napsOn(); mood = i.moodAllows(); cool = i.onCooldown(); chair = i.inHighchair();
            stuck = i.stuck(); veh = i.inVehicle(); asleep = i.asleep(); outside = i.outsideHome();
            crib = i.cribResult();
        }

        Inputs build() {
            return new Inputs(asked, night, carry, bed, nap, mood, cool, chair, stuck, veh, asleep, outside, crib);
        }
    }

    @Test
    public void daytimeWithoutRequestDoesNotGoToBed() {
        assertEquals(Blocker.NOT_NIGHT, BedtimePlan.firstBlocker(base(false, false)));
    }

    @Test
    public void requestWorksInDaytimeAndNightWorksWithoutRequest() {
        assertEquals(Blocker.NONE, BedtimePlan.firstBlocker(base(true, false)));
        assertEquals(Blocker.NONE, BedtimePlan.firstBlocker(base(false, true)));
    }

    @Test
    public void everyOtherPreconditionStaysWhenAsked() {
        Inputs a = base(true, false);
        assertEquals(Blocker.CARRY_DISABLED, BedtimePlan.firstBlocker(with(a, b -> { b.carry = false; return b; })));
        assertEquals(Blocker.MOOD, BedtimePlan.firstBlocker(with(a, b -> { b.mood = false; return b; })));
        assertEquals(Blocker.COOLDOWN, BedtimePlan.firstBlocker(with(a, b -> { b.cool = true; return b; })));
        assertEquals(Blocker.HIGHCHAIR, BedtimePlan.firstBlocker(with(a, b -> { b.chair = true; return b; })));
        assertEquals(Blocker.STUCK, BedtimePlan.firstBlocker(with(a, b -> { b.stuck = true; return b; })));
        assertEquals(Blocker.IN_VEHICLE, BedtimePlan.firstBlocker(with(a, b -> { b.veh = true; return b; })));
        assertEquals(Blocker.ASLEEP, BedtimePlan.firstBlocker(with(a, b -> { b.asleep = true; return b; })));
        assertEquals(Blocker.OUTSIDE_HOME, BedtimePlan.firstBlocker(with(a, b -> { b.outside = true; return b; })));
        assertEquals(Blocker.NO_CRIB,
                BedtimePlan.firstBlocker(with(a, b -> { b.crib = Blocker.NO_CRIB; return b; })));
    }

    @Test
    public void theTwoSwitchesAreIndependent() {
        // Bedtime off stops the night trip but not a nap the little asked for, and the other way round.
        assertEquals(Blocker.BEDTIME_OFF,
                BedtimePlan.firstBlocker(with(base(false, true), b -> { b.bed = false; return b; })));
        assertEquals(Blocker.NONE,
                BedtimePlan.firstBlocker(with(base(true, true), b -> { b.bed = false; return b; })));
        assertEquals(Blocker.NAPS_OFF,
                BedtimePlan.firstBlocker(with(base(true, false), b -> { b.nap = false; return b; })));
        assertEquals(Blocker.NONE,
                BedtimePlan.firstBlocker(with(base(false, true), b -> { b.nap = false; return b; })));
    }

    private static Cand crib(String id, boolean occupied, boolean bed) {
        return new Cand(id, occupied, () -> bed);
    }

    @Test
    public void pickTakesTheNearestFreeCribWithABed() {
        BedtimePlan.Pick p = BedtimePlan.pick(List.of(
                crib("occupied", true, true), crib("bedless", false, false), crib("ok", false, true),
                crib("far", false, true)));
        assertEquals("ok", p.chosen().id());
        assertEquals(Blocker.NONE, p.blocker());
    }

    @Test
    public void pickExplainsWhyThereIsNone() {
        assertEquals(Blocker.NO_CRIB, BedtimePlan.pick(List.of()).blocker());
        assertEquals(Blocker.NO_CRIB, BedtimePlan.pick(null).blocker());
        assertEquals(Blocker.CRIB_OCCUPIED,
                BedtimePlan.pick(List.of(crib("a", true, true), crib("b", true, true))).blocker());
        BedtimePlan.Pick bedless = BedtimePlan.pick(List.of(crib("a", true, true), crib("b", false, false)));
        assertEquals(Blocker.NO_WHOLE_BED, bedless.blocker());
        assertNull(bedless.chosen());
    }

    @Test
    public void bedIsNotCheckedOnOccupiedCribsOrAfterAHit() {
        int[] asked = {0};
        Cand counting = new Cand("x", false, () -> { asked[0]++; return true; });
        BedtimePlan.pick(List.of(crib("a", true, true), counting, counting));
        assertEquals(1, asked[0]);
    }

    @Test
    public void requestExpiresAndClears() {
        BedtimePlan.Requests r = new BedtimePlan.Requests();
        UUID id = UUID.randomUUID();
        assertFalse(r.pending(id, 0));
        r.ask(id, 1000);
        assertTrue(r.pending(id, 1000 + BedtimePlan.Requests.TTL_MS - 1));
        assertFalse(r.pending(id, 1000 + BedtimePlan.Requests.TTL_MS));
        r.ask(id, 5000);
        r.clear(id);
        assertFalse(r.pending(id, 5001));
    }

    @Test
    public void requestsAreKeptPerLittle() {
        BedtimePlan.Requests r = new BedtimePlan.Requests();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        r.ask(a, 0);
        assertTrue(r.pending(a, 1));
        assertFalse(r.pending(b, 1));
    }

    @Test
    public void askedRestIgnoresFullStomachButEndsWhenTimeIsUp() {
        assertFalse(BedtimePlan.restEnds(true, 20, 0, 1000, 180_000L));
        assertTrue(BedtimePlan.restEnds(true, 20, 0, 180_001L, 180_000L));
        assertTrue(BedtimePlan.restEnds(false, 20, 0, 1000, 180_000L));
        assertFalse(BedtimePlan.restEnds(false, 3, 0, 1000, 180_000L));
    }
}
