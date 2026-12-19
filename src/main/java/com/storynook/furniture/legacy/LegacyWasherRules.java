package com.storynook.furniture.legacy;

import com.storynook.furniture.washer.WashProgress;
import com.storynook.furniture.washer.WasherRules;

/**
 * Pure decisions for turning an old washer (a FURNACE block with the washer marker, and an invisible
 * item frame holding the model in front of it) into a current barrier-and-display washer. No Bukkit
 * types.
 *
 * <p>What the old washer left behind: a FURNACE tile entity whose persistent data holds
 * {@code CustomModelData = 626014} (under the plugin's namespace) plus {@code ItemFrameX/Y/Z}, the cell
 * of an invisible, invulnerable ITEM_FRAME on the furnace's facing side, holding a FURNACE item with
 * model 626014. A furnace without the marker is never touched. (The frame cell is missing from
 * washers made by the first plugin version; the cell in front of the furnace is used then.)
 */
public final class LegacyWasherRules {

    private LegacyWasherRules() {}

    /**
     * Namespace of the plugin under its old name (1.2.4 was called "DiaperPlugin"). Furnaces placed by
     * that version carry {@code diaperplugin:custommodeldata = 626014}, not the current plugin's
     * namespace; a world brought over from it has only those.
     */
    public static final String LEGACY_NAMESPACE = "diaperplugin";

    /** The marker rule (see {@link WasherRules#isOldWasher}) for one namespace's marker value. */
    public static boolean isOldWasher(String blockMaterial, Integer marker) {
        return WasherRules.isOldWasher(blockMaterial, marker);
    }

    /** A FURNACE is an old washer if its marker is set under the current namespace OR the legacy one. */
    public static boolean isOldWasher(String blockMaterial, Integer currentMarker, Integer legacyMarker) {
        return WasherRules.isOldWasher(blockMaterial, currentMarker) || WasherRules.isOldWasher(blockMaterial, legacyMarker);
    }

    public enum Verdict {
        /** Build the current washer. */
        CONVERT,
        /** Somebody has the old furnace open: leave it, try again later. */
        WAIT_VIEWERS,
        /** The facing is not one of the four horizontal ones: leave it as it was. */
        BLOCKED_FACING
    }

    public static Verdict decide(boolean viewersOpen, float yawForFacing) {
        if (yawForFacing < 0f) return Verdict.BLOCKED_FACING;
        if (viewersOpen) return Verdict.WAIT_VIEWERS;
        return Verdict.CONVERT;
    }

    /**
     * The wash timer to carry over from a furnace's burn and cook times. A furnace reports its cook
     * time against its own total (200 for the washer recipes, 0 when idle); a washer always takes 200,
     * so the progress is kept as the same fraction and never reaches the finish line by itself.
     */
    public static WashProgress carryProgress(int burnTime, int cookTime, int cookTimeTotal) {
        int burn = Math.max(0, burnTime);
        int total = cookTimeTotal > 0 ? cookTimeTotal : WashProgress.COOK_TOTAL;
        int cook = Math.max(0, cookTime);
        int scaled = (int) Math.min(WashProgress.COOK_TOTAL - 1L, (long) cook * WashProgress.COOK_TOTAL / total);
        return new WashProgress(burn, burn, scaled);
    }
}
