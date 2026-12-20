package com.storynook.nanny;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.nanny.NannyData.MoodTier;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of {@link UseDiaperOrder}: reads the little's stats and the config, logs, scores and lets her speak.
 * Everything runs on the main thread. Memory only.
 */
public final class UseDiaperOrderWiring {

    private UseDiaperOrderWiring() {}

    public static final String CATEGORY = "diaper_order_ignored";
    public static final String SIGNAL = "diaper_order_ignored";
    /** The one line when she scolds and gives a laxative as well (see {@link DiaperOrderLaxative}). */
    public static final String CATEGORY_DOSED = "diaper_order_dosed";
    /** The same for a diuretic: lines that say "something to help you along" and never name it. */
    public static final String CATEGORY_DOSED_HELP = "diaper_order_dosed_help";

    private static final UseDiaperOrder ORDERS = new UseDiaperOrder(UseDiaperOrder.Settings.DEFAULTS);
    /** Nanny:little -> when an order ended because the little obeyed (her accident reaction may still be coming). */
    private static final Map<String, Long> obeyedAt = new ConcurrentHashMap<>();
    private static final long OBEYED_WINDOW_MS = 2L * 60_000L;

    private static String key(NannyData data, UUID little) {
        return data.getNannyUUID() + ":" + little;
    }

    private static void log(Plugin plugin, String msg) {
        if (plugin != null) plugin.getLogger().info("[DiaperOrder] " + msg);
        else org.bukkit.Bukkit.getLogger().info("[DiaperOrder] " + msg);
    }

