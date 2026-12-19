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

    /** Prompt block, or "" when nothing has been decided for this little. */
    public static String promptBlock(NannyData data, Player little) {
        if (data == null || little == null) return "";
        List<String> lines = data.getPermissionLedger()
                .describeFor(little.getUniqueId(), System.currentTimeMillis());
        if (lines.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n\nWhat you have already decided for this little:");
        for (String l : lines) sb.append("\n- ").append(l);
        sb.append("\nPermission is only about CHOOSING to use the toilet. An accident, above all wetting in sleep, is not a missed permission and never breaks the ask-first rule.");
        sb.append("\nYou may always say no. To allow something you must be asked first; a yes you give"
                + " without being asked, or straight after saying no, will not count.");
        return sb.toString();
    }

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
                NannyRules.Rule rule = findRule(ce.rulesFor(data), RULE_ASK_POTTY);
                if (rule == null) continue; // mood not STRICT/WARDEN, or rule inactive
                String key = data.getNannyUUID() + ":" + lid;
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
