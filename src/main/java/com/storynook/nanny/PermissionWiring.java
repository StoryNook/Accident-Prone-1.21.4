package com.storynook.nanny;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Glue between {@link PermissionLedger} and the running game: the model's
 * PERMIT tag, the prompt block, and the ask_potty enforcement on toilet use.
 * All entry points run on the server main thread (the AI callback is
 * dispatched with runTask; toilet use comes from a player event / command).
 */
public final class PermissionWiring {

    private PermissionWiring() {}

    /** Rule id in nanny_rules.yml that turns potty enforcement on (moods + active flag). */
    public static final String RULE_ASK_POTTY = "ask_potty";
    public static final String SIGNAL_POTTY_WITHOUT_ASKING = "potty_without_asking";

    /** One sit can relieve bladder and bowels: judge it once. Key nanny:little -> ms. */
    private static final Map<String, Long> lastJudged = new ConcurrentHashMap<>();
    private static final long JUDGE_WINDOW_MS = 30_000L;
    /** Nanny:little -> ms she last scolded for potty without asking (lets the praise line be skipped). */
    private static final Map<String, Long> lastScolded = new ConcurrentHashMap<>();

    /**
     * The Nanny's ledger with the configured wait-after-no and yes-lasts times
     * applied. Done at each point of use so a config change plus /nanny reload
     * reaches ledgers that were loaded from saved data.
     */
    public static PermissionLedger ledgerFor(Plugin plugin, NannyData data) {
        PermissionLedger ledger = data.getPermissionLedger();
        if (plugin != null) {
            Map<String, Object> cfg = plugin.getGlobalConfig();
            Object wait = cfg.get("Nanny_Permissions_Wait_After_No_Seconds");
            Object lasts = cfg.get("Nanny_Permissions_Yes_Lasts_Seconds");
            if (wait instanceof Number) ledger.setDenyLockSeconds(((Number) wait).longValue());
            if (lasts instanceof Number) ledger.setGrantSeconds(((Number) lasts).longValue());
        }
        return ledger;
    }

    /** True when this Nanny scolded this little for using the potty without asking in the last 30 s. */
    public static boolean scoldedRecently(UUID nanny, UUID little) {
        Long t = lastScolded.get(nanny + ":" + little);
        return t != null && System.currentTimeMillis() - t < JUDGE_WINDOW_MS;
    }

    private static final String[] LINES_STRICT = {
            "I did not say you could use the potty, {little}. You ask first.",
            "Nobody gave you permission for that, {little}. Ask next time.",
            "You went without asking me. That is not how we do things, {little}."
    };
    private static final String[] LINES_WARDEN = {
            "You used the potty without my permission, {little}. That will cost you.",
            "Permission first, {little}. You did not have it.",
            "I decide when you use the potty, {little}. You did not ask."
    };

