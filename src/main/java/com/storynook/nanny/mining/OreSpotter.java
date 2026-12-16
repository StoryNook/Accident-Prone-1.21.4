package com.storynook.nanny.mining;

import java.util.List;
import java.util.Locale;

/**
 * Choosing and wording for "I can see some ore over there" (pure, no Bukkit, unit tested).
 * She only points out ore that is really in view: an exposed block with a clear line of sight.
 * She never sees through stone.
 */
public final class OreSpotter {
    private OreSpotter() {}

    /** Blocks around the player that are looked at (sideways and up/down). */
    public static final int RADIUS = 7;
    public static final int RADIUS_Y = 4;
    /** Ore closer than this to the player is not worth mentioning: they are looking at it. */
    public static final double TOO_CLOSE = 3.0;
    /** Ore of the same kind within this many blocks of one she already mentioned is the same vein. */
    public static final int SAME_VEIN = 4;
    /** Pause after any call-out, and the longer pause before the same kind is mentioned again. */
    public static final long GAP_ANY_MS = 12_000L;
    public static final int REMEMBERED = 64;

    /** One ore she has mentioned. */
    public record Told(String kind, int x, int y, int z) {}

    /** "DEEPSLATE_DIAMOND_ORE" -> "DIAMOND_ORE". */
    public static String kind(String material) {
        if (material == null) return "";
        String n = material.toUpperCase(Locale.ROOT);
        return n.startsWith("DEEPSLATE_") ? n.substring("DEEPSLATE_".length()) : n;
    }

    /** How much she cares: higher is mentioned first. 0 = not an ore. */
    public static int value(String material) {
        switch (kind(material)) {
            case "ANCIENT_DEBRIS": return 10;
            case "DIAMOND_ORE": return 9;
            case "EMERALD_ORE": return 8;
            case "GOLD_ORE": return 6;
            case "LAPIS_ORE":
            case "REDSTONE_ORE": return 5;
            case "IRON_ORE": return 4;
            case "NETHER_GOLD_ORE": return 3;
            case "COPPER_ORE":
            case "COAL_ORE":
            case "NETHER_QUARTZ_ORE": return 2;
            default: return 0;
        }
    }

    /** How long before the same kind is mentioned again: rare ore soon, common ore seldom. */
    public static long gapMs(String material) {
        int v = value(material);
        if (v >= 8) return GAP_ANY_MS;
        if (v >= 4) return 45_000L;
        return 120_000L;
    }

    /** "DEEPSLATE_DIAMOND_ORE" -> "diamond ore", "ANCIENT_DEBRIS" -> "ancient debris". */
    public static String name(String material) {
        return kind(material).toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** True when this block belongs to a vein she already mentioned. */
    public static boolean alreadyTold(List<Told> told, String material, int x, int y, int z) {
        String k = kind(material);
        for (Told t : told) {
            if (!t.kind().equals(k)) continue;
            if (Math.abs(t.x() - x) <= SAME_VEIN && Math.abs(t.y() - y) <= SAME_VEIN && Math.abs(t.z() - z) <= SAME_VEIN) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where the ore is, from the player's point of view. Yaw follows Minecraft (0 faces +Z, 90 faces -X);
     * dx, dy, dz run from the player to the ore.
     */
    public static String direction(double yawDeg, double dx, double dy, double dz) {
        double flat = Math.hypot(dx, dz);
        String height = dy >= 2 ? "above you" : (dy <= -2 ? "below you" : "");
        if (flat < 1.5) return height.isEmpty() ? "right beside you" : "right " + height;
        double r = Math.toRadians(yawDeg);
        double forward = -Math.sin(r) * dx + Math.cos(r) * dz;
        double right = -Math.cos(r) * dx - Math.sin(r) * dz;
        double angle = Math.toDegrees(Math.atan2(right, forward)); // 0 ahead, 90 right, -90 left
        String side;
        double a = Math.abs(angle);
        String hand = angle >= 0 ? "right" : "left";
        if (a < 22.5) side = "ahead of you";
        else if (a < 67.5) side = "ahead on your " + hand;
        else if (a < 112.5) side = "to your " + hand;
        else if (a < 157.5) side = "behind you on your " + hand;
        else side = "behind you";
        int blocks = (int) Math.round(Math.sqrt(flat * flat + dy * dy));
        return side + (height.isEmpty() ? "" : ", " + height) + ", about " + blocks + " blocks away";
    }

    /**
     * The older written lines for the four ores she always got excited about ("Ooooh! Diamonds, lovebug!").
     * They do not say where the ore is, so {@link #withDirection} adds that. Null for other ores.
     */
    public static String legacyCategory(String material) {
        switch (kind(material)) {
            case "DIAMOND_ORE": return "ore_spotted_diamond";
            case "EMERALD_ORE": return "ore_spotted_emerald";
            case "ANCIENT_DEBRIS": return "ore_spotted_ancient_debris";
            case "GOLD_ORE":
            case "NETHER_GOLD_ORE": return "ore_spotted_gold";
            default: return null;
        }
    }

    public static String withDirection(String line, String direction) {
        return line.trim() + " It's " + direction + ".";
    }

    /** True for the ores that get the excited lines (category ore_spot_rare). */
    public static boolean rare(String material) {
        return value(material) >= 8;
    }

    /**
     * Fills a written line from nanny_messages.yml ("There's some {ore} {where}.") and gives it a
     * capital first letter. Null when the line is unusable (no {ore} in it).
     */
    public static String fill(String template, String material, String direction) {
        if (template == null || !template.contains("{ore}")) return null;
        String s = template.replace("{ore}", name(material)).replace("{where}", direction).trim();
        if (s.isEmpty()) return null;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** What she says when no written line is available. {@code n} picks the wording so she does not repeat herself. */
    public static String sentence(String material, String direction, int n) {
        String name = name(material);
        if (value(material) >= 8) {
            return (Math.floorMod(n, 2) == 0 ? "Oh, look, " : "Ooh, that's ") + name + "! It's " + direction + ".";
        }
        switch (Math.floorMod(n, 3)) {
            case 0: return "I can see some " + name + ", " + direction + ".";
            case 1: return "There's some " + name + " " + direction + ".";
            default: return "Look, " + name + ": " + direction + ".";
        }
    }
}