    private static int cfgInt(Plugin plugin, String key, int def) {
        Object v = plugin == null ? null : plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    /** The numbers from config (minutes in config, milliseconds here). */
    static UseDiaperOrder.Settings settings(Plugin plugin) {
        long grace = Math.max(0, cfgInt(plugin, "Nanny_Behavior_Diaper_Order_Grace_Minutes", 3)) * 60_000L;
        long repeat = Math.max(1, cfgInt(plugin, "Nanny_Behavior_Diaper_Order_Repeat_Minutes", 5)) * 60_000L;
        int scolds = Math.max(1, cfgInt(plugin, "Nanny_Behavior_Diaper_Order_Max_Scolds", 2));
        long age = Math.max(1, cfgInt(plugin, "Nanny_Behavior_Diaper_Order_Max_Age_Minutes", 15)) * 60_000L;
        int penalty = -Math.abs(cfgInt(plugin, "Nanny_Behavior_Diaper_Order_Score", -3));
        return new UseDiaperOrder.Settings(grace, repeat, scolds, age, penalty);
    }

    private static UseDiaperOrder.Body body(PlayerStats st) {
        return new UseDiaperOrder.Body(st.getDiaperWetness(), st.getDiaperFullness(), st.getBladder(), st.getBowels(),
                (int) st.getUnderwearType());
    }

    /** True while this Nanny's "use your diaper" order for the little stands. */
    public static boolean standing(NannyData data, UUID little) {
        return data != null && little != null && ORDERS.get(key(data, little)) != null;
    }

    /** True when an order of hers ended a moment ago because the little obeyed. */
    public static boolean obeyedRecently(NannyData data, UUID little) {
        if (data == null || little == null) return false;
        Long t = obeyedAt.get(key(data, little));
        return t != null && System.currentTimeMillis() - t < OBEYED_WINDOW_MS;
    }

    /** Her answer to a potty request is out: remember a "use your diaper", end the order on a yes. */
    public static void onPottyAnswer(Plugin plugin, NannyData data, Player little, PottyAnswer.Answer answer, String message) {
        if (data == null || little == null || answer == null) return;
        ORDERS.setSettings(settings(plugin));
        String k = key(data, little.getUniqueId());
        switch (answer) {
            case USE_DIAPER:
            case REMIND_DIAPER: {
                PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
                if (st == null) return;
                UseDiaperOrder.Need need = UseDiaperOrder.needOf(message);
                UseDiaperOrder.Told t = ORDERS.told(k, need, body(st), System.currentTimeMillis());
                log(plugin, data.getName() + " told " + little.getName() + " to use their diaper (" + need + "): " + t
                        + " [wet=" + (int) st.getDiaperWetness() + " mess=" + (int) st.getDiaperFullness() + "]");
                break;
            }
            case YES:
                end(plugin, data, little.getName(), k, UseDiaperOrder.ClearReason.GRANTED);
                break;
            case HOLD_IT:
                end(plugin, data, little.getName(), k, UseDiaperOrder.ClearReason.SUPERSEDED);
                break;
            default:
                break;
        }
    }

    private static void end(Plugin plugin, NannyData data, String name, String k, UseDiaperOrder.ClearReason why) {
        if (ORDERS.clear(k)) log(plugin, data.getName() + " order for " + name + " cleared: " + why);
    }

    /** The little had an accident (kind known): obeyed, or still standing for the other need. */
    public static void onAccident(Plugin plugin, NannyData data, Player little, boolean bladder) {
        if (data == null || little == null) return;
        String k = key(data, little.getUniqueId());
        if (ORDERS.get(k) == null) return;
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        if (st == null) return;
        ORDERS.setSettings(settings(plugin));
        UseDiaperOrder.Result r = ORDERS.onAccident(k, bladder, body(st), System.currentTimeMillis());
        if (r.cleared()) {
            if (r.reason() == UseDiaperOrder.ClearReason.OBEYED) obeyedAt.put(k, System.currentTimeMillis());
            log(plugin, data.getName() + " order for " + little.getName() + " cleared: " + r.reason() + " (accident)");
        }
    }

    /** The little used a toilet, for any reason: every order of theirs ends. */
    public static void onToiletUsed(Plugin plugin, Player little) {
        if (little == null) return;
        int n = ORDERS.clearLittle(little.getUniqueId().toString());
        if (n > 0) log(plugin, little.getName() + " used a toilet: " + n + " order(s) cleared");
    }

    /** Somebody changed the little (stats reset). */
    public static void onChanged(UUID little) {
        if (little != null && ORDERS.clearLittle(little.toString()) > 0) log(null, little + " was changed: order cleared");
    }

    /** Logout, death or sleep. */
    public static void onLeft(UUID little, UseDiaperOrder.ClearReason why) {
        if (little != null && ORDERS.clearLittle(little.toString()) > 0) log(null, little + ": order cleared (" + why + ")");
    }

    /** A toilet permission was given (owner command, or any path that grants one). */
    public static void onGranted(Plugin plugin, NannyData data, UUID little) {
        if (data == null || little == null) return;
        end(plugin, data, little.toString(), key(data, little), UseDiaperOrder.ClearReason.GRANTED);
    }

    /** She is gone (despawned, deleted) or no longer their Nanny. */
    public static void onNannyGone(Plugin plugin, UUID nanny) {
        if (nanny != null) {
            ORDERS.forgetNanny(nanny.toString());
            obeyedAt.keySet().removeIf(x -> x.startsWith(nanny + ":"));
        }
    }

    public static void onReleased(Plugin plugin, NannyData data, UUID little) {
        if (data == null || little == null) return;
        end(plugin, data, little.toString(), key(data, little), UseDiaperOrder.ClearReason.NANNY_GONE);
    }

    /**
     * A diaper check she really performed. Judges the order (if any). Returns true when she scolded, which
     * replaces her normal line for this check.
     *
     * @param realLook she looked properly: not carrying them, not changing them
     */
    public static boolean atCheck(Plugin plugin, NannyEntity nanny, NannyData data, Player little, PlayerStats st,
                                  boolean realLook, NannyChatEngine ce) {
        if (plugin == null || data == null || little == null || st == null) return false;
        String k = key(data, little.getUniqueId());
        if (ORDERS.get(k) == null) return false;
        long now = System.currentTimeMillis();
        UseDiaperOrder.Settings s = settings(plugin);
        ORDERS.setSettings(s);
        if (little.isSleeping() || st.getContainedInCribId() != null) {
            end(plugin, data, little.getName(), k, UseDiaperOrder.ClearReason.ASLEEP);
            return false;
        }
        if (PermissionWiring.ledgerFor(plugin, data).check(little.getUniqueId(), PermissionLedger.Subject.POTTY, now)
                == PermissionLedger.State.ALLOWED) {
            end(plugin, data, little.getName(), k, UseDiaperOrder.ClearReason.GRANTED);
            return false;
        }
        UseDiaperOrder.Result r = ORDERS.evaluate(k, body(st), realLook, now);
        if (r.outcome() == UseDiaperOrder.Outcome.CLEARED) {
            if (r.reason() == UseDiaperOrder.ClearReason.OBEYED) obeyedAt.put(k, now);
            log(plugin, data.getName() + " order for " + little.getName() + " cleared: " + r.reason() + " (check)");
            return false;
        }
        if (r.outcome() != UseDiaperOrder.Outcome.SCOLD) return false;
        NannyManager mgr = plugin.getNannyManager();
        BehaviorScoreboard sb = mgr == null ? null : mgr.getBehaviorScoreboard();
        if (sb != null && s.penalty() != 0) sb.record(data, little.getUniqueId(), SIGNAL, s.penalty());
        log(plugin, data.getName() + " judged " + little.getName() + " ignored her order (" + r.need() + ", told "
                + r.minutesAgo() + " min ago, scold " + r.scolds() + (r.cleared() ? ", order dropped" : "") + "): " + s.penalty());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("diaper_order_ignored", com.storynook.debug.TestNames.of(little),
                    "nanny", data.getName(), "need", r.need().name(), "scold", String.valueOf(r.scolds()));
        }
        int doses = 0;
        try {
            doses = tryDose(plugin, data, little, st, r);
        } catch (RuntimeException e) {
            log(plugin, "laxative for the held order failed: " + e);
        }
        if (doses > 0) {
            end(plugin, data, little.getName(), k, UseDiaperOrder.ClearReason.DOSED);   // no more scolding for this order
            String category = DiaperOrderLaxative.doseFor(r.need()) == DiaperOrderLaxative.Dose.DIURETIC ? CATEGORY_DOSED_HELP : CATEGORY_DOSED;
            if (ce != null) ce.speakOrderDosed(nanny, data, little, DiaperOrderLaxative.facts(r.need(), r.minutesAgo(), mayAdmit(data), doses), category);
        } else if (ce != null) {
            ce.speakOrderIgnored(nanny, data, little, UseDiaperOrder.facts(r.need(), r.minutesAgo()));
        }
        return true;
    }

