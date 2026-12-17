package com.storynook.furniture.highchair;

/**
 * Pure-Java placement-validation logic for highchairs. Mirrors
 * {@link com.storynook.furniture.CribPlacementService} so it's testable
 * without Bukkit. The listener does the I/O (read blocks, spawn entities,
 * send chat messages); this service decides yes/no/why.
 */
public final class HighchairPlacementService {

    public enum Result {
        ACCEPT,
        REJECT_NEEDS_SOLID_BASE,
        REJECT_ORIGIN_BLOCKED,
        REJECT_PLAYER_IN_ORIGIN
    }

    public static Result validate(boolean baseSolid, boolean originAir, boolean playerInOrigin) {
        if (!baseSolid) return Result.REJECT_NEEDS_SOLID_BASE;
        if (!originAir) return Result.REJECT_ORIGIN_BLOCKED;
        if (playerInOrigin) return Result.REJECT_PLAYER_IN_ORIGIN;
        return Result.ACCEPT;
    }

    /** Snaps a yaw to one of {0, 90, 180, 270}, normalising to [0, 360). */
    public static float snapYaw(float yaw) {
        float n = ((yaw % 360.0f) + 360.0f) % 360.0f;
        return Math.round(n / 90.0f) * 90.0f % 360.0f;
    }

    // ---- which way the chair stands ----
    // The model's front (the tray) is its +X side and its seat is not in the middle of the model:
    // the seat's centre is 3/16 of a block towards the back and 2/16 to one side of the point the
    // model turns about. Every item display also shows its model turned half round.

    /** The way a chair faces (a player's yaw): towards whoever set it down, looking along {@code yaw}. */
    public static float facingYaw(float yaw) {
        return ((yaw + 180.0f) % 360.0f + 360.0f) % 360.0f;
    }

    /** How far the model is turned about the up axis, in degrees, so its front faces that way. */
    public static float modelTurnDegrees(float yaw) {
        return -90.0f - yaw;
    }

    /** Sideways move of the model, as {x, z} in blocks, that puts the seat in the middle of its block. */
    public static float[] seatShift(float yaw) {
        double turn = Math.toRadians(90.0 - yaw);   // the turn above plus the half turn of the display
        double dx = -3.0 / 16.0, dz = 2.0 / 16.0;
        double x = dx * Math.cos(turn) + dz * Math.sin(turn);
        double z = -dx * Math.sin(turn) + dz * Math.cos(turn);
        return new float[] {(float) -x, (float) -z};
    }

    /** Height of the top of the seat above the floor the chair stands on. */
    public static final double SEAT_TOP = 1.08;

    /** User-facing action-bar message for a rejection result; "" for ACCEPT. */
    public static String message(Result r) {
        return switch (r) {
            case REJECT_NEEDS_SOLID_BASE -> "Highchair needs a solid surface.";
            case REJECT_ORIGIN_BLOCKED   -> "Not enough room for a highchair here.";
            case REJECT_PLAYER_IN_ORIGIN -> "Step out of the way first.";
            case ACCEPT                  -> "";
        };
    }

    private HighchairPlacementService() {}
}
