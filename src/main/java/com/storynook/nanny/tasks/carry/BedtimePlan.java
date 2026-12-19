package com.storynook.nanny.tasks.carry;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Pure rules for putting a little to bed, kept apart from the game objects so they can be
 * tested. {@link CribDestination} and {@link com.storynook.nanny.tasks.CarryTask} feed in what
 * they see and act on the answer.
 */
final class BedtimePlan {

    private BedtimePlan() {}

    /** What stands between the little and the crib right now (the first one that applies). */
    enum Blocker {
        NONE("nothing, she can go"),
        NOT_NIGHT("it is daytime and nobody asked for bed"),
        CARRY_DISABLED("carrying is switched off in config.yml (Nanny.Carry.enabled)"),
        BEDTIME_OFF("the Bedtime switch is off in her Behavior menu"),
        NAPS_OFF("the Naps switch is off in her Behavior menu"),
        MOOD("her mood does not allow crib placement"),
        COOLDOWN("she gave up on a crib trip a moment ago and is waiting"),
        HIGHCHAIR("the little sits in a high chair"),
        STUCK("the little is stuck on a hyper mess and cannot be picked up"),
        IN_VEHICLE("the little is riding something"),
        ASLEEP("the little is already asleep"),
        OUTSIDE_HOME("the little is outside her home area"),
        NO_CRIB("no crib is registered in range"),
        CRIB_OCCUPIED("every crib in range has somebody in it"),
        NO_WHOLE_BED("the free cribs in range have no whole bed in them");

        final String why;

        Blocker(String why) {
            this.why = why;
        }
    }

    /** Everything the decision needs; {@code cribResult} is what the crib search found. */
    record Inputs(boolean asked, boolean night, boolean carryEnabled, boolean bedtimeOn, boolean napsOn,
                  boolean moodAllows, boolean onCooldown, boolean inHighchair, boolean stuck,
                  boolean inVehicle, boolean asleep, boolean outsideHome, Blocker cribResult) {}

    /**
     * The first thing that stops a trip to the crib, or NONE. {@code asked} (the little asked for
     * bed, see {@link Requests}) stands in for the clock and uses the Naps switch; the night uses
     * the Bedtime switch. Every other condition stays.
     */
    static Blocker firstBlocker(Inputs in) {
        if (!in.night() && !in.asked()) return Blocker.NOT_NIGHT;
        if (!in.carryEnabled()) return Blocker.CARRY_DISABLED;
        if (in.asked() ? !in.napsOn() : !in.bedtimeOn()) {
            return in.asked() ? Blocker.NAPS_OFF : Blocker.BEDTIME_OFF;
        }
        if (!in.moodAllows()) return Blocker.MOOD;
        if (in.onCooldown()) return Blocker.COOLDOWN;
        if (in.inHighchair()) return Blocker.HIGHCHAIR;
        if (in.stuck()) return Blocker.STUCK;
        if (in.inVehicle()) return Blocker.IN_VEHICLE;
        if (in.asleep()) return Blocker.ASLEEP;
        if (in.outsideHome()) return Blocker.OUTSIDE_HOME;
        return in.cribResult() == null ? Blocker.NONE : in.cribResult();
    }

    /** One crib seen by the search; {@code hasBed} is only asked when it is needed (it reads blocks). */
    record Cand(Object id, boolean occupied, BooleanSupplier hasBed) {}

    /** The crib she will use (null when none) and, if none, why. */
    record Pick(Cand chosen, Blocker blocker) {}

    /**
     * Picks the first free crib with a whole bed from a list sorted nearest first. With none, the
     * reason is the most useful one: a bedless free crib, else all taken, else no crib at all.
     */
    static Pick pick(List<Cand> nearestFirst) {
        boolean sawOccupied = false;
        boolean sawNoBed = false;
        if (nearestFirst != null) {
            for (Cand c : nearestFirst) {
                if (c.occupied()) {
                    sawOccupied = true;
                    continue;
                }
                if (c.hasBed().getAsBoolean()) return new Pick(c, Blocker.NONE);
                sawNoBed = true;
            }
        }
        if (sawNoBed) return new Pick(null, Blocker.NO_WHOLE_BED);
        if (sawOccupied) return new Pick(null, Blocker.CRIB_OCCUPIED);
        return new Pick(null, Blocker.NO_CRIB);
    }

    /**
     * Does a rest in the crib end now? An ordinary rest ends once the little is no longer
     * hungry or when the time is up; a rest the little asked for lasts the full time.
     */
    static boolean restEnds(boolean askedRest, int foodLevel, long startedAtMs, long nowMs, long restMs) {
        boolean timeUp = nowMs - startedAtMs > restMs;
        return askedRest ? timeUp : (foodLevel > 6 || timeUp);
    }

    /** "I would like to go to bed", remembered for a short while, per little. */
    static final class Requests {
        /** How long a request stays open. */
        static final long TTL_MS = 120_000L;

        private final Map<UUID, Long> until = new ConcurrentHashMap<>();

        void ask(UUID little, long nowMs) {
            if (little != null) until.put(little, nowMs + TTL_MS);
        }

        /** True while the request is open; an expired one is dropped. */
        boolean pending(UUID little, long nowMs) {
            if (little == null) return false;
            Long t = until.get(little);
            if (t == null) return false;
            if (nowMs >= t) {
                until.remove(little);
                return false;
            }
            return true;
        }

        void clear(UUID little) {
            if (little != null) until.remove(little);
        }
    }
}
