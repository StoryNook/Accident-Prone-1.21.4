package com.storynook.nanny;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.bukkit.entity.Player;

import com.storynook.Plugin;

/**
 * Shared decision/enactment surface for Nanny discipline.
 *
 * <p>Two entry points:
 * <ul>
 *   <li>{@link #pickAndEnactFromScore} — BASIC tier. Computes the score band,
 *       picks one eligible action (persistent vs event, respecting stacking
 *       cap), enacts via the existing care-engine methods.</li>
 *   <li>{@link #enactFromTag} — AI tier. Tag from AI reply (e.g.
 *       {@code <PUNISH:laxative>}) routes to the same per-action enact methods.
 *       Validates capability allowed + cooldown + stacking cap.</li>
 * </ul>
 *
 * <p>Both share the same per-action enact methods, which delegate to public
 * adapters on {@link NannyCareEngine}.
 */
public class DisciplineDispatcher {

    public enum Band { NONE, WARN, MODERATE, SERIOUS, SEVERE, FLOOR }

    private static final List<String> PERSISTENT_ACTIONS =
            List.of("LEASH_WARD", "BINDING_LEGGINGS", "DIAPER_PUNISHMENT");
    /** The trap as a discipline: a time out in a trap she knows. */
    private static final String TRAP_ACTION = "TRAP_USE";
    /** A nap in a crib as a discipline (Strict and Warden: they may place a little in a crib). */
    private static final String CRIB_NAP_ACTION = "CRIB_NAP";
    private static final List<String> EVENT_ACTIONS =
            List.of("FORCE_FEED_LAXATIVE", "HYPNOSIS_USE");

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
            case "DIAPER_PUNISHMENT":  return 3;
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
            case "HYPNOSIS_USE":        return -20;
            case "LEASH_WARD":          return -40;
            case "BINDING_LEGGINGS":    return -65;
            case "DIAPER_PUNISHMENT":   return -90;
            case "TRAP_USE":            return -40;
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

    public void pickAndEnactFromScore(NannyData data, Player little) {
        int score = scoreboard.getScore(data, little.getUniqueId());
        Band band = computeBand(score, thresholdsFromConfig());
        if (band == Band.NONE) return;

        // Praise grace check — recent AI <REWARD:praise> suppresses Java picks
        Long graceUntil = data.getPraiseGraceUntil().get(little.getUniqueId());
        if (graceUntil != null && graceUntil > System.currentTimeMillis()) return;

        int slotCap = persistentSlotCap(band);
        List<String> activePersistent = data.getActivePersistentPunishments()
                .getOrDefault(little.getUniqueId(), List.of());

        // Persistent path
        if (activePersistent.size() < slotCap) {
            List<String> candidates = new ArrayList<>();
            for (String act : PERSISTENT_ACTIONS) {
                if (activePersistent.contains(act)) continue;
                if (!isAllowed(data, act)) continue;
                if (isInCooldown(data, little, act)) continue;
                candidates.add(act);
            }
            // The trap is not kept in the persistent list (she lets them out by herself),
            // but it is offered here with the same weight as the leash.
            if (trapOffered(data, little)) candidates.add(TRAP_ACTION);
            if (cribNapOffered(data, little)) candidates.add(CRIB_NAP_ACTION);
            if (!candidates.isEmpty()) {
                String pick = candidates.get(random.nextInt(candidates.size()));
                enact(data, little, pick, null);
                return;
            }
        }

        // Event path
        List<String> events = new ArrayList<>();
        for (String act : EVENT_ACTIONS) {
            if (!isAllowed(data, act)) continue;
            if (isInCooldown(data, little, act)) continue;
            events.add(act);
        }
        if (trapOffered(data, little)) events.add(TRAP_ACTION);
        if (cribNapOffered(data, little)) events.add(CRIB_NAP_ACTION);
        if (!events.isEmpty()) {
            String pick = events.get(random.nextInt(events.size()));
            enact(data, little, pick, null);
        }
    }

    // -------------------------------------------------------------------------
    // AI entry point
    // -------------------------------------------------------------------------

    /**
     * @param tagAction one of: laxative, leash, binding, hypno, diaper, praise, forgive, unbind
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
        if (TRAP_ACTION.equals(capName) && !trapAvailable(data, little)) {
            plugin.getLogger().info("[Discipline] tag " + tagAction + " has no trap to use");
            return;
        }
        if (isInCooldown(data, little, capName) && !bypassCooldown(little, capName)) {
            plugin.getLogger().info("[Discipline] tag " + tagAction + " on cooldown");
            return;
        }
        // AI threats push the little's behavior score down to the band floor of the
        // named capability, so BASIC's threshold ladder stays consistent with what
        // the AI actually enacted. recordRaw bypasses sycophancy dampening.
        if (Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Threats_AI_Threats_Push_Score"))) {
            int floor = scoreFloorForCapability(capName);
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
        if ("FORCE_FEED_LAXATIVE".equals(capName) || "HYPNOSIS_USE".equals(capName)) {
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
        if (TRAP_ACTION.equals(capName)) {
            enactTrap(data, little);
            return;
        }
        if (CRIB_NAP_ACTION.equals(capName)) {
            enactCribNap(data, little);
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
            case "LEASH_WARD":          careEngine.publicLeash(data, little); break;
            case "BINDING_LEGGINGS":    careEngine.publicEquipBindingLeggings(data, little); break;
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
            case "leash":    return "LEASH_WARD";
            case "binding":  return "BINDING_LEGGINGS";
            case "hypno":    return "HYPNOSIS_USE";
            case "diaper":   return "DIAPER_PUNISHMENT";
            case "trap":     return "TRAP_USE";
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
