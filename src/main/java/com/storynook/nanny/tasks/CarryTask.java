package com.storynook.nanny.tasks;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyManager;
import com.storynook.nanny.NannyPolicy;
import com.storynook.nanny.tasks.carry.ActiveCarry;
import com.storynook.nanny.tasks.carry.CarryComfort;
import com.storynook.nanny.tasks.carry.CarryDamageListener;
import com.storynook.nanny.tasks.carry.CarryDestination;
import com.storynook.nanny.tasks.carry.CarryPhase;
import com.storynook.nanny.tasks.carry.HipSeat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Single registered NannyTask that drives the carry-to-furniture state
 * machine. Polymorphic over destinations via {@link CarryDestination} — see
 * TableDestination, CribDestination, ToiletDestination.
 *
 * <p>Reuses {@link com.storynook.furniture.carry.CarryManager} — after a
 * successful pick-up (hip seat or head), calls {@code recordCarry} so the existing
 * dismount listener fires {@code ActionId.CARRY_DROP} when the little leaves
 * the carrier.
 *
 * <p>Per-Nanny state lives in {@link #activeByNanny}; in-memory only,
 * session-scoped. Cleared on success or on cleanup.
 */
public final class CarryTask implements NannyTask {

    private final Plugin plugin;
    private final List<CarryDestination> destinations;

    /** Per-Nanny carry state. */
    private final Map<UUID /* nannyUUID */, ActiveCarry> activeByNanny = new ConcurrentHashMap<>();

    /** Per-(little, destination) retry-not-before millis. */
    private final Map<String, Long> cooldownUntil = new ConcurrentHashMap<>();

    public CarryTask(Plugin plugin, List<CarryDestination> destinations) {
        this.plugin = plugin;
        this.destinations = destinations;
    }

    @Override public String id() { return "carry"; }

    /** Test helper. Null when no carry is active for this Nanny. */
    public ActiveCarry activeFor(UUID nannyUUID) { return activeByNanny.get(nannyUUID); }

    private static String cooldownKey(UUID littleId, String destId) {
        return littleId + ":" + destId;
    }

    private boolean isOnCooldown(UUID littleId, String destId) {
        Long until = cooldownUntil.get(cooldownKey(littleId, destId));
        return until != null && until > System.currentTimeMillis();
    }

    private void putCooldown(UUID littleId, String destId, long seconds) {
        cooldownUntil.put(cooldownKey(littleId, destId),
                System.currentTimeMillis() + seconds * 1000L);
    }

    private int configInt(String key, int defaultValue) {
        if (plugin == null) return defaultValue;
        Object v = plugin.getGlobalConfig().getOrDefault(key, defaultValue);
        return (v instanceof Number) ? ((Number) v).intValue() : defaultValue;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        // Says once, in the log, why a little is not being put to bed (only at night or when asked).
        if (little != null && data != null) diagnoseBedtime(data, little);
        if (plugin != null && Boolean.FALSE.equals(
                plugin.getGlobalConfig().getOrDefault("Nanny_Carry_enabled", true))) {
            return null;
        }
        if (little == null || data == null) return null;

        // Active carry holds the latch at high priority
        ActiveCarry active = activeByNanny.get(data.getNannyUUID());
        if (active != null && active.littleUUID.equals(little.getUniqueId())) {
            return new Candidate(115, little, little.getLocation(), "carry:" + active.destination.id());
        }

        PlayerStats stats = (plugin != null) ? plugin.getPlayerStats(little.getUniqueId()) : null;
        if (stats == null) return null;

        // A little stuck on a hyper mess cannot be picked up; she changes them where they sit.
        if (plugin.getHypermessManager() != null && plugin.getHypermessManager().isStuck(little)) return null;

        CarryDestination chosen = pickDestinationFor(stats, data, little);
        if (chosen == null) return null;
        if (inHighchair(little)) return null;
        int p = chosen.priority(stats, data, little);
        return new Candidate(p, little, little.getLocation(), "carry:" + chosen.id());
    }

    /** The last reason logged for each (Nanny, little), so a reason is logged once and again only when it changes. */
    private final Map<String, String> lastBedtimeWhy = new ConcurrentHashMap<>();

    /**
     * "[carry]" log line for bedtime: which condition keeps her from taking the little to a crib.
     * Cheap when it is day and nobody asked for bed; never logs the same reason twice in a row.
     */
    private void diagnoseBedtime(NannyData data, Player little) {
        if (plugin == null) return;
        com.storynook.nanny.tasks.carry.CribDestination crib = null;
        for (CarryDestination d : destinations) {
            if (d instanceof com.storynook.nanny.tasks.carry.CribDestination cd) crib = cd;
        }
        if (crib == null) return;
        UUID id = little.getUniqueId();
        String key = data.getNannyUUID() + ":" + id;
        ActiveCarry active = activeByNanny.get(data.getNannyUUID());
        String why = null;
        if (active == null || !active.littleUUID.equals(id)) {
            boolean stuck = plugin.getHypermessManager() != null && plugin.getHypermessManager().isStuck(little);
            why = crib.diagnose(data, plugin.getPlayerStats(id), little,
                    NannyPolicy.allows(data, crib.requiredCapability()),
                    isOnCooldown(id, crib.id()), inHighchair(little), stuck);
        }
        if (why == null) {
            lastBedtimeWhy.remove(key);
            return;
        }
        if (!why.equals(lastBedtimeWhy.put(key, why))) {
            plugin.getLogger().info("[carry] " + little.getName() + " not put to bed: " + why);
        }
    }

    /** Seated in a high chair: they are fed and changed where they sit, not carried off. */
    private boolean inHighchair(Player little) {
        return plugin != null && plugin.getHighchairRegistry() != null
                && plugin.getHighchairRegistry().highchairIdForLittle(little.getUniqueId()) != null;
    }

    private CarryDestination pickDestinationFor(PlayerStats stats, NannyData data, Player little) {
        int bestPriority = -1;
        CarryDestination best = null;
        for (CarryDestination d : destinations) {
            if (!NannyPolicy.allows(data, d.requiredCapability())) continue;
            if (isOnCooldown(little.getUniqueId(), d.id())) continue;
            int p = d.priority(stats, data, little);
            if (p > bestPriority) { bestPriority = p; best = d; }
        }
        return (bestPriority < 0) ? null : best;
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        UUID nannyId = data.getNannyUUID();
        if (little == null || !little.isOnline() || little.isDead()) {
            cleanup(nannyId, little, "ward_offline");
            return Result.DONE;
        }

        ActiveCarry active = activeByNanny.get(nannyId);

        // (1) No active carry yet — start in SEEKING_WARD
        if (active == null) {
            PlayerStats stats = (plugin != null) ? plugin.getPlayerStats(little.getUniqueId()) : null;
            if (stats == null) return Result.FAIL_RETRY;
            CarryDestination chosen = pickDestinationFor(stats, data, little);
            if (chosen == null) return Result.FAIL_GIVEUP;
            if (inHighchair(little)) return Result.FAIL_GIVEUP;
            int radius = (data.getHomeReach() > 0) ? data.getHomeReach() : 50;
            CarryDestination.Target target = chosen.findNearest(
                    little.getLocation(), radius, little.getUniqueId(), data, little);
            if (target == null) return Result.FAIL_GIVEUP;
            active = new ActiveCarry(little.getUniqueId(), chosen, target,
                    System.currentTimeMillis());
            activeByNanny.put(nannyId, active);
            if (plugin != null) plugin.getLogger().fine("[carry] " + little.getName()
                    + " carry STARTED dest=" + chosen.id()
                    + " target=" + fmt(target.location()) + " (SEEKING_WARD)");
            return Result.CONTINUE;
        }

        // (2) Wall-clock safety cap
        int maxSec = configInt("Nanny_Carry_Max_carry_seconds", 60);
        if (System.currentTimeMillis() - active.startedAtMillis > maxSec * 1000L) {
            cleanup(nannyId, little, "timeout");
            putCooldown(little.getUniqueId(), active.destination.id(), 30);
            return Result.FAIL_GIVEUP;
        }

        switch (active.phase) {
            case SEEKING_WARD: {
                double littleDistSq = nanny.getLocation().distanceSquared(little.getLocation());
                if (littleDistSq > 9.0) {
                    // Out of action range — arbiter handles navigation.
                    long nowSeek = System.currentTimeMillis();
                    int recheck = configInt("Nanny_Carry_Recheck_target_ticks", 20);
                    if (plugin != null && nowSeek - active.lastMountedLogMillis > recheck * 50L) {
                        plugin.getLogger().fine(String.format(
                                "[carry] %s SEEKING_WARD distToLittleSq=%.1f (arbiter navigating to little)",
                                little.getName(), littleDistSq));
                        active.lastMountedLogMillis = nowSeek;
                    }
                    return Result.CONTINUE;
                }
                boolean ok = mountLittle(nanny, little);
                if (!ok) return Result.FAIL_RETRY;
                active.phase = CarryPhase.MOUNTED;
                if (plugin != null) plugin.getLogger().fine("[carry] " + little.getName()
                        + " mounted, heading to " + active.destination.id()
                        + " at " + fmt(active.target.location()));
                return Result.CONTINUE;
            }
            case MOUNTED: {
                // Shift-dismount detection
                if (!isMounted(nanny, little)) {
                    active.regrabCount++;
                    int limit = configInt("Nanny_Carry_Re_grab_limit", 3);
                    if (active.regrabCount >= limit) {
                        int cooldown = configInt("Nanny_Carry_Re_grab_cooldown_seconds", 300);
                        cleanup(nannyId, little, "regrab_limit");
                        putCooldown(little.getUniqueId(), active.destination.id(), cooldown);
                        return Result.FAIL_GIVEUP;
                    }
                    active.phase = CarryPhase.SEEKING_WARD;
                    return Result.CONTINUE;
                }
                // Keep the hip seat (if any) and the carry's damage cover alive while she holds them.
                HipSeat.touchFor(little.getUniqueId());
                CarryDamageListener.shield().carried(little.getUniqueId(), System.currentTimeMillis());
                // Head stuck in a block (doorway, stairs): one cell check per tick, no scanning.
                // After about 1.5 s she tries her route again once, then sets the little down.
                long nowHead = System.currentTimeMillis();
                active.headBlockedSince = CarryComfort.blockedSince(
                        active.headBlockedSince, headBlocked(little), nowHead);
                switch (CarryComfort.decide(active.headBlockedSince, nowHead, active.repaths)) {
                    case REPATH: {
                        active.repaths++;
                        active.headBlockedSince = 0L;
                        com.storynook.nanny.NannyNavigator navStuck =
                                (plugin != null && plugin.getNannyManager() != null)
                                        ? plugin.getNannyManager().getNavigator(nannyId) : null;
                        if (navStuck != null) navStuck.cancelNavigation();   // the code below plans again
                        if (plugin != null) plugin.getLogger().fine("[carry] " + little.getName()
                                + " head in a block, trying the route again");
                        break;
                    }
                    case SET_DOWN:
                        cleanup(nannyId, little, "head_blocked");
                        putCooldown(little.getUniqueId(), active.destination.id(), 30);
                        return Result.FAIL_GIVEUP;
                    default:
                        break;
                }
                // Periodic target availability re-check
                int recheckTicks = configInt("Nanny_Carry_Recheck_target_ticks", 20);
                long now = System.currentTimeMillis();
                if (now - active.lastTargetRecheckMillis > recheckTicks * 50L) {
                    int radius = (data.getHomeReach() > 0) ? data.getHomeReach() : 50;
                    CarryDestination.Target fresh = active.destination.findNearest(
                            little.getLocation(), radius, little.getUniqueId(), data, little);
                    if (fresh == null) {
                        cleanup(nannyId, little, "target_unavailable");
                        return Result.FAIL_GIVEUP;
                    }
                    active.target = fresh;
                    active.lastTargetRecheckMillis = now;
                }
                // Steer to the destination. The arbiter won't navigate while the
                // little is mounted — its action target tracks little.getLocation(),
                // which equals the Nanny's own position once mounted, so it always
                // reads "in range" and calls act() instead of navigating. CarryTask
                // therefore owns navigation during MOUNTED.
                com.storynook.nanny.NannyNavigator nav =
                        (plugin != null && plugin.getNannyManager() != null)
                                ? plugin.getNannyManager().getNavigator(nannyId) : null;
                org.bukkit.Location dest = active.target.location();
                boolean sameWorld = dest != null && nanny.getLocation().getWorld() != null
                        && dest.getWorld() != null
                        && nanny.getLocation().getWorld().equals(dest.getWorld());
                double distSq = sameWorld
                        ? nanny.getLocation().distanceSquared(dest) : Double.MAX_VALUE;
                // Arrived: within 3 blocks, OR close-ish (5 blocks) and navigation
                // has settled. Furniture is a solid 2-block structure the Nanny
                // can't stand inside, so Citizens parks her adjacent — a tight
                // 2-block check would never fire. The settled-nav fallback covers
                // the case where she stops just outside the inner radius.
                double strict  = active.destination.arrivalDistSqStrict();
                double settled = active.destination.arrivalDistSqSettled();
                boolean navigating = nav != null && nav.isNavigating();
                boolean arrived = sameWorld && (distSq < strict
                        || (distSq < settled && nav != null && !navigating));
                // Throttled MOUNTED diagnostics — once per recheck interval so it
                // isn't per-tick spam. distSq is squared blocks.
                if (plugin != null && now - active.lastMountedLogMillis > recheckTicks * 50L) {
                    plugin.getLogger().fine(String.format(
                            "[carry] %s MOUNTED dest=%s distSq=%.1f navigating=%b strict=%.2f settled=%.2f",
                            little.getName(), active.destination.id(), distSq, navigating, strict, settled));
                    active.lastMountedLogMillis = now;
                }
                if (arrived) {
                    if (nav != null) nav.cancelNavigation();
                    active.phase = CarryPhase.DEPOSITING;
                    if (plugin != null) plugin.getLogger().fine("[carry] " + little.getName()
                            + " arrived (distSq=" + String.format("%.1f", distSq) + "), depositing at "
                            + active.destination.id());
                    return Result.CONTINUE;
                }
                if (nav != null && dest != null
                        && !nav.isNavigatingToward(dest, 2.0)) {
                    nav.navigateTo(dest);
                }
                return Result.CONTINUE;
            }
            case DEPOSITING: {
                try {
                    if (isMounted(nanny, little)) little.leaveVehicle();
                } catch (Throwable ignored) {}
                HipSeat.removeFor(little.getUniqueId());
                CarryDamageListener.shield().released(little.getUniqueId(), System.currentTimeMillis());
                boolean ok = active.destination.deposit(nanny, little, active.target);
                if (plugin != null) plugin.getLogger().fine("[carry] " + little.getName()
                        + " deposit " + active.destination.id() + " -> " + ok);
                if (!ok) {
                    cleanup(nannyId, little, "deposit_failed");
                    // Not straight back to the same place: that was a loop of picking the little up.
                    putCooldown(little.getUniqueId(), active.destination.id(), 120);
                    return Result.FAIL_GIVEUP;
                }
                logCarriedTo(data, little, active.destination.id());
                speakCarriedTo(little, active.destination.id());
                nanny.setLookClose(true);   // restore after carry
                activeByNanny.remove(nannyId);
                return Result.DONE;
            }
        }
        return Result.FAIL_RETRY;
    }

    /** Littles being carried by a Nanny: they hold it until they are set down (see HandleAccident). */
    private static final Map<UUID, Long> HOLD_UNTIL = new ConcurrentHashMap<>();
    private static final long HOLD_MS = 30_000L;

    /** True while a Nanny is carrying this player (and for at most half a minute after the pick-up). */
    public static boolean holding(Player player) {
        if (player == null) return false;
        Long until = HOLD_UNTIL.get(player.getUniqueId());
        if (until == null) return false;
        if (System.currentTimeMillis() > until || !player.isInsideVehicle()) {
            HOLD_UNTIL.remove(player.getUniqueId());
            return false;
        }
        return true;
    }

    /** A trigger word beats the hold: the accident it causes happens even in her arms. */
    public static void releaseHold(Player player) {
        if (player != null) HOLD_UNTIL.remove(player.getUniqueId());
    }

    private boolean mountLittle(NannyEntity nanny, Player little) {
        org.bukkit.entity.Entity ent = nanny.getNpcEntity();
        if (ent == null) return false;
        try {
            // Picked up out of bed: the little is awake now (a sleeping player cannot ride anyway).
            if (little.isSleeping()) little.wakeup(false);
            // At her hip on a helper seat when the server can do that; otherwise (or if it is
            // switched off) on her head, the old way.
            boolean added = false;
            if (hipCarryOn()) {
                added = HipSeat.mount(plugin, ent, little, scaleOf(little)) != null;
            }
            if (!added) added = ent.addPassenger(little);
            if (added) {
                // Stop the Nanny craning up to stare at the head-mounted little.
                nanny.setLookClose(false);
                HOLD_UNTIL.put(little.getUniqueId(), System.currentTimeMillis() + HOLD_MS);
                // The carry itself must not hurt them (head in a doorway, the bump when set down).
                CarryDamageListener.shield().carried(little.getUniqueId(), System.currentTimeMillis());
            }
            if (added && plugin != null && plugin.getCarryManager() != null) {
                plugin.getCarryManager().recordCarry(nanny.getData().getNannyUUID(),
                        little.getUniqueId());
                if (plugin.getIntegrationsBus() != null) {
                    Player owner = Bukkit.getPlayer(nanny.getData().getOwnerUUID());
                    plugin.getIntegrationsBus().fire(owner,
                            com.storynook.Integrations.events.ActionId.CARRY_PICKUP,
                            little, java.util.Map.of("source", "nanny"));
                }
            }
            return added;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Config Nanny.Carry.Hip_Carry (default on); off in tests that have no plugin. */
    private boolean hipCarryOn() {
        return plugin != null && !Boolean.FALSE.equals(
                plugin.getGlobalConfig().getOrDefault("Nanny_Carry_Hip_Carry", true));
    }

    /** The little's size (1.0 is normal); 0.75 when it cannot be read. */
    private static double scaleOf(Player little) {
        try {
            org.bukkit.attribute.AttributeInstance a = little.getAttribute(org.bukkit.attribute.Attribute.SCALE);
            if (a != null) return a.getValue();
        } catch (Throwable ignored) {
            // fall through
        }
        return 0.75;
    }

    /** True when the cell at the little's eyes is a block that suffocates (one cell, no scan). */
    private static boolean headBlocked(Player little) {
        try {
            return little.getEyeLocation().getBlock().getType().isOccluding();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean isMounted(NannyEntity nanny, Player little) {
        org.bukkit.entity.Entity ent = nanny.getNpcEntity();
        if (ent == null) return false;
        // On her head, or on her hip seat: the same answer for every check in the carry.
        return HipSeat.isCarriedBy(ent, little);
    }

    /** Compact "world x,y,z" for diagnostic logs. */
    private static String fmt(org.bukkit.Location l) {
        if (l == null) return "null";
        return (l.getWorld() == null ? "?" : l.getWorld().getName())
                + " " + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ();
    }

    private void cleanup(UUID nannyId, Player little, String reason) {
        ActiveCarry active = activeByNanny.remove(nannyId);
        if (active == null) return;
        // She stopped watching faces while a little rode on her head; without this she was left
        // staring up at the sky after a carry that did not finish.
        try {
            NannyEntity carrier = plugin == null || plugin.getNannyManager() == null ? null
                    : plugin.getNannyManager().getActiveNannies().get(nannyId);
            if (carrier != null) carrier.setLookClose(true);
        } catch (RuntimeException e) {
            // her gaze is not worth an error
        }
        if (plugin != null) plugin.getLogger().fine("[carry] "
                + (little != null ? little.getName() : "?") + " aborted: " + reason
                + " (dest=" + active.destination.id() + ")");
        if (little != null) {
            try { if (little.isInsideVehicle()) little.leaveVehicle(); } catch (Throwable ignored) {}
            HipSeat.removeFor(little.getUniqueId());
            CarryDamageListener.shield().released(little.getUniqueId(), System.currentTimeMillis());
        }
        if (plugin != null && plugin.getCarryManager() != null) {
            plugin.getCarryManager().clearCarry(nannyId);
        }
        NannyManager mgr = (plugin != null) ? plugin.getNannyManager() : null;
        if (mgr != null) {
            // Restore LookClose disabled at mount time.
            NannyEntity ent = mgr.getActiveNannies().get(nannyId);
            if (ent != null) ent.setLookClose(true);
            NannyEventLog log = mgr.getEventLog(nannyId);
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.CARRY_ABORTED,
                        little != null ? little.getUniqueId() : null,
                        "reason=" + reason + " dest=" + active.destination.id());
            }
        }
    }

    private void logCarriedTo(NannyData data, Player little, String destId) {
        NannyManager mgr = (plugin != null) ? plugin.getNannyManager() : null;
        if (mgr == null) return;
        NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
        if (log == null) return;
        if ("trap".equals(destId) || "highchair".equals(destId)) return;   // no event type of their own
        NannyEventLog.NannyEventType type = switch (destId) {
            case "table"  -> NannyEventLog.NannyEventType.CARRIED_TO_TABLE;
            case "crib"   -> NannyEventLog.NannyEventType.CARRIED_TO_CRIB;
            case "toilet" -> NannyEventLog.NannyEventType.CARRIED_TO_TOILET;
            default       -> NannyEventLog.NannyEventType.CARRY_ABORTED;
        };
        log.log(type, little.getUniqueId(), "");
    }

    /**
     * Speaks the Nanny's "carried to X" line on successful deposit. Routes
     * through the engine's speakPostAction (same path ChangeTask uses for
     * "changed_ward"), which honors mood-tier line sets in nanny_messages.yml.
     * The matching categories (carried_to_table / carried_to_crib /
     * carried_to_toilet) were added by the carry feature's config task.
     */
    private void speakCarriedTo(Player little, String destId) {
        com.storynook.nanny.NannyManager mgr = (plugin != null) ? plugin.getNannyManager() : null;
        if (mgr == null) return;
        com.storynook.nanny.NannyCareEngine engine = mgr.getCareEngine();
        if (engine == null) return;
        String category = switch (destId) {
            case "table"  -> "carried_to_table";
            case "crib"   -> "carried_to_crib";
            case "toilet" -> "carried_to_toilet";
            default       -> null;
        };
        // The crib has its own written line (bedtime / nap time, or the punishment nap line when it
        // was ordered): the AI "carried_to_crib" reaction on top made her speak twice for one moment.
        if ("carried_to_crib".equals(category)) return;
        if (category != null) engine.speakPostAction(little, category);
    }

    /** Test seam — bootstraps an ActiveCarry without going through Plugin/destination selection. */
    public void startCarryForTest(UUID nannyId, UUID littleId, CarryDestination dest, CarryDestination.Target target) {
        ActiveCarry ac = new ActiveCarry(littleId, dest, target, System.currentTimeMillis());
        activeByNanny.put(nannyId, ac);
    }
}
