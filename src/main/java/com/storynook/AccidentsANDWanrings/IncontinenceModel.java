package com.storynook.AccidentsANDWanrings;

/**
 * What an incontinence level (1 to 10) means, in one place. Level 1 is full control: no accident
 * before the bladder or bowels are full, and only a plain reminder. Level 10 is none: an accident
 * can come at almost any amount, without a warning and sometimes without a word. In between it
 * scales, and that is where the "hold it" prompts live. Once past 100% everyone is at real risk.
 * Pure Java; the chances are per check (a check runs about every 14 seconds).
 */
public final class IncontinenceModel {

    private IncontinenceModel() {}

    /** The numbers a server may tune (config section Incontinence_Model). */
    public record Tuning(double lowestStart, double chanceAtFull, double chanceMax, double silentMax) {
        public static final Tuning DEFAULT = new Tuning(5.0, 0.50, 0.90, 0.35);
    }

    public enum Prompt { REMINDER, HOLD, NONE }

    /** 0 at level 1 (full control) to 1 at level 10 (none). */
    public static double lack(double level) {
        return Math.max(0.0, Math.min(1.0, (level - 1.0) / 9.0));
    }

    /** The fullness from which an accident can happen at all: 100 at level 1, down to lowestStart at level 10. */
    public static double accidentStart(double level, Tuning t) {
        return 100.0 - lack(level) * (100.0 - t.lowestStart());
    }

    /** The chance of an accident at this check. */
    public static double accidentChance(double level, double fullness, Tuning t) {
        if (fullness >= 100.0) {
            // Full: a real risk for everyone, growing the longer it is held.
            return Math.min(t.chanceMax(), t.chanceAtFull() + (fullness - 100.0) * 0.04);
        }
        double start = accidentStart(level, t);
        if (fullness < start) return 0.0;
        double x = (fullness - start) / Math.max(1.0, 100.0 - start);
        // Rare when nearly empty, likely when nearly full; all of it scaled by how little control there is.
        return lack(level) * (0.04 + 0.70 * x * x);
    }

    /** The chance that an accident comes with no message at all. */
    public static double silentChance(double level, Tuning t) {
        double l = lack(level);
        return t.silentMax() * l * l;
    }

    /** What the player is told when a need is felt: a plain reminder, a "hold it" prompt, or nothing. */
    public static Prompt prompt(double level) {
        if (level < 2.0) return Prompt.REMINDER;
        if (level >= 9.0) return Prompt.NONE;
        return Prompt.HOLD;
    }
}
