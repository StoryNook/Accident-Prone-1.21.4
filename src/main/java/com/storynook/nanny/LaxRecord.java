package com.storynook.nanny;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.storynook.PlayerStatsManagement.LaxMath;

/**
 * What one Nanny knows about the laxative she gave one little in the current run (pure Java, unit
 * tested): when each dose was given, why, and when the effect is expected to end. Small and capped,
 * saved in her file. The real effect lives in the player's stats; this is her memory of it, so she
 * can talk about it and check that it still runs.
 */
public final class LaxRecord {

    /** Why she gave it: a punishment (the ladder, a tag, harsh supplies, answering back) or her own care at a meal. */
    public enum Why { PUNISHMENT, CARE }

    /** The most dose times kept (the intensity of the effect also stops at 10). */
    public static final int MAX_DOSES = 10;
    /** For this long after the effect ended she can still say it has worn off. */
    public static final long ENDED_KEEP_MS = 10 * 60_000L;

    private final List<Long> doses = new ArrayList<>();
    private Why why = Why.PUNISHMENT;
    private long expectedEndMs;
    /** 0 while the effect is believed to run; otherwise when she saw it end. */
    private long endedAtMs;

    public LaxRecord() {}

    /** A dose was given at {@code now}; the stats are read AFTER the dose (the real add-and-cap rule has run). */
    public void dose(long now, Why why, int delayUnits, int durationUnits) {
        if (endedAtMs != 0) {   // the last run is over: this is a new run
            doses.clear();
            endedAtMs = 0;
        }
        doses.add(now);
        while (doses.size() > MAX_DOSES) doses.remove(0);
        this.why = why == null ? Why.PUNISHMENT : why;
        this.expectedEndMs = LaxMath.endMs(now, delayUnits, durationUnits);
    }

    public void end(long now) {
        if (endedAtMs == 0) endedAtMs = Math.max(1L, now);
    }

    /** She believes the effect still runs. */
    public boolean active() { return endedAtMs == 0 && !doses.isEmpty(); }

    public boolean justEnded(long now) {
        return endedAtMs != 0 && now - endedAtMs <= ENDED_KEEP_MS;
    }

    /** An ended record that is no longer worth keeping. */
    public boolean stale(long now) {
        return doses.isEmpty() || (endedAtMs != 0 && now - endedAtMs > ENDED_KEEP_MS);
    }

    public int doseCount() { return doses.size(); }
    public long firstDoseMs() { return doses.isEmpty() ? 0L : doses.get(0); }
    public long lastDoseMs() { return doses.isEmpty() ? 0L : doses.get(doses.size() - 1); }
    public Why why() { return why; }
    public long expectedEndMs() { return expectedEndMs; }
    public long endedAtMs() { return endedAtMs; }
    public List<Long> doses() { return new ArrayList<>(doses); }

    /** Whole minutes since the first dose of this run (at least 0). */
    public long minutesSinceFirst(long now) {
        return doses.isEmpty() ? 0L : Math.max(0L, (now - firstDoseMs()) / 60_000L);
    }

    /** Whole minutes since the last dose. */
    public long minutesSinceLast(long now) {
        return doses.isEmpty() ? 0L : Math.max(0L, (now - lastDoseMs()) / 60_000L);
    }

    /** True when the effect should have run its course by {@code now}, with a little slack. */
    public boolean pastExpectedEnd(long now, long slackMs) {
        return now >= expectedEndMs - slackMs;
    }

    // ---- saved form: plain maps and lists, so NannyData can put them in her yml ----

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("doses", new ArrayList<>(doses));
        m.put("why", why.name());
        m.put("end", expectedEndMs);
        m.put("ended", endedAtMs);
        return m;
    }

    public static LaxRecord fromValues(List<?> times, String why, long end, long ended) {
        LaxRecord r = new LaxRecord();
        if (times != null) {
            for (Object o : times) {
                if (o instanceof Number) r.doses.add(((Number) o).longValue());
            }
            while (r.doses.size() > MAX_DOSES) r.doses.remove(0);
        }
        try {
            r.why = why == null ? Why.PUNISHMENT : Why.valueOf(why);
        } catch (IllegalArgumentException e) {
            r.why = Why.PUNISHMENT;
        }
        r.expectedEndMs = end;
        r.endedAtMs = ended;
        return r;
    }
}
