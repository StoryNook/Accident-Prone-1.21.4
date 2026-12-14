package com.storynook.nanny;

/**
 * Pure decision for the Nanny's follow mode around her home area. Free of
 * Plugin/Bukkit so it is unit-testable; {@code NannyCareEngine.checkFollowBoundary}
 * resolves the real inputs (follow flag, home world, owner location, home
 * radius, current tailing state) and calls {@link #shouldTail}.
 *
 * <p>Follow mode is never switched off by distance. While the owner is inside
 * the home area she does not tail them — she is free to do her own work at
 * home. When the owner leaves the home area she comes along; when the owner
 * comes back inside she stops tailing.
 */
public final class FollowPolicy {

    /**
     * Hysteresis margin: once she has stopped tailing, the owner must be more
     * than {@code homeRadius + LEAVE_MARGIN} away before she starts tailing
     * again, so stepping over the edge of the home area does not flicker.
     */
    public static final double LEAVE_MARGIN = 3.0;

    private FollowPolicy() {}

    /**
     * @param followMode          NannyData.isFollowMode()
     * @param hasHome             a home world is configured and loaded
     * @param ownerInHomeWorld    the owner stands in the home world
     * @param ownerDistanceFromHome plain distance from the owner to the home
     *                            location (0 when the owner is in another world)
     * @param homeRadius          NannyData.getHomeRadius()
     * @param currentlyTailing    whether she is currently tailing the owner
     * @return true when she should be tailing the owner right now
     */
    public static boolean shouldTail(boolean followMode, boolean hasHome,
                                     boolean ownerInHomeWorld,
                                     double ownerDistanceFromHome,
                                     double homeRadius, boolean currentlyTailing) {
        if (!followMode) return false;
        if (!hasHome) return true;
        if (!ownerInHomeWorld) return true;
        if (currentlyTailing) {
            // Keep tailing until the owner is back inside the radius.
            return ownerDistanceFromHome > homeRadius;
        }
        // Not tailing: require the extra margin so the edge does not flicker.
        return ownerDistanceFromHome > homeRadius + LEAVE_MARGIN;
    }
}
