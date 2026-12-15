package com.storynook.nanny.home;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the Nanny learned each switch in her home does. She never presses an
 * unknown switch herself: she watches what happens when a player uses one and
 * remembers the answer here, the way a housemate would. Pure Java (no Bukkit)
 * so it is unit-testable; one instance per Nanny. All public methods are
 * {@code synchronized} so the book can be read from any thread.
 */
public final class SwitchBook {

    /** What a switch turned out to do. */
    public enum Kind { DOOR, TRAP, MACHINE, NOTHING }

    /**
     * One learned switch: where it is, what it is, and what it moves.
     * Immutable; the position lists are unmodifiable copies.
     */
    public static final class Entry {
        /** The switch itself. */
        public final HomeMap.Pos at;
        /** True for a lever, false for a button. */
        public final boolean lever;
        /** What the switch does. */
        public final Kind kind;
        /** For a lever: the contraption is closed/extended while the lever is ON. */
        public final boolean closedWhenOn;
        /** The pistons or doors it moves. */
        public final List<HomeMap.Pos> parts;
        /** For a TRAP: the feet positions where a player is held. */
        public final List<HomeMap.Pos> cell;

        public Entry(HomeMap.Pos at, boolean lever, Kind kind, boolean closedWhenOn,
                     List<HomeMap.Pos> parts, List<HomeMap.Pos> cell) {
            this.at = at;
            this.lever = lever;
            this.kind = kind;
            this.closedWhenOn = closedWhenOn;
            this.parts = parts == null
                    ? Collections.<HomeMap.Pos>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(parts));
            this.cell = cell == null
                    ? Collections.<HomeMap.Pos>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(cell));
        }

        /**
         * {@code x,y,z;L;KIND;1;x,y,z x,y;z;x,y,z} — fields separated by
         * {@code ;}: position, {@code L} or {@code B}, kind name,
         * {@code 1}/{@code 0} for closedWhenOn, then the parts and the cell
         * positions, each separated by single spaces (either may be empty).
         */
        public String encode() {
            StringBuilder sb = new StringBuilder();
            sb.append(at.x).append(',').append(at.y).append(',').append(at.z);
            sb.append(';').append(lever ? "L" : "B");
            sb.append(';').append(kind.name());
            sb.append(';').append(closedWhenOn ? "1" : "0");
            sb.append(';').append(join(parts));
            sb.append(';').append(join(cell));
            return sb.toString();
        }

        private static String join(List<HomeMap.Pos> positions) {
            if (positions == null || positions.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < positions.size(); i++) {
                if (i > 0) sb.append(' ');
                HomeMap.Pos p = positions.get(i);
                sb.append(p.x).append(',').append(p.y).append(',').append(p.z);
            }
            return sb.toString();
        }

        @Override
        public String toString() {
            return encode();
        }
    }

    /** switch position -> what it does, in the order first learned. */
    private final Map<HomeMap.Pos, Entry> entries = new LinkedHashMap<>();

    /**
     * What a switch does, from what was seen while a player used it: pistons
     * with honey are a trap, pistons alone a machine, doors a door, and
     * nothing else is worth remembering.
     */
    public static Kind classify(int pistons, boolean honey, int doorsChanged) {
        // A trap closes in on someone standing on honey: with pistons, or with
        // trapdoors that flip up around a honey floor.
        if ((pistons > 0 || doorsChanged > 0) && honey) return Kind.TRAP;
        if (pistons > 0) return Kind.MACHINE;
        if (doorsChanged > 0) return Kind.DOOR;
        return Kind.NOTHING;
    }

    /** Remember what a switch does, replacing any earlier entry for it. */
    public synchronized void put(Entry e) {
        if (e == null || e.at == null) return;
        entries.put(e.at, e);
    }

    /** What she knows about the switch at the position, or null. */
    public synchronized Entry get(int x, int y, int z) {
        return entries.get(new HomeMap.Pos(x, y, z));
    }

    /** Forget the switch at the position. True when something was removed. */
    public synchronized boolean remove(int x, int y, int z) {
        return entries.remove(new HomeMap.Pos(x, y, z)) != null;
    }

    /** A copy of everything she knows, in the order first learned. */
    public synchronized List<Entry> entries() {
        return new ArrayList<>(entries.values());
    }

    /** How many switches she knows about. */
    public synchronized int size() {
        return entries.size();
    }

    /**
     * The TRAP whose cell holds a player standing at the position, or null
     * when no trap holds her there.
     */
    public synchronized Entry trapHolding(int x, int y, int z) {
        HomeMap.Pos pos = new HomeMap.Pos(x, y, z);
        for (Entry e : entries.values()) {
            if (e.kind != Kind.TRAP) continue;
            if (e.cell.contains(pos)) return e;
        }
        return null;
    }

    /**
     * The TRAP whose switch is nearest the point, or null when she knows no
     * trap.
     */
    public synchronized Entry nearestTrap(double px, double py, double pz) {
        Entry best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entry e : entries.values()) {
            if (e.kind != Kind.TRAP) continue;
            double d = e.at.distanceSquared(px, py, pz);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    /**
     * The DOOR entry whose parts include the position — or the position one
     * block below it, so the top half of a door finds the same switch. Null
     * when no door she knows about moves that block.
     */
    public synchronized Entry doorSwitchFor(int x, int y, int z) {
        HomeMap.Pos pos = new HomeMap.Pos(x, y, z);
        HomeMap.Pos below = new HomeMap.Pos(x, y - 1, z);
        for (Entry e : entries.values()) {
            if (e.kind != Kind.DOOR) continue;
            if (e.parts.contains(pos) || e.parts.contains(below)) return e;
        }
        return null;
    }

    /** Every entry as one encoded line each. */
    public synchronized List<String> encodeAll() {
        List<String> out = new ArrayList<>(entries.size());
        for (Entry e : entries.values()) {
            out.add(e.encode());
        }
        return out;
    }

    /**
     * The reverse of {@link #encodeAll()}; a null list gives an empty book and
     * a bad line is skipped rather than thrown away with the rest.
     */
    public static SwitchBook decodeAll(List<String> lines) {
        SwitchBook book = new SwitchBook();
        if (lines == null) return book;
        for (String line : lines) {
            Entry e = decode(line);
            if (e != null) book.put(e);
        }
        return book;
    }

    /**
     * The reverse of {@link Entry#encode()}; null for null, blank or malformed
     * input (wrong number of fields, bad numbers, unknown kind).
     */
    public static Entry decode(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return null;
        String[] fields = trimmed.split(";", -1);
        if (fields.length != 6) return null;
        HomeMap.Pos at = parsePos(fields[0]);
        if (at == null) return null;
        boolean lever;
        if ("L".equals(fields[1])) {
            lever = true;
        } else if ("B".equals(fields[1])) {
            lever = false;
        } else {
            return null;
        }
        Kind kind;
        try {
            kind = Kind.valueOf(fields[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
        boolean closedWhenOn;
        if ("1".equals(fields[3])) {
            closedWhenOn = true;
        } else if ("0".equals(fields[3])) {
            closedWhenOn = false;
        } else {
            return null;
        }
        List<HomeMap.Pos> parts = parsePositions(fields[4]);
        List<HomeMap.Pos> cell = parsePositions(fields[5]);
        if (parts == null || cell == null) return null;
        return new Entry(at, lever, kind, closedWhenOn, parts, cell);
    }

    /** {@code x,y,z} with three integers; null when malformed. */
    private static HomeMap.Pos parsePos(String field) {
        String[] xyz = field.split(",", -1);
        if (xyz.length != 3) return null;
        try {
            return new HomeMap.Pos(Integer.parseInt(xyz[0].trim()),
                    Integer.parseInt(xyz[1].trim()),
                    Integer.parseInt(xyz[2].trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Space-separated positions; an empty field is an empty list. */
    private static List<HomeMap.Pos> parsePositions(String field) {
        List<HomeMap.Pos> out = new ArrayList<>();
        if (field == null) return out;
        String trimmed = field.trim();
        if (trimmed.isEmpty()) return out;
        for (String token : trimmed.split(" ")) {
            if (token.isEmpty()) continue;
            HomeMap.Pos pos = parsePos(token);
            if (pos == null) return null;
            out.add(pos);
        }
        return out;
    }
}