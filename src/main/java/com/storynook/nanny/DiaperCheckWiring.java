package com.storynook.nanny;

import java.util.EnumSet;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of {@link DiaperCheckPlan}: what she remembers per Nanny and little (when she last checked,
 * the jitter of her wait, what the little said since, whether she has found out that a change is due),
 * the numbers from config, and the answer to "is a check due now?". Memory only, a few fields per pair.
 * Everything here runs on the main thread, like the care loop.
 */
public final class DiaperCheckWiring {

    private final Plugin plugin;
    private final Map<String, Pair> pairs = new ConcurrentHashMap<>();
    /** Nanny -> when she last checked anybody (the idle planner does not walk over to "check on" a little right after). */
    private final Map<UUID, Long> lastAny = new ConcurrentHashMap<>();

    /** A message stays a reason for this long, then it is forgotten. */
    private static final long ASKED_KEEP_MS = 60_000L;
    private static final long POTTY_TALK_KEEP_MS = 5L * 60_000L;
    private static final long REFUSED_KEEP_MS = 10L * 60_000L;
    /** Reach: how far from her a little may be and still be checked (blocks), at least; or the home reach if larger. */
    private static final int MIN_REACH = 24;
    /** While she follows her owner away from home she only checks a little who is this close. */
    private static final double AWAY_REACH = 16.0;

    /** What she keeps for one Nanny and little. */
    private static final class Pair {
        final Random rng;
        double jitter;
        long lastCheckMs;
        long askedAtMs;
        long pottyTalkAtMs;
        long refusedAtMs;
        /** She has looked since the diaper reached her change threshold, and found that a change is due. */
        boolean knowsChangeDue;
        DiaperCheckResult.Result lastResult;

        Pair(Random rng) { this.rng = rng; }
    }

    public DiaperCheckWiring(Plugin plugin) {
        this.plugin = plugin;
    }

