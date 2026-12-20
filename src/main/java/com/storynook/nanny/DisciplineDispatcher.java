package com.storynook.nanny;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.bukkit.entity.Player;

import com.storynook.Plugin;

/**
 * Shared decision/enactment surface for Nanny discipline.
 *
 * <p>Two entry points:
 * <ul>
 *   <li>{@link #pickAndEnactFromScore} — every chat tier (BASIC and AI). Computes the
 *       score band, picks one punishment she can really carry out ({@link DisciplinePlan}),
 *       enacts via the existing care-engine methods and logs why not when none is possible.</li>
 *   <li>{@link #enactFromTag} — AI tier, an extra. Tag from AI reply (e.g.
 *       {@code <PUNISH:laxative>}) routes to the same per-action enact methods.
 *       Validates capability allowed + cooldown + preconditions.</li>
 * </ul>
 *
 * <p>Both share the same per-action enact methods, which delegate to public
 * adapters on {@link NannyCareEngine}.
 */
public class DisciplineDispatcher {

    public enum Band { NONE, WARN, MODERATE, SERIOUS, SEVERE, FLOOR }

    private static final List<String> PERSISTENT_ACTIONS =
            List.of("LEASH_WARD", "BINDING_LEGGINGS", "LOCKING_PANTS", "DIAPER_PUNISHMENT");
    /** The trap as a discipline: a time out in a trap she knows. */
    private static final String TRAP_ACTION = "TRAP_USE";
    /** A nap in a crib as a discipline (Strict and Warden: they may place a little in a crib). */
    private static final String CRIB_NAP_ACTION = "CRIB_NAP";
    private static final String LAXATIVE = "FORCE_FEED_LAXATIVE";
    private static final String DIURETIC = "FORCE_FEED_DIURETIC";
    private static final List<String> EVENT_ACTIONS =
            List.of("FORCE_FEED_LAXATIVE", "FORCE_FEED_DIURETIC", "HYPNOSIS_USE");

    private final Plugin plugin;
    private final BehaviorScoreboard scoreboard;
    private final NannyCareEngine careEngine;
    private final Random random = new Random();

    public DisciplineDispatcher(Plugin plugin, BehaviorScoreboard scoreboard, NannyCareEngine careEngine) {
        this.plugin = plugin;
        this.scoreboard = scoreboard;
        this.careEngine = careEngine;
    }

    // -------------------------------------------------------------------------
    // Static decision helpers — pure functions for unit testing
    // -------------------------------------------------------------------------

    /** The band of this little's behaviour score for this Nanny, from the configured thresholds. */
    public static Band bandOf(Plugin plugin, NannyData data, UUID little) {
        Map<String, Integer> t = new HashMap<>();
        Map<String, Object> g = plugin.getGlobalConfig();
        t.put("warn", num(g, "Nanny_Behavior_Score_Threshold_Warn", -20));
        t.put("moderate", num(g, "Nanny_Behavior_Score_Threshold_Moderate", -40));
        t.put("serious", num(g, "Nanny_Behavior_Score_Threshold_Serious", -65));
        t.put("severe", num(g, "Nanny_Behavior_Score_Threshold_Severe", -90));
        t.put("floor", num(g, "Nanny_Behavior_Score_Floor", -100));
        com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
        BehaviorScoreboard sb = mgr == null ? null : mgr.getBehaviorScoreboard();
        return computeBand(sb == null ? 0 : sb.getScore(data, little), t);
    }

