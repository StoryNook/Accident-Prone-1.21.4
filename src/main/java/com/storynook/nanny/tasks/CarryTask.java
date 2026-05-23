package com.storynook.nanny.tasks;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyManager;
import com.storynook.nanny.NannyPolicy;
import com.storynook.nanny.tasks.carry.ActiveCarry;
import com.storynook.nanny.tasks.carry.CarryDestination;
import com.storynook.nanny.tasks.carry.CarryPhase;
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
 * successful addPassenger, calls {@code recordCarry} so the existing
 * dismount listener fires {@code ActionId.CARRY_DROP} when the ward leaves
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

    /** Per-(ward, destination) retry-not-before millis. */
    private final Map<String, Long> cooldownUntil = new ConcurrentHashMap<>();

    public CarryTask(Plugin plugin, List<CarryDestination> destinations) {
        this.plugin = plugin;
        this.destinations = destinations;
    }

    @Override public String id() { return "carry"; }

    /** Test helper. Null when no carry is active for this Nanny. */
    public ActiveCarry activeFor(UUID nannyUUID) { return activeByNanny.get(nannyUUID); }

    private static String cooldownKey(UUID wardId, String destId) {
        return wardId + ":" + destId;
    }

    private boolean isOnCooldown(UUID wardId, String destId) {
        Long until = cooldownUntil.get(cooldownKey(wardId, destId));
        return until != null && until > System.currentTimeMillis();
    }

    private void putCooldown(UUID wardId, String destId, long seconds) {
        cooldownUntil.put(cooldownKey(wardId, destId),
                System.currentTimeMillis() + seconds * 1000L);
    }

    private int configInt(String key, int defaultValue) {
        if (plugin == null) return defaultValue;
        Object v = plugin.getGlobalConfig().getOrDefault(key, defaultValue);
        return (v instanceof Number) ? ((Number) v).intValue() : defaultValue;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player ward) {
        if (plugin != null && Boolean.FALSE.equals(
                plugin.getGlobalConfig().getOrDefault("Nanny_Carry_enabled", true))) {
            return null;
        }
        if (ward == null || data == null) return null;

        // Active carry holds the latch at high priority
        ActiveCarry active = activeByNanny.get(data.getNannyUUID());
        if (active != null && active.wardUUID.equals(ward.getUniqueId())) {
            return new Candidate(115, ward, ward.getLocation(), "carry:" + active.destination.id());
        }

        PlayerStats stats = (plugin != null) ? plugin.getPlayerStats(ward.getUniqueId()) : null;
        if (stats == null) return null;

        CarryDestination chosen = pickDestinationFor(stats, data, ward);
        if (chosen == null) return null;
        int p = chosen.priority(stats, data, ward);
        return new Candidate(p, ward, ward.getLocation(), "carry:" + chosen.id());
    }

    private CarryDestination pickDestinationFor(PlayerStats stats, NannyData data, Player ward) {
        int bestPriority = -1;
        CarryDestination best = null;
        for (CarryDestination d : destinations) {
            if (!NannyPolicy.allows(data, d.requiredCapability())) continue;
            if (isOnCooldown(ward.getUniqueId(), d.id())) continue;
            int p = d.priority(stats, data, ward);
            if (p > bestPriority) { bestPriority = p; best = d; }
        }
        return (bestPriority < 0) ? null : best;
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player ward) {
        UUID nannyId = data.getNannyUUID();
        if (ward == null || !ward.isOnline() || ward.isDead()) {
            cleanup(nannyId, ward, "ward_offline");
            return Result.DONE;
        }

        ActiveCarry active = activeByNanny.get(nannyId);

        // (1) No active carry yet — start in SEEKING_WARD
        if (active == null) {
            PlayerStats stats = (plugin != null) ? plugin.getPlayerStats(ward.getUniqueId()) : null;
            if (stats == null) return Result.FAIL_RETRY;
            CarryDestination chosen = pickDestinationFor(stats, data, ward);
            if (chosen == null) return Result.FAIL_GIVEUP;
            int radius = (data.getHomeRadius() > 0) ? data.getHomeRadius() : 50;
            CarryDestination.Target target = chosen.findNearest(
                    ward.getLocation(), radius, ward.getUniqueId());
            if (target == null) return Result.FAIL_GIVEUP;
            active = new ActiveCarry(ward.getUniqueId(), chosen, target,
                    System.currentTimeMillis());
            activeByNanny.put(nannyId, active);
            if (plugin != null) plugin.getLogger().info("[carry] " + ward.getName()
                    + " carry STARTED dest=" + chosen.id()
                    + " target=" + fmt(target.location()) + " (SEEKING_WARD)");
            return Result.CONTINUE;
        }

        // (2) Wall-clock safety cap
        int maxSec = configInt("Nanny_Carry_Max_carry_seconds", 60);
        if (System.currentTimeMillis() - active.startedAtMillis > maxSec * 1000L) {
            cleanup(nannyId, ward, "timeout");
            putCooldown(ward.getUniqueId(), active.destination.id(), 30);
            return Result.FAIL_GIVEUP;
        }

        switch (active.phase) {
            case SEEKING_WARD: {
                double wardDistSq = nanny.getLocation().distanceSquared(ward.getLocation());
                if (wardDistSq > 9.0) {
                    // Out of action range — arbiter handles navigation.
                    long nowSeek = System.currentTimeMillis();
                    int recheck = configInt("Nanny_Carry_Recheck_target_ticks", 20);
                    if (plugin != null && nowSeek - active.lastMountedLogMillis > recheck * 50L) {
                        plugin.getLogger().info(String.format(
                                "[carry] %s SEEKING_WARD distToWardSq=%.1f (arbiter navigating to ward)",
                                ward.getName(), wardDistSq));
                        active.lastMountedLogMillis = nowSeek;
                    }
                    return Result.CONTINUE;
                }
                boolean ok = mountWard(nanny, ward);
                if (!ok) return Result.FAIL_RETRY;
                active.phase = CarryPhase.MOUNTED;
                if (plugin != null) plugin.getLogger().info("[carry] " + ward.getName()
                        + " mounted, heading to " + active.destination.id()
                        + " at " + fmt(active.target.location()));
                return Result.CONTINUE;
            }
            case MOUNTED: {
                // Shift-dismount detection
                if (!isMounted(nanny, ward)) {
                    active.regrabCount++;
                    int limit = configInt("Nanny_Carry_Re_grab_limit", 3);
                    if (active.regrabCount >= limit) {
                        int cooldown = configInt("Nanny_Carry_Re_grab_cooldown_seconds", 300);
                        cleanup(nannyId, ward, "regrab_limit");
                        putCooldown(ward.getUniqueId(), active.destination.id(), cooldown);
                        return Result.FAIL_GIVEUP;
                    }
                    active.phase = CarryPhase.SEEKING_WARD;
                    return Result.CONTINUE;
                }
                // Periodic target availability re-check
                int recheckTicks = configInt("Nanny_Carry_Recheck_target_ticks", 20);
                long now = System.currentTimeMillis();
                if (now - active.lastTargetRecheckMillis > recheckTicks * 50L) {
                    int radius = (data.getHomeRadius() > 0) ? data.getHomeRadius() : 50;
                    CarryDestination.Target fresh = active.destination.findNearest(
                            ward.getLocation(), radius, ward.getUniqueId());
                    if (fresh == null) {
                        cleanup(nannyId, ward, "target_unavailable");
                        return Result.FAIL_GIVEUP;
                    }
                    active.target = fresh;
                    active.lastTargetRecheckMillis = now;
                }
                // Steer to the destination. The arbiter won't navigate while the
                // ward is mounted — its action target tracks ward.getLocation(),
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
                    plugin.getLogger().info(String.format(
                            "[carry] %s MOUNTED dest=%s distSq=%.1f navigating=%b strict=%.2f settled=%.2f",
                            ward.getName(), active.destination.id(), distSq, navigating, strict, settled));
                    active.lastMountedLogMillis = now;
                }
                if (arrived) {
                    if (nav != null) nav.cancelNavigation();
                    active.phase = CarryPhase.DEPOSITING;
                    if (plugin != null) plugin.getLogger().info("[carry] " + ward.getName()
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
                    if (isMounted(nanny, ward)) ward.leaveVehicle();
                } catch (Throwable ignored) {}
                boolean ok = active.destination.deposit(nanny, ward, active.target);
                if (plugin != null) plugin.getLogger().info("[carry] " + ward.getName()
                        + " deposit " + active.destination.id() + " -> " + ok);
                if (!ok) {
                    cleanup(nannyId, ward, "deposit_failed");
                    return Result.FAIL_GIVEUP;
                }
                logCarriedTo(data, ward, active.destination.id());
                speakCarriedTo(ward, active.destination.id());
                nanny.setLookClose(true);   // restore after carry
                activeByNanny.remove(nannyId);
                return Result.DONE;
            }
        }
        return Result.FAIL_RETRY;
    }

    private boolean mountWard(NannyEntity nanny, Player ward) {
        org.bukkit.entity.Entity ent = nanny.getNpcEntity();
        if (ent == null) return false;
        try {
            boolean added = ent.addPassenger(ward);
            if (added) {
                // Stop the Nanny craning up to stare at the head-mounted ward.
                nanny.setLookClose(false);
            }
            if (added && plugin != null && plugin.getCarryManager() != null) {
                plugin.getCarryManager().recordCarry(nanny.getData().getNannyUUID(),
                        ward.getUniqueId());
                if (plugin.getIntegrationsBus() != null) {
                    Player owner = Bukkit.getPlayer(nanny.getData().getOwnerUUID());
                    plugin.getIntegrationsBus().fire(owner,
                            com.storynook.Integrations.events.ActionId.CARRY_PICKUP,
                            ward, java.util.Map.of("source", "nanny"));
                }
            }
            return added;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isMounted(NannyEntity nanny, Player ward) {
        org.bukkit.entity.Entity ent = nanny.getNpcEntity();
        if (ent == null) return false;
        return ent.getPassengers().contains(ward);
    }

    /** Compact "world x,y,z" for diagnostic logs. */
    private static String fmt(org.bukkit.Location l) {
        if (l == null) return "null";
        return (l.getWorld() == null ? "?" : l.getWorld().getName())
                + " " + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ();
    }

    private void cleanup(UUID nannyId, Player ward, String reason) {
        ActiveCarry active = activeByNanny.remove(nannyId);
        if (active == null) return;
        if (plugin != null) plugin.getLogger().info("[carry] "
                + (ward != null ? ward.getName() : "?") + " aborted: " + reason
                + " (dest=" + active.destination.id() + ")");
        if (ward != null) {
            try { if (ward.isInsideVehicle()) ward.leaveVehicle(); } catch (Throwable ignored) {}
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
                        ward != null ? ward.getUniqueId() : null,
                        "reason=" + reason + " dest=" + active.destination.id());
            }
        }
    }

    private void logCarriedTo(NannyData data, Player ward, String destId) {
        NannyManager mgr = (plugin != null) ? plugin.getNannyManager() : null;
        if (mgr == null) return;
        NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
        if (log == null) return;
        NannyEventLog.NannyEventType type = switch (destId) {
            case "table"  -> NannyEventLog.NannyEventType.CARRIED_TO_TABLE;
            case "crib"   -> NannyEventLog.NannyEventType.CARRIED_TO_CRIB;
            case "toilet" -> NannyEventLog.NannyEventType.CARRIED_TO_TOILET;
            default       -> NannyEventLog.NannyEventType.CARRY_ABORTED;
        };
        log.log(type, ward.getUniqueId(), "");
    }

    /**
     * Speaks the Nanny's "carried to X" line on successful deposit. Routes
     * through the engine's speakPostAction (same path ChangeTask uses for
     * "changed_ward"), which honors mood-tier line sets in nanny_messages.yml.
     * The matching categories (carried_to_table / carried_to_crib /
     * carried_to_toilet) were added by the carry feature's config task.
     */
    private void speakCarriedTo(Player ward, String destId) {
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
        if (category != null) engine.speakPostAction(ward, category);
    }

    /** Test seam — bootstraps an ActiveCarry without going through Plugin/destination selection. */
    public void startCarryForTest(UUID nannyId, UUID wardId, CarryDestination dest, CarryDestination.Target target) {
        ActiveCarry ac = new ActiveCarry(wardId, dest, target, System.currentTimeMillis());
        activeByNanny.put(nannyId, ac);
    }
}
