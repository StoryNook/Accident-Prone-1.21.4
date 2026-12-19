package com.storynook.nanny;

/**
 * Pure choice of which item a removed diaper or underwear turns into. Used by both the player
 * change flow and the Nanny's change, so what comes off is never lost.
 *
 * <p>Types: 0 underwear, 1 pull-up, 2 diaper, 3 thick diaper.
 */
public enum RemovedItemKind {
    STINKY_DIAPER(true), WET_PULLUP(true), WET_DIAPER(true), WET_THICK_DIAPER(true),
    WET_AND_DIRTY_UNDIES(true), WET_UNDIES(true), DIRTY_UNDIES(true),
    CLEAN_UNDIES(false), CLEAN_PULLUP(false), CLEAN_DIAPER(false), CLEAN_THICK_DIAPER(false),
    NONE(false);

    private final boolean soiled;

    RemovedItemKind(boolean soiled) {
        this.soiled = soiled;
    }

    /** True for the used stand-in items that go to a pail; false for a plain item that is handed back. */
    public boolean soiled() {
        return soiled;
    }

    /** The order of checks matches the player-side flow (Changing.distributeUsedItems). */
    public static RemovedItemKind classify(int underwearType, int wetness, int fullness) {
        if (fullness > 0 && underwearType > 0) return STINKY_DIAPER;
        if (wetness > 0 && underwearType == 1) return WET_PULLUP;
        if (wetness > 0 && underwearType == 2) return WET_DIAPER;
        if (wetness > 0 && underwearType == 3) return WET_THICK_DIAPER;
        if (wetness >= 100 && fullness >= 100) return WET_AND_DIRTY_UNDIES;
        if (wetness >= 100 && underwearType == 0) return WET_UNDIES;
        if (fullness >= 100 && underwearType == 0) return DIRTY_UNDIES;
        // Not soiled enough to need a pail: it goes back as the plain item (underwear that is
        // only a little wet counts as plain underwear, as in the player flow).
        return switch (underwearType) {
            case 0 -> CLEAN_UNDIES;
            case 1 -> CLEAN_PULLUP;
            case 2 -> CLEAN_DIAPER;
            case 3 -> CLEAN_THICK_DIAPER;
            default -> NONE;
        };
    }
}
