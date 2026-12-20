package com.storynook.nanny;

import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Per-(Nanny, little) behavior score and streak management.
 *
 * <p>Score is bidirectional in [-100, +100]; streak is bidirectional in [-50, +50].
 * Streak halves every real-time minute (lazy on access). Score decay (1 per Minecraft
 * day) is applied by NannyCareEngine on its tick — not here, since this class is
 * agnostic of world ticks.
 *
 * <p>Sycophancy gate: when {@code score < 0 AND streak > +20}, incoming positive
 * deltas are halved before applying. Prevents farming positive score while still in
 * negative territory via rapid-fire compliments.
 *
 * <p>Clock is injected via {@link LongSupplier} ({@code System::currentTimeMillis} in
 * production, atomic-controlled in tests) so streak decay is deterministic.
 */
public class BehaviorScoreboard {

    public static final int SCORE_FLOOR = -100;
    public static final int SCORE_CEIL  = +100;
    public static final int STREAK_FLOOR = -50;
    public static final int STREAK_CEIL  = +50;

    public static final int SYCOPHANCY_SCORE_THRESHOLD  = 0;
    public static final int SYCOPHANCY_STREAK_THRESHOLD = +20;
    public static final double SYCOPHANCY_DAMPEN_FACTOR = 0.5;

    public static final long STREAK_HALF_LIFE_MS = 60_000L;

    /**
     * Score-toward-zero drift cadence. The score moves 1 toward 0 every
     * SCORE_DRIFT_INTERVAL_MS of real time, lazily on access. Default 20 minutes
     * = one Minecraft day (matches the documented Score_Decay_Per_MCDay knob).
     */
    public static final long SCORE_DRIFT_INTERVAL_MS = 20L * 60_000L;

    /** Per-little last-drift timestamp. Not persisted — resets to "now" on plugin restart. */
    private final java.util.Map<UUID, Long> scoreDriftLastTs = new java.util.concurrent.ConcurrentHashMap<>();

    private final LongSupplier nowSupplier;

    /** Drift cadence in use (Score_Decay_Per_MCDay: N points per Minecraft day; 0 switches the drift off). */
    private volatile long driftIntervalMs = SCORE_DRIFT_INTERVAL_MS;

    public void setDriftPerMcDay(int perDay) {
        driftIntervalMs = perDay <= 0 ? Long.MAX_VALUE : Math.max(1L, SCORE_DRIFT_INTERVAL_MS / perDay);
    }

    public BehaviorScoreboard(LongSupplier nowSupplier) {
        this.nowSupplier = nowSupplier;
    }

    public BehaviorScoreboard() {
        this(System::currentTimeMillis);
    }

    /**
     * Records a score-changing event. Applies streak decay first (lazy), then applies
     * any sycophancy dampening, then updates both score and streak.
     *
     * @param data       the Nanny whose perspective this is from
     * @param little       the little being scored
     * @param signal     informational tag (logged, not stored)
     * @param rawDelta   the unmodified delta; positive = nice, negative = naughty
     */
    public void record(NannyData data, UUID little, String signal, int rawDelta) {
        record(data, little, signal, rawDelta, null);
    }