    /**
     * A model PERMIT tag ("potty:yes" / "potty:no"). Code decides; a rejected
     * grant leaves the ledger as it was. Saves the Nanny when something changed.
     *
     * @param repliedTo the little's message the model is answering (already tag-stripped)
     */
    public static void onModelPermit(Plugin plugin, NannyData data, Player little,
                                     String action, String repliedTo) {
        if (data == null || little == null || action == null) return;
        int colon = action.indexOf(':');
        if (colon < 0) return;
        PermissionLedger.Subject subject = PermissionLedger.Subject.fromWord(action.substring(0, colon));
        if (subject == null) return;
        if (subject == PermissionLedger.Subject.POTTY) {
            // The answer to a potty request is decided in code (PottyAnswer); the model only says it.
            if (plugin != null) {
                plugin.getLogger().info("[Permission] " + data.getName() + " tagged " + action + " for " + little.getName()
                        + ": ignored, the potty answer is decided in code");
            }
            return;
        }
        boolean allow = "yes".equalsIgnoreCase(action.substring(colon + 1));
        boolean asked = PermissionLedger.askedAbout(repliedTo) == subject;
        long now = System.currentTimeMillis();
        PermissionLedger.Result result = ledgerFor(plugin, data)
                .proposeFromModel(little.getUniqueId(), subject, allow, asked, now);
        if (plugin != null) {
            plugin.getLogger().info("[Permission] " + data.getName() + " proposed "
                    + subject + "=" + (allow ? "yes" : "no") + " for " + little.getName()
                    + " (asked=" + asked + "): " + result);
        }
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("permission", com.storynook.debug.TestNames.of(little),
                    "nanny", data.getName(), "subject", subject.name().toLowerCase(),
                    "proposed", allow ? "yes" : "no", "asked", String.valueOf(asked),
                    "result", result.name());
        }
        if (result == PermissionLedger.Result.ACCEPTED && plugin != null) {
            // A yes to changing themselves frees the little from "what she last put them in".
            if (allow && subject == PermissionLedger.Subject.CHANGE_SELF) data.clearPutInType(little.getUniqueId());
            data.save(plugin.getDataFolder());
        }
    }

    // ------------------------------------------------------------------
    // The potty answer: decided here in code, for every chat tier
    // ------------------------------------------------------------------

    /** Nanny:little -> the end of the last hold-it wait (ms), so the ask after it gets the better chance. */
    private static final Map<String, Long> holdEnded = new ConcurrentHashMap<>();
    private static final long AFTER_HOLD_WINDOW_MS = 10L * 60_000L;
    /** Nanny:little -> the sentence for the model's next turn with this little (taken once). */
    private static final Map<String, String> decisionLine = new ConcurrentHashMap<>();

    /** The decision for this turn as one prompt sentence ("" when none); read once. */
    public static String takeDecisionLine(NannyData data, Player little) {
        if (data == null || little == null) return "";
        String l = decisionLine.remove(data.getNannyUUID() + ":" + little.getUniqueId());
        return l == null ? "" : "\n\n" + l;
    }

    /** Removes her "use your diaper" no from the ledger. True when there was one. */
    static boolean clearDiaperDenial(PermissionLedger ledger, UUID little, long now) {
        PermissionLedger.Entry e = ledger.entry(little, PermissionLedger.Subject.POTTY, now);
        if (e == null || e.state != PermissionLedger.State.DENIED
                || !PottyAnswer.accidentClears(PottyAnswer.denialOf(e.setBy))) return false;
        ledger.clear(little, PermissionLedger.Subject.POTTY);
        return true;
    }

    private static PottyAnswer.Denial denialNow(PermissionLedger ledger, UUID little, long now) {
        PermissionLedger.Entry e = ledger.entry(little, PermissionLedger.Subject.POTTY, now);
        return e != null && e.state == PermissionLedger.State.DENIED ? PottyAnswer.denialOf(e.setBy) : PottyAnswer.Denial.NONE;
    }

    /**
     * The little asked for the potty: decide, write it on the ledger and remember the sentence for
     * the model. Returns the answer (the caller says the written line for the BASIC tier). An owner's
     * or rule's no that is in force stays as it is and is answered with a reminder.
     */
    public static PottyAnswer.Answer answerPotty(Plugin plugin, NannyData data, Player little) {
        if (plugin == null || data == null || little == null) return null;
        long now = System.currentTimeMillis();
        UUID lid = little.getUniqueId();
        PermissionLedger ledger = ledgerFor(plugin, data);
        PermissionLedger.Entry cur = ledger.entry(lid, PermissionLedger.Subject.POTTY, now);
        PottyAnswer.Denial denial = denialNow(ledger, lid, now);
        PottyAnswer.Answer answer;
        PlayerStats st = plugin.getPlayerStats(lid);
        String key = data.getNannyUUID() + ":" + lid;
        if (cur != null && cur.state == PermissionLedger.State.DENIED && denial == PottyAnswer.Denial.NONE) {
            answer = PottyAnswer.Answer.REMIND_HOLD;   // the owner's (or a rule's) no stands
        } else {
            Long ended = holdEnded.get(key);
            boolean afterHold = ended != null && now >= ended && now - ended < AFTER_HOLD_WINDOW_MS;
            NannyManager mgr = plugin.getNannyManager();
            int score = mgr == null || mgr.getBehaviorScoreboard() == null ? 0 : mgr.getBehaviorScoreboard().getScore(data, lid);
            java.util.Map<String, Integer> th = new java.util.HashMap<>();
            th.put("warn", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Warn", -20));
            th.put("moderate", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Moderate", -40));
            th.put("serious", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Serious", -65));
            th.put("severe", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Severe", -90));
            th.put("floor", cfgInt(plugin, "Nanny_Behavior_Score_Floor", -100));
            DisciplineDispatcher.Band band = DisciplineDispatcher.computeBand(score, th);
            boolean wears = st != null && st.getUnderwearType() >= 1;
            PottyAnswer.Inputs in = new PottyAnswer.Inputs(data.getMoodTier(), band, denial,
                    cur != null && cur.state == PermissionLedger.State.ALLOWED, wears,
                    st != null && st.isDiaperPunishment(), SelfChangeWiring.lockingNanny(plugin, lid) != null,
                    st != null && st.getLaxEffectDuration() > 0, data.isAccidentEncouragement(), data.isPottyEncouragement(),
                    afterHold, ThreadLocalRandom.current().nextDouble(), LockWiring.pantsOn(data, lid));
            PottyAnswer.Settings s = PottyAnswer.Settings.fromConfig(plugin.getGlobalConfig());
            answer = PottyAnswer.decide(in, s);
            switch (answer) {
                case YES:
                    ledger.proposeFromModel(lid, PermissionLedger.Subject.POTTY, true, true, now);
                    holdEnded.remove(key);
                    break;
                case HOLD_IT:
                    ledger.deny(lid, PermissionLedger.Subject.POTTY, PottyAnswer.SET_BY_HOLD, false,
                            now + s.holdSeconds() * 1000L, now);
                    holdEnded.put(key, now + s.holdSeconds() * 1000L);
                    break;
                case USE_DIAPER:
                    ledger.deny(lid, PermissionLedger.Subject.POTTY, PottyAnswer.SET_BY_DIAPER, true, 0, now);
                    break;
                default:
                    break;
            }
            plugin.getLogger().info("[Permission] " + data.getName() + " answers " + little.getName() + "'s potty request: "
                    + answer + " (" + data.getMoodTier() + ", " + band + ", score " + score + ")");
            data.save(plugin.getDataFolder());
        }
        decisionLine.put(key, PottyAnswer.promptLine(answer));
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("potty_answer", com.storynook.debug.TestNames.of(little),
                    "nanny", data.getName(), "answer", answer.name());
        }
        return answer;
    }

    /** The little's behaviour band from their score with this Nanny (the same bands as the potty answer). */
    static DisciplineDispatcher.Band bandOf(Plugin plugin, NannyData data, UUID lid) {
        NannyManager mgr = plugin.getNannyManager();
        int score = mgr == null || mgr.getBehaviorScoreboard() == null ? 0 : mgr.getBehaviorScoreboard().getScore(data, lid);
        java.util.Map<String, Integer> th = new java.util.HashMap<>();
        th.put("warn", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Warn", -20));
        th.put("moderate", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Moderate", -40));
        th.put("serious", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Serious", -65));
        th.put("severe", cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Severe", -90));
        th.put("floor", cfgInt(plugin, "Nanny_Behavior_Score_Floor", -100));
        return DisciplineDispatcher.computeBand(score, th);
    }

    /**
     * Whether she wants and expects this little to use the diaper right now ({@link PottyAnswer#expectsDiaperUse}:
     * her setting, the little's points and her mood). Every text about diaper use asks this one place.
     *
     * @param countOrder a standing "use your diaper" order (or one the little just obeyed) counts as expecting it
     */
    public static boolean expectsDiaperUse(Plugin plugin, NannyData data, UUID lid, boolean countOrder) {
        if (data == null) return false;
        if (plugin == null || lid == null) return data.isAccidentEncouragement();
        try {
            PlayerStats st = plugin.getPlayerStats(lid);
            boolean order = countOrder && (UseDiaperOrderWiring.standing(data, lid) || UseDiaperOrderWiring.obeyedRecently(data, lid));
            return PottyAnswer.expectsDiaperUse(data.getMoodTier(), bandOf(plugin, data, lid), data.isAccidentEncouragement(),
                    order, st != null && st.isDiaperPunishment(), SelfChangeWiring.lockingNanny(plugin, lid) != null,
                    LockWiring.pantsOn(data, lid));
        } catch (RuntimeException e) {
            return data.isAccidentEncouragement();
        }
    }

    /** The little had an accident (any cause): a "use your diaper" no of hers is over. */
    public static void onAccident(Plugin plugin, NannyData data, UUID little) {
        if (data == null || little == null) return;
        long now = System.currentTimeMillis();
        PermissionLedger ledger = data.getPermissionLedger();
        if (clearDiaperDenial(ledger, little, now)) {
            if (plugin != null) {
                plugin.getLogger().info("[Permission] " + data.getName() + ": accident, so \"use your diaper\" is over for " + little);
                data.save(plugin.getDataFolder());
            }
        }
    }

    /** Her own no's (hold it, use your diaper) end: she changed mood, or the little left her. */
    public static void clearHerNos(Plugin plugin, NannyData data, UUID littleOrNull) {
        if (data == null) return;
        int n = data.getPermissionLedger().clearDenials(littleOrNull, PermissionLedger.Subject.POTTY,
                PottyAnswer.SET_BY_HOLD, PottyAnswer.SET_BY_DIAPER);
        if (n > 0 && plugin != null) data.save(plugin.getDataFolder());
    }

    private static final String DISOBEYED_CATEGORY = "potty_disobeyed";

    /**
     * A little just used the toilet. For each nearby Nanny of theirs whose active
     * rules include ask_potty: no grant -> rule score change + a scolding line;
     * a grant -> it is used up. Returns the Nanny ids that scolded (so the caller
     * can skip her praise line).
     */
    public static Set<UUID> onToiletUsed(Plugin plugin, Player little) {
        Set<UUID> scolded = new HashSet<>();
        try {
            if (plugin == null || little == null) return scolded;
            NannyManager mgr = plugin.getNannyManager();
            if (mgr == null) return scolded;
            NannyChatEngine ce = mgr.getChatEngine();
            if (ce == null) return scolded;
            Location loc = little.getLocation();
            if (loc == null || loc.getWorld() == null) return scolded;
            int radius = 30;
            Object r = plugin.getGlobalConfig().get("Nanny_Chat_Local_Radius");
            if (r instanceof Number) radius = ((Number) r).intValue();
            double radSq = (double) radius * radius;
            long now = System.currentTimeMillis();
            UUID lid = little.getUniqueId();
            for (NannyEntity ent : mgr.getActiveNannies().values()) {
                NannyData data = ent.getData();
                if (data == null || data.relationshipOf(lid) != SpeakerRelationship.LITTLE) continue;
                Location here = ent.getLocation();
                if (here == null || here.getWorld() == null || !here.getWorld().equals(loc.getWorld())) continue;
                if (here.distanceSquared(loc) > radSq) continue;
                String key = data.getNannyUUID() + ":" + lid;
                // Against a no of hers (hold it / use your diaper): disobeying, worse than not asking.
                PermissionLedger dLedger = ledgerFor(plugin, data);
                PottyAnswer.Denial denial = denialNow(dLedger, lid, now);
                if (PottyAnswer.isDisobedience(denial)) {
                    Long lastD = lastJudged.get(key);
                    if (lastD != null && now - lastD < JUDGE_WINDOW_MS) { scolded.add(data.getNannyUUID()); continue; }
                    lastJudged.put(key, now);
                    int dDelta = PottyAnswer.Settings.fromConfig(plugin.getGlobalConfig()).disobeyScore();
                    BehaviorScoreboard dsb = mgr.getBehaviorScoreboard();
                    if (dsb != null) dsb.record(data, lid, PottyAnswer.SIGNAL_DISOBEYED, dDelta);
                    ce.speakCategory(ent, data, little, DISOBEYED_CATEGORY);
                    scolded.add(data.getNannyUUID());
                    lastScolded.put(key, now);
                    plugin.getLogger().info("[Permission] " + little.getName() + " used the toilet against " + data.getName()
                            + "'s no (" + denial + "): " + dDelta + "; the discipline ladder follows the score");
                    DisciplineDispatcher dd = mgr.getDisciplineDispatcher();
                    if (dd != null) dd.pickAndEnactFromScore(data, little);
                    if (com.storynook.debug.TestEvents.isEnabled()) {
                        com.storynook.debug.TestEvents.event("permission_check", com.storynook.debug.TestNames.of(little),
                                "nanny", data.getName(), "subject", "potty", "state", "DENIED",
                                "result", PottyAnswer.SIGNAL_DISOBEYED);
                    }
                    data.save(plugin.getDataFolder());
                    continue;
                }
                NannyRules.Rule rule = findRule(ce.rulesFor(data), RULE_ASK_POTTY);
                if (rule == null) continue; // mood not STRICT/WARDEN, or rule inactive
                Long last = lastJudged.get(key);
                if (last != null && now - last < JUDGE_WINDOW_MS) continue;
                lastJudged.put(key, now);

                PermissionLedger ledger = ledgerFor(plugin, data);
                PermissionLedger.State st = ledger.check(lid, PermissionLedger.Subject.POTTY, now);
                boolean allowed = st == PermissionLedger.State.ALLOWED;
                if (allowed) {
                    ledger.clear(lid, PermissionLedger.Subject.POTTY);
                } else {
                    int delta = parseScore(rule.score, -5);
                    BehaviorScoreboard sb = mgr.getBehaviorScoreboard();
                    if (sb != null) sb.record(data, lid, SIGNAL_POTTY_WITHOUT_ASKING, delta);
                    String[] pool = data.getMoodTier() == NannyData.MoodTier.WARDEN ? LINES_WARDEN : LINES_STRICT;
                    String line = pool[ThreadLocalRandom.current().nextInt(pool.length)]
                            .replace("{little}", little.getName());
                    ce.speak(ent, data, line);
                    scolded.add(data.getNannyUUID());
                    lastScolded.put(key, now);
                }
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("permission_check", com.storynook.debug.TestNames.of(little),
                            "nanny", data.getName(), "subject", "potty", "state", st.name(),
                            "result", allowed ? "grant_used" : SIGNAL_POTTY_WITHOUT_ASKING);
                }
                data.save(plugin.getDataFolder());
            }
        } catch (Throwable t) {
            if (plugin != null) plugin.getLogger().warning("[Permission] toilet check failed: " + t);
        }
        return scolded;
    }

    private static int cfgInt(Plugin plugin, String key, int def) {
        Object v = plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    private static NannyRules.Rule findRule(List<NannyRules.Rule> rules, String id) {
        if (rules == null) return null;
        for (NannyRules.Rule r : rules) if (id.equals(r.id)) return r;
        return null;
    }

    /** "-5" / "+3" / "5" to int; anything else gives the fallback. */
    static int parseScore(String s, int fallback) {
        if (s == null) return fallback;
        try {
            return Integer.parseInt(s.trim().replace("+", ""));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
