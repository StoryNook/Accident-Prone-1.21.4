package com.storynook.nanny.build;

import java.util.UUID;

/**
 * One build in progress: which plan she is working from, where its origin is in
 * the world, how far round it has been turned and which step comes next. Pure
 * Java (no Bukkit) so it is unit-testable; mutable and {@code synchronized} so
 * it can be read from any thread.
 */
public final class BuildPlan {

    /** The plan being built. */
    private final String blueprintId;
    /** The origin of the plan in the world. */
    private int x, y, z;
    /** How many quarter turns the plan has been turned by. */
    private int turns;
    /** The index of the next step to place. */
    private int next;
    /** Who asked for it, or null when nobody did. */
    private UUID requester;

    public BuildPlan(String blueprintId, int x, int y, int z, int turns, UUID requester) {
        this.blueprintId = blueprintId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.turns = turns;
        this.next = 0;
        this.requester = requester;
    }

    /** The plan being built. */
    public synchronized String getBlueprintId() {
        return blueprintId;
    }

    /** The x of the origin. */
    public synchronized int getX() {
        return x;
    }

    /** The y of the origin. */
    public synchronized int getY() {
        return y;
    }

    /** The z of the origin. */
    public synchronized int getZ() {
        return z;
    }

    /** How many quarter turns the plan has been turned by. */
    public synchronized int getTurns() {
        return turns;
    }

    /** The index of the next step to place. */
    public synchronized int getNext() {
        return next;
    }

    /** Who asked for the build, or null. */
    public synchronized UUID getRequester() {
        return requester;
    }

    /** Move on to the next step. */
    public synchronized void advance() {
        next++;
    }

    /** True when every step of a plan with {@code totalSteps} steps is placed. */
    public synchronized boolean isDone(int totalSteps) {
        return next >= totalSteps;
    }

    /**
     * {@code id;x,y,z;turns;next;requester} — fields separated by {@code ;}:
     * the plan, the origin, the turns, the step next and the requester (empty
     * when there is none).
     */
    public synchronized String encode() {
        StringBuilder sb = new StringBuilder();
        sb.append(blueprintId == null ? "" : blueprintId);
        sb.append(';').append(x).append(',').append(y).append(',').append(z);
        sb.append(';').append(turns);
        sb.append(';').append(next);
        sb.append(';').append(requester == null ? "" : requester.toString());
        return sb.toString();
    }

    /**
     * The reverse of {@link #encode()}; null for null, blank or malformed input
     * (wrong number of fields, bad numbers, bad UUID).
     */
    public static BuildPlan decode(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        String[] fields = trimmed.split(";", -1);
        if (fields.length != 5) return null;
        String[] xyz = fields[1].split(",", -1);
        if (xyz.length != 3) return null;
        int x, y, z, turns, next;
        try {
            x = Integer.parseInt(xyz[0].trim());
            y = Integer.parseInt(xyz[1].trim());
            z = Integer.parseInt(xyz[2].trim());
            turns = Integer.parseInt(fields[2].trim());
            next = Integer.parseInt(fields[3].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        String who = fields[4].trim();
        UUID requester = null;
        if (!who.isEmpty()) {
            try {
                requester = UUID.fromString(who);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        BuildPlan plan = new BuildPlan(fields[0].trim(), x, y, z, turns, requester);
        plan.next = next;
        return plan;
    }

    @Override
    public String toString() {
        return encode();
    }
}