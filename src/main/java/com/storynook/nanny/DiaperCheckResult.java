package com.storynook.nanny;

/**
 * What a diaper check found and which written line fits it (pure, no Bukkit, unit tested). The
 * thresholds are the ones of the caregiver's check (the {@code /check} command and the sneak
 * right-click show "Wet" above 1, "Soaked" above 50, "Leaking" at 100, and "Dirty" above 1, "Full"
 * above 50, "Blowout" at 100); this class only sorts the same numbers into the few cases she has a
 * line for. Protection of type 0 (underwear) or 1 (pull-up) is told apart from a diaper (2) or a
 * thick diaper (3): an accident there is no "wet diaper".
 */
public final class DiaperCheckResult {

    private DiaperCheckResult() {}

    /** The cases she has written lines for. */
    public enum Result {
        /** Clean and dry diaper. */
        DRY("diaper_check_dry"),
        /** Wet, but not much: up to half. */
        WET_LITTLE("diaper_check_wet_little"),
        /** Soaked: more than half, not yet leaking. */
        WET_LOT("diaper_check_wet_lot"),
        /** A mess in it (and not leaking). */
        MESSY("diaper_check_messy"),
        /** Wet or messy to the limit: it leaks or blows out. */
        LEAKING("diaper_check_leaking"),
        /** Underwear or a pull-up, and dry. */
        UNDERWEAR_DRY("diaper_check_undies_dry"),
        /** Underwear or a pull-up, and had an accident. */
        UNDERWEAR_ACCIDENT("diaper_check_undies_accident");

        /** The nanny_messages.yml category with her lines for this result, per mood. */
        public final String category;

        Result(String category) { this.category = category; }

        /** Something to clean up (anything but a dry result). */
        public boolean soiled() { return this != DRY && this != UNDERWEAR_DRY; }
    }

    /** Wetness or fullness at or above this is the limit of the protection (the check says "Leaking" / "Blowout"). */
    public static final int LIMIT = 100;
    /** Above this wetness the check says "Soaked" rather than "Wet". */
    public static final int SOAKED_ABOVE = 50;
    /** Above this the check shows anything at all. */
    public static final int SHOWN_ABOVE = 1;
    /** Underwear types up to this are not a diaper (0 underwear, 1 pull-up). */
    public static final int LAST_NON_DIAPER_TYPE = 1;

    /**
     * Sorts the numbers a check shows into one result.
     *
     * @param wetness       the diaper's wetness, 0 to 100
     * @param fullness      the diaper's fullness (mess), 0 to 100
     * @param underwearType 0 underwear, 1 pull-up, 2 diaper, 3 thick diaper
     */
    public static Result classify(int wetness, int fullness, int underwearType) {
        boolean wet = wetness > SHOWN_ABOVE;
        boolean mess = fullness > SHOWN_ABOVE;
        if (underwearType <= LAST_NON_DIAPER_TYPE) {
            return wet || mess ? Result.UNDERWEAR_ACCIDENT : Result.UNDERWEAR_DRY;
        }
        if (wetness >= LIMIT || fullness >= LIMIT) return Result.LEAKING;
        if (mess) return Result.MESSY;
        if (wetness > SOAKED_ABOVE) return Result.WET_LOT;
        if (wet) return Result.WET_LITTLE;
        return Result.DRY;
    }

    /**
     * Whether she knows from this check that the little needs a change, by her own change threshold
     * (the same comparison her change rule makes: wetness or fullness at the threshold or above).
     */
    public static boolean needsChange(int wetness, int fullness, int changeThreshold) {
        return wetness >= changeThreshold || fullness >= changeThreshold;
    }

    /** True for a state she would notice without checking: it leaks, or it is full to the limit. */
    public static boolean obvious(int wetness, int fullness) {
        return wetness >= LIMIT || fullness >= LIMIT;
    }
}