    private static int num(Map<String, Object> g, String key, int def) {
        Object v = g.get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    public static Band computeBand(int score, Map<String, Integer> thresholds) {
        int warn     = thresholds.getOrDefault("warn", -20);
        int moderate = thresholds.getOrDefault("moderate", -40);
        int serious  = thresholds.getOrDefault("serious", -65);
        int severe   = thresholds.getOrDefault("severe", -90);
        int floor    = thresholds.getOrDefault("floor", -100);
        if (score <= floor)    return Band.FLOOR;
        if (score <= severe)   return Band.SEVERE;
        if (score <= serious)  return Band.SERIOUS;
        if (score <= moderate) return Band.MODERATE;
        if (score <= warn)     return Band.WARN;
        return Band.NONE;
    }

    public static int persistentSlotCap(Band band) {
        switch (band) {
            case NONE:
            case WARN:     return 0;
            case MODERATE: return 1;
            case SERIOUS:  return 2;
            case SEVERE:   return 3;
            case FLOOR:    return 3;
        }
        return 0;
    }

    public static int severityRank(String action) {
        switch (action) {
            case "LEASH_WARD":         return 1;
            case "BINDING_LEGGINGS":   return 2;
            case "LOCKING_PANTS":      return 3;
            case "DIAPER_PUNISHMENT":  return 4;
            default:                   return 0;
        }
    }

    /**
     * Returns the score band floor for a capability — used to push the little's
     * behavior score down when an AI threat lands (so BASIC's band ladder
     * agrees with the AI's action). Matches the table at nanny.md:299.
     */
    public static int scoreFloorForCapability(String capName) {
        switch (capName) {
            case "FORCE_FEED_LAXATIVE": return -20;
            case "FORCE_FEED_DIURETIC": return -20;
            case "HYPNOSIS_USE":        return -20;
            case "LEASH_WARD":          return -40;
            case "BINDING_LEGGINGS":    return -65;
            case "LOCKING_PANTS":       return LockingPants.DEFAULT_SCORE;   // the ladder uses the configured value
            case "DIAPER_PUNISHMENT":   return -90;
            case "TRAP_USE":            return -40;
            case "DELAYED_CHANGE":      return -20;
            default:                    return 0;
        }
    }

    /**
     * Is the crib nap one of the punishments she may pick now? Her mood must allow crib placement,
     * the nap must not be cooling down (so she cannot chain naps) and a usable crib must exist;
     * with no crib she simply picks among the others as before.
     */
    public static boolean cribNapOffered(boolean moodAllowsCrib, boolean inCooldown, boolean usableCrib) {
        return moodAllowsCrib && !inCooldown && usableCrib;
    }

    public static String pickLeastSevere(List<String> active) {
        return active.stream()
                .min((a, b) -> Integer.compare(severityRank(a), severityRank(b)))
                .orElse(null);
    }

    // -------------------------------------------------------------------------
    // BASIC entry point
    // -------------------------------------------------------------------------

    /**
     * The score ladder, for every chat tier (the AI tier's {@code <PUNISH:...>} tags are only an extra).
     * Leaves a little time between two ladder punishments; a reaction to a punch skips that wait.
     */
    public void pickAndEnactFromScore(NannyData data, Player little) {
        pickAndEnactFromScore(data, little, false);
    }

    public void pickAndEnactFromScore(NannyData data, Player little, boolean ignorePacing) {
        DisciplinePlan.Decision d = plan(data, little, ignorePacing);
        if (d.pick() == null) return;
        enact(data, little, d.pick(), null);
    }

    /** Last time a punishment was enacted per (Nanny, little), for the pacing between ladder picks. */
    private final Map<String, Long> lastEnacted = new java.util.concurrent.ConcurrentHashMap<>();
    /** The last "why not" logged per (Nanny, little): logged once, again only when the reason changes. */
    private final Map<String, String> lastWhy = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Decides, in code, which punishment she carries out now from the score band: only ones she can
     * really do (policy, cooldown, preconditions), within the band's slot cap. Logs why nothing is
     * done, once per change of reason ("[Discipline]"). Cheap when no discipline is owed.
     */
    public DisciplinePlan.Decision plan(NannyData data, Player little, boolean ignorePacing) {
        if (Boolean.FALSE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_enabled"))) {
            return DisciplinePlan.Decision.NOTHING_OWED;
        }
        UUID id = little.getUniqueId();
        String key = data.getNannyUUID() + ":" + id;
        long now = System.currentTimeMillis();
        observeEnds(data, little, key, now);
        int score = scoreboard.getScore(data, id);
        Band band = computeBand(score, thresholdsFromConfig());
        if (band == Band.NONE) {
            lastWhy.remove(key);
            return DisciplinePlan.Decision.NOTHING_OWED;
        }
        Long graceUntil = data.getPraiseGraceUntil().get(id);
        boolean praise = graceUntil != null && graceUntil > now;
        long gapMs = pacingMinutes(band) * 60_000L;
        boolean pacing = !ignorePacing && SelfChangeRule.within(lastEnacted.get(key), now, gapMs);
        List<DisciplinePlan.Option> options = List.of();
        List<String> running = List.of();
        java.util.Set<String> redose = java.util.Set.of();
        if (!praise && !pacing) {
            options = DisciplinePlan.applyRest(options(data, little), a -> data.getPunishmentEndedAt(id, a), now,
                    restMinutes(band));
            running = runningNow(data, little);
            // The one punishment she may put on top of itself: another laxative while one works, when the
            // band calls for it (the gap and the cap are checked in preconditionWhy).
            if (LaxDosePlan.bandCalls(band)) {
                java.util.Set<String> rd = new java.util.HashSet<>();
                if (running.contains(LAXATIVE)) rd.add(LAXATIVE);
                if (running.contains(DIURETIC)) rd.add(DIURETIC);   // the same exception for the diuretic
                redose = rd;
            }
        }
        DisciplinePlan.Decision d = DisciplinePlan.decide(band, praise, pacing, running, options, random::nextInt,
                lastPick.get(key), Math.max(1, configInt("Nanny_Behavior_Discipline_Max_Per_Kind", 1)), redose);
        if (d.pick() != null) {
            lastWhy.remove(key);
        } else if (d.why() != null && !praise && !pacing && !d.why().equals(lastWhy.put(key, d.why()))) {
            plugin.getLogger().info("[Discipline] " + little.getName() + " not punished (" + data.getName() + ", "
                    + data.getMoodTier() + ", score " + score + "): " + d.why());
        }
        return d;
    }

    /** The wait before the next ladder punishment at this band (minutes): shorter the worse the score. */
    int pacingMinutes(Band band) {
        return DisciplinePlan.pacingMinutes(band,
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes", 5),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes_Moderate", 3),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes_Serious", 2),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes_Severe", 1));
    }

    /** The rest after a punishment ended before she may pick it again (minutes), scaled by band, at least 5. */
    int restMinutes(Band band) {
        return DisciplinePlan.restMinutes(band,
                configInt("Nanny_Behavior_Discipline_Repeat_Rest_Minutes", 10),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes", 5),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes_Moderate", 3),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes_Serious", 2),
                configInt("Nanny_Behavior_Discipline_Cooldown_Minutes_Severe", 1));
    }

    /** What was running at the last look per (Nanny, little), and when: to see which punishment ended since. */
    private final Map<String, java.util.Set<String>> lastSeenRunning = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Long> lastSeenAt = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Records the end of every rested punishment that was running at the last look and is not now. The
     * leash records its own exact end when released (NannyManager.releaseLeash); here an end is stamped
     * with the time it was noticed, unless an exact stamp from after the last look exists already.
     * The rest is counted from that stamp, so a punishment that just ended is not started again at once.
     */
    private void observeEnds(NannyData data, Player little, String key, long now) {
        UUID id = little.getUniqueId();
        pruneStalePersistent(data, little);
        releasePantsIfEarned(data, little, key, now);
        java.util.Set<String> cur = new java.util.HashSet<>(runningNow(data, little));
        cur.retainAll(DisciplinePlan.RESTED);
        java.util.Set<String> prev = lastSeenRunning.put(key, cur);
        Long prevAt = lastSeenAt.put(key, now);
        if (prev == null || prevAt == null) return;
        for (String a : prev) {
            if (cur.contains(a)) continue;
            Long known = data.getPunishmentEndedAt(id, a);
            if (known == null || known < prevAt) data.markPunishmentEnded(id, a, now);
        }
    }

    /** When she first saw the locking pants on this little (per Nanny and little), for the least time she keeps them on. */
    private final Map<String, Long> pantsSeenSince = new java.util.concurrent.ConcurrentHashMap<>();

    /** The pants come off (she says so once) when the score has recovered; the diaper lock stays. */
    private void releasePantsIfEarned(NannyData data, Player little, String key, long now) {
        UUID id = little.getUniqueId();
        if (careEngine == null || !LockWiring.pantsOn(data, id)) {
            pantsSeenSince.remove(key);
            return;
        }
        long since = pantsSeenSince.computeIfAbsent(key, k -> now);
        if (LockingPants.releaseDue(scoreboard.getScore(data, id),
                configInt("Nanny_Behavior_Locking_Pants_Release_Score", LockingPants.DEFAULT_RELEASE_SCORE),
                now - since, configInt("Nanny_Behavior_Locking_Pants_Min_Minutes", LockingPants.DEFAULT_MIN_MINUTES) * 60_000L)) {
            pantsSeenSince.remove(key);
            careEngine.releaseLockingPants(data, little, true);
        }
    }

    /** The last punishment picked per (Nanny, little), so she varies what she does. */
    private final Map<String, String> lastPick = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * What is in effect on this little now (so it is never put on top of itself and conflicting
     * placements are never combined): the persistent ones, a trap hold, a crib (any reason), a high
     * chair, a laxative or hypnosis still working.
     */
    private List<String> runningNow(NannyData data, Player little) {
        UUID id = little.getUniqueId();
        List<String> r = new ArrayList<>(data.getActivePersistentPunishments().getOrDefault(id, List.of()));
        com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(id);
        if (st != null) {
            if (st.getContainedInCribId() != null) r.add(CRIB_NAP_ACTION);
            if (st.getLaxEffectDuration() > 0 || st.getLaxEffectDelay() > 0) r.add("FORCE_FEED_LAXATIVE");
            if (DiuWiring.running(st)) r.add(DIURETIC);
            if (hypnoRunning(st, data)) r.add("HYPNOSIS_USE");
            if (st.isDiaperPunishment() && !r.contains("DIAPER_PUNISHMENT")) r.add("DIAPER_PUNISHMENT");
        }
        if (careEngine != null && careEngine.getCribDestination() != null
                && careEngine.getCribDestination().napPending(id) && !r.contains(CRIB_NAP_ACTION)) r.add(CRIB_NAP_ACTION);
        if (data.changeDelayActive(id, System.currentTimeMillis())) r.add(ChangeDelay.ACTION);
        com.storynook.nanny.house.TrapService ts = trapService();
        if (ts != null && ts.holding(id)) r.add(TRAP_ACTION);
        try {
            if (com.storynook.nanny.tasks.carry.HighchairDestination.seatedBy(plugin, data, little)) r.add("HIGHCHAIR");
        } catch (RuntimeException e) {
            // a missing registry means no chair
        }
        return r;
    }

    /**
     * Is a punishment of hers running on this little: leash, crib nap, trap hold, delayed change, diaper
     * punishment, her binding mark, or a PUNISHMENT-reason laxative dose in her record for the current run.
     * (Hypnosis, a high chair and a care-reason laxative do not count.)
     */
    public boolean punishmentRunning(NannyData data, Player little) {
        for (String a : runningNow(data, little)) {
            if (!"HIGHCHAIR".equals(a) && !"HYPNOSIS_USE".equals(a) && !LAXATIVE.equals(a) && !DIURETIC.equals(a)) return true;
        }
        // A diuretic she gave counts too (every diuretic of hers is a punishment dose).
        if (DiuWiring.punishmentActive(plugin, data, little)) return true;
        LaxRecord rec = data.laxRecordFor(little.getUniqueId());
        return rec != null && rec.active() && rec.why() == LaxRecord.Why.PUNISHMENT
                && LaxWiring.running(plugin.getPlayerStats(little.getUniqueId()));
    }

    /**
     * Her hypnosis counts as running once she has as many words active on this little as the cap allows
     * (Hypno_Nanny_Max_Active, 2). With no cap of her own any active word counts, as before.
     */
    private boolean hypnoRunning(com.storynook.PlayerStatsManagement.PlayerStats st, NannyData data) {
        int cap = configInt("Hypno_Nanny_Max_Active", HypnoWords.DEFAULT_MAX_ACTIVE);
        if (cap <= 0) return st.hasActiveHypnoTriggers();
        return HypnoWords.atCap(st.getHypnoTriggers(), String.valueOf(data.getNannyUUID()), java.time.LocalDateTime.now(), cap);
    }

    private boolean diuRunning(Player little) {
        return DiuWiring.running(plugin.getPlayerStats(little.getUniqueId()));
    }

    /**
     * True when she is holding this little so that they cannot get to a toilet because of her: her Locking Pants are
     * on, or she has them in a crib, a trap hold, a high chair or on her leash (see {@link DiaperOrderLaxative#trapped}).
     */
    public boolean holdingThem(NannyData data, Player little) {
        return DiaperOrderLaxative.trapped(LockWiring.pantsOn(data, little.getUniqueId()), runningNow(data, little));
    }

    private boolean laxRunning(Player little) {
        return LaxWiring.running(plugin.getPlayerStats(little.getUniqueId()));
    }

    private List<DisciplinePlan.Option> options(NannyData data, Player little) {
        List<DisciplinePlan.Option> o = new ArrayList<>();
        for (String act : PERSISTENT_ACTIONS) o.add(new DisciplinePlan.Option(act, blockedWhy(data, little, act)));
        for (String act : EVENT_ACTIONS) o.add(new DisciplinePlan.Option(act, blockedWhy(data, little, act)));
        o.add(new DisciplinePlan.Option(TRAP_ACTION, blockedWhy(data, little, TRAP_ACTION)));
        o.add(new DisciplinePlan.Option(CRIB_NAP_ACTION, cribBlockedWhy(data, little)));
        o.add(new DisciplinePlan.Option(ChangeDelay.ACTION, blockedWhy(data, little, ChangeDelay.ACTION)));
        return o;
    }

    /** Why this punishment cannot be carried out now (policy, cooldown, preconditions), or null when it can. */
    private String blockedWhy(NannyData data, Player little, String cap) {
        if (!isAllowed(data, cap)) return "not allowed for " + data.getMoodTier();
        // A laxative that still works is governed by the re-dose gap and the cap, not by the cooldown.
        if (isInCooldown(data, little, cap) && !(LAXATIVE.equals(cap) && laxRunning(little))
                && !(DIURETIC.equals(cap) && diuRunning(little))) return "cooling down";
        String why = preconditionWhy(data, little, cap);
        if (why == null && LockingPants.ACTION.equals(cap)) {
            // The ladder uses the harsher band: below the binding's, at the configured score.
            why = LockingPants.blockedWhy(scoreboard.getScore(data, little.getUniqueId()),
                    configInt("Nanny_Behavior_Score_Threshold_Locking_Pants", LockingPants.DEFAULT_SCORE), false, false, false);
        }
        return why;
    }

    /** What must hold for the act to have an effect (things the care engine would otherwise silently skip). */
    private String preconditionWhy(NannyData data, Player little, String cap) {
        switch (cap) {
            case "LEASH_WARD":
                if (data.isLeashed(little.getUniqueId())) return "already leashed";
                return null;
            case "BINDING_LEGGINGS":
                // The lock is her saved order: it needs no visible diaper, and it holds under pants.
                return LockWiring.ordered(data, little.getUniqueId(), LockingPants.BINDING) ? "already in binding leggings" : null;
            case "LOCKING_PANTS": {
                com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
                if (st == null) return "no stats loaded";
                // No score here: an AI tag may land it and then pushes the score down (as for the others); the ladder
                // checks the score itself in blockedWhy.
                return LockingPants.blockedWhy(Integer.MIN_VALUE,
                        configInt("Nanny_Behavior_Score_Threshold_Locking_Pants", LockingPants.DEFAULT_SCORE),
                        LockWiring.ordered(data, little.getUniqueId(), LockingPants.ACTION),
                        st.isDiaperPunishment() && st.isDiaperPunishmentEscalated(), st.isDiaperPunishment());
            }
            case "DIAPER_PUNISHMENT": {
                com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
                if (st == null) return "no stats loaded";
                if (st.isDiaperPunishment()) return "already serving a diaper punishment";
                return LockingPants.punishmentBlockedWhy(LockWiring.ordered(data, little.getUniqueId(), LockingPants.ACTION));
            }
            case TRAP_ACTION:
                return trapAvailable(data, little) ? null : "no trap she knows of";
            case LAXATIVE: {
                return LaxWiring.nextDoseBlocker(plugin, data, little);   // her cap, and the gap since her last dose
            }
            case DIURETIC: {
                return DiuWiring.ladderBlocker(plugin, data, little);   // wetting off, her cap, and the gap since her last dose
            }
            case "HYPNOSIS_USE": {
                com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
                if (st == null) return "no stats loaded";
                java.time.LocalDateTime now = java.time.LocalDateTime.now();
                int serverMax = configInt("Hypno_Max_Triggers", 0);
                if (serverMax > 0 && HypnoWords.activeCount(st.getHypnoTriggers(), now) >= serverMax) {
                    return "they already have the most hypnosis words the server allows";
                }
                int herCap = configInt("Hypno_Nanny_Max_Active", HypnoWords.DEFAULT_MAX_ACTIVE);
                if (HypnoWords.atCap(st.getHypnoTriggers(), String.valueOf(data.getNannyUUID()), now, herCap)) {
                    return "she already has " + herCap + " words active on them";
                }
                return null;
            }
            default:
                return null;
        }
    }

    private String cribBlockedWhy(NannyData data, Player little) {
        if (!NannyPolicy.allows(data, Capability.CRIB_PLACEMENT)) return "not allowed for " + data.getMoodTier();
        if (isInCooldown(data, little, CRIB_NAP_ACTION)) return "cooling down";
        com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        if (st != null && st.getContainedInCribId() != null) return "already in a crib";
        return cribNapOffered(data, little) ? null : "no usable crib";
    }

    /** Drops persistent entries whose effect is over, so they do not fill the band's slots for ever. */
    public void pruneStalePersistent(NannyData data, Player little) {
        UUID id = little.getUniqueId();
        List<String> active = data.getActivePersistentPunishments().get(id);
        if (active == null || active.isEmpty()) return;
        com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(id);
        boolean changed = active.removeIf(act -> {
            switch (act) {
                case "LEASH_WARD": return !data.isLeashed(id);
                case "BINDING_LEGGINGS":
                    // The saved order is the lock. It is forgotten only when she may no longer bind (mood changed).
                    return LockReport.forgetOrder(true, isAllowed(data, "BINDING_LEGGINGS"));
                case "LOCKING_PANTS": {
                    // Same for the pants; and with the order gone the pants must come off too, or the little is stuck in them.
                    boolean forget = LockReport.forgetOrder(true, isAllowed(data, "LOCKING_PANTS"));
                    if (forget) LockWiring.takeOffPants(plugin, little);
                    return forget;
                }
                case "DIAPER_PUNISHMENT": return st == null || !st.isDiaperPunishment();
                default: return false;
            }
        });
        if (active.isEmpty()) data.getActivePersistentPunishments().remove(id);
        if (changed) data.markDirty();
    }

    // -------------------------------------------------------------------------
    // AI entry point
    // -------------------------------------------------------------------------

    /**
     * @param tagAction one of: laxative, leash, binding, pants, hypno, diaper, praise, forgive, unbind
     * @param duration  for "diaper" only — days, clamped to configured min/max; ignored otherwise
     */
    public void enactFromTag(NannyData data, Player little, String tagAction, Integer duration) {
        String capName = mapTagToCapability(tagAction);
        if (capName == null) {
            if ("praise".equals(tagAction)) {
                int seconds = configInt("Nanny_Behavior_Praise_Grace_Seconds", 300);
                data.getPraiseGraceUntil().put(little.getUniqueId(),
                        System.currentTimeMillis() + seconds * 1000L);
                plugin.getLogger().info("[Discipline] praise grace set for "
                        + little.getName() + " (" + seconds + "s)");
                return;
            }
            if ("forgive".equals(tagAction)) {
                // Nanny-initiated removal of an active diaper-punishment.
                com.storynook.nanny.DiaperPunishment dp = plugin.getDiaperPunishment();
                com.storynook.PlayerStatsManagement.PlayerStats stats =
                        plugin.getPlayerStats(little.getUniqueId());
                if (dp != null && stats != null && stats.isDiaperPunishment()) {
                    dp.forgive(little);
                    plugin.getLogger().info("[Discipline] forgive — diaper punishment lifted for "
                            + little.getName());
                } else {
                    plugin.getLogger().info("[Discipline] forgive tag fired but no active punishment");
                }
                return;
            }
            if ("unbind".equals(tagAction)) {
                // Locking pants come off first; the diaper lock stays until its own release (the next unbind).
                if (LockWiring.pantsOn(data, little.getUniqueId()) || LockWiring.wearsLockingPants(plugin, little)) {
                    if (careEngine.releaseLockingPants(data, little, /*announce*/ false)) {
                        plugin.getLogger().info("[Discipline] unbind — locking pants taken off " + little.getName());
                    }
                    return;
                }
                // Nanny-initiated removal of a NON-punishment binding diaper, by AI
                // discretion (no coin flip). For an ACTIVE punishment, "forgive" is
                // the correct tag — this is a no-op in that case.
                if (com.storynook.nanny.pantsstash.PantsStashService
                        .isNonPunishmentBindingDiaper(little, plugin)) {
                    com.storynook.nanny.pantsstash.PantsStashService svc = plugin.getPantsStashService();
                    if (svc != null) {
                        svc.freeFromBinding(little, data, plugin, /*announce*/ false);
                        plugin.getLogger().info("[Discipline] unbind — binding diaper removed for "
                                + little.getName());
                    }
                } else {
                    plugin.getLogger().info("[Discipline] unbind tag fired but little has no "
                            + "non-punishment binding diaper");
                }
                return;
            }
            plugin.getLogger().info("[Discipline] unknown tag action: " + tagAction);
            return;
        }
        if (!isAllowed(data, capName)) {
            plugin.getLogger().info("[Discipline] tag " + tagAction + " disallowed by policy");
            return;
        }
        String cannot = preconditionWhy(data, little, capName);
        if (cannot != null) {
            plugin.getLogger().info("[Discipline] tag " + tagAction + " not carried out: " + cannot);
            return;
        }
        if (isInCooldown(data, little, capName) && !bypassCooldown(little, capName)
                && !(LAXATIVE.equals(capName) && laxRunning(little)) && !(DIURETIC.equals(capName) && diuRunning(little))) {
            plugin.getLogger().info("[Discipline] tag " + tagAction + " on cooldown");
            return;
        }
        // A punishment that just ended rests first, whatever the tag says (no bypass).
        if (DisciplinePlan.RESTED.contains(capName)) {
            String rest = DisciplinePlan.restBlocker(data.getPunishmentEndedAt(little.getUniqueId(), capName),
                    System.currentTimeMillis(),
                    restMinutes(computeBand(scoreboard.getScore(data, little.getUniqueId()), thresholdsFromConfig())));
            if (rest != null) {
                plugin.getLogger().info("[Discipline] tag " + tagAction + " not carried out: " + rest);
                return;
            }
        }
        // AI threats push the little's behavior score down to the band floor of the
        // named capability, so BASIC's threshold ladder stays consistent with what
        // the AI actually enacted. recordRaw bypasses sycophancy dampening.
        if (Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Threats_AI_Threats_Push_Score"))) {
            int floor = "LOCKING_PANTS".equals(capName)
                    ? configInt("Nanny_Behavior_Score_Threshold_Locking_Pants", LockingPants.DEFAULT_SCORE)
                    : scoreFloorForCapability(capName);
            BehaviorScoreboard sb = plugin.getNannyManager().getBehaviorScoreboard();
            if (sb != null && floor < 0) {
                int current = sb.getScore(data, little.getUniqueId());
                if (current > floor) {
                    sb.recordRaw(data, little.getUniqueId(), "ai_threat_landed", floor - current);
                }
            }
            plugin.getIntegrationsBus().fire(little,
                    com.storynook.Integrations.events.ActionId.NANNY_THREAT_BOUND, little,
                    java.util.Map.of("cap", capName, "source", "ai"));
        }
        enact(data, little, capName, duration);
    }

    /**
     * Per-action overrides on the standard discipline cooldown. While the
     * little is serving an active diaper-punishment:
     *   - FORCE_FEED_LAXATIVE is uncapped (the whole point of the sentence is
     *     to make them mess themselves; a 5-min throttle defeats it).
     *   - HYPNOSIS_USE is uncapped (lets the Nanny reach for the trigger word
     *     when the little is being defiant during their sentence).
     */
    private boolean bypassCooldown(Player little, String capName) {
        // Existing rule: laxative + hypno during active diaper-punishment.
        if ("FORCE_FEED_LAXATIVE".equals(capName) || DIURETIC.equals(capName) || "HYPNOSIS_USE".equals(capName)) {
            com.storynook.PlayerStatsManagement.PlayerStats stats =
                    plugin.getPlayerStats(little.getUniqueId());
            if (stats != null && stats.isDiaperPunishment()) return true;
        }
        // Blanket bypass when AI threats are configured to always land.
        return Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Threats_AI_Threats_Bypass_Cooldown"));
    }

    // -------------------------------------------------------------------------
    // Enactment
    // -------------------------------------------------------------------------

    private void enact(NannyData data, Player little, String capName, Integer duration) {
        lastEnacted.put(data.getNannyUUID() + ":" + little.getUniqueId(), System.currentTimeMillis());
        lastPick.put(data.getNannyUUID() + ":" + little.getUniqueId(), capName);
        if (TRAP_ACTION.equals(capName)) {
            enactTrap(data, little);
            return;
        }
        if (CRIB_NAP_ACTION.equals(capName)) {
            enactCribNap(data, little);
            return;
        }
        if (ChangeDelay.ACTION.equals(capName)) {
            enactChangeDelay(data, little);
            return;
        }
        boolean persistent = PERSISTENT_ACTIONS.contains(capName);

        // Apply cooldown immediately so concurrent enacts can't double-fire
        long cooldownMs = configInt("Nanny_Behavior_Discipline_Cooldown_Minutes", 5) * 60_000L;
        data.getDisciplineCooldowns()
                .computeIfAbsent(little.getUniqueId(), k -> new HashMap<>())
                .put(capName, System.currentTimeMillis() + cooldownMs);

        if (persistent) {
            data.getActivePersistentPunishments()
                    .computeIfAbsent(little.getUniqueId(), k -> new ArrayList<>())
                    .add(capName);
        }

        switch (capName) {
            case "FORCE_FEED_LAXATIVE": careEngine.publicForceFeedLaxative(data, little); break;
            case "FORCE_FEED_DIURETIC": careEngine.publicForceFeedDiuretic(data, little); break;
            case "LEASH_WARD":          careEngine.publicLeash(data, little); break;
            case "BINDING_LEGGINGS":    careEngine.publicEquipBindingLeggings(data, little); break;
            case "LOCKING_PANTS":       careEngine.publicEquipLockingPants(data, little); break;
            case "HYPNOSIS_USE":        careEngine.publicHypnotize(data, little); break;
            case "DIAPER_PUNISHMENT":
                int days = duration == null
                        ? randomDays()
                        : Math.max(configInt("Nanny_Behavior_Diaper_Punishment_Min_Days", 1),
                                   Math.min(configInt("Nanny_Behavior_Diaper_Punishment_Max_Days", 30), duration));
                plugin.getDiaperPunishment().start(data, little, days);
                break;
        }
    }

    /**
     * The delayed change: for the punishment's length she waits an extra while (longer the worse
     * the score) before changing the little. She says so once now. Not tied to a held item, so it
     * only needs the Strict/Warden capability.
     */
    private void enactChangeDelay(NannyData data, Player little) {
        long now = System.currentTimeMillis();
        int minutes = Math.max(1, configInt("Nanny_Behavior_Change_Delay_Duration_Minutes", 20));
        data.startChangeDelay(little.getUniqueId(), now + minutes * 60_000L);
        long cooldownMs = configInt("Nanny_Behavior_Discipline_Cooldown_Minutes", 5) * 60_000L;
        data.getDisciplineCooldowns()
                .computeIfAbsent(little.getUniqueId(), k -> new HashMap<>())
                .put(ChangeDelay.ACTION, now + minutes * 60_000L + cooldownMs);
        plugin.getLogger().info("[Discipline] delayed change started for " + little.getName() + " (" + data.getName()
                + ", " + minutes + " min; each needed change waits "
                + ChangeDelayWiring.delayMinutes(plugin, data, little.getUniqueId()) + " min extra at this score)");
        careEngine.speakPostAction(little, "change_delay_started");
    }

    /** The time out: only counts as a discipline (cooldown, saying it) when an order was made. */
    private void enactTrap(NannyData data, Player little) {
        com.storynook.nanny.house.TrapService ts = trapService();
        if (ts == null || !ts.orderHold(data, little)) return;
        long cooldownMs = configInt("Nanny_Behavior_Discipline_Cooldown_Minutes", 5) * 60_000L;
        data.getDisciplineCooldowns()
                .computeIfAbsent(little.getUniqueId(), k -> new HashMap<>())
                .put(TRAP_ACTION, System.currentTimeMillis() + cooldownMs);
        try {
            NannyChatEngine chat = plugin.getNannyManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, little, "That's enough, " + little.getName() + ". Time out.");
        } catch (RuntimeException e) {
            // The order stands even if the line could not be said.
        }
    }

    /**
     * The nap as a punishment: the little is carried to a crib at any time of day and kept in it
     * for Nanny.Behavior.Crib_Nap_Seconds. It counts as a discipline (cooldown, line, log) only
     * when the order was made. Like the trap it is not tied to the little's comfort switches.
     */
    private void enactCribNap(NannyData data, Player little) {
        com.storynook.nanny.tasks.carry.CribDestination cribs = careEngine == null ? null : careEngine.getCribDestination();
        long napMs = Math.max(10, configInt("Nanny_Behavior_Crib_Nap_Seconds", 180)) * 1000L;
        if (cribs == null || !cribs.orderPunishmentNap(data, little, napMs)) {
            plugin.getLogger().info("[Discipline] crib nap for " + little.getName() + " not ordered: no usable crib");
            return;
        }
        long cooldownMs = configInt("Nanny_Behavior_Discipline_Cooldown_Minutes", 5) * 60_000L;
        data.getDisciplineCooldowns()
                .computeIfAbsent(little.getUniqueId(), k -> new HashMap<>())
                .put(CRIB_NAP_ACTION, System.currentTimeMillis() + napMs + cooldownMs);
        plugin.getLogger().info("[Discipline] crib nap ordered for " + little.getName() + " ("
                + (napMs / 1000L) + "s, " + data.getName() + ")");
        careEngine.speakPostAction(little, "crib_nap_punishment");
    }

    private boolean cribNapOffered(NannyData data, Player little) {
        com.storynook.nanny.tasks.carry.CribDestination cribs = careEngine == null ? null : careEngine.getCribDestination();
        return cribNapOffered(NannyPolicy.allows(data, Capability.CRIB_PLACEMENT),
                isInCooldown(data, little, CRIB_NAP_ACTION),
                cribs != null && cribs.canOrderPunishmentNap(data, little));
    }

    private com.storynook.nanny.house.TrapService trapService() {
        return plugin.getNannyManager() == null ? null : plugin.getNannyManager().getTrapService();
    }

    private boolean trapAvailable(NannyData data, Player little) {
        com.storynook.nanny.house.TrapService ts = trapService();
        return ts != null && ts.canOrderHold(data, little);
    }

    /** True when the trap can be chosen now: allowed, not cooling down, and a trap is known. */
    private boolean trapOffered(NannyData data, Player little) {
        return isAllowed(data, TRAP_ACTION)
                && !isInCooldown(data, little, TRAP_ACTION)
                && trapAvailable(data, little);
    }

    private int randomDays() {
        int min = configInt("Nanny_Behavior_Diaper_Punishment_Min_Days", 1);
        int max = configInt("Nanny_Behavior_Diaper_Punishment_Max_Days", 30);
        return min + random.nextInt(Math.max(1, max - min + 1));
    }

    private boolean isAllowed(NannyData data, String capName) {
        try {
            Capability cap = Capability.valueOf(capName);
            return NannyPolicy.allows(data, cap);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean isInCooldown(NannyData data, Player little, String capName) {
        Map<String, Long> m = data.getDisciplineCooldowns().get(little.getUniqueId());
        if (m == null) return false;
        Long until = m.get(capName);
        return until != null && until > System.currentTimeMillis();
    }

    private String mapTagToCapability(String tagAction) {
        switch (tagAction) {
            case "laxative": return "FORCE_FEED_LAXATIVE";
            case "diuretic": return "FORCE_FEED_DIURETIC";
            case "leash":    return "LEASH_WARD";
            case "binding":  return "BINDING_LEGGINGS";
            case "pants":    return "LOCKING_PANTS";
            case "hypno":    return "HYPNOSIS_USE";
            case "diaper":   return "DIAPER_PUNISHMENT";
            case "trap":     return "TRAP_USE";
            case "delay":    return "DELAYED_CHANGE";
            default:         return null;
        }
    }

    private Map<String, Integer> thresholdsFromConfig() {
        Map<String, Integer> t = new HashMap<>();
        t.put("warn",     configInt("Nanny_Behavior_Score_Threshold_Warn", -20));
        t.put("moderate", configInt("Nanny_Behavior_Score_Threshold_Moderate", -40));
        t.put("serious",  configInt("Nanny_Behavior_Score_Threshold_Serious", -65));
        t.put("severe",   configInt("Nanny_Behavior_Score_Threshold_Severe", -90));
        t.put("floor",    configInt("Nanny_Behavior_Score_Floor", -100));
        return t;
    }

    private int configInt(String key, int def) {
        Object v = plugin.getGlobalConfig().get(key);
        return (v instanceof Number) ? ((Number) v).intValue() : def;
    }
}
