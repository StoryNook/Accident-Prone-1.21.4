package com.storynook.effects;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.TextDisplay;

/** Per-player effect state. Exists only while the player has an effect active (or forced by /debug fx). */
final class PlayerFx {
    // Forced on by /debug fx; ignores config, stats and the player setting.
    boolean forcedDrops;
    boolean forcedStink;
    /** "dust" or "lines" when forced by /debug fx stink <style>; null means use the config. */
    String forcedStyle;
    long forcedUntilMs;

    // Leak drop
    /** One hanging drop: where it hangs and the tick it lets go. */
    static final class Drop {
        final BlockDisplay display;
        final org.bukkit.Location at;
        final long fallTick;

        Drop(BlockDisplay display, org.bukkit.Location at, long fallTick) {
            this.display = display;
            this.at = at;
            this.fallTick = fallTick;
        }
    }
    final List<Drop> drops = new ArrayList<>();
    /** Tick the next hanging drop may appear (0 = not planned yet). */
    long nextDropTick;
    long nextDripTick;
    /** Last 4 positions (one per task run, 2 ticks apart), oldest first: movement over the last 6 ticks. */
    private final double[] histX = new double[4];
    private final double[] histZ = new double[4];
    private int histN;

    // Stink lines
    long startMs = System.currentTimeMillis();
    /** One live "lines"-style stink line. */
    static final class Line {
        final TextDisplay display;
        final long bornTick;
        final double sway;
        boolean risen;
        int opacity = 255;

        Line(TextDisplay display, long bornTick, double sway) {
            this.display = display;
            this.bornTick = bornTick;
            this.sway = sway;
        }
    }
    final List<Line> lines = new ArrayList<>();
    long nextLineTick;
    long lineCount;

    /** Records the position and returns the horizontal distance moved over the last 6 ticks (MAX_VALUE while unknown). */
    double track(double x, double z) {
        if (histN == histX.length) {
            System.arraycopy(histX, 1, histX, 0, histX.length - 1);
            System.arraycopy(histZ, 1, histZ, 0, histZ.length - 1);
            histN--;
        }
        histX[histN] = x;
        histZ[histN] = z;
        histN++;
        if (histN < histX.length) return Double.MAX_VALUE;
        return Math.hypot(x - histX[0], z - histZ[0]);
    }

    void resetTrack() {
        histN = 0;
    }

    boolean forcedActive(long nowMs) {
        return nowMs < forcedUntilMs;
    }
}
