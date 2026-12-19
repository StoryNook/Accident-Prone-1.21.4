package com.storynook.nanny;

/**
 * Ground rules for the leash tug: never lead a little off an edge, lead them down stairs at a
 * walking pace, and hop only for a step that is really in the way. Pure; the engine reads the blocks
 * and asks these.
 */
public final class LeashGround {
    private LeashGround() {}

    /** A drop of more than this many blocks (fall damage starts above 3) is never tugged into. */
    public static final int SAFE_DROP = 3;
    /** Held at an edge this long (ticks, about 2 seconds) and the little is placed beside her instead. */
    public static final int DROP_HOLD_TICKS = 40;
    /** Upward speed of the one-block step hop (a normal jump). */
    public static final double HOP_VY = 0.42;
    /** When she is clearly lower (stairs down) the tug never exceeds a walking pace. */
    public static final double WALK_CAP = 0.22;
    /** She counts as lower when she is more than this many blocks below the little. */
    public static final double LOWER_BY = 0.5;

    /**
     * @param dropBlocks open (non-solid) blocks below the little's floor level one step ahead, until ground
     *                   (scan limit reached counts as a big drop)
     * @param hazard lava, fire, a cactus, magma or the void at or under that spot
     * @return true when the tug must not push the little that way
     */
    public static boolean holdAtEdge(int dropBlocks, boolean hazard) {
        return hazard || dropBlocks > SAFE_DROP;
    }

    /** Tug strength after the stairs rule: capped to a walking pace when she is below the little. */
    public static double strength(double strength, double herY, double littleY) {
        return littleY - herY > LOWER_BY ? Math.min(strength, WALK_CAP) : strength;
    }

    /**
     * Vertical velocity for the tug. Never adds upward speed except the hop for a real one-block step
     * in the way while standing on the ground; never pushes down.
     */
    public static double vertical(double currentVy, boolean onGround, boolean stepInTheWay) {
        return onGround && stepInTheWay ? Math.max(currentVy, HOP_VY) : currentVy;
    }

    /**
     * Whether a block ahead of the little at feet level is a step to hop onto: its top is above what a
     * walker steps up by itself (0.6) but not more than a block, with room above.
     * @param topAboveFeet height of the block's collision top above the little's feet
     */
    public static boolean isStep(double topAboveFeet, boolean roomAbove) {
        return roomAbove && topAboveFeet > 0.6 && topAboveFeet <= 1.25;
    }
}
