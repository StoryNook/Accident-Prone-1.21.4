package com.storynook.nanny.home;

/**
 * Walks every block column of a home area a little at a time so a scan can be
 * spread over many server ticks. Pure Java, no Bukkit. The order is y fastest,
 * then z, then x: the cursor starts at the lowest y of the first column and
 * works its way up before moving to the next column.
 */
public final class HomeScanCursor {

    private final int cx, cy, cz;
    private final int radius, down, up;
    private final int minY, maxY;
    private final int minX, maxX, minZ, maxZ;
    private final long total;

    private int x, y, z;
    private boolean finished;

    /**
     * Covers x in [cx-r, cx+r], z in [cz-r, cz+r], y in [cy-down, cy+up].
     * A radius below 0 counts as 0.
     */
    public HomeScanCursor(int centreX, int centreY, int centreZ,
                          int radius, int down, int up) {
        this.cx = centreX;
        this.cy = centreY;
        this.cz = centreZ;
        this.radius = Math.max(0, radius);
        this.down = down;
        this.up = up;
        this.minX = centreX - this.radius;
        this.maxX = centreX + this.radius;
        this.minZ = centreZ - this.radius;
        this.maxZ = centreZ + this.radius;
        this.minY = centreY - down;
        this.maxY = centreY + up;
        long width = (this.maxX - this.minX + 1);
        long depth = (this.maxZ - this.minZ + 1);
        long height = (this.maxY - this.minY + 1);
        this.total = width * depth * height;
        this.x = minX;
        this.y = minY;
        this.z = minZ;
        this.finished = total <= 0;
    }

    /** True while there are blocks left to look at. */
    /** A cursor over any box of ground (block coordinates, inclusive), not only a square round a centre. */
    public static HomeScanCursor box(int minX, int maxX, int minZ, int maxZ, int centreY, int down, int up) {
        return new HomeScanCursor(minX, maxX, minZ, maxZ, centreY, down, up, true);
    }

    private HomeScanCursor(int minX, int maxX, int minZ, int maxZ, int centreY, int down, int up, boolean box) {
        this.cx = (minX + maxX) / 2;
        this.cy = centreY;
        this.cz = (minZ + maxZ) / 2;
        this.radius = Math.max(maxX - minX, maxZ - minZ) / 2;
        this.down = down;
        this.up = up;
        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.minY = centreY - down;
        this.maxY = centreY + up;
        this.total = (long) (maxX - minX + 1) * (maxZ - minZ + 1) * (this.maxY - this.minY + 1);
        this.x = minX;
        this.y = minY;
        this.z = minZ;
        this.finished = total <= 0;
    }

    public boolean hasNext() {
        return !finished;
    }

    /** The x of the current block. */
    public int x() {
        return x;
    }

    /** The y of the current block. */
    public int y() {
        return y;
    }

    /** The z of the current block. */
    public int z() {
        return z;
    }

    /** Move to the next block (y fastest, then z, then x). */
    public void advance() {
        y++;
        if (y > maxY) {
            y = minY;
            z++;
            if (z > maxZ) {
                z = minZ;
                x++;
                if (x > maxX) {
                    finished = true;
                }
            }
        }
    }

    /** Jump to the first y of the next column (used when a chunk is not loaded). */
    public void skipColumn() {
        z++;
        if (z > maxZ) {
            z = minZ;
            x++;
            if (x > maxX) {
                finished = true;
                return;
            }
        }
        y = minY;
    }

    /** How many blocks this cursor covers. */
    public long total() {
        return total;
    }

    /** Start over from the first block. */
    public void reset() {
        x = minX;
        y = minY;
        z = minZ;
        finished = total <= 0;
    }
}