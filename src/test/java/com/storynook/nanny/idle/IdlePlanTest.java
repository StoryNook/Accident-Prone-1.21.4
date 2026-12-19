package com.storynook.nanny.idle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.idle.IdlePlan.Activity;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Coverage for {@link IdlePlan}: due jobs, variety, follow mode, toggles, pause share. */
public class IdlePlanTest {

    private static final Set<Activity> NEAR_LITTLE =
            EnumSet.of(Activity.LOOK_AROUND, Activity.GLANCE_AT_LITTLE, Activity.CHECK_ON_LITTLE, Activity.PAUSE);

    /** A well-furnished home, daytime, little 6 blocks away, everything switched on. */
    private static IdlePlan.Snapshot snap(boolean follow, boolean night, boolean settled, boolean bed,
                                          boolean stale, boolean tidy, boolean hand, double dist,
                                          Map<Activity, Long> since, Activity last) {
        return new IdlePlan.Snapshot(follow, night, settled, bed, stale, tidy, hand,
                true, true, true, true, true, dist, false, false, since, last);
    }

    private static IdlePlan.Snapshot free(Map<Activity, Long> since, Activity last) {
        return snap(false, false, false, false, false, true, true, 6.0, since, last);
    }

    @Test
    public void dueJobsComeFirst() {
        Random rng = new Random(1);
        for (int i = 0; i < 50; i++) {
            assertEquals(Activity.CHECK_STORAGE,
                    IdlePlan.next(snap(false, false, false, false, true, true, true, 6.0, new EnumMap<>(Activity.class), null), rng));
            assertEquals(Activity.SLEEP,
                    IdlePlan.next(snap(false, true, true, true, true, true, true, 6.0, new EnumMap<>(Activity.class), null), rng));
        }
    }

    @Test
    public void sleepNeedsNightSettledAndBed() {
        Random rng = new Random(2);
        for (int i = 0; i < 200; i++) {
            assertNotEquals(Activity.SLEEP, IdlePlan.next(snap(false, false, true, true, false, true, true, 6.0, new EnumMap<>(Activity.class), null), rng));
            assertNotEquals(Activity.SLEEP, IdlePlan.next(snap(false, true, false, true, false, true, true, 6.0, new EnumMap<>(Activity.class), null), rng));
            assertNotEquals(Activity.SLEEP, IdlePlan.next(snap(false, true, true, false, false, true, true, 6.0, new EnumMap<>(Activity.class), null), rng));
        }
    }

    @Test
    public void neverTheSameActivityTwiceRunning() {
        Random rng = new Random(3);
        Activity last = null;
        long now = 0;
        Map<Activity, Long> doneAt = new EnumMap<>(Activity.class);
        for (int i = 0; i < 1000; i++) {
            Map<Activity, Long> since = new EnumMap<>(Activity.class);
            for (Map.Entry<Activity, Long> e : doneAt.entrySet()) since.put(e.getKey(), now - e.getValue());
            // stale storage on and off to exercise jobs too
            Activity a = IdlePlan.next(snap(false, false, false, false, i % 7 == 0, true, true, 6.0, since, last), rng);
            assertNotEquals(last, a, "pick " + i);
            doneAt.put(a, now);
            last = a;
            now += 5_000L;
        }
    }

    @Test
    public void cooldownKeepsAnActivityOutWhileOthersAreReady() {
        Map<Activity, Long> since = new EnumMap<>(Activity.class);
        since.put(Activity.LOOK_AROUND, 1_000L);
        Random rng = new Random(4);
        for (int i = 0; i < 300; i++) {
            assertNotEquals(Activity.LOOK_AROUND, IdlePlan.next(free(since, Activity.PAUSE), rng));
        }
    }

    @Test
    public void pauseShareIsSmallWhenNothingIsDue() {
        Random rng = new Random(5);
        Activity last = null;
        long now = 0;
        Map<Activity, Long> doneAt = new EnumMap<>(Activity.class);
        int pauses = 0;
        for (int i = 0; i < 1000; i++) {
            Map<Activity, Long> since = new EnumMap<>(Activity.class);
            for (Map.Entry<Activity, Long> e : doneAt.entrySet()) since.put(e.getKey(), now - e.getValue());
            Activity a = IdlePlan.next(free(since, last), rng);
            if (a == Activity.PAUSE) pauses++;
            doneAt.put(a, now);
            last = a;
            now += 6_000L;
        }
        assertTrue(pauses < 150, "pauses: " + pauses + " of 1000");
    }

    @Test
    public void pauseShareStaysSmallInFollowMode() {
        Random rng = new Random(6);
        Activity last = null;
        long now = 0;
        Map<Activity, Long> doneAt = new EnumMap<>(Activity.class);
        int pauses = 0;
        for (int i = 0; i < 1000; i++) {
            Map<Activity, Long> since = new EnumMap<>(Activity.class);
            for (Map.Entry<Activity, Long> e : doneAt.entrySet()) since.put(e.getKey(), now - e.getValue());
            Activity a = IdlePlan.next(snap(true, false, false, true, true, true, true, 6.0, since, last), rng);
            assertTrue(NEAR_LITTLE.contains(a), "follow mode picked " + a);
            if (a == Activity.PAUSE) pauses++;
            doneAt.put(a, now);
            last = a;
            now += 6_000L;
        }
        assertTrue(pauses < 150, "pauses: " + pauses + " of 1000");
    }

