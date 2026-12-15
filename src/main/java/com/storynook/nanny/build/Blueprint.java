package com.storynook.nanny.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One fixed plan the Nanny can build: a small farm drawn as a list of blocks to
 * place, each an offset from where the player stands when she starts. She works
 * through the steps in order, one block at a time, so the order matters. Pure
 * Java (no Bukkit) so it is unit-testable; a plan is immutable and shared.
 *
 * <p>Material names are written out here as literals (upper case, as in the
 * game) so this class stays free of any Bukkit dependency. Directions are the
 * strings {@code NORTH} (-z), {@code SOUTH} (+z), {@code EAST} (+x),
 * {@code WEST} (-x), {@code UP} and {@code DOWN}.
 */
public final class Blueprint {

    /**
     * One block to place: {@code block} at the offset {@code (dx, dy, dz)} from
     * the build origin, facing {@code facing} (which may be null). The special
     * block name {@link #FILLER} means "any ordinary building block".
     */
    public record Step(int dx, int dy, int dz, String block, String facing) {}

    /** The block name that means "any ordinary building block will do". */
    public static final String FILLER = "FILLER";

    /** The plan's short name, as used in files and chat. */
    private final String id;
    /** What she calls it in a sentence, e.g. "sugar cane farm". */
    private final String name;
    /** The blocks to place, in the order they must be placed. */
    private final List<Step> steps;
    /** Where its lever or button goes, relative to the origin. */
    private final int switchDx, switchDy, switchDz;
    /** True for a lever, false for a button. */
    private final boolean lever;
    /** What the farm gives, upper-case item names. */
    private final List<String> produce;

    public Blueprint(String id, String name, List<Step> steps,
                     int switchDx, int switchDy, int switchDz, boolean lever,
                     List<String> produce) {
        this.id = id;
        this.name = name;
        this.steps = steps == null
                ? Collections.<Step>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(steps));
        this.switchDx = switchDx;
        this.switchDy = switchDy;
        this.switchDz = switchDz;
        this.lever = lever;
        this.produce = produce == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(produce));
    }

    /** The plan's short name. */
    public String getId() {
        return id;
    }

    /** What she calls the plan in a sentence. */
    public String getName() {
        return name;
    }

    /** The blocks to place, in order; unmodifiable. */
    public List<Step> getSteps() {
        return steps;
    }

    /** The x offset of the lever or button. */
    public int getSwitchDx() {
        return switchDx;
    }

    /** The y offset of the lever or button. */
    public int getSwitchDy() {
        return switchDy;
    }

    /** The z offset of the lever or button. */
    public int getSwitchDz() {
        return switchDz;
    }

    /** True for a lever, false for a button. */
    public boolean isLever() {
        return lever;
    }

    /** What the farm gives; unmodifiable. */
    public List<String> getProduce() {
        return produce;
    }

    /**
     * The item she uses up to place {@code block}: a water bucket for water,
     * redstone for redstone wire, dirt for farmland, seeds for a crop and so on;
     * the block itself for anything else (including {@link #FILLER}), and null
     * for null.
     */
    public static String itemFor(String block) {
        if (block == null) return null;
        return switch (block.toUpperCase(Locale.ROOT)) {
            case "WATER" -> "WATER_BUCKET";
            case "REDSTONE_WIRE" -> "REDSTONE";
            case "FARMLAND" -> "DIRT";
            case "WHEAT" -> "WHEAT_SEEDS";
            case "CARROTS" -> "CARROT";
            case "POTATOES" -> "POTATO";
            case "BEETROOTS" -> "BEETROOT_SEEDS";
            default -> block.toUpperCase(Locale.ROOT);
        };
    }

    /**
     * What the whole plan needs: item name to how many, in a
     * {@link LinkedHashMap} in first-use order.
     */
    public Map<String, Integer> materials() {
        return materialsFrom(0);
    }

    /**
     * What is still needed from step {@code stepIndex} on: item name to how
     * many, in first-use order.
     */
    public Map<String, Integer> materialsFrom(int stepIndex) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = Math.max(0, stepIndex); i < steps.size(); i++) {
            Step s = steps.get(i);
            if (s == null) continue;
            String item = itemFor(s.block());
            if (item == null) continue;
            out.merge(item, 1, Integer::sum);
        }
        return out;
    }

    /**
     * {@code facing} turned by {@code quarterTurns} quarter turns (each one maps
     * EAST to SOUTH to WEST to NORTH to EAST); UP, DOWN and null are unchanged.
     */
    public static String rotateFacing(String facing, int quarterTurns) {
        if (facing == null) return null;
        String f = facing.toUpperCase(Locale.ROOT);
        if ("UP".equals(f) || "DOWN".equals(f)) return f;
        String[] cycle = {"EAST", "SOUTH", "WEST", "NORTH"};
        int index = -1;
        for (int i = 0; i < cycle.length; i++) {
            if (cycle[i].equals(f)) {
                index = i;
                break;
            }
        }
        if (index < 0) return f;
        return cycle[Math.floorMod(index + quarterTurns, 4)];
    }

    /**
     * {@code (dx, dz)} turned by {@code quarterTurns} quarter turns (each one
     * maps {@code (dx, dz)} to {@code (-dz, dx)}); returns {@code {dx, dz}}.
     */
    public static int[] rotate(int dx, int dz, int quarterTurns) {
        int x = dx;
        int z = dz;
        int turns = Math.floorMod(quarterTurns, 4);
        for (int i = 0; i < turns; i++) {
            int nextX = -z;
            int nextZ = x;
            x = nextX;
            z = nextZ;
        }
        return new int[] {x, z};
    }

    /**
     * The same plan turned by {@code quarterTurns} quarter turns: every step's
     * offset and facing and the switch offset are rotated (the height of the
     * switch is left alone).
     */
    public Blueprint rotated(int quarterTurns) {
        List<Step> turned = new ArrayList<>(steps.size());
        for (Step s : steps) {
            if (s == null) continue;
            int[] xz = rotate(s.dx(), s.dz(), quarterTurns);
            turned.add(new Step(xz[0], s.dy(), xz[1], s.block(),
                    rotateFacing(s.facing(), quarterTurns)));
        }
        int[] switchXz = rotate(switchDx, switchDz, quarterTurns);
        return new Blueprint(id, name, turned, switchXz[0], switchDy, switchXz[1],
                lever, produce);
    }

    /**
     * {@code {minDx, minDy, minDz, maxDx, maxDy, maxDz}} over all the steps;
     * all zeroes for a plan with no steps.
     */
    public int[] bounds() {
        if (steps.isEmpty()) {
            return new int[] {0, 0, 0, 0, 0, 0};
        }
        int minDx = Integer.MAX_VALUE, minDy = Integer.MAX_VALUE, minDz = Integer.MAX_VALUE;
        int maxDx = Integer.MIN_VALUE, maxDy = Integer.MIN_VALUE, maxDz = Integer.MIN_VALUE;
        for (Step s : steps) {
            if (s == null) continue;
            minDx = Math.min(minDx, s.dx());
            minDy = Math.min(minDy, s.dy());
            minDz = Math.min(minDz, s.dz());
            maxDx = Math.max(maxDx, s.dx());
            maxDy = Math.max(maxDy, s.dy());
            maxDz = Math.max(maxDz, s.dz());
        }
        return new int[] {minDx, minDy, minDz, maxDx, maxDy, maxDz};
    }
}