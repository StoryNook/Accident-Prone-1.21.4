package com.storynook.nanny;

/**
 * Pure decision: what is the Nanny running lowest on, and how much of it should
 * she carry back from a container? No Bukkit imports so it is unit-testable
 * directly.
 *
 * <p>The {@code category} strings mirror
 * {@link com.storynook.nanny.home.HomeScanner#CAT_DIAPERS} and friends; they are
 * written out here as literals so this class stays free of any Bukkit (or home
 * package) dependency.
 */
public final class SupplyRunPolicy {

    private SupplyRunPolicy() {}

    /** The three supplies she restocks from her home containers. */
    public enum Need {
        /** Clean diapers. */
        DIAPERS("@diapers", 2, 4),
        /** Anything on the food whitelist. */
        FOOD("@food", 2, 4),
        /** Water bottles. */
        WATER("@water", 1, 3);

        /** The remembered-contents key this need is looked up under. */
        public final String category;
        /** Below this count she is considered low. */
        public final int lowMark;
        /** How many she wants in her personal inventory after a supply run. */
        public final int fillTo;

        Need(String category, int lowMark, int fillTo) {
            this.category = category;
            this.lowMark = lowMark;
            this.fillTo = fillTo;
        }
    }

    /**
     * The first of DIAPERS, WATER, FOOD whose count is below its
     * {@link Need#lowMark}; null when she has enough of everything.
     */
    public static Need mostUrgent(int diapers, int food, int water) {
        if (diapers < Need.DIAPERS.lowMark) return Need.DIAPERS;
        if (water < Need.WATER.lowMark) return Need.WATER;
        if (food < Need.FOOD.lowMark) return Need.FOOD;
        return null;
    }

    /**
     * How many items to move out of the container: enough to reach
     * {@link Need#fillTo}, but never more than the container holds. Zero when
     * she has no room at all, or is already at or above {@code fillTo}.
     *
     * @param need        what she is fetching
     * @param have        how many she already carries
     * @param freeSlots   free slots in her personal inventory
     * @param inContainer how many the container holds
     */
    public static int toTake(Need need, int have, int freeSlots, int inContainer) {
        if (need == null || freeSlots <= 0) return 0;
        int want = need.fillTo - have;
        if (want <= 0) return 0;
        return Math.min(want, Math.max(inContainer, 0));
    }
}