package com.storynook.nanny.home;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;

/**
 * The ground around her home point as a plain value: the world is cut into
 * square cells of {@link #CELL} x {@link #CELL} blocks, a cell is named by
 * {@code (cx, cz)} with {@code cx = Math.floorDiv(blockX, CELL)}, and the area
 * is the home cell plus the cells her household uses. No server calls, so it is
 * unit-testable and can be saved as a list of text lines.
 *
 * <p>The seed is the home cell and every cell within {@link #SEED} cells of it
 * on both axes (a 3 x 3 block of cells); those are always part of the area and
 * are never stored as members or as excluded.
 *
 * <p>Line format for one member: {@code cx,cz,lastUsedDay,P} when the owner
 * pinned it or {@code cx,cz,lastUsedDay,A} when it grew on its own; for one
 * excluded cell: {@code cx,cz,0,X}.
 */
public final class HomeArea {

    /** The width of one cell in blocks. */
    public static final int CELL = 8;
    /** How many cells around the home cell are always part of the area. */
    public static final int SEED = 1;
    /** How far a used cell may be from the area and still join it. */
    public static final int NEAR = 2;
    /** How many cells the household may grow at most. */
    public static final int MAX_CELLS = 4096;

    private final int homeCx;
    private final int homeCz;
    /** Cells the household uses, in the order they joined. */
    private final Map<Cell, Member> members = new LinkedHashMap<>();
    /** Cells the owner took out by hand; they stay out until she adds them again. */
    private final Set<Cell> excluded = new LinkedHashSet<>();

    public HomeArea(int homeX, int homeZ) {
        this.homeCx = cell(homeX);
        this.homeCz = cell(homeZ);
    }

    /** The cell a block coordinate lies in. */
    public static synchronized int cell(int block) {
        return Math.floorDiv(block, CELL);
    }

    /** True for a seed cell or a member cell. */
    public synchronized boolean contains(int x, int z) {
        int cx = cell(x);
        int cz = cell(z);
        return isSeed(cx, cz) || members.containsKey(new Cell(cx, cz));
    }

    /**
     * Somebody of the household did something at this block on this day.
     *
     * @return true when the cell joined the area
     */
    public synchronized boolean use(int x, int z, long day) {
        int cx = cell(x);
        int cz = cell(z);
        if (isSeed(cx, cz)) return false;
        Cell c = new Cell(cx, cz);
        Member m = members.get(c);
        if (m != null) {
            m.lastUsedDay = day;
            return false;
        }
        if (excluded.contains(c)) return false;
        if (members.size() >= MAX_CELLS) return false;
        if (!touchesArea(cx, cz)) return false;
        members.put(c, new Member(day, false));
        return true;
    }

    /**
     * The owner adds this cell by hand; it is pinned and never expires.
     *
     * @return true when anything changed
     */
    /**
     * Makes this square a member wherever it lies (no need to touch the rest), unless it is a seed
     * square, already a member, or was taken out by hand. Used once for a Nanny from before the
     * growing area, so she keeps the places inside her old radius.
     */
    public synchronized boolean include(int x, int z, long day) {
        int cx = cell(x);
        int cz = cell(z);
        if (isSeed(cx, cz)) return false;
        Cell c = new Cell(cx, cz);
        if (members.containsKey(c) || excluded.contains(c) || members.size() >= MAX_CELLS) return false;
        members.put(c, new Member(day, false));
        return true;
    }

    /** True for a square that is not home yet, was not taken out by hand, and lies next to home. */
    public synchronized boolean near(int x, int z) {
        int cx = cell(x);
        int cz = cell(z);
        if (isSeed(cx, cz)) return false;
        Cell c = new Cell(cx, cz);
        if (members.containsKey(c) || excluded.contains(c)) return false;
        return touchesArea(cx, cz);
    }

    public synchronized boolean add(int x, int z, long day) {
        int cx = cell(x);
        int cz = cell(z);
        if (isSeed(cx, cz)) return false;
        Cell c = new Cell(cx, cz);
        Member m = members.get(c);
        if (m != null && m.pinned) return false;
        excluded.remove(c);
        members.put(c, new Member(day, true));
        return true;
    }

    /**
     * The owner removes this cell by hand; it is excluded until she adds it again.
     *
     * @return true when anything changed
     */
    public synchronized boolean remove(int x, int z) {
        int cx = cell(x);
        int cz = cell(z);
        if (isSeed(cx, cz)) return false;
        Cell c = new Cell(cx, cz);
        boolean changed = members.remove(c) != null;
        if (excluded.add(c)) changed = true;
        return changed;
    }

    /**
     * Drops the members that were not used for longer than {@code maxAgeDays} and
     * that {@code keep} does not ask for. Removed cells do not become excluded.
     *
     * @return how many cells were removed
     */
    public synchronized int expire(long day, int maxAgeDays, BiPredicate<Integer, Integer> keep) {
        int removed = 0;
        List<Cell> stale = new ArrayList<>();
        for (Map.Entry<Cell, Member> e : members.entrySet()) {
            Member m = e.getValue();
            if (m.pinned) continue;
            if (day - m.lastUsedDay <= maxAgeDays) continue;
            if (keep != null && keep.test(e.getKey().cx, e.getKey().cz)) continue;
            stale.add(e.getKey());
        }
        for (Cell c : stale) {
            members.remove(c);
            removed++;
        }
        return removed;
    }

    /** The seed cells (9) plus the member cells. */
    public synchronized int size() {
        return (2 * SEED + 1) * (2 * SEED + 1) + members.size();
    }

