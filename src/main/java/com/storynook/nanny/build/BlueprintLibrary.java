package com.storynook.nanny.build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The farms the Nanny knows how to build. Pure: no Bukkit imports.
 *
 * <p>Every plan is drawn with the player standing at the origin and looking
 * EAST (+x); {@link Blueprint#rotated(int)} turns it to face any other way.
 * Height 0 is the first layer of open space above the ground, so a plan only
 * ever fills empty space on top of flat ground and never digs.
 *
 * <p>Steps are listed in the order they must be placed: walls before the water
 * they hold, a block before the redstone dust that lies on it, the crop last.
 */
public final class BlueprintLibrary {

    private BlueprintLibrary() {}

    /** How many plants a row farm has. */
    private static final int ROW_FROM = -2;
    private static final int ROW_TO = 2;

    private static final Map<String, Blueprint> ALL = new LinkedHashMap<>();
    private static final Map<String, String> PHRASES = new LinkedHashMap<>();

    static {
        add(row("cane_row", "sugar cane farm", "SUGAR_CANE", true), "sugar cane", "sugarcane", "cane");
        add(row("bamboo_row", "bamboo farm", "BAMBOO", false), "bamboo");
    }

    private static void add(Blueprint blueprint, String... phrases) {
        ALL.put(blueprint.getId(), blueprint);
        for (String phrase : phrases) PHRASES.put(phrase, blueprint.getId());
    }

    /** The plan with that id; null when unknown. */
    public static Blueprint get(String id) {
        return id == null ? null : ALL.get(id);
    }

    /** Every plan, in a fixed order. */
    public static List<Blueprint> all() {
        return new ArrayList<>(ALL.values());
    }

    /** What a player may call each plan ("sugar cane", "cane", "bamboo") -> plan id. */
    public static Map<String, String> phrases() {
        return new LinkedHashMap<>(PHRASES);
    }

    /**
     * A row of five plants that grow tall (sugar cane, bamboo), cut by a row of
     * pistons one block above the ground when the lever is pulled.
     *
     * <pre>
     * looking along the row (x to the right, height upward):
     *
     *   height 3:                    dust
     *   height 2:           piston&lt;  block
     *   height 1:     plant          block
     *   height 0: W ~ dirt           block      W = wall, ~ = water (cane only)
     *       x  =  1 2  3      4        5
     * </pre>
     *
     * The dust on top of the back wall powers the block under it, and that block
     * powers the piston beside it. The lever stands at the end of the dust line.
     * Cut pieces fall around the plants and are picked up afterwards.
     */
    private static Blueprint row(String id, String name, String plant, boolean needsWater) {
        List<Blueprint.Step> steps = new ArrayList<>();
        // Ground layer: the back wall, the bed, and (for cane) the water channel's walls.
        for (int z = ROW_FROM; z <= ROW_TO; z++) {
            steps.add(new Blueprint.Step(5, 0, z, Blueprint.FILLER, null));
            steps.add(new Blueprint.Step(3, 0, z, "DIRT", null));
            if (needsWater) steps.add(new Blueprint.Step(1, 0, z, Blueprint.FILLER, null));
        }
        steps.add(new Blueprint.Step(5, 0, ROW_TO + 1, Blueprint.FILLER, null));
        if (needsWater) {
            steps.add(new Blueprint.Step(2, 0, ROW_FROM - 1, Blueprint.FILLER, null));
            steps.add(new Blueprint.Step(2, 0, ROW_TO + 1, Blueprint.FILLER, null));
            // Three buckets fill a five-long channel: the gaps between them become water too.
            steps.add(new Blueprint.Step(2, 0, ROW_FROM, "WATER", null));
            steps.add(new Blueprint.Step(2, 0, 0, "WATER", null));
            steps.add(new Blueprint.Step(2, 0, ROW_TO, "WATER", null));
        }
        // The back wall up to piston height, and the lever's post at the end of it.
        for (int y = 1; y <= 2; y++) {
            for (int z = ROW_FROM; z <= ROW_TO + 1; z++) {
                steps.add(new Blueprint.Step(5, y, z, Blueprint.FILLER, null));
            }
        }
        // Pistons face the plants, one block above the ground, against the back wall.
        for (int z = ROW_FROM; z <= ROW_TO; z++) {
            steps.add(new Blueprint.Step(4, 2, z, "PISTON", "WEST"));
        }
        // Dust along the top of the back wall.
        for (int z = ROW_FROM; z <= ROW_TO; z++) {
            steps.add(new Blueprint.Step(5, 3, z, "REDSTONE_WIRE", null));
        }
        // The plants, then the lever on its post next to the last dust.
        for (int z = ROW_FROM; z <= ROW_TO; z++) {
            steps.add(new Blueprint.Step(3, 1, z, plant, null));
        }
        steps.add(new Blueprint.Step(5, 3, ROW_TO + 1, "LEVER", "UP"));
        return new Blueprint(id, name, steps, 5, 3, ROW_TO + 1, true, List.of(plant));
    }
}