    /** Whether her mood lets her say openly that it is a laxative (a Strict or Warden Nanny stays coy). */
    private static boolean mayAdmit(NannyData data) {
        return LaxTalk.mayMention(data.getMoodTier(), LaxTalk.State.PENDING, false);
    }

    /**
     * After a scolding: decides ({@link DiaperOrderLaxative}) and, on DOSE, gives the dose through the same code as
     * her punishment dose (a laxative, or a diuretic when the need was to pee). The ladder's pacing does not apply;
     * the gap since her last dose, her cap and the capability are all checked, except that when she is extra naughty
     * and the little is trapped the gap is waived and she may give several doses (see {@link DiaperOrderLaxative#burst}).
     * Returns how many doses were given (0 when none).
     */
    private static int tryDose(Plugin plugin, NannyData data, Player little, PlayerStats st, UseDiaperOrder.Result r) {
        boolean switchOn = !Boolean.FALSE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_Diaper_Order_Laxative"));
        // A named need to pee gets a diuretic, anything else the laxative. Wetting has no per-player switch, so
        // the diuretic only follows Diuretic.Enabled; the laxative follows the little's messing setting.
        DiaperOrderLaxative.Dose kind = DiaperOrderLaxative.doseFor(r.need());
        boolean diuretic = kind == DiaperOrderLaxative.Dose.DIURETIC;
        boolean effectOn = diuretic ? com.storynook.Event_Listeners.Diuretic.isEnabled(plugin)
                : Boolean.TRUE.equals(plugin.getGlobalConfig().get("Messing")) && st.getMessing();
        NannyManager mgr = plugin.getNannyManager();
        com.storynook.nanny.DisciplineDispatcher dd = mgr == null ? null : mgr.getDisciplineDispatcher();
        MoodTier tone = DiaperOrderLaxative.tone(data.getMoodTier(), data.getCustomTone());
        boolean naughty = DiaperOrderLaxative.extraNaughty(DisciplineDispatcher.bandOf(plugin, data, little.getUniqueId()));
        boolean trapped = dd != null && dd.holdingThem(data, little);
        int herCap = diuretic ? DiuWiring.herCapUnits(plugin) : LaxWiring.herCapUnits(plugin);
        int stacked = diuretic ? st.getDurEffectDuration() : st.getLaxEffectDuration();
        DiaperOrderLaxative.Burst burst = DiaperOrderLaxative.burst(tone, cfgInt(plugin, "Nanny_Behavior_Diaper_Order_Burst_Max_Doses",
                DiaperOrderLaxative.DEFAULT_BURST_CEILING), naughty, trapped, stacked, herCap,
                com.storynook.PlayerStatsManagement.LaxMath.DOSE_ITEM);
        String blocker = burst.gapWaived()
                ? (diuretic ? DiuWiring.blocker(plugin, data, little, true) : LaxWiring.doseBlocker(plugin, data, little))
                : (diuretic ? DiuWiring.nextDoseBlocker(plugin, data, little) : LaxWiring.nextDoseBlocker(plugin, data, little));
        if (burst.gapWaived() && burst.doses() == 0 && blocker == null) blocker = "already at her limit";
        DiaperOrderLaxative.Verdict v = DiaperOrderLaxative.decide(tone, r.scolds(), switchOn,
                NannyPolicy.allows(data, diuretic ? Capability.FORCE_FEED_DIURETIC : Capability.FORCE_FEED_LAXATIVE), effectOn, blocker);
        log(plugin, data.getName() + " " + (diuretic ? "diuretic" : "laxative") + " for " + little.getName() + "'s held order: " + v.decision()
                + " (" + v.why() + (burst.gapWaived() ? "; extra naughty and trapped, up to " + burst.doses() + " doses" : "") + ")");
        if (!v.dose()) return 0;
        NannyCareEngine care = mgr == null ? null : mgr.getCareEngine();
        int given = 0;
        for (int i = 0; care != null && i < Math.max(1, burst.doses()); i++) {
            if (!care.giveOrderDose(data, little, kind, burst.gapWaived())) break;
            given++;
        }
        if (given == 0) {
            log(plugin, data.getName() + " could not give the " + (diuretic ? "diuretic" : "laxative") + " after all");
            return 0;
        }
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("diaper_order_dosed", com.storynook.debug.TestNames.of(little),
                    "nanny", data.getName(), "need", r.need().name(), "scold", String.valueOf(r.scolds()),
                    "dose", kind.name(), "doses", String.valueOf(given));
        }
        return given;
    }
}