    /** As above; {@code said} is the little's own message, kept (shortened) as the reason for a worse model judgment. */
    public void record(NannyData data, UUID little, String signal, int rawDelta, String said) {
        applyStreakDecay(data, little);
        applyScoreDrift(data, little);
        int score = data.getBehaviorScore().getOrDefault(little, 0);
        int streak = data.getBehaviorStreak().getOrDefault(little, 0);

        // Reset streak to 0 when direction flips (positive↔negative), so streak
        // tracks *recent* intent rather than being offset by prior opposite behavior.
        if ((rawDelta > 0 && streak < 0) || (rawDelta < 0 && streak > 0)) {
            streak = 0;
        }

        // Streak always accumulates the raw delta (undampened) so it reliably
        // reflects recent enthusiasm regardless of whether score dampening fires.
        int newStreak = clamp(streak + rawDelta, STREAK_FLOOR, STREAK_CEIL);

        // Sycophancy gate: dampen positive score delta when the little is not yet in
        // positive territory (score < 0) but has been piling on positives fast enough
        // to exceed the streak threshold. Prevents farming score from a naughty hole
        // via rapid-fire compliments.
        int effectiveDelta = rawDelta;
        if (rawDelta > 0
                && score < SYCOPHANCY_SCORE_THRESHOLD
                && newStreak > SYCOPHANCY_STREAK_THRESHOLD) {
            effectiveDelta = (int) Math.round(rawDelta * SYCOPHANCY_DAMPEN_FACTOR);
        }

        int newScore = clamp(score + effectiveDelta, SCORE_FLOOR, SCORE_CEIL);

        data.getBehaviorScore().put(little, newScore);
        data.getBehaviorStreak().put(little, newStreak);
        data.getScoreReasons().addSignal(little, nowSupplier.getAsLong(), signal, effectiveDelta, said);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("behavior_score",
                    com.storynook.debug.TestNames.of(little),
                    "signal", signal,
                    "delta", String.valueOf(effectiveDelta),
                    "score", String.valueOf(newScore));
        }
    }

    /**
     * Records an earned score change that bypasses the sycophancy gate.
     * Use for explicit milestone credits (e.g. serving out a diaper punishment)
     * where the little genuinely earned the points and dampening would feel like
     * the system reneging on the reward. Still applies streak decay/drift and
     * still clamps to the score floor/ceiling; only the dampen step is skipped.
     */
    public void recordRaw(NannyData data, UUID little, String signal, int rawDelta) {
        applyStreakDecay(data, little);
        applyScoreDrift(data, little);
        int score = data.getBehaviorScore().getOrDefault(little, 0);
        int streak = data.getBehaviorStreak().getOrDefault(little, 0);

        if ((rawDelta > 0 && streak < 0) || (rawDelta < 0 && streak > 0)) {
            streak = 0;
        }
        int newStreak = clamp(streak + rawDelta, STREAK_FLOOR, STREAK_CEIL);
        int newScore = clamp(score + rawDelta, SCORE_FLOOR, SCORE_CEIL);

        data.getBehaviorScore().put(little, newScore);
        data.getBehaviorStreak().put(little, newStreak);
        data.getScoreReasons().addSignal(little, nowSupplier.getAsLong(), signal, rawDelta);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("behavior_score",
                    com.storynook.debug.TestNames.of(little),
                    "signal", signal,
                    "delta", String.valueOf(rawDelta),
                    "score", String.valueOf(newScore));
        }
    }

    public int getScore(NannyData data, UUID little) {
        applyStreakDecay(data, little);
        applyScoreDrift(data, little);
        return data.getBehaviorScore().getOrDefault(little, 0);
    }

    public int getStreak(NannyData data, UUID little) {
        applyStreakDecay(data, little);
        return data.getBehaviorStreak().getOrDefault(little, 0);
    }

    /**
     * Drift the per-little score 1 step toward 0 for every elapsed
     * {@link #SCORE_DRIFT_INTERVAL_MS} of real time since the last drift tick.
     * No-op when the score is already 0. Lazy on access; idempotent under no
     * elapsed time.
     */
    private void applyScoreDrift(NannyData data, UUID little) {
        long now = nowSupplier.getAsLong();
        Long last = scoreDriftLastTs.get(little);
        if (last == null) {
            scoreDriftLastTs.put(little, now);
            return;
        }
        long elapsed = now - last;
        if (elapsed < driftIntervalMs) return;

        int ticks = (int) (elapsed / driftIntervalMs);
        int score = data.getBehaviorScore().getOrDefault(little, 0);
        int sign = Integer.signum(score);
        int magnitude = Math.abs(score);
        int newMagnitude = Math.max(0, magnitude - ticks);
        int newScore = sign * newMagnitude;
        if (newScore != score) {
            data.getBehaviorScore().put(little, newScore);
        }
        scoreDriftLastTs.put(little, last + (long) ticks * driftIntervalMs);
    }

    /**
     * Halves the streak for every elapsed minute since last decay tick. Lazy:
     * called from {@link #record} and the getters so we never need a scheduler.
     */
    private void applyStreakDecay(NannyData data, UUID little) {
        Long last = data.getBehaviorLastDecay().get(little);
        long now = nowSupplier.getAsLong();
        if (last == null) {
            data.getBehaviorLastDecay().put(little, now);
            return;
        }
        long elapsed = now - last;
        if (elapsed < STREAK_HALF_LIFE_MS) return;

        int halvings = (int) (elapsed / STREAK_HALF_LIFE_MS);
        int streak = data.getBehaviorStreak().getOrDefault(little, 0);
        for (int i = 0; i < halvings && streak != 0; i++) {
            streak = streak / 2;  // integer division — drifts toward 0
        }
        data.getBehaviorStreak().put(little, streak);
        data.getBehaviorLastDecay().put(little, last + (long) halvings * STREAK_HALF_LIFE_MS);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
