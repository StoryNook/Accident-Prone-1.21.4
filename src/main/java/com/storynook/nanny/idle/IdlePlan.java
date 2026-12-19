package com.storynook.nanny.idle;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Pure decision: what does the Nanny do next when nothing else needs her? No
 * Bukkit imports, so it is unit-testable with a seeded {@link Random}.
 *
 * <p>The caller ({@link com.storynook.nanny.tasks.IdleTask}) fills a cheap
 * {@link Snapshot} from what the home scanner already knows (counts of known
 * blocks, no world scans) and asks for the next activity. Order of rules:
 * <ol>
 *   <li>Real jobs that are due: sleep at night, then a chest she has not looked
 *       into for a while. Never when she is following the little, never twice
 *       in a row.</li>
 *   <li>Otherwise one "alive" activity picked by weight: walk to a point of
 *       interest at home, look around, glance at or check on the little. Never
 *       the one she just did, and not one that is still on its cooldown (unless
 *       every choice is on cooldown).</li>
 *   <li>{@link Activity#PAUSE} (standing still) is a small share only; every
 *       activity is followed by a short pause anyway, see {@link #pauseMs}.</li>
 * </ol>
 * Jobs the arbiter runs as their own tasks (tidying, harvesting, laundry,
 * diapers, feeding, discipline, carrying, requests from chat or the AI) have a
 * higher priority than idling and never reach this class.
 */
public final class IdlePlan {

    private IdlePlan() {}

    /** One thing she can do while idle. */
    public enum Activity {
        /** Lie down in a free bed (night, everybody settled). A job. */
        SLEEP(0, 0, true),
        /** Walk to a chest or furnace she has not looked into for a while. A job. */
        CHECK_STORAGE(0, 20_000, true),
        /** Walk to a chest. */
        VISIT_STORAGE(3, 60_000, false),
        /** Walk to the furnace or crafting table. */
        VISIT_KITCHEN(3, 60_000, false),
        /** Walk to the edge of the farm. */
        VISIT_FARM(3, 90_000, false),
        /** Walk to a door. */
        VISIT_DOOR(2, 60_000, false),
        /** Walk to a bed (without lying in it). */
        VISIT_BED(2, 90_000, false),
        /** Turn her head and look around. */
        LOOK_AROUND(4, 15_000, false),
        /** Look at the little. */
        GLANCE_AT_LITTLE(4, 20_000, false),
        /** Walk over to the little. */
        CHECK_ON_LITTLE(3, 45_000, false),
        /** Stand still for a moment. */
        PAUSE(1, 0, false);

        /** Base weight among the "alive" activities (0 = never picked that way). */
        final int weight;
        /** How long before she does it again (milliseconds). */
        final long cooldownMs;
        /** A real job: picked before any "alive" activity when due. */
        final boolean job;

        Activity(int weight, long cooldownMs, boolean job) {
            this.weight = weight;
            this.cooldownMs = cooldownMs;
            this.job = job;
        }

        /** Whether this is a real job rather than light "alive" behaviour. */
        public boolean isJob() { return job; }
    }

    /**
     * What she can see of her situation. Booleans are "known and doable now";
     * the caller leaves out anything it cannot do cheaply.
     *
     * @param followMode       she is in follow mode: only things near the little
     * @param night            night in her world
     * @param littlesSettled   every little nearby is in bed (or none around)
     * @param hasFreeBed       a free bed she may lie in
     * @param hasStaleStorage  a chest/furnace unlooked-into for a while is in reach
     * @param tidyOn           the "Tidy Chests" toggle
     * @param handWorkOn       the "Work by Hand" toggle
     * @param hasStorage       a chest is known at home
     * @param hasKitchen       a furnace or crafting table is known at home
     * @param hasFarm          farmland is known at home
     * @param hasDoor          a door is known at home
     * @param hasBedSpot       a bed is known at home
     * @param littleDistance   distance to the little, negative when none around
     * @param littleAsleep     the little is asleep
     * @param strict           her mood is Strict or Warden
     * @param sinceMs          milliseconds since she last did each activity (missing = not yet)
     * @param last             the activity she did last, or null
     * @param sinceDiaperCheckMs milliseconds since she last checked a diaper (negative or huge: not lately);
     *                         right after one she does not walk over to "check on" the little or glance at them
     */
    public record Snapshot(boolean followMode, boolean night, boolean littlesSettled,
                           boolean hasFreeBed, boolean hasStaleStorage,
                           boolean tidyOn, boolean handWorkOn,
                           boolean hasStorage, boolean hasKitchen, boolean hasFarm,
                           boolean hasDoor, boolean hasBedSpot,
                           double littleDistance, boolean littleAsleep, boolean strict,
                           Map<Activity, Long> sinceMs, Activity last, long sinceDiaperCheckMs) {

        /** A snapshot with no diaper check lately. */
        public Snapshot(boolean followMode, boolean night, boolean littlesSettled,
                        boolean hasFreeBed, boolean hasStaleStorage,
                        boolean tidyOn, boolean handWorkOn,
                        boolean hasStorage, boolean hasKitchen, boolean hasFarm,
                        boolean hasDoor, boolean hasBedSpot,
                        double littleDistance, boolean littleAsleep, boolean strict,
                        Map<Activity, Long> sinceMs, Activity last) {
            this(followMode, night, littlesSettled, hasFreeBed, hasStaleStorage, tidyOn, handWorkOn,
                    hasStorage, hasKitchen, hasFarm, hasDoor, hasBedSpot, littleDistance, littleAsleep,
                    strict, sinceMs, last, Long.MAX_VALUE);
        }

        /** She has just looked at a little's diaper (see {@link IdlePlan#AFTER_CHECK_QUIET_MS}). */
        public boolean justChecked() {
            return sinceDiaperCheckMs >= 0 && sinceDiaperCheckMs < AFTER_CHECK_QUIET_MS;
        }
    }

    /** After a diaper check she does not walk over to check on the little, or glance at them, for this long. */
    public static final long AFTER_CHECK_QUIET_MS = 120_000L;

    /** The little counts as "near" for looking at them within this many blocks. */
    public static final double NEAR = 16.0;
    /** Further than this the little is worth walking over to. */
    public static final double COMPANY_DISTANCE = 10.0;
    /** Closer than this there is no need to walk over. */
    private static final double TOO_CLOSE = 3.0;

    /**
     * Whether an activity may be chosen at all in this snapshot (toggles,
     * follow mode, what she knows, who is around). Cooldowns and the
     * no-repeat rule are applied separately.
     */
    public static boolean allowed(Activity a, Snapshot s) {
        boolean littleThere = s.littleDistance() >= 0.0;
        boolean littleNear = littleThere && s.littleDistance() <= NEAR;
        switch (a) {
            case SLEEP:
                return !s.followMode() && s.night() && s.littlesSettled() && s.hasFreeBed();
            case CHECK_STORAGE:
                return !s.followMode() && s.hasStaleStorage();
            case VISIT_STORAGE:
                return !s.followMode() && s.tidyOn() && s.hasStorage();
            case VISIT_KITCHEN:
                return !s.followMode() && s.hasKitchen();
            case VISIT_FARM:
                return !s.followMode() && s.handWorkOn() && s.hasFarm() && !s.night();
            case VISIT_DOOR:
                return !s.followMode() && s.hasDoor();
            case VISIT_BED:
                return !s.followMode() && s.hasBedSpot();
            case LOOK_AROUND:
                return true;
            case GLANCE_AT_LITTLE:
                return littleNear && !s.justChecked();
            case CHECK_ON_LITTLE:
                return littleThere && !s.justChecked() && s.littleDistance() > TOO_CLOSE
                        && (!s.followMode() || s.littleDistance() <= NEAR);
            case PAUSE:
                return true;
            default:
                return false;
        }
    }

    private static boolean ready(Activity a, Snapshot s) {
        Long since = s.sinceMs() == null ? null : s.sinceMs().get(a);
        return since == null || since >= a.cooldownMs;
    }

    private static int weight(Activity a, Snapshot s) {
        int w = a.weight * 10;
        switch (a) {
            case LOOK_AROUND -> { if (s.littleAsleep()) w /= 2; }
            case GLANCE_AT_LITTLE -> { if (!s.strict()) w += 10; }
            case CHECK_ON_LITTLE -> {
                if (s.littleAsleep()) w += 10;
                if (s.strict()) w += 10;
                if (s.littleDistance() > COMPANY_DISTANCE) w *= 3;
            }
            case VISIT_DOOR -> { if (s.night() && !s.littlesSettled()) w += 10; }
            case PAUSE -> w = 10;
            default -> { }
        }
        return Math.max(w, 0);
    }

    /**
     * The next activity.
     *
     * @param s   the snapshot
     * @param rng seeded by tests, shared by the caller otherwise
     * @return the chosen activity; never the same as {@code s.last()} unless nothing else is possible
     */
    public static Activity next(Snapshot s, Random rng) {
        // 1. Real jobs that are due, in order.
        for (Activity job : new Activity[] {Activity.SLEEP, Activity.CHECK_STORAGE}) {
            if (job != s.last() && allowed(job, s) && ready(job, s)) return job;
        }
        // 2. Alive behaviour: ready ones first, then any that is merely allowed.
        List<Activity> pool = new ArrayList<>();
        for (Activity a : Activity.values()) {
            if (a.job || a == Activity.PAUSE || a == s.last()) continue;
            if (allowed(a, s) && ready(a, s)) pool.add(a);
        }
        boolean cooled = false;
        if (pool.isEmpty()) {
            cooled = true;
            for (Activity a : Activity.values()) {
                if (a.job || a == Activity.PAUSE || a == s.last()) continue;
                if (allowed(a, s)) pool.add(a);
            }
        }
        if (pool.isEmpty()) return Activity.PAUSE;
        // PAUSE joins the draw with a small weight, unless she has only just paused.
        int total = 0;
        int[] w = new int[pool.size()];
        for (int i = 0; i < w.length; i++) {
            w[i] = weight(pool.get(i), s);
            total += w[i];
        }
        int pauseW = (s.last() == Activity.PAUSE || cooled) ? 0 : weight(Activity.PAUSE, s);
        int roll = rng.nextInt(total + pauseW);
        if (roll >= total) return Activity.PAUSE;
        for (int i = 0; i < w.length; i++) {
            roll -= w[i];
            if (roll < 0) return pool.get(i);
        }
        return pool.get(pool.size() - 1);
    }

    /**
     * The short pause after an activity (and the length of a bare PAUSE).
     * Bounds are clamped to 1..120 seconds and swapped if reversed.
     */
    public static long pauseMs(Random rng, int minSeconds, int maxSeconds) {
        int lo = Math.max(1, Math.min(120, Math.min(minSeconds, maxSeconds)));
        int hi = Math.max(1, Math.min(120, Math.max(minSeconds, maxSeconds)));
        long ms = lo * 1000L;
        if (hi > lo) ms += rng.nextInt((hi - lo) * 1000 + 1);
        return ms;
    }

    /** A new empty history map. */
    public static Map<Activity, Long> newHistory() {
        return new EnumMap<>(Activity.class);
    }
}
