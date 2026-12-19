package com.storynook.furniture.washer;

/**
 * Pure rules for the washing machine: what marks an old (furnace) washer, how a facing becomes a
 * yaw, and where the model is drawn. No Bukkit types, so it can be unit-tested.
 *
 * <p>The old washer was a FURNACE block with an invisible item frame in front of it holding a
 * FURNACE item with custom model 626014 (the resource pack's {@code item/washer}). That model is a
 * full 16x16x16 cube whose front (the furnace-front texture) is its north face. In the frame it was
 * drawn with the model's own {@code fixed} display transform: scale 2.15 and translation z=16.89
 * (1/16 block units), inside the frame's own 0.5 scale. That works out to a cube 2.15 * 0.5 = 1.075
 * blocks wide, whose centre sits 0.4375 + 16.89/16 * 0.5 = 0.966 blocks from the frame cell's centre
 * towards the furnace, that is 0.034 blocks short of the furnace's centre on the front side, with
 * its front face turned towards the player. The constants below reproduce exactly that, drawn as an
 * ItemDisplay with the NONE transform (which uses the model as it is, centred on the entity).
 */
public final class WasherRules {

    private WasherRules() {}

    /** Custom model data of the washer item, of the old furnace's marker and of the model. */
    public static final int MODEL = 626014;

    // ---- Where the model is drawn (the ONE place to tune the look in game) ----

    /** Size of the drawn cube in blocks (the old frame drew 1.075; 1.0 would fit the cell exactly). */
    public static final float DISPLAY_SCALE = 1.075f;
    /** Blocks the model's centre sits in front of the cell centre (old look: 0.034). */
    public static final float DISPLAY_FORWARD_SHIFT = 0.034f;
    /** Blocks the model's centre sits above the entity's position (the entity stands on the cell floor). */
    public static final float DISPLAY_LIFT = 0.5f;
    /**
     * Extra turn, in degrees. An item display draws its model turned half a circle compared with the
     * block it was modelled on, so the front needs 180 to face the placer.
     */
    public static final float DISPLAY_YAW_OFFSET_DEGREES = 180f;
    /** Click box (width and height) of the Interaction entity: exactly the barrier cell. */
    public static final float HITBOX_WIDTH = 1.0f;
    public static final float HITBOX_HEIGHT = 1.0f;

    /** Snap any yaw to 0, 90, 180 or 270 (the direction the PLAYER looks; the washer's front faces back at them). */
    public static float snapYaw(float rawYaw) {
        float y = ((rawYaw % 360f) + 360f) % 360f;
        if (y < 45f || y >= 315f) return 0f;
        if (y < 135f) return 90f;
        if (y < 225f) return 180f;
        return 270f;
    }

    /**
     * The washer's front for a snapped yaw: yaw 0 (placer looking south) fronts north, 90 east,
     * 180 south, 270 west. This is the same facing the vanilla furnace got ("faces the player").
     * Returns {dx, dz}.
     */
    public static int[] frontOffset(float snappedYaw) {
        if (snappedYaw == 90f) return new int[] {1, 0};
        if (snappedYaw == 180f) return new int[] {0, 1};
        if (snappedYaw == 270f) return new int[] {-1, 0};
        return new int[] {0, -1};
    }

    /** Yaw for a furnace's facing name (NORTH/EAST/SOUTH/WEST), or -1 if it is not a horizontal facing. */
    public static float yawForFacing(String facing) {
        if (facing == null) return -1f;
        switch (facing) {
            case "NORTH": return 0f;
            case "EAST": return 90f;
            case "SOUTH": return 180f;
            case "WEST": return 270f;
            default: return -1f;
        }
    }

    /** Turn about the vertical axis, in degrees, that points the model's north-facing front along {@link #frontOffset}. */
    public static float displayRotationDegrees(float snappedYaw) {
        float d = (-snappedYaw + DISPLAY_YAW_OFFSET_DEGREES) % 360f;
        return d < 0 ? d + 360f : d;
    }

    /** ItemDisplay translation {x, y, z}: lifted to the cell's middle and nudged towards the front. */
    public static float[] displayTranslation(float snappedYaw) {
        int[] f = frontOffset(snappedYaw);
        return new float[] {f[0] * DISPLAY_FORWARD_SHIFT, DISPLAY_LIFT, f[1] * DISPLAY_FORWARD_SHIFT};
    }

    // ---- Old washer identification ----

    /**
     * True only for a FURNACE block whose tile-entity data carries the washer marker (custom model
     * 626014 under the plugin's namespace). A plain furnace, or any other block that happens to carry
     * the marker, is never an old washer.
     *
     * @param blockMaterial the block's material name
     * @param marker        the marker value saved on the block, or null if it has none
     */
    public static boolean isOldWasher(String blockMaterial, Integer marker) {
        return "FURNACE".equals(blockMaterial) && marker != null && marker == MODEL;
    }

    // ---- Placement ----

    /**
     * Blocks a placed block simply replaces, as the vanilla furnace did (air and the small plants that
     * give way). Liquids and two-block plants are not on the list.
     */
    public static boolean isReplaceable(String materialName) {
        if (materialName == null) return false;
        switch (materialName) {
            case "AIR": case "CAVE_AIR": case "VOID_AIR":
            case "SHORT_GRASS": case "GRASS": case "FERN": case "DEAD_BUSH": case "VINE":
            case "FIRE": case "SOUL_FIRE":
                return true;
            default:
                return false;
        }
    }

    public enum Placement { OK, OUT_OF_WORLD, NOT_REPLACEABLE, ENTITY_IN_WAY }

    public static Placement placement(boolean inWorldHeight, boolean cellReplaceable, boolean livingEntityInCell) {
        if (!inWorldHeight) return Placement.OUT_OF_WORLD;
        if (!cellReplaceable) return Placement.NOT_REPLACEABLE;
        if (livingEntityInCell) return Placement.ENTITY_IN_WAY;
        return Placement.OK;
    }
}
