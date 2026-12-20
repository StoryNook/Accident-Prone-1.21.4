package com.storynook.nanny;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of {@link SelfChangeRule}. {@link SelfChangeGuard} reports every change of a player's
 * protection type from the one place it happens (PlayerStats.applyUnderwear), whatever the entry point
 * (right-click with an item, the changing table, a command); changes that are not the little's own
 * (Nanny, caregiver, punishment diaper, admin) are exempt there. For each nearby Nanny of the little
 * this decides, records the score, says a written line and asks her to put the little back in what she
 * chose (ChangeTask). A repeat within the escalation window locks the protection she puts on (see
 * {@link #lockingNanny}). Runs on the main thread.
 */
public final class SelfChangeWiring {

    private SelfChangeWiring() {}

    /** The score and the line are given once per window per Nanny and little; the put-back is asked for every time. */
    private static final long JUDGE_WINDOW_MS = 30_000L;
    private static final Map<String, Long> lastJudged = new ConcurrentHashMap<>();
    /** Time of the last violation per Nanny and little (any, not only scored ones), for the escalation. */
    private static final Map<String, Long> lastViolation = new ConcurrentHashMap<>();
    static final String MESSAGE_CATEGORY = "changed_self_less";
    static final String LOCKED_CATEGORY = "changed_self_locked";

    /** Hook target: PlayerStats reported a type change that was not exempt. */
    public static void onTypeChanged(Plugin plugin, PlayerStats stats, int oldType, int newType) {
        if (plugin == null || stats == null) return;
        UUID id = stats.getPlayerUUID();
        if (id == null) return;
        Player p = Bukkit.getPlayer(id);
        if (p == null || !p.isOnline()) return;
        if (plugin.getPlayerStats(id) != stats) return;   // still loading, not a live player
        onSelfChange(plugin, p, oldType, newType);
    }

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
                int warn = cfgInt(plugin, "Nanny_Behavior_Score_Threshold_Warn", -20);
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
                boolean scoreNow = !SelfChangeRule.within(lastJudged.get(key), now, JUDGE_WINDOW_MS);
                if (scoreNow) lastJudged.put(key, now);
                Long previous = lastViolation.put(key, now);
                long escalateMs = cfgInt(plugin, "Nanny_Behavior_Self_Change_Escalate_Minutes", 10) * 60_000L;
                boolean escalate = SelfChangeRule.escalates(previous, now, escalateMs, data.getMoodTier());

                // Every violation is answered with a put-back, however soon after the last one.
                data.markRestore(lid, now + SelfChangeRule.RESTORE_WINDOW_MS);

                int delta = 0;
                if (scoreNow) {
                    delta = PermissionWiring.parseScore(rule.score, -5);
                    if (sb != null) sb.record(data, lid, SelfChangeRule.SIGNAL, delta);
                }
                boolean locked = false;
                if (escalate && NannyPolicy.allows(data, Capability.ARMOR_LOCK)) {
                    boolean already = data.selfChangeLocked(lid, now);
                    long lockMs = cfgInt(plugin, "Nanny_Behavior_Self_Change_Lock_Minutes", 30) * 60_000L;
                    data.lockSelfChange(lid, now + lockMs);
                    locked = true;
                    if (!already) ce.speakCategory(ent, data, little, LOCKED_CATEGORY);
                    else if (scoreNow) ce.speakCategory(ent, data, little, MESSAGE_CATEGORY);
                    plugin.getLogger().info("[Discipline] " + little.getName() + " changed themselves again within "
                            + (escalateMs / 60_000L) + " min (" + data.getName() + ", " + data.getMoodTier()
                            + "): protection locked for " + (lockMs / 60_000L) + " min; she will put them back");
                } else if (scoreNow) {
                    ce.speakCategory(ent, data, little, MESSAGE_CATEGORY);
                }
                plugin.getLogger().info("[Discipline] " + little.getName() + " changed themselves from type "
                        + putIn + " to " + newType + " without permission (" + data.getName() + ", "
                        + data.getMoodTier() + ", trouble=" + trouble + "): "
                        + (scoreNow ? String.valueOf(delta) : "no score again within 30s")
                        + "; she will put them back in what she chose" + (locked ? " (locked)" : ""));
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

    /**
     * The Nanny whose lock keeps this little from changing their own protection: the "locked armour"
     * flag (needs the ARMOR_LOCK capability) or the timed lock a repeated violation sets. Null if none.
     */
    public static NannyData lockingNanny(Plugin plugin, UUID little) {
        if (plugin == null || little == null) return null;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return null;
        long now = System.currentTimeMillis();
        for (NannyData data : mgr.getAllNannies().values()) {
            boolean isLittle = little.equals(data.getOwnerUUID()) || data.getLittles().contains(little);
            if (!isLittle || !NannyPolicy.allows(data, Capability.ARMOR_LOCK)) continue;
            Boolean flag = data.getLockedArmor().get(little);
            if ((flag != null && flag) || data.selfChangeLocked(little, now)) return data;
        }
        return null;
    }

    /**
     * The locks really on this little as {@code nanny} sees them (what she may say, what the little is told).
     * {@code permitted}: a yes for change_self is on her ledger, so the locks that yield to it are left out.
     */
    public static LockReport.Inputs lockInputs(Plugin plugin, Player little, NannyData nanny, boolean permitted) {
        long now = System.currentTimeMillis();
        UUID id = little.getUniqueId();
        PlayerStats st = plugin.getPlayerStats(id);
        boolean armorAllowed = NannyPolicy.allows(nanny, Capability.ARMOR_LOCK);
        Boolean flag = nanny.getLockedArmor().get(id);
        boolean armor = !permitted && armorAllowed && flag != null && flag;
        long timed = permitted || !armorAllowed ? 0L : nanny.selfChangeLockMsLeft(id, now);
        // The diaper lock is her saved order (not the mark on the item), so it holds under pants and with no diaper shown.
        // The locking pants are the harsher lock: a yes to change_self does not lift them (they cannot come off).
        boolean bound = !permitted && LockWiring.bindingOn(nanny, id);
        boolean pants = LockWiring.pantsOn(nanny, id) && LockWiring.wearsLockingPants(plugin, little);
        boolean punished = st != null && st.isDiaperPunishment();
        long days = punished ? Math.max(0, (st.getDiaperPunishmentExpiresAtTick() - little.getWorld().getFullTime()) / 24000L) : 0;
        return new LockReport.Inputs(nanny.getName(), bound, pants, punished, punished && st.isDiaperPunishmentEscalated(), days, armor, timed);
    }

    /**
     * What the little is told when a self change is refused (what is locked, by whom, about how long), or null
     * when nothing stops them. Covers the locking pants, the diaper lock (her saved order), a diaper punishment,
     * the Armor Lock setting and the timed lock.
     */
    public static String refusalText(Plugin plugin, Player little) {
        try {
            UUID id = little.getUniqueId();
            // Worn locking pants are the harshest lock: they speak first, whoever else locks the little too.
            NannyData nanny = LockWiring.wearsLockingPants(plugin, little) ? LockWiring.pantsNanny(plugin, id) : null;
            if (nanny == null) nanny = lockingNanny(plugin, id);
            if (nanny == null) {
                PlayerStats st = plugin.getPlayerStats(id);
                if (st != null && st.isDiaperPunishment() && st.getDiaperPunishmentNannyUUID() != null) {
                    nanny = plugin.getNannyManager().getAllNannies().get(st.getDiaperPunishmentNannyUUID());
                }
                if (nanny == null) {
                    // Her saved orders say who locked them: the pants first (the harsher lock), then the diaper.
                    nanny = LockWiring.pantsNanny(plugin, id);
                    if (nanny == null) nanny = LockWiring.bindingNanny(plugin, id);
                }
            }
            if (nanny == null) {
                PlayerStats st = plugin.getPlayerStats(id);
                return st != null && st.isDiaperPunishment()
                        ? "You are serving a diaper punishment, so you cannot change yourself." : null;
            }
            boolean permitted = PermissionWiring.ledgerFor(plugin, nanny)
                    .check(id, PermissionLedger.Subject.CHANGE_SELF, System.currentTimeMillis())
                    == PermissionLedger.State.ALLOWED;
            LockReport.Inputs in = lockInputs(plugin, little, nanny, permitted);
            String text = LockReport.refusal(in);
            PlayerStats st = plugin.getPlayerStats(id);
            if (text == null && st != null && st.isDiaperPunishment()) {   // punishment yields to nothing
                return "You are serving a diaper punishment, so you cannot change yourself.";
            }
            return text;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The Nanny who refuses this self change right now (locked, and no yes on the ledger), or null. */
    public static NannyData refusingNanny(Plugin plugin, Player little) {
        try {
            NannyData data = lockingNanny(plugin, little.getUniqueId());
            if (data == null) return null;
            boolean permitted = PermissionWiring.ledgerFor(plugin, data)
                    .check(little.getUniqueId(), PermissionLedger.Subject.CHANGE_SELF, System.currentTimeMillis())
                    == PermissionLedger.State.ALLOWED;
            return SelfChangeRule.lockBlocksSelfChange(true, permitted) ? data : null;
        } catch (Throwable t) {
            return null;
        }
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
}
