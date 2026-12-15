package com.storynook.nanny.farm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.storynook.nanny.home.HomeMap;

/**
 * The auto farms the Nanny has learned about: she never runs one she has not
 * seen work herself. She watches a player use a switch in the home, sees what
 * comes out of the field and where it lands, and remembers the answer here, the
 * way she remembers what a switch does in {@link com.storynook.nanny.home.SwitchBook}.
 * Pure Java (no Bukkit) so it is unit-testable; one instance per Nanny. All
 * public methods are {@code synchronized} so the book can be read from any
 * thread.
 */
public final class FarmBook {

    /**
     * One learned farm: the switch that runs it, what it gives, the box it
     * works in and the chests the produce was seen entering. Immutable; the
     * lists are unmodifiable copies.
     */
    public static final class Farm {
        /** The switch that runs the farm. */
        public final HomeMap.Pos at;
        /** True for a lever, false for a button. */
        public final boolean lever;
        /** Item names seen coming out, most first. */
        public final List<String> produce;
        /** The box the farm works in. */
        public final int minX, minY, minZ, maxX, maxY, maxZ;
        /** Collection chests the produce was seen entering; may be empty. */
        public final List<HomeMap.Pos> chests;
        /** Items seen on the last run. */
        public final int lastYield;

        public Farm(HomeMap.Pos at, boolean lever, List<String> produce,
                    int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                    List<HomeMap.Pos> chests, int lastYield) {
            this.at = at;
            this.lever = lever;
            this.produce = produce == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(produce));
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.chests = chests == null
                    ? Collections.<HomeMap.Pos>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(chests));
            this.lastYield = lastYield;
        }

        /**
         * What she calls the farm in conversation: the first thing it gives,
         * in words ("sugar cane"), or just "farm" when she has seen nothing
         * come out of it yet.
         */
        public String name() {
            if (produce.isEmpty()) return "farm";
            return produce.get(0).toLowerCase(Locale.ROOT).replace('_', ' ');
        }

        /** True when the position is inside the box the farm works in. */
        public boolean inBox(int x, int y, int z) {
            return x >= minX && x <= maxX
                    && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }

        /**
         * {@code x,y,z;L;WHEAT,SUGAR_CANE;minX,minY,minZ,maxX,maxY,maxZ;chest
         * positions;lastYield} — fields separated by {@code ;}: position,
         * {@code L} or {@code B}, the produce names joined with commas (may be
         * empty), the box, the chest positions separated by single spaces (may
         * be empty) and the last yield.
         */
        public String encode() {
            StringBuilder sb = new StringBuilder();
            sb.append(at.x).append(',').append(at.y).append(',').append(at.z);
            sb.append(';').append(lever ? "L" : "B");
            sb.append(';').append(joinProduce());
            sb.append(';').append(minX).append(',').append(minY).append(',').append(minZ)
              .append(',').append(maxX).append(',').append(maxY).append(',').append(maxZ);
            sb.append(';').append(joinChests());
            sb.append(';').append(lastYield);
            return sb.toString();
        }

        private String joinProduce() {
            if (produce == null || produce.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < produce.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(produce.get(i));
            }
            return sb.toString();
        }

        private String joinChests() {
            if (chests == null || chests.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < chests.size(); i++) {
                if (i > 0) sb.append(' ');
                HomeMap.Pos p = chests.get(i);
                sb.append(p.x).append(',').append(p.y).append(',').append(p.z);
            }
            return sb.toString();
        }

        @Override
        public String toString() {
            return encode();
        }
    }

    /** switch position -> the farm it runs, in the order first learned. */
    private final Map<HomeMap.Pos, Farm> farms = new LinkedHashMap<>();

    /** Remember a farm, replacing any earlier one for the same switch. */
    public synchronized void put(Farm f) {
        if (f == null || f.at == null) return;
        farms.put(f.at, f);
    }

    /** The farm whose switch is at the position, or null. */
    public synchronized Farm get(int x, int y, int z) {
        return farms.get(new HomeMap.Pos(x, y, z));
    }

    /** Forget the farm at the switch position. True when something was removed. */
    public synchronized boolean remove(int x, int y, int z) {
        return farms.remove(new HomeMap.Pos(x, y, z)) != null;
    }

    /** A copy of everything she knows, in the order first learned. */
    public synchronized List<Farm> farms() {
        return new ArrayList<>(farms.values());
    }

    /** How many farms she knows about. */
    public synchronized int size() {
        return farms.size();
    }

    /**
     * The farm that gives the item, whichever switch she learned it from; when
     * several farms give it, the one that gave the most last time. Null when
     * none of them gives it.
     */
    public synchronized Farm byProduce(String item) {
        if (item == null) return null;
        Farm best = null;
        for (Farm f : farms.values()) {
            if (!gives(f, item)) continue;
            if (best == null || f.lastYield > best.lastYield) best = f;
        }
        return best;
    }

    /** True when the farm has seen the item come out, ignoring case. */
    private static boolean gives(Farm f, String item) {
        for (String name : f.produce) {
            if (name != null && name.equalsIgnoreCase(item)) return true;
        }
        return false;
    }

    /**
     * The farm whose switch is nearest the point, or null when she knows no
     * farm.
     */
    public synchronized Farm nearest(double px, double py, double pz) {
        Farm best = null;
        double bestDist = Double.MAX_VALUE;
        for (Farm f : farms.values()) {
            if (f.at == null) continue;
            double d = f.at.distanceSquared(px, py, pz);
            if (d < bestDist) {
                bestDist = d;
                best = f;
            }
        }
        return best;
    }

    /** Every farm as one encoded line each. */
    public synchronized List<String> encodeAll() {
        List<String> out = new ArrayList<>(farms.size());
        for (Farm f : farms.values()) {
            out.add(f.encode());
        }
        return out;
    }

    /**
     * The reverse of {@link #encodeAll()}; a null list gives an empty book and
     * a bad line is skipped rather than thrown away with the rest.
     */
    public static FarmBook decodeAll(List<String> lines) {
        FarmBook book = new FarmBook();
        if (lines == null) return book;
        for (String line : lines) {
            Farm f = decode(line);
            if (f != null) book.put(f);
        }
        return book;
    }

    /**
     * The reverse of {@link Farm#encode()}; null for null, blank or malformed
     * input (wrong number of fields, bad numbers, bad switch type).
     */
    public static Farm decode(String line) {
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
        List<String> produce = parseProduce(fields[2]);
        if (produce == null) return null;
        int[] box = parseBox(fields[3]);
        if (box == null) return null;
        List<HomeMap.Pos> chests = parsePositions(fields[4]);
        if (chests == null) return null;
        int lastYield;
        try {
            lastYield = Integer.parseInt(fields[5].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        return new Farm(at, lever, produce,
                box[0], box[1], box[2], box[3], box[4], box[5], chests, lastYield);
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

    /** {@code minX,minY,minZ,maxX,maxY,maxZ}; null when malformed. */
    private static int[] parseBox(String field) {
        String[] parts = field.split(",", -1);
        if (parts.length != 6) return null;
        int[] box = new int[6];
        for (int i = 0; i < 6; i++) {
            try {
                box[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return box;
    }

    /** Comma-separated item names; an empty field is an empty list. */
    private static List<String> parseProduce(String field) {
        List<String> out = new ArrayList<>();
        if (field == null) return out;
        String trimmed = field.trim();
        if (trimmed.isEmpty()) return out;
        for (String token : trimmed.split(",", -1)) {
            String name = token.trim();
            if (name.isEmpty()) return null;
            out.add(name);
        }
        return out;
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