    private int cfg(String key, int def) {
        Object v = plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    /** The server's numbers (config.yml, Nanny.Behavior.Diaper_Check_*). */
    public DiaperCheckPlan.Settings settings() {
        return DiaperCheckPlan.Settings.fromMinutes(
                cfg("Nanny_Behavior_Diaper_Check_Minutes_Sweet", 6),
                cfg("Nanny_Behavior_Diaper_Check_Minutes_Caring", 5),
                cfg("Nanny_Behavior_Diaper_Check_Minutes_Strict", 4),
                cfg("Nanny_Behavior_Diaper_Check_Minutes_Warden", 3),
                cfg("Nanny_Behavior_Diaper_Check_Min_Gap_Seconds", 90));
    }

    /** The Behavior toggle, and the server switch (Diaper_Checks_Enabled). */
    public boolean enabled(NannyData data) {
        return data != null && data.isDiaperChecks()
                && !Boolean.FALSE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_Diaper_Checks_Enabled"));
    }

    public void forget(UUID nannyId) {
        String p = nannyId + ":";
        pairs.keySet().removeIf(k -> k.startsWith(p));
        lastAny.remove(nannyId);
    }

    private Pair pair(NannyData data, Player little, long now) {
        String key = data.getNannyUUID() + ":" + little.getUniqueId();
        Pair p = pairs.get(key);
        if (p != null) return p;
        if (pairs.size() > 5000) pairs.clear();
        // Seeded from the two ids: distinct per pair (100 Nannies do not check in step), stable per pair.
        Random rng = new Random(data.getNannyUUID().getLeastSignificantBits() * 31L + little.getUniqueId().getLeastSignificantBits());
        p = new Pair(rng);
        p.jitter = DiaperCheckPlan.jitter(rng);
        // First sight: the first check comes after part of a wait, not at once.
        long wait = DiaperCheckPlan.waitMs(settings(), data.getMoodTier(), p.jitter);
        p.lastCheckMs = now - Math.round(rng.nextDouble() * 0.5 * wait);
        pairs.put(key, p);
        return p;
    }

    // ---- what the little said (called from the chat) ----

    public void noteAsked(NannyData data, Player little) {
        if (data != null && little != null) pair(data, little, System.currentTimeMillis()).askedAtMs = System.currentTimeMillis();
    }

    public void notePottyTalk(NannyData data, Player little) {
        if (data != null && little != null) pair(data, little, System.currentTimeMillis()).pottyTalkAtMs = System.currentTimeMillis();
    }

    /** She told the little to hold it or to use the diaper. */
    public void noteRefusedPotty(NannyData data, Player little) {
        if (data != null && little != null) pair(data, little, System.currentTimeMillis()).refusedAtMs = System.currentTimeMillis();
    }

    // ---- the decision ----

    /** Whether the little is within her reach rules: same world, near her home reach, or near her while she follows away from home. */
    public boolean inReach(NannyEntity nanny, NannyData data, Player little) {
        Location here = nanny == null ? null : nanny.getLocation();
        Location there = little.getLocation();
        if (here == null || there == null || here.getWorld() == null || !here.getWorld().equals(there.getWorld())) return false;
        double limit = data.isAwayFollowing() ? AWAY_REACH : Math.max(MIN_REACH, data.getHomeReach());
        return here.distanceSquared(there) <= limit * limit;
    }

    private static boolean busy(Player little) {
        return com.storynook.Event_Listeners.Changing.isNannyChangeInProgress(little.getUniqueId())
                || little.isInsideVehicle();
    }

    private EnumSet<DiaperCheckPlan.Reason> reasons(NannyData data, Player little, PlayerStats stats, Pair p, long now) {
        EnumSet<DiaperCheckPlan.Reason> r = EnumSet.noneOf(DiaperCheckPlan.Reason.class);
        if (p.askedAtMs > p.lastCheckMs && now - p.askedAtMs <= ASKED_KEEP_MS) r.add(DiaperCheckPlan.Reason.ASKED);
        if (p.pottyTalkAtMs > p.lastCheckMs && now - p.pottyTalkAtMs <= POTTY_TALK_KEEP_MS) r.add(DiaperCheckPlan.Reason.POTTY_TALK);
        if (p.refusedAtMs > p.lastCheckMs && now - p.refusedAtMs <= REFUSED_KEEP_MS) r.add(DiaperCheckPlan.Reason.REFUSED_POTTY);
        LaxRecord rec = data.getLaxRecord(little.getUniqueId());
        if (rec != null && rec.active() && LaxWiring.running(stats)) r.add(DiaperCheckPlan.Reason.LAXATIVE);
        if (stats.isDiaperPunishment()) r.add(DiaperCheckPlan.Reason.PUNISHMENT);
        if (!p.knowsChangeDue && DiaperCheckResult.needsChange((int) stats.getDiaperWetness(),
                (int) stats.getDiaperFullness(), data.getChangeThreshold())) {
            r.add(DiaperCheckPlan.Reason.SUSPECTS_CHANGE);
        }
        return r;
    }

    /** The verdict for this Nanny and little now; cheap (a few reads), called from the task's evaluate(). */
    public DiaperCheckPlan.Verdict verdict(NannyEntity nanny, NannyData data, Player little, PlayerStats stats) {
        if (!enabled(data)) return DiaperCheckPlan.Verdict.OFF;
        long now = System.currentTimeMillis();
        Pair p = pair(data, little, now);
        boolean asleep = little.isSleeping() || stats.getContainedInCribId() != null;
        DiaperCheckPlan.Input in = new DiaperCheckPlan.Input(true, inReach(nanny, data, little),
                busy(little) || plugin.isMercyBreakActive(little.getUniqueId()), asleep,
                now - p.lastCheckMs, data.getMoodTier(), p.jitter, reasons(data, little, stats, p, now));
        return DiaperCheckPlan.decide(settings(), in);
    }

    /** The reasons that make a check sooner right now (for the log). */
    public DiaperCheckPlan.Reason reasonNow(NannyData data, Player little, PlayerStats stats) {
        long now = System.currentTimeMillis();
        return DiaperCheckPlan.primary(reasons(data, little, stats, pair(data, little, now), now));
    }

    /**
     * Whether she must look before she changes this little: the diaper has reached her change threshold
     * but she has not checked since, and it is not obvious. Always false when checks are off. Never
     * holds a change back for longer than twice the wait, so a little she cannot check is not left
     * sitting. Called from the change task, after it found that a change is wanted.
     */
    public boolean mustCheckFirst(NannyData data, Player little, PlayerStats stats) {
        if (!enabled(data)) return false;
        boolean stuck = plugin.getHypermessManager() != null && plugin.getHypermessManager().isStuck(little);
        boolean rash = plugin.getRashSettings() != null && stats.getRashPoints() >= plugin.getRashSettings().rashAt;
        return mustCheckFirst(data, little, stats, stuck, rash);
    }

    /** As above, with the "notices it without looking" facts given (tests, and callers that have them). */
    public boolean mustCheckFirst(NannyData data, Player little, PlayerStats stats, boolean stuck, boolean rashFormed) {
        if (!enabled(data)) return false;
        int wet = (int) stats.getDiaperWetness();
        int mess = (int) stats.getDiaperFullness();
        long now = System.currentTimeMillis();
        Pair p = pair(data, little, now);
        boolean due = DiaperCheckResult.needsChange(wet, mess, data.getChangeThreshold());
        if (!due) p.knowsChangeDue = false;   // changed, or a different diaper: she has to look again next time
        return DiaperCheckPlan.holdChangeForCheck(true, due, p.knowsChangeDue, DiaperCheckResult.obvious(wet, mess),
                stuck, rashFormed, DiaperCheckPlan.overdueDouble(settings(), data.getMoodTier(), p.jitter, now - p.lastCheckMs));
    }

    /** Milliseconds since this Nanny last checked anybody (a huge number when she has not). */
    public long sinceAnyCheckMs(UUID nannyId) {
        Long t = nannyId == null ? null : lastAny.get(nannyId);
        return t == null ? Long.MAX_VALUE : System.currentTimeMillis() - t;
    }

    /**
     * She has checked: what was found, and what she knows now. Returns the reason the check came
     * (null for the plain interval) so the caller can log it.
     */
    public DiaperCheckPlan.Reason recordCheck(NannyData data, Player little, PlayerStats stats,
                                              DiaperCheckResult.Result result, boolean changeDue) {
        long now = System.currentTimeMillis();
        Pair p = pair(data, little, now);
        DiaperCheckPlan.Reason why = DiaperCheckPlan.primary(reasons(data, little, stats, p, now));
        p.lastCheckMs = now;
        p.jitter = DiaperCheckPlan.jitter(p.rng);
        p.lastResult = result;
        p.knowsChangeDue = changeDue;
        lastAny.put(data.getNannyUUID(), now);
        return why;
    }
}