    @Test
    public void followModeOnlyNearLittleThings() {
        Random rng = new Random(7);
        for (int i = 0; i < 500; i++) {
            Activity a = IdlePlan.next(snap(true, i % 2 == 0, true, true, true, true, true, 6.0 + i % 8,
                    new EnumMap<>(Activity.class), null), rng);
            assertTrue(NEAR_LITTLE.contains(a), "picked " + a);
        }
    }

    @Test
    public void toggledOffThingsAreNeverChosen() {
        Random rng = new Random(8);
        Activity last = null;
        for (int i = 0; i < 1000; i++) {
            Activity a = IdlePlan.next(snap(false, false, false, false, false, false, false, 6.0,
                    new EnumMap<>(Activity.class), last), rng);
            assertNotEquals(Activity.VISIT_STORAGE, a, "Tidy Chests is off");
            assertNotEquals(Activity.VISIT_FARM, a, "Work by Hand is off");
            last = a;
        }
    }

    @Test
    public void nothingKnownLeavesLookingAboutAndPausing() {
        IdlePlan.Snapshot s = new IdlePlan.Snapshot(false, false, false, false, false, true, true,
                false, false, false, false, false, -1.0, false, false, new EnumMap<>(Activity.class), null);
        Random rng = new Random(9);
        for (int i = 0; i < 200; i++) {
            Activity a = IdlePlan.next(s, rng);
            assertTrue(a == Activity.LOOK_AROUND || a == Activity.PAUSE, "picked " + a);
        }
    }

    @Test
    public void littleAwayMeansNoLittleActivities() {
        Random rng = new Random(10);
        for (int i = 0; i < 300; i++) {
            Activity a = IdlePlan.next(snap(false, false, false, false, false, true, true, -1.0,
                    new EnumMap<>(Activity.class), null), rng);
            assertFalse(a == Activity.GLANCE_AT_LITTLE || a == Activity.CHECK_ON_LITTLE, "picked " + a);
        }
    }

    @Test
    public void farFromLittleTendsToCheckOnThem() {
        Random rng = new Random(11);
        int check = 0;
        for (int i = 0; i < 1000; i++) {
            if (IdlePlan.next(snap(false, false, false, false, false, true, true, 25.0,
                    new EnumMap<>(Activity.class), null), rng) == Activity.CHECK_ON_LITTLE) check++;
        }
        assertTrue(check > 250, "checked on the little " + check + " times");
    }

    @Test
    public void pauseLengthIsWithinBoundsAndClamped() {
        Random rng = new Random(12);
        for (int i = 0; i < 500; i++) {
            long ms = IdlePlan.pauseMs(rng, 3, 8);
            assertTrue(ms >= 3_000L && ms <= 8_000L, "ms " + ms);
        }
        assertEquals(1_000L, IdlePlan.pauseMs(rng, 0, 0));
        long swapped = IdlePlan.pauseMs(rng, 8, 3);
        assertTrue(swapped >= 3_000L && swapped <= 8_000L);
        assertTrue(IdlePlan.pauseMs(rng, 5, 99999) <= 120_000L);
    }

    @Test
    public void sameSeedSameSequence() {
        Random a = new Random(99);
        Random b = new Random(99);
        for (int i = 0; i < 50; i++) {
            assertEquals(IdlePlan.next(free(new EnumMap<>(Activity.class), null), a),
                    IdlePlan.next(free(new EnumMap<>(Activity.class), null), b));
        }
    }

    @Test
    public void rightAfterADiaperCheckSheDoesNotCheckOnOrGlanceAtTheLittle() {
        Random rng = new Random(11);
        IdlePlan.Snapshot checked = new IdlePlan.Snapshot(false, false, false, false, false, true, true,
                true, true, true, true, true, 14.0, false, true, new EnumMap<>(Activity.class), null, 30_000L);
        assertTrue(checked.justChecked());
        assertFalse(IdlePlan.allowed(Activity.CHECK_ON_LITTLE, checked));
        assertFalse(IdlePlan.allowed(Activity.GLANCE_AT_LITTLE, checked));
        for (int i = 0; i < 300; i++) {
            Activity a = IdlePlan.next(checked, rng);
            assertNotEquals(Activity.CHECK_ON_LITTLE, a);
            assertNotEquals(Activity.GLANCE_AT_LITTLE, a);
        }
    }

    @Test
    public void aDiaperCheckLongAgoOrNeverChangesNothing() {
        IdlePlan.Snapshot old = new IdlePlan.Snapshot(false, false, false, false, false, true, true,
                true, true, true, true, true, 14.0, false, true, new EnumMap<>(Activity.class), null,
                IdlePlan.AFTER_CHECK_QUIET_MS);
        assertFalse(old.justChecked());
        assertTrue(IdlePlan.allowed(Activity.CHECK_ON_LITTLE, old));
        assertTrue(IdlePlan.allowed(Activity.GLANCE_AT_LITTLE, old));
        assertFalse(free(new EnumMap<>(Activity.class), null).justChecked());
    }
}
