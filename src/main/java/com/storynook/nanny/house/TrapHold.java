package com.storynook.nanny.house;

import com.storynook.nanny.home.HomeMap;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One trap she has closed on a little, as a plain value that can be saved as
 * a single text line and read back after a restart. No server calls, so it is
 * unit-testable.
 *
 * <p>Line format, fields separated by {@code ;}: little id, world name,
 * switch {@code x,y,z}, {@code L} or {@code B}, {@code 1}/{@code 0} for
 * closed-when-on, the release time (wall-clock milliseconds), {@code N} when
 * she only noticed the little in there or {@code O} when it was ordered, and
 * the cell positions separated by spaces (may be empty).
 */
public record TrapHold(UUID little, String world, int x, int y, int z, boolean lever,
                       boolean closedWhenOn, long releaseAtMs, boolean noticed,
                       List<HomeMap.Pos> cell) {

    public TrapHold {
        cell = cell == null ? List.of() : List.copyOf(cell);
    }

    /** The saved line for this hold. */
    public String encode() {
        StringBuilder sb = new StringBuilder();
        sb.append(little).append(';');
        sb.append(world == null ? "" : world.replace(';', '_')).append(';');
        sb.append(x).append(',').append(y).append(',').append(z).append(';');
        sb.append(lever ? "L" : "B").append(';');
        sb.append(closedWhenOn ? "1" : "0").append(';');
        sb.append(releaseAtMs).append(';');
        sb.append(noticed ? "N" : "O").append(';');
        for (int i = 0; i < cell.size(); i++) {
            if (i > 0) sb.append(' ');
            HomeMap.Pos p = cell.get(i);
            sb.append(p.x).append(',').append(p.y).append(',').append(p.z);
        }
        return sb.toString();
    }

    /** The reverse of {@link #encode()}; null for null, blank or malformed input. */
    public static TrapHold decode(String line) {
        if (line == null) return null;
        String t = line.trim();
        if (t.isEmpty()) return null;
        String[] f = t.split(";", -1);
        if (f.length != 8) return null;
        try {
            UUID little = UUID.fromString(f[0]);
            if (f[1].isEmpty()) return null;
            int[] at = triple(f[2]);
            if (at == null) return null;
            boolean lever;
            if ("L".equals(f[3])) lever = true;
            else if ("B".equals(f[3])) lever = false;
            else return null;
            boolean closedWhenOn;
            if ("1".equals(f[4])) closedWhenOn = true;
            else if ("0".equals(f[4])) closedWhenOn = false;
            else return null;
            long releaseAt = Long.parseLong(f[5].trim());
            boolean noticed;
            if ("N".equals(f[6])) noticed = true;
            else if ("O".equals(f[6])) noticed = false;
            else return null;
            List<HomeMap.Pos> cell = new ArrayList<>();
            String cells = f[7].trim();
            if (!cells.isEmpty()) {
                for (String token : cells.split(" ")) {
                    if (token.isEmpty()) continue;
                    int[] c = triple(token);
                    if (c == null) return null;
                    cell.add(new HomeMap.Pos(c[0], c[1], c[2]));
                }
            }
            return new TrapHold(little, f[1], at[0], at[1], at[2], lever, closedWhenOn,
                    releaseAt, noticed, cell);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int[] triple(String s) {
        String[] p = s.split(",", -1);
        if (p.length != 3) return null;
        try {
            return new int[] {Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()),
                    Integer.parseInt(p[2].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
