package com.storynook.nanny.house;

import java.util.UUID;

/**
 * One standing order: the Nanny owes {@code wanted} of {@code output}, and
 * people keep ticking {@code delivered} up as they bring items. Pure data, no
 * Bukkit imports, so it is unit-testable directly.
 *
 * <p>Item names are Minecraft material names in upper case, e.g.
 * {@code SMOOTH_STONE}.
 */
public class HouseJob {

    private final String output;
    private final int wanted;
    private int delivered;
    private final UUID requester;
    private final long createdMs;

    public HouseJob(String output, int wanted, UUID requester, long createdMs) {
        this.output = output == null ? null : output.trim().toUpperCase(java.util.Locale.ROOT);
        this.wanted = Math.max(wanted, 1);
        this.delivered = 0;
        this.requester = requester;
        this.createdMs = createdMs;
    }

    /** The item the order is for (upper-cased). */
    public String getOutput() {
        return output;
    }

    /** How many were asked for (at least 1). */
    public int getWanted() {
        return wanted;
    }

    /** How many have been delivered so far. */
    public synchronized int getDelivered() {
        return delivered;
    }

    /** Who asked, or null when nobody in particular did. */
    public UUID getRequester() {
        return requester;
    }

    /** When the order was made, in milliseconds. */
    public long getCreatedMs() {
        return createdMs;
    }

    /** Ticks the delivered count up; ignores n <= 0. */
    public synchronized void addDelivered(int n) {
        if (n <= 0) return;
        delivered += n;
    }

    /** How many are still owed; never below 0. */
    public synchronized int remaining() {
        return Math.max(wanted - delivered, 0);
    }

    /** True when everything owed has been delivered. */
    public synchronized boolean isDone() {
        return remaining() == 0;
    }

    /** {@code OUTPUT;wanted;delivered;requester-or-empty;createdMs}. */
    public synchronized String encode() {
        return output + ";" + wanted + ";" + delivered + ";"
                + (requester == null ? "" : requester.toString()) + ";" + createdMs;
    }

    /**
     * The reverse of {@link #encode()}; null for null, blank or malformed
     * input (wrong number of parts, bad numbers, bad UUID). A decoded job
     * keeps its delivered count.
     */
    public static HouseJob decode(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        String[] parts = trimmed.split(";", -1);
        if (parts.length != 5) return null;
        String output = parts[0];
        if (output.isEmpty()) return null;
        int wanted;
        int delivered;
        long createdMs;
        try {
            wanted = Integer.parseInt(parts[1]);
            delivered = Integer.parseInt(parts[2]);
            createdMs = Long.parseLong(parts[4]);
        } catch (NumberFormatException e) {
            return null;
        }
        UUID requester = null;
        if (!parts[3].isEmpty()) {
            try {
                requester = UUID.fromString(parts[3]);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        HouseJob job = new HouseJob(output, wanted, requester, createdMs);
        if (delivered > 0) job.addDelivered(delivered);
        return job;
    }
}
