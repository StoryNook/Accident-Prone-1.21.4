package com.storynook.PlayerStatsManagement;

/**
 * Pure-Java model for the staged diaper rash system.
 *
 * <p>The stored {@code rashPoints} value is reused as a METER in percent:
 * 0 = healthy, 100 = rash, 200 = bad rash, capped at 300. The meter only
 * builds while the diaper is visibly used (at or past the first stage where
 * the icon changes for the underwear type) and decays once it no longer
 * looks used.</p>
 *
 * <p>No Bukkit imports: this class is unit-testable on its own.</p>
 */
public final class RashModel {

    /** Hard cap for the meter, in percent. */
    public static final double METER_CAP = 300.0;

    /** Stages of the rash, in increasing severity. */
    public enum Stage { NONE, IRRITATED, RASH, BAD }

    /** Immutable tuning values for the model. */
    public static final class Settings {
        /** Seconds for a 100% wet diaper to add 100 meter points. */
        public final double wetFullSeconds;
        /** Seconds for a 100% messy diaper to add 100 meter points. */
        public final double messFullSeconds;
        /** Seconds to recover 100 meter points once the diaper looks clean. */
        public final double decaySeconds;
        /** Meter value at which the skin becomes irritated. */
        public final double irritatedAt;
        /** Meter value at which a rash forms. */
        public final double rashAt;
        /** Meter value at which the rash becomes bad. */
        public final double badAt;
        /** Whether a wet-only diaper may grow past the "rash" stage. */
        public final boolean wetOnlyCanGoBad;

        public Settings(double wetFullSeconds, double messFullSeconds, double decaySeconds,
                        double irritatedAt, double rashAt, double badAt, boolean wetOnlyCanGoBad) {
            this.wetFullSeconds = wetFullSeconds;
            this.messFullSeconds = messFullSeconds;
            this.decaySeconds = decaySeconds;
            this.irritatedAt = irritatedAt;
            this.rashAt = rashAt;
            this.badAt = badAt;
            this.wetOnlyCanGoBad = wetOnlyCanGoBad;
        }

        /** The shipped defaults (20 min wet, 10 min mess, 5 min recovery). */
        public static Settings defaults() {
            return new Settings(1200.0, 600.0, 300.0, 50.0, 100.0, 200.0, false);
        }
    }

    private RashModel() {
    }

    /**
     * Wetness percentage at which the diaper icon first changes for the
     * given underwear type (0 underwear, 1 pull-up, 2 diaper, 3 thick diaper).
     */
    public static int firstWetStagePercent(int underwearType) {
        switch (underwearType) {
            case 0:  return 100;
            case 1:  return 34;
            case 2:  return 25;
            case 3:  return 20;
            default: return 25;
        }
    }

    /**
     * Fullness percentage at which the diaper icon first changes for the
     * given underwear type.
     */
    public static int firstMessStagePercent(int underwearType) {
        switch (underwearType) {
            case 0:  return 100;
            case 1:  return 100;
            case 2:  return 50;
            case 3:  return 34;
            default: return 50;
        }
    }

    /**
     * Meter percent gained per second for the given diaper state.
     * Wetness and fullness are clamped to 0..100 first.
     */
    public static double ratePerSecond(int underwearType, double wetness, double fullness, Settings s) {
        double wet = Math.max(0.0, Math.min(100.0, wetness));
        double full = Math.max(0.0, Math.min(100.0, fullness));

        double wetPart = 0.0;
        if (wet >= firstWetStagePercent(underwearType)) {
            wetPart = (wet / 100.0) * (100.0 / s.wetFullSeconds);
        }

        double messPart = 0.0;
        if (full >= firstMessStagePercent(underwearType)) {
            messPart = (full / 100.0) * (100.0 / s.messFullSeconds);
        }

        return wetPart + messPart;
    }

    /**
     * Advances the meter by {@code dtSeconds}. When the rate is 0 the meter
     * decays (never below 0); otherwise it grows, capped at {@link #METER_CAP}.
     * A wet-only diaper may not grow above {@code s.badAt - 1} unless
     * {@code s.wetOnlyCanGoBad} is set; a meter already above that ceiling falls
     * toward it at the recovery rate. A negative or NaN meter is treated
     * as 0.
     */
    public static double advance(double meter, int underwearType, double wetness, double fullness,
                                 double dtSeconds, Settings s) {
        double m = meter;
        if (Double.isNaN(m) || m < 0) {
            m = 0.0;
        }
        if (m > METER_CAP) {
            m = METER_CAP;
        }

        double wet = Math.max(0.0, Math.min(100.0, wetness));
        double full = Math.max(0.0, Math.min(100.0, fullness));

        double wetPart = 0.0;
        if (wet >= firstWetStagePercent(underwearType)) {
            wetPart = (wet / 100.0) * (100.0 / s.wetFullSeconds);
        }
        double messPart = 0.0;
        if (full >= firstMessStagePercent(underwearType)) {
            messPart = (full / 100.0) * (100.0 / s.messFullSeconds);
        }

        double rate = wetPart + messPart;

        if (rate == 0.0) {
            double decayed = m - (100.0 / s.decaySeconds) * dtSeconds;
            return Math.max(0.0, decayed);
        }

        double grown = m + rate * dtSeconds;
        if (grown > METER_CAP) {
            grown = METER_CAP;
        }
        if (messPart == 0.0 && !s.wetOnlyCanGoBad) {
            double ceiling = s.badAt - 1.0;
            if (m > ceiling) {
                // Already above the ceiling (e.g. an old saved value): fall toward it at the recovery rate.
                return Math.max(ceiling, m - (100.0 / s.decaySeconds) * dtSeconds);
            }
            if (grown > ceiling) {
                grown = ceiling;
            }
        }
        return grown;
    }

    /** Maps a meter value to its stage. */
    public static Stage stageFor(double meter, Settings s) {
        if (meter >= s.badAt) {
            return Stage.BAD;
        }
        if (meter >= s.rashAt) {
            return Stage.RASH;
        }
        if (meter >= s.irritatedAt) {
            return Stage.IRRITATED;
        }
        return Stage.NONE;
    }
}