package com.storynook.nanny;

/**
 * Decides whether the next AI request goes to the main address or the backup.
 *
 * <p>Pure (no Bukkit) and thread-safe: queue workers report failures and the
 * server thread reads the state for {@code /nanny aistats}. After the main
 * address fails or is too slow, requests go straight to the backup for
 * {@code holdSeconds}; after that the main address is tried again.
 */
public final class AiEndpointPicker {

    public enum Target { MAIN, BACKUP }

    private final boolean hasBackup;
    private final long holdMs;
    private boolean mainDown;       // guarded by this
    private long holdUntilMs;       // guarded by this

    public AiEndpointPicker(boolean hasBackup, int holdSeconds) {
        this.hasBackup = hasBackup;
        this.holdMs = Math.max(0, holdSeconds) * 1000L;
    }

    public boolean hasBackup() {
        return hasBackup;
    }

    /** MAIN, or BACKUP only when a backup exists and the main address is inside its hold window. */
    public synchronized Target pick(long nowMs) {
        if (!hasBackup || !mainDown) return Target.MAIN;
        if (nowMs >= holdUntilMs) return Target.MAIN;
        return Target.BACKUP;
    }

    /** Starts (or restarts) the hold window. Ignored when no backup is configured. */
    public synchronized void reportMainFailure(long nowMs) {
        if (!hasBackup) return;
        mainDown = true;
        holdUntilMs = nowMs + holdMs;
    }

    /** The main address answered: clears the hold window. */
    public synchronized void reportMainSuccess() {
        mainDown = false;
        holdUntilMs = 0L;
    }

    /** True while requests are being sent to the backup. */
    public synchronized boolean isOnBackup(long nowMs) {
        return pick(nowMs) == Target.BACKUP;
    }

    /** Seconds (rounded up) until the main address is tried again; 0 when it is in use. */
    public synchronized long secondsUntilMainRetry(long nowMs) {
        if (pick(nowMs) != Target.BACKUP) return 0L;
        return (holdUntilMs - nowMs + 999L) / 1000L;
    }
}
