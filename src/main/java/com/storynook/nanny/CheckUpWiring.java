package com.storynook.nanny;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.items.CustomItemCheck;

/**
 * Game side of {@link CheckUp}: runs from the care loop on a slow, randomised cadence per Nanny and
 * little, reads only what is already in memory, acts on at most one finding and logs only findings.
 */
public final class CheckUpWiring {

    private final Plugin plugin;
    private final NannyManager manager;
    /** nanny:little -> when the next check-up is due. */
    private final Map<String, Long> next = new ConcurrentHashMap<>();
    /** nanny:little -> the protection type seen at the last look (to tell "changed since" from "was already so"). */
    private final Map<String, Integer> lastType = new ConcurrentHashMap<>();
    private final Map<String, Long> lastLook = new ConcurrentHashMap<>();
    /** nanny:little:type -> a mismatch she has scored already (once per episode). */
    private final Map<String, Boolean> scoredMismatch = new ConcurrentHashMap<>();
    private final LineGate sayGate = new LineGate();
    /** The same line is not said again to the same little within this long. */
    private static final long SAY_EVERY_MS = 3L * 60_000L;
    static final String LINE_CATEGORY = "check_up_caught";

    public CheckUpWiring(Plugin plugin, NannyManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    private int seconds() {
        Object v = plugin.getGlobalConfig().get("Nanny_Behavior_Check_Up_Seconds");
        return v instanceof Number ? ((Number) v).intValue() : 45;
    }

    private int cfg(String key, int def) {
        Object v = plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    public void forget(UUID nannyId) {
        String p = nannyId + ":";
        next.keySet().removeIf(k -> k.startsWith(p));
        lastType.keySet().removeIf(k -> k.startsWith(p));
        lastLook.keySet().removeIf(k -> k.startsWith(p));
        scoredMismatch.keySet().removeIf(k -> k.startsWith(p));
    }

    /** Called every care tick per little: one map lookup unless the check-up is due. */
    public void maybeRun(NannyEntity ent, NannyData data, Player little) {
        int secs = seconds();
        if (secs <= 0) return;
        String key = data.getNannyUUID() + ":" + little.getUniqueId();
        long now = System.currentTimeMillis();
        Long due = next.get(key);
        if (due == null) {   // first sight: the first check-up comes after a full, randomised interval
            next.put(key, now + CheckUp.nextDelayMs(secs, ThreadLocalRandom.current().nextDouble()));
            return;
        }
        if (now < due) return;
        next.put(key, now + CheckUp.nextDelayMs(secs, ThreadLocalRandom.current().nextDouble()));
        try {
            run(ent, data, little, key, now);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[CheckUp] " + data.getName() + ": check failed: " + e);
        }
    }

    private void run(NannyEntity ent, NannyData data, Player little, String key, long now) {
        UUID lid = little.getUniqueId();
        PlayerStats stats = plugin.getPlayerStats(lid);
        if (stats == null || data.relationshipOf(lid) != SpeakerRelationship.LITTLE) return;
        NannyChatEngine ce = manager.getChatEngine();
        NannyCareEngine care = manager.getCareEngine();
        if (ce == null || care == null) return;

        // Her own action is under way (a change, a carry, a mercy break): look again at the next check-up.
        boolean herAction = com.storynook.Event_Listeners.Changing.isNannyChangeInProgress(lid)
                || little.isInsideVehicle() || plugin.isMercyBreakActive(lid);
        long lookedAt = lastLook.getOrDefault(key, 0L);
        boolean somebodyElse = SelfChangeGuard.lastExemptChangeAt(lid) > lookedAt && lookedAt > 0
                && stats.getUnderwearType() != lastType.getOrDefault(key, stats.getUnderwearType());
        CheckUp.Cause cause = CheckUp.causeOf(CheckUpEvents.sinceLogin(lid, now), CheckUpEvents.sinceDeath(lid, now),
                herAction, somebodyElse);
        lastLook.put(key, now);
        lastType.put(key, stats.getUnderwearType());

        int putIn = data.getPutInType(lid);
        int typeNow = stats.getUnderwearType();
        BehaviorScoreboard sb = manager.getBehaviorScoreboard();
        int score = sb == null ? 0 : sb.getScore(data, lid);
        boolean punished = stats.isDiaperPunishment();
        int warn = cfg("Nanny_Behavior_Score_Threshold_Warn", -20);
        boolean trouble = SelfChangeRule.inTrouble(punished, score, warn);
        boolean permitted = PermissionWiring.ledgerFor(plugin, data).check(lid, PermissionLedger.Subject.CHANGE_SELF, now)
                == PermissionLedger.State.ALLOWED;
        UnderwearPolicy.Settings us = UnderwearPolicy.fromConfig(plugin.getGlobalConfig());
        boolean earned = UnderwearPolicy.mayStayInUnderwear(us, data.getMoodTier(), score, punished);

        org.bukkit.inventory.ItemStack legs = little.getInventory().getLeggings();
        boolean wearsItem = CustomItemCheck.isDiaper(legs) || CustomItemCheck.isCustomPants(legs);
        boolean lockOn = SelfChangeWiring.lockingNanny(plugin, lid) == data;
        DiaperPunishment dp = plugin.getDiaperPunishment();
        boolean gearOk = dp == null || dp.gearWorn(little, stats);
        // The diaper lock is her saved order. Only the display mark on a shown diaper item can be missing (pants over it,
        // or no visible underwear, mean there is no item to mark: nothing is missing).
        boolean bindingOrdered = LockWiring.bindingOn(data, lid);
        boolean wearsBinding = !LockReport.remarkNeeded(bindingOrdered, CustomItemCheck.isDiaper(legs), BindingMark.isMarked(plugin, legs));
        // The locking pants: ordered and worn. Not offered next to the diaper punishment's cursed pants.
        boolean pantsWorn = LockWiring.wearsLockingPants(plugin, little);
        boolean pantsOrdered = LockWiring.pantsOn(data, lid) && !punished;
        if (!herAction && LockingPants.strayPants(pantsWorn, LockWiring.pantsNanny(plugin, lid) != null)) {
            // Worn with no order behind them (forgotten, reloaded, her mood changed): she lets them out of them.
            LockWiring.takeOffPants(plugin, little);
            pantsWorn = false;
            plugin.getLogger().info("[CheckUp] " + data.getName() + ": Locking Pants on " + little.getName() + " without an order, taken off");
        }

        com.storynook.nanny.tasks.carry.CribDestination cribs = care.getCribDestination();
        com.storynook.nanny.tasks.carry.CribDestination.CribOrder order = cribs == null ? null : cribs.standingOrder(little);
        boolean inCrib = stats.getContainedInCribId() != null;
        String cribKey = order == null ? null : key + ":crib:" + order.startedMs();
        boolean escaped = order != null && CheckUpEvents.escapedSince(lid, order.startedMs())
                && !scoredMismatch.containsKey(cribKey);   // scored once per order
        boolean mayCrib = NannyPolicy.allows(data, Capability.CRIB_PLACEMENT);

        CheckUp.Lax laxAudit = laxAudit(data, stats, lid, now);

        String episodeKey = key + ":" + typeNow + ":" + putIn;
        CheckUp.Inputs in = new CheckUp.Inputs(data.getMoodTier(), cause, putIn, typeNow,
                data.restoreWanted(lid, now) >= 0, permitted, earned, trouble, cause == CheckUp.Cause.SOMEBODY_ELSE,
                scoredMismatch.containsKey(episodeKey),
                lockOn, stats.getvisableUnderwear(), wearsItem,
                punished, gearOk, bindingOrdered, wearsBinding,
                order != null, inCrib, escaped, mayCrib, laxAudit, pantsOrdered, pantsWorn);
        CheckUp.Decision d = CheckUp.decide(in);
        if (!d.found()) return;

        String result = apply(ent, data, little, stats, d, putIn, typeNow, episodeKey, key, now, care, cribs, ce, sb);
        plugin.getLogger().info(CheckUp.logLine(data.getName(), d) + (result == null ? "" : " [" + result + "]"));
        if (d.speak() && (result == null)) {
            boolean say = sayGate.claim(key + ":" + d.finding(), now, SAY_EVERY_MS);
            if (say) ce.speakCategory(ent, data, little, LINE_CATEGORY);
        }
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("check_up", com.storynook.debug.TestNames.of(little),
                    "nanny", data.getName(), "finding", d.finding().name(), "remedy", d.remedy().name(),
                    "scored", String.valueOf(d.scored()));
        }
    }

    /**
     * Her laxative record against the real effect. A record whose effect has simply run its course is ended
     * here; one whose effect is gone early is handed to the check-up to classify.
     */
    private CheckUp.Lax laxAudit(NannyData data, PlayerStats stats, UUID lid, long now) {
        LaxRecord rec = data.getLaxRecord(lid);
        if (rec == null) return CheckUp.Lax.NONE;
        boolean running = LaxWiring.running(stats);
        boolean expected = rec.active();
        boolean early = expected && !running && !rec.pastExpectedEnd(now, 60_000L);
        if (expected && !running && !early) {   // it ended when it was due
            rec.end(now);
            data.markDirty();
        }
        if (rec.stale(now)) data.clearLaxRecord(lid);
        boolean mayRedose = early && rec.why() == LaxRecord.Why.PUNISHMENT && stats.getMessing()
                && NannyPolicy.allows(data, Capability.FORCE_FEED_LAXATIVE)
                && LaxDosePlan.redoseBlocker(now, rec.lastDoseMs(), LaxDosePlan.gapMs(cfg("Nanny_Behavior_Laxative_Redose_Gap_Minutes",
                        LaxDosePlan.DEFAULT_GAP_MINUTES)), stats.getLaxEffectDuration(), LaxWiring.herCapUnits(plugin)) == null;
        return new CheckUp.Lax(expected, running, early, mayRedose);
    }

    /** Carries out the remedy; returns null when it was done, else a short reason it was not. */
    private String apply(NannyEntity ent, NannyData data, Player little, PlayerStats stats, CheckUp.Decision d,
                         int putIn, int typeNow, String episodeKey, String pairKey, long now,
                         NannyCareEngine care, com.storynook.nanny.tasks.carry.CribDestination cribs,
                         NannyChatEngine ce, BehaviorScoreboard sb) {
        UUID lid = little.getUniqueId();
        switch (d.remedy()) {
            case JUDGE_AS_SELF_CHANGE:
                scoredMismatch.put(episodeKey, Boolean.TRUE);
                if (scoredMismatch.size() > 2000) scoredMismatch.clear();
                SelfChangeWiring.onSelfChange(plugin, little, putIn, typeNow);   // score, line, put-back: as caught live
                return null;
            case ASK_PUT_BACK:
                if (putIn >= 0) {
                    data.markRestore(lid, now + SelfChangeRule.RESTORE_WINDOW_MS);
                    return null;
                }
                return "nothing to put back";
            case ACCEPT_NEW_TYPE:
                data.setPutInType(lid, typeNow);
                return null;
            case REEQUIP_PUNISHMENT_GEAR:
                plugin.getDiaperPunishment().reequipGear(little);
                return null;
            case REMARK_BINDING:   // silent: the lock is the saved order, only its display mark is put back
                return care.remarkBinding(data, little) ? null : "nothing to mark";
            case REEQUIP_LOCKING_PANTS:   // silent too
                return care.restoreLockingPants(data, little) ? null : "nothing to put back";
            case RETURN_TO_CRIB: {
                if (d.scored() && sb != null) {
                    int delta = cfg("Nanny_Behavior_Check_Up_Escape_Score", -3);
                    sb.record(data, lid, "left_crib_without_leave", delta);
                    com.storynook.nanny.tasks.carry.CribDestination.CribOrder o = cribs == null ? null : cribs.standingOrder(little);
                    if (o != null) scoredMismatch.put(pairKey + ":crib:" + o.startedMs(), Boolean.TRUE);
                }
                return cribs != null && cribs.returnToCrib(data, little) ? null : "no usable crib";
            }
            case REDOSE_LAXATIVE:
            case DROP_RECORD: {
                if (d.scored() && sb != null) {
                    sb.record(data, lid, "laxative_cleared", cfg("Nanny_Behavior_Check_Up_Escape_Score", -3));
                }
                if (d.remedy() == CheckUp.Remedy.REDOSE_LAXATIVE) care.publicForceFeedLaxativeQuiet(data, little);
                LaxRecord rec = data.getLaxRecord(lid);
                if (rec != null && rec.active() && !LaxWiring.running(stats)) {   // no dose was recorded: forget the old one
                    rec.end(now);
                    data.markDirty();
                }
                return null;
            }
            default:
                return null;
        }
    }
}
