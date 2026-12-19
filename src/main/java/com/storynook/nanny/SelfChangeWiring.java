package com.storynook.nanny;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of {@link SelfChangeRule}: called when a little changes their own protection with
 * an item (Changing.handleInteraction, the one place a self change goes through). For each
 * nearby Nanny of the little it decides, records the score, says a written line and asks her
 * to put the little back in what she chose (ChangeTask, which wants the lower type fixed).
 * Runs on the main thread.
 */
public final class SelfChangeWiring {

    private SelfChangeWiring() {}

    /** One self change is judged once per window per Nanny and little (same pattern as the potty check). */
    private static final long JUDGE_WINDOW_MS = 30_000L;
    private static final Map<String, Long> lastJudged = new ConcurrentHashMap<>();
    static final String MESSAGE_CATEGORY = "changed_self_less";

    public static void onSelfChange(Plugin plugin, Player little, int oldType, int newType) {
        try {
            if (plugin == null || little == null || oldType == newType) return;   // same type: never a violation
            NannyManager mgr = plugin.getNannyManager();
            if (mgr == null) return;
            NannyChatEngine ce = mgr.getChatEngine();
            if (ce == null) return;
            Location loc = little.getLocation();
            if (loc == null || loc.getWorld() == null) return;
            int radius = 30;
            Object r = plugin.getGlobalConfig().get("Nanny_Chat_Local_Radius");
            if (r instanceof Number) radius = ((Number) r).intValue();
            double radSq = (double) radius * radius;
            long now = System.currentTimeMillis();
            UUID lid = little.getUniqueId();
            PlayerStats stats = plugin.getPlayerStats(lid);
            for (NannyEntity ent : mgr.getActiveNannies().values()) {
                NannyData data = ent.getData();
                if (data == null || data.relationshipOf(lid) != SpeakerRelationship.LITTLE) continue;
                int putIn = data.getPutInType(lid);
                if (!SelfChangeRule.lessProtective(putIn, newType)) continue;
                Location here = ent.getLocation();
                if (here == null || here.getWorld() == null || !here.getWorld().equals(loc.getWorld())) continue;
                if (here.distanceSquared(loc) > radSq) continue;
                NannyRules.Rule rule = findRule(ce.rulesFor(data), SelfChangeRule.RULE_ID);
                if (rule == null) continue;

                BehaviorScoreboard sb = mgr.getBehaviorScoreboard();
                int score = sb == null ? 0 : sb.getScore(data, lid);
                boolean punished = stats != null && stats.isDiaperPunishment();
                int warn = plugin.getGlobalConfig().get("Nanny_Behavior_Score_Threshold_Warn") instanceof Number n
                        ? n.intValue() : -20;
                boolean trouble = SelfChangeRule.inTrouble(punished, score, warn);

                PermissionLedger ledger = PermissionWiring.ledgerFor(plugin, data);
                boolean permitted = ledger.check(lid, PermissionLedger.Subject.CHANGE_SELF, now)
                        == PermissionLedger.State.ALLOWED;
                UnderwearPolicy.Settings us = UnderwearPolicy.fromConfig(plugin.getGlobalConfig());
                boolean earned = UnderwearPolicy.mayStayInUnderwear(us, data.getMoodTier(), score, punished);

                if (!SelfChangeRule.isViolation(putIn, newType, data.getMoodTier(), trouble, permitted, earned)) {
                    if (permitted) {
                        ledger.clear(lid, PermissionLedger.Subject.CHANGE_SELF);   // the yes is used up
                        data.clearPutInType(lid);
                        data.save(plugin.getDataFolder());
                    }
                    continue;
                }
                String key = data.getNannyUUID() + ":" + lid;
                Long last = lastJudged.get(key);
                if (last != null && now - last < JUDGE_WINDOW_MS) continue;
                lastJudged.put(key, now);

                int delta = PermissionWiring.parseScore(rule.score, -5);
                if (sb != null) sb.record(data, lid, SelfChangeRule.SIGNAL, delta);
                data.markRestore(lid, now + SelfChangeRule.RESTORE_WINDOW_MS);
                ce.speakCategory(ent, data, little, MESSAGE_CATEGORY);
                plugin.getLogger().info("[Discipline] " + little.getName() + " changed themselves from type "
                        + putIn + " to " + newType + " without permission (" + data.getName() + ", "
                        + data.getMoodTier() + ", trouble=" + trouble + "): " + delta
                        + "; she will put them back in what she chose");
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("self_change_violation",
                            com.storynook.debug.TestNames.of(little),
                            "nanny", data.getName(), "from", String.valueOf(putIn), "to", String.valueOf(newType));
                }
                data.save(plugin.getDataFolder());
            }
        } catch (Throwable t) {
            if (plugin != null) plugin.getLogger().warning("[Discipline] self-change check failed: " + t);
        }
    }

    private static NannyRules.Rule findRule(List<NannyRules.Rule> rules, String id) {
        if (rules == null) return null;
        for (NannyRules.Rule r : rules) if (id.equals(r.id)) return r;
        return null;
    }
}
