package com.storynook.furniture.legacy;

import com.storynook.furniture.CribPlacementService;

/**
 * Pure decisions for turning an old (plugin 1.2.4) armor-stand crib into a current
 * display-entity crib. No Bukkit types here so it can be unit-tested.
 *
 * <p>What the old plugin left behind (CribPlacement, legacy path): ONE invisible armor
 * stand, custom name exactly "Crib", a SLIME_BALL helmet with custom model data
 * 627000..627009 (the wood), nothing in any other slot, no tags, no PDC, no helper
 * blocks. The stand stands in the cell above the floor, at the cell centre, turned to
 * 0/90/180/270 (from the placing player's facing: north 0, east 90, south 180, west 270).
 * Its helmet model draws the crib over that cell and ONE neighbouring cell.
 */
public final class LegacyCribRules {

    public static final String OLD_NAME = "Crib";
    public static final int FIRST_MODEL = 627000;
    public static final int LAST_MODEL = 627009;

    private LegacyCribRules() {}

    /**
     * True only when every marker the old plugin left is present. A stand that is merely
     * named "Crib" (a player's own, or one whose helmet was taken) is NOT converted.
     *
     * @param name            the stand's custom name, or null
     * @param invisible       the stand is invisible
     * @param helmetIsSlime   the helmet slot holds a slime ball
     * @param helmetModel     that item's custom model data, or null if it has none
     * @param otherSlotsEmpty every other armor slot and both hands are empty (so removing
     *                        the stand can never destroy someone's items)
     * @param hasNewMarker    the stand already carries a current-crib tag (never ours then)
     */
    public static boolean isOldCrib(String name, boolean invisible, boolean helmetIsSlime,
                                    Integer helmetModel, boolean otherSlotsEmpty, boolean hasNewMarker) {
        // Some old cribs lost their name over the years; the crib model on the head is the real
        // marker, so a stand with no name at all also counts. Any other name does not.
        boolean nameOk = name == null || name.isEmpty() || OLD_NAME.equals(name);
        if (hasNewMarker || !nameOk || !invisible || !helmetIsSlime || !otherSlotsEmpty) return false;
        return helmetModel != null && helmetModel >= FIRST_MODEL && helmetModel <= LAST_MODEL;
    }

    /** Wood variant of the current crib (same numbering: model - 627000). */
    public static int variantFor(int helmetModel) {
        return helmetModel - FIRST_MODEL;
    }

    /**
     * The current crib's yaw for an old stand's yaw. The old crib extends from the stand's
     * cell toward east for yaw 0, south for 90, west for 180, north for 270 (checked against
     * the beds players put in 60 old cribs); the current crib's foot is south for yaw 0, west
     * 90, north 180, east 270. Old stand yaws may be stored as -180 or -90; they are snapped.
     */
    public static float newYawFor(float oldYaw) {
        float snapped = CribPlacementService.snapYaw(oldYaw);
        return (snapped + 270.0f) % 360.0f;
    }

    /** What a cell of the crib's footprint holds. */
    public enum Cell { AIR, BED, OTHER }

    public enum Verdict {
        /** Build the current crib and remove the old stand. */
        CONVERT,
        /** A current crib already sits here (a half-finished earlier conversion): just remove the old stand. */
        REMOVE_STALE_STAND,
        /** Someone is in the footprint: leave it, try again on the next load. */
        WAIT_PLAYER,
        /** The block under the crib is not solid: leave the old one. */
        BLOCKED_NO_FLOOR,
        /** A block other than air or a bed is in the footprint: leave the old one. */
        BLOCKED_FOOTPRINT
    }

    /**
     * Unlike a hand placement, beds are allowed in the footprint: players put their beds in
     * old cribs, and the current crib is made to wrap one.
     */
    public static Verdict decide(boolean floorSolid, Cell head, Cell foot, boolean playerInFootprint,
                                 boolean currentCribAlreadyHere) {
        if (currentCribAlreadyHere) return Verdict.REMOVE_STALE_STAND;
        if (playerInFootprint) return Verdict.WAIT_PLAYER;
        if (!floorSolid) return Verdict.BLOCKED_NO_FLOOR;
        if (head == Cell.OTHER || foot == Cell.OTHER) return Verdict.BLOCKED_FOOTPRINT;
        return Verdict.CONVERT;
    }
}
