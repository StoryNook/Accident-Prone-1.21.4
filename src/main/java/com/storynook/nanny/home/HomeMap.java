package com.storynook.nanny.home;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the Nanny knows about her home area: which blocks are chests, furnaces,
 * beds, doors and so on, plus what she last saw inside each container. Pure
 * Java (no Bukkit) so it is unit-testable; one instance per Nanny. All public
 * methods are {@code synchronized} so the map can be read from any thread.
 */
public final class HomeMap {

    /** The kinds of block the Nanny is interested in. */
    public enum Kind { STORAGE, FURNACE, CRAFTING_TABLE, BED, DOOR, TRAPDOOR, LEVER, BUTTON, WASHER, WATER }

    /** An immutable block position. */
    public static final class Pos {
        public final int x, y, z;

        public Pos(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** Squared distance from the point to the centre of this block. */
        public double distanceSquared(double px, double py, double pz) {
            double dx = (x + 0.5) - px;
            double dy = (y + 0.5) - py;
            double dz = (z + 0.5) - pz;
            return dx * dx + dy * dy + dz * dz;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Pos p)) return false;
            return x == p.x && y == p.y && z == p.z;
        }

        @Override
        public int hashCode() {
            return (x * 31 + y) * 31 + z;
        }

        @Override
        public String toString() {
            return x + "," + y + "," + z;
        }
    }

    /** block position -> kind of block known there */
    private final Map<Pos, Kind> kinds = new HashMap<>();
    /** block position -> remembered item counts (only STORAGE and FURNACE) */
    private final Map<Pos, Map<String, Integer>> contents = new HashMap<>();
    /** block position -> when the contents were last seen (0 = never) */
    private final Map<Pos, Long> seenMs = new HashMap<>();
    /** scan bookkeeping */
    private boolean scanned;
    private long lastScanMs;

    /**
     * Classify a material name. Upper-cases the input first; null for null or
     * anything she does not care about.
     */
    public static Kind kindOf(String materialName) {
        if (materialName == null) return null;
        String m = materialName.toUpperCase(Locale.ROOT);
        switch (m) {
            case "CHEST":
            case "TRAPPED_CHEST":
            case "BARREL":
                return Kind.STORAGE;
            case "FURNACE":
            case "SMOKER":
            case "BLAST_FURNACE":
                return Kind.FURNACE;
            case "CRAFTING_TABLE":
                return Kind.CRAFTING_TABLE;
            case "WATER_CAULDRON":
                return Kind.WATER;
            case "LEVER":
                return Kind.LEVER;
            default:
                break;
        }
        if (m.endsWith("_BED")) return Kind.BED;
        // TRAPDOOR must be checked before DOOR: OAK_TRAPDOOR ends in _DOOR too.
        if (m.endsWith("_TRAPDOOR")) return Kind.TRAPDOOR;
        if (m.endsWith("_DOOR")) return Kind.DOOR;
        if (m.endsWith("_BUTTON")) return Kind.BUTTON;
        return null;
    }

    /** Record a block. A position has at most one kind; a different kind replaces it. */
    public synchronized void put(Kind kind, int x, int y, int z) {
        Pos pos = new Pos(x, y, z);
        kinds.put(pos, kind);
        // Contents only make sense for containers; drop them for other kinds.
        if (kind != Kind.STORAGE && kind != Kind.FURNACE) {
            contents.remove(pos);
            seenMs.remove(pos);
        }
    }

    /** Forget the block and any remembered contents. True if something was removed. */
    public synchronized boolean remove(int x, int y, int z) {
        Pos pos = new Pos(x, y, z);
        boolean hadKind = kinds.remove(pos) != null;
        contents.remove(pos);
        seenMs.remove(pos);
        return hadKind;
    }

    /** The kind known at the position, or null when unknown. */
    public synchronized Kind kindAt(int x, int y, int z) {
        return kinds.get(new Pos(x, y, z));
    }

    /** A copy of the positions known for the kind. */
    public synchronized List<Pos> positions(Kind kind) {
        List<Pos> out = new ArrayList<>();
        for (Map.Entry<Pos, Kind> e : kinds.entrySet()) {
            if (e.getValue() == kind) out.add(e.getKey());
        }
        return out;
    }

    /** How many blocks she knows about. */
    public synchronized int size() {
        return kinds.size();
    }

    /** How many positions of that kind she knows about. */
    public synchronized int count(Kind kind) {
        int n = 0;
        for (Kind k : kinds.values()) {
            if (k == kind) n++;
        }
        return n;
    }

    /** The nearest known block of that kind, or null when she knows none. */
    public synchronized Pos nearest(Kind kind, double px, double py, double pz) {
        Pos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Map.Entry<Pos, Kind> e : kinds.entrySet()) {
            if (e.getValue() != kind) continue;
            double d = e.getKey().distanceSquared(px, py, pz);
            if (d < bestDist) {
                bestDist = d;
                best = e.getKey();
            }
        }
        return best;
    }

    /** Forget everything (used when the home is moved). Also resets scan bookkeeping. */
    public synchronized void clear() {
        kinds.clear();
        contents.clear();
        seenMs.clear();
        scanned = false;
        lastScanMs = 0L;
    }

    /** Remember that a full scan finished at {@code nowMs}. */
    public synchronized void markScanComplete(long nowMs) {
        scanned = true;
        lastScanMs = nowMs;
    }

    /** True once a full scan has finished. */
    public synchronized boolean isScanned() {
        return scanned;
    }

    /** When the last full scan finished; 0 when never. */
    public synchronized long lastScanMs() {
        return lastScanMs;
    }

    /**
     * Replace what she remembers for a container's contents. Copies the map and
     * drops entries with a count <= 0. Only stored when the position is known
     * as STORAGE or FURNACE.
     */
    public synchronized void rememberContents(int x, int y, int z,
                                               Map<String, Integer> itemCounts, long nowMs) {
        Kind kind = kinds.get(new Pos(x, y, z));
        if (kind != Kind.STORAGE && kind != Kind.FURNACE) return;
        Map<String, Integer> copy = new LinkedHashMap<>();
        if (itemCounts != null) {
            for (Map.Entry<String, Integer> e : itemCounts.entrySet()) {
                if (e.getValue() != null && e.getValue() > 0) {
                    copy.put(e.getKey(), e.getValue());
                }
            }
        }
        contents.put(new Pos(x, y, z), copy);
        seenMs.put(new Pos(x, y, z), nowMs);
    }

    /** A copy of what she last saw in the container; empty when nothing remembered. */
    public synchronized Map<String, Integer> contentsAt(int x, int y, int z) {
        Map<String, Integer> remembered = contents.get(new Pos(x, y, z));
        return remembered == null ? new LinkedHashMap<>() : new LinkedHashMap<>(remembered);
    }

    /** When the container's contents were last seen; 0 when never. */
    public synchronized long contentsSeenMs(int x, int y, int z) {
        Long seen = seenMs.get(new Pos(x, y, z));
        return seen == null ? 0L : seen;
    }

    /** Positions remembered as holding the item, most items first. */
    public synchronized List<Pos> whereIs(String itemKey) {
        List<Map.Entry<Pos, Integer>> hits = new ArrayList<>();
        for (Map.Entry<Pos, Map<String, Integer>> e : contents.entrySet()) {
            Integer count = e.getValue().get(itemKey);
            if (count != null && count > 0) hits.add(Map.entry(e.getKey(), count));
        }
        hits.sort(Comparator.comparingInt((Map.Entry<Pos, Integer> e) -> e.getValue()).reversed());
        List<Pos> out = new ArrayList<>(hits.size());
        for (Map.Entry<Pos, Integer> e : hits) out.add(e.getKey());
        return out;
    }

    /** Total amount of the item across all remembered containers. */
    public synchronized int rememberedCount(String itemKey) {
        int total = 0;
        for (Map<String, Integer> map : contents.values()) {
            Integer count = map.get(itemKey);
            if (count != null && count > 0) total += count;
        }
        return total;
    }

    /**
     * The nearest STORAGE block whose contents she has never seen (never looked
     * into), or null when she has looked into every container she knows about.
     */
    public synchronized Pos nearestUnseenStorage(double px, double py, double pz) {
        Pos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Map.Entry<Pos, Kind> e : kinds.entrySet()) {
            if (e.getValue() != Kind.STORAGE) continue;
            Pos pos = e.getKey();
            if (seenMs.getOrDefault(pos, 0L) != 0L) continue;
            double d = pos.distanceSquared(px, py, pz);
            if (d < bestDist) {
                bestDist = d;
                best = pos;
            }
        }
        return best;
    }

    /**
     * Among the positions remembered as holding {@code itemKey} (count &gt; 0)
     * that she knows as STORAGE, the nearest one to the point; null when she
     * remembers none. Furnaces and washers are never a source.
     */
    public synchronized Pos bestSource(String itemKey, double px, double py, double pz) {
        if (itemKey == null) return null;
        Pos best = null;
        double bestDist = Double.MAX_VALUE;
        for (Map.Entry<Pos, Map<String, Integer>> e : contents.entrySet()) {
            Integer count = e.getValue().get(itemKey);
            if (count == null || count <= 0) continue;
            // Only real storage: a supply run must never pull items out of a
            // furnace (or a washer, which is a furnace to the map).
            if (kinds.get(e.getKey()) != Kind.STORAGE) continue;
            double d = e.getKey().distanceSquared(px, py, pz);
            if (d < bestDist) {
                bestDist = d;
                best = e.getKey();
            }
        }
        return best;
    }

    /**
     * Among STORAGE and FURNACE blocks within {@code maxDistance} of the point
     * whose contents were last seen before {@code olderThanMs} (never seen
     * counts as 0), the one seen longest ago; null when none.
     */
    public synchronized Pos stalestStorage(double px, double py, double pz,
                                           double maxDistance, long olderThanMs) {
        Pos best = null;
        long bestSeen = Long.MAX_VALUE;
        double maxDistSq = maxDistance * maxDistance;
        for (Map.Entry<Pos, Kind> e : kinds.entrySet()) {
            if (e.getValue() != Kind.STORAGE && e.getValue() != Kind.FURNACE) continue;
            Pos pos = e.getKey();
            if (pos.distanceSquared(px, py, pz) > maxDistSq) continue;
            long seen = seenMs.getOrDefault(pos, 0L);
            if (seen >= olderThanMs) continue;
            if (seen < bestSeen) {
                bestSeen = seen;
                best = pos;
            }
        }
        return best;
    }
}