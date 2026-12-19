package com.storynook.furniture.washer;

import java.util.Locale;

/**
 * How long a fuel item burns, in ticks, as in a vanilla furnace. The server API says whether an item
 * is a fuel ({@code Material#isFuel}) but not for how long, so the common ones are listed here and any
 * other fuel burns 200 ticks (one wooden-tool's worth). Pure: takes the material name.
 */
public final class WasherFuel {

    private WasherFuel() {}

    public static final int DEFAULT_TICKS = 200;

    public static int burnTicks(String materialName) {
        if (materialName == null) return 0;
        String n = materialName.toUpperCase(Locale.ROOT);
        switch (n) {
            case "LAVA_BUCKET": return 20000;
            case "COAL_BLOCK": return 16000;
            case "DRIED_KELP_BLOCK": return 4000;
            case "BLAZE_ROD": return 2400;
            case "COAL": case "CHARCOAL": return 1600;
            case "BAMBOO_MOSAIC": case "BAMBOO_BLOCK": case "STRIPPED_BAMBOO_BLOCK": return 300;
            case "SCAFFOLDING": case "BAMBOO": return 50;
            case "STICK": case "BOWL": return 100;
            case "BOOKSHELF": case "CHISELED_BOOKSHELF": case "LECTERN": case "COMPOSTER": case "BARREL":
            case "CHEST": case "TRAPPED_CHEST": case "CRAFTING_TABLE": case "CARTOGRAPHY_TABLE":
            case "FLETCHING_TABLE": case "SMITHING_TABLE": case "LOOM": case "JUKEBOX": case "NOTE_BLOCK":
            case "DAYLIGHT_DETECTOR": case "LADDER": case "BOW": case "CROSSBOW": case "FISHING_ROD":
                return 300;
            default:
                break;
        }
        if (n.endsWith("_PLANKS") || n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_STEM")
                || n.endsWith("_HYPHAE") || n.endsWith("_STAIRS") || n.endsWith("_FENCE")
                || n.endsWith("_FENCE_GATE") || n.endsWith("_TRAPDOOR") || n.endsWith("_PRESSURE_PLATE")) {
            return 300;
        }
        if (n.endsWith("_SLAB")) return 150;
        if (n.endsWith("_BOAT") || n.endsWith("_RAFT") || n.endsWith("_CHEST_BOAT")) return 1200;
        if (n.endsWith("_BUTTON") || n.endsWith("_SAPLING")) return 100;
        if (n.endsWith("_CARPET")) return 67;
        if (n.endsWith("_WOOL")) return 100;
        return DEFAULT_TICKS;
    }
}