    /** {@code {minX, minZ, maxX, maxZ}} in block coordinates, maxX/maxZ inclusive. */
    public synchronized int[] bounds() {
        int minCx = homeCx - SEED;
        int maxCx = homeCx + SEED;
        int minCz = homeCz - SEED;
        int maxCz = homeCz + SEED;
        for (Cell c : members.keySet()) {
            minCx = Math.min(minCx, c.cx);
            maxCx = Math.max(maxCx, c.cx);
            minCz = Math.min(minCz, c.cz);
            maxCz = Math.max(maxCz, c.cz);
        }
        return new int[] {minCx * CELL, minCz * CELL, (maxCx + 1) * CELL - 1, (maxCz + 1) * CELL - 1};
    }

    /**
     * How far the area reaches from the home point: the distance in blocks to its farthest
     * corner, rounded up. A circle of this size round the home point covers the whole area.
     */
    public synchronized int reach(int homeX, int homeZ) {
        int[] b = bounds();
        int dx = Math.max(Math.abs(homeX - b[0]), Math.abs(b[2] - homeX));
        int dz = Math.max(Math.abs(homeZ - b[1]), Math.abs(b[3] - homeZ));
        return (int) Math.ceil(Math.sqrt((double) dx * dx + (double) dz * dz));
    }

    /**
     * The border of the area as straight pieces along cell edges, each
     * {@code {x1, z1, x2, z2}} in block coordinates. A side of a cell is listed
     * when the neighbouring cell on that side is not in the area.
     */
    public synchronized List<int[]> outline() {
        List<int[]> pieces = new ArrayList<>();
        List<Cell> cells = new ArrayList<>();
        for (int dcx = -SEED; dcx <= SEED; dcx++) {
            for (int dcz = -SEED; dcz <= SEED; dcz++) {
                cells.add(new Cell(homeCx + dcx, homeCz + dcz));
            }
        }
        cells.addAll(members.keySet());
        for (Cell c : cells) {
            int x0 = c.cx * CELL;
            int x1 = (c.cx + 1) * CELL;
            int z0 = c.cz * CELL;
            int z1 = (c.cz + 1) * CELL;
            if (!inArea(c.cx - 1, c.cz)) pieces.add(new int[] {x0, z0, x0, z1});
            if (!inArea(c.cx + 1, c.cz)) pieces.add(new int[] {x1, z0, x1, z1});
            if (!inArea(c.cx, c.cz - 1)) pieces.add(new int[] {x0, z0, x1, z0});
            if (!inArea(c.cx, c.cz + 1)) pieces.add(new int[] {x0, z1, x1, z1});
        }
        return pieces;
    }

    /** One line per member and one per excluded cell, in a stable order. */
    public synchronized List<String> encode() {
        List<String> lines = new ArrayList<>();
        TreeMap<Cell, Member> sorted = new TreeMap<>(members);
        for (Map.Entry<Cell, Member> e : sorted.entrySet()) {
            Cell c = e.getKey();
            lines.add(c.cx + "," + c.cz + "," + e.getValue().lastUsedDay + ","
                    + (e.getValue().pinned ? "P" : "A"));
        }
        List<Cell> gone = new ArrayList<>(excluded);
        gone.sort(null);
        for (Cell c : gone) {
            lines.add(c.cx + "," + c.cz + ",0,X");
        }
        return lines;
    }

    /** A new area for that home point with the lines read back; bad lines are skipped. */
    public static synchronized HomeArea decode(int homeX, int homeZ, List<String> lines) {
        HomeArea area = new HomeArea(homeX, homeZ);
        if (lines == null) return area;
        for (String line : lines) {
            if (line == null) continue;
            String t = line.trim();
            if (t.isEmpty()) continue;
            String[] f = t.split(",", -1);
            if (f.length != 4) continue;
            int cx;
            int cz;
            try {
                cx = Integer.parseInt(f[0].trim());
                cz = Integer.parseInt(f[1].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (area.isSeed(cx, cz)) continue;
            Cell c = new Cell(cx, cz);
            if ("X".equals(f[3].trim())) {
                area.excluded.add(c);
                continue;
            }
            long day;
            try {
                day = Long.parseLong(f[2].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            boolean pinned;
            String flag = f[3].trim();
            if ("P".equals(flag)) pinned = true;
            else if ("A".equals(flag)) pinned = false;
            else continue;
            if (area.members.size() >= MAX_CELLS) continue;
            area.members.put(c, new Member(day, pinned));
        }
        return area;
    }

    private boolean isSeed(int cx, int cz) {
        return Math.abs(cx - homeCx) <= SEED && Math.abs(cz - homeCz) <= SEED;
    }

    /** True when a seed or member cell lies within {@link #NEAR} cells on both axes. */
    private boolean touchesArea(int cx, int cz) {
        for (int dcx = -SEED; dcx <= SEED; dcx++) {
            for (int dcz = -SEED; dcz <= SEED; dcz++) {
                if (Math.abs(cx - (homeCx + dcx)) <= NEAR && Math.abs(cz - (homeCz + dcz)) <= NEAR) {
                    return true;
                }
            }
        }
        for (Cell c : members.keySet()) {
            if (Math.abs(cx - c.cx) <= NEAR && Math.abs(cz - c.cz) <= NEAR) return true;
        }
        return false;
    }

    private boolean inArea(int cx, int cz) {
        return isSeed(cx, cz) || members.containsKey(new Cell(cx, cz));
    }

    private static final class Member {
        private long lastUsedDay;
        private final boolean pinned;

        private Member(long lastUsedDay, boolean pinned) {
            this.lastUsedDay = lastUsedDay;
            this.pinned = pinned;
        }
    }

    private record Cell(int cx, int cz) implements Comparable<Cell> {
        @Override
        public synchronized int compareTo(Cell o) {
            if (cx != o.cx) return Integer.compare(cx, o.cx);
            return Integer.compare(cz, o.cz);
        }
    }
}
