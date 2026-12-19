package com.storynook.nanny;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.storynook.nanny.DisciplineDispatcher.Band;

/**
 * The "delayed change" punishment (pure, no Bukkit, unit tested): while it runs, a Strict or Warden
 * Nanny does not change the little the moment the change threshold is reached; she first waits an
 * extra delay, longer the worse the score. She never delays past a safety valve: a little stuck on
 * a hyper mess is left to the existing hold timer (HyperMessWait), and once the rash has formed the
 * delay ends unless the server allows more. A caregiver or the owner changing the little by hand is
 * not touched by any of this (only her own change task asks).
 */
public final class ChangeDelay {

    private ChangeDelay() {}

    /** The capability-style action name used on the discipline ladder. */
    public static final String ACTION = "DELAYED_CHANGE";

    public enum Reason { NOT_DELAYING, NOT_STERN, STUCK, RASH, ELAPSED, WAITING }

    public record Verdict(boolean waiting, long remainingMs, Reason reason) {}

    /**
     * The extra wait at this band, in minutes: {@code mild} at the mildest band (WARN, and below it),
     * {@code worst} at SEVERE and the floor, in even steps between. Never negative.
     */
    public static int delayMinutes(Band band, int mild, int worst) {
        int idx;
        if (band == null) idx = 0;
        else switch (band) {
            case MODERATE: idx = 1; break;
            case SERIOUS:  idx = 2; break;
            case SEVERE:
            case FLOOR:    idx = 3; break;
            default:       idx = 0; break;
        }
        return Math.max(0, Math.round(mild + (worst - mild) * (idx / 3f)));
    }

    /** The messy diaper has reached the hyper-mess stage: sagging is on and it holds a whole mess (100) or more. */
    public static final double HYPER_MESS_FULLNESS = 100.0;

    /** Whether the diaper is at the hyper-mess stage (stuck counts too). */
    public static boolean hyperMessStage(boolean sagOn, double diaperFullness, boolean stuck) {
        return stuck || (sagOn && diaperFullness >= HYPER_MESS_FULLNESS);
    }

    /** How recent a hit by a mob or another player counts as "being attacked". */
    public static final long DANGER_WINDOW_MS = 10_000L;

    /**
     * She must not make a little wait for a change when the diaper is at the hyper-mess stage and the
     * little is being attacked (hit by a mob or another player within {@link #DANGER_WINDOW_MS}): the
     * delay (and the hold in {@link HyperMessWait}) steps aside and she changes them promptly. An
     * ordinary diaper, or a little not under attack, keeps the delay.
     *
     * @param sinceHitMs milliseconds since the last such hit (a negative number or Long.MAX_VALUE: never)
     */
    public static boolean dangerOverride(boolean hyperMess, long sinceHitMs) {
        return hyperMess && sinceHitMs >= 0 && sinceHitMs <= DANGER_WINDOW_MS;
    }

    /** The wait that applies: none when {@link #dangerOverride}, else the band's wait (never negative). */
    public static long effectiveDelayMs(long delayMs, boolean hyperMess, long sinceHitMs) {
        return dangerOverride(hyperMess, sinceHitMs) ? 0L : Math.max(0L, delayMs);
    }

    /**
     * @param delaying       the punishment is running for this little
     * @param stern          her mood is Strict or Warden
     * @param stuck          the little is stuck on a hyper mess (the existing hold timer rules then)
     * @param rashFormed     the rash meter has reached the rash stage
     * @param allowRash      the server lets the delay go on past that
     * @param neededForMs    how long the change has been needed
     * @param delayMs        the extra wait for the band
     */
    public static Verdict decide(boolean delaying, boolean stern, boolean stuck, boolean rashFormed,
                                 boolean allowRash, long neededForMs, long delayMs) {
        if (!delaying) return new Verdict(false, 0, Reason.NOT_DELAYING);
        if (!stern) return new Verdict(false, 0, Reason.NOT_STERN);
        if (stuck) return new Verdict(false, 0, Reason.STUCK);
        if (rashFormed && !allowRash) return new Verdict(false, 0, Reason.RASH);
        long left = delayMs - Math.max(0, neededForMs);
        if (left <= 0) return new Verdict(false, 0, Reason.ELAPSED);
        return new Verdict(true, left, Reason.WAITING);
    }

    /** "under a minute", "about 2 minutes": plain words for the time left, rounded up. */
    public static String remainingWords(long ms) {
        if (ms <= 60_000L) return "under a minute";
        long mins = (ms + 59_999L) / 60_000L;
        return "about " + mins + " minutes";
    }

    /** How long each little's change has been needed (a change that is not needed resets it). Main thread. */
    public static final class Tracker {
        private final Map<UUID, Long> since = new HashMap<>();

        public long neededFor(UUID little, boolean needed, long now) {
            if (!needed) {
                since.remove(little);
                return 0L;
            }
            Long t = since.computeIfAbsent(little, k -> now);
            return now - t;
        }

        public void forget(UUID little) {
            since.remove(little);
        }
    }
}
