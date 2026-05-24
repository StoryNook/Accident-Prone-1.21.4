package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.furniture.toilet.ToiletEntry;
import com.storynook.furniture.toilet.ToiletRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class ToiletDestination implements CarryDestination {

    /** See {@link TableDestination} for the same init-order rationale. */
    private final Plugin plugin;
    /** Test seam — production wires `wardId -> plugin.isOnToilet(wardId)`. */
    private final Predicate<UUID> isWardOnToilet;

    public ToiletDestination(Plugin plugin, Predicate<UUID> isWardOnToilet) {
        this.plugin = plugin;
        this.isWardOnToilet = (isWardOnToilet != null) ? isWardOnToilet : (id -> false);
    }

    private ToiletRegistry registry() {
        return plugin != null ? plugin.getToiletRegistry() : null;
    }

    @Override public String id() { return "toilet"; }
    @Override public Capability requiredCapability() { return Capability.BASIC_CARE; }

    @Override public double arrivalDistSqStrict()  { return 2.25; }  // 1.5 blocks
    @Override public double arrivalDistSqSettled() { return 6.25; }  // 2.5 blocks

    @Override
    public int priority(PlayerStats stats, NannyData data, Player ward) {
        if (stats == null || data == null || ward == null || plugin == null) return -1;
        // Already on a toilet — nothing to escort.
        if (isWardOnToilet.test(ward.getUniqueId())) return -1;
        // Leggings that would block the seat are NOT a refusal anymore —
        // PantsStashService removes them in deposit(), the carry proceeds,
        // and they're put back on the rise step. See spec
        // docs/superpowers/specs/2026-05-19-nanny-pants-management-design.md.
        // Mercy-break branch: ward in active diaper-punishment can earn a
        // short escort if behavior has improved enough. The actual mercy-flag
        // marking happens in deposit(); priority just decides whether to offer.
        // Uses the pre-existing PlayerStats.diaperPunishmentScoreAtStart field
        // (populated by DiaperPunishment.start at the moment punishment began).
        boolean mercyGranted = false;
        if (stats.isDiaperPunishment()) {
            int score    = data.getBehaviorScore().getOrDefault(ward.getUniqueId(), 0);
            int delta    = score - stats.getDiaperPunishmentScoreAtStart();
            int pStreak  = data.getBehaviorStreak().getOrDefault(ward.getUniqueId(), 0);
            int mercyD   = configInt("Nanny_Punishment_Mercy_Score_Delta", 10);
            int mercyS   = configInt("Nanny_Punishment_Mercy_Streak_Threshold", 3);
            if (delta < mercyD && pStreak < mercyS) return -1;   // not earned yet
            // Eligible. The urge check below MUST bypass the punishment block —
            // otherwise needsToiletRelief returns false (ward is blocked) and
            // the escort never starts. mercyBreakActive (set in deposit) is too
            // late; mercyGranted carries the bypass into the urge check here.
            mercyGranted = true;
        }
        // Defer to table carry when the ward's diaper is already past the change
        // threshold — there's no value in escorting them to a toilet while
        // they're still wearing a soiled diaper that needs cleaning anyway.
        // TableDestination (95) wins over Toilet (100) only via this deferral;
        // without it, dirty+warned wards would queue for the toilet and never
        // get carried to the changing table.
        int thresh = data.getChangeThreshold();
        if (stats.getDiaperWetness() > thresh || stats.getDiaperFullness() > thresh) return -1;
        boolean playerOptIn = stats.getPottyHelp();
        boolean nannyEnable = data.isPottyEscort();
        int streak = plugin.getPottyAccidentStreak(ward.getUniqueId());
        // Mercy is its own qualification (behavior delta/streak, checked above).
        // Don't ALSO require the potty-accident streak — pass threshold 0 so
        // PottyHelpPolicy's streak gate is satisfied for a granted mercy break.
        int threshold = mercyGranted ? 0 : configInt("Nanny_Potty_Help_After_Accidents", 3);
        boolean bladderUrge = com.storynook.Event_Listeners.Toilet.needsToiletRelief(plugin, ward, stats, true, mercyGranted);
        boolean bowelUrge   = com.storynook.Event_Listeners.Toilet.needsToiletRelief(plugin, ward, stats, false, mercyGranted);
        return com.storynook.nanny.PottyHelpPolicy.escortPriority(playerOptIn, nannyEnable, streak, threshold,
                bladderUrge, bowelUrge, stats.getBladder(), stats.getBowels());
    }

    private int configInt(String key, int def) {
        if (plugin == null) return def;
        Object v = plugin.getGlobalConfig().getOrDefault(key, def);
        return (v instanceof Number) ? ((Number) v).intValue() : def;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID wardId) {
        ToiletRegistry r = registry();
        if (r == null || origin == null || origin.getWorld() == null) return null;
        ToiletEntry e = r.findNearestAvailable(origin, radius);
        // Self-correcting cache: a cached entry whose live block is no longer
        // an empty CAULDRON-with-trapdoor (player filled it with water,
        // broke the trapdoor, etc.) is no longer a toilet — drop it and retry.
        if (e != null && !isLiveToilet(e)) {
            r.unregister(e);
            e = r.findNearestAvailable(origin, radius);
        }
        if (e == null) {
            int cap = (plugin != null) ? configInt("Nanny_Potty_Toilet_Scan_Radius", 12) : 12;
            int scanRadius = Math.min(Math.min(radius, cap), 16);
            scanRegion(r, origin, scanRadius);
            e = r.findNearestAvailable(origin, radius);
        }
        if (e == null) {
            if (plugin != null) plugin.getLogger().fine(
                "[carry] no toilet within " + radius + " of ward " + wardId);
            return null;
        }
        World w = Bukkit.getWorld(e.worldName());
        if (w == null) return null;
        return new Target(e.toLocation(w), e);
    }

    /**
     * Re-validate a cached entry: returns true iff its block coordinates still
     * resolve to an empty CAULDRON with an IRON_TRAPDOOR on top, in a loaded
     * chunk. Used to evict stale entries from {@link ToiletRegistry} when a
     * player fills the cauldron with water or breaks the trapdoor between scans.
     */
    private static boolean isLiveToilet(ToiletEntry e) {
        if (e == null) return false;
        World w = Bukkit.getWorld(e.worldName());
        if (w == null) return false;
        if (!w.isChunkLoaded(e.x() >> 4, e.z() >> 4)) return false;
        if (w.getBlockAt(e.x(), e.y(), e.z()).getType() != Material.CAULDRON) return false;
        return w.getBlockAt(e.x(), e.y() + 1, e.z()).getType() == Material.IRON_TRAPDOOR;
    }

    /**
     * Bounded block scan: register every empty-cauldron-with-iron-trapdoor-above
     * within {@code radius} blocks of {@code origin}, in a vertical band of
     * origin.y +/- 4. Loaded chunks only — never forces a chunk load.
     *
     * <p>CAULDRON only: a water-filled cauldron is NOT a toilet (the player-side
     * sit handler matches Material.CAULDRON exclusively).
     *
     * @return number of toilets newly registered this scan (for tests/diagnostics)
     */
    public static int scanRegion(ToiletRegistry registry, Location origin, int radius) {
        if (registry == null || origin == null || origin.getWorld() == null) return 0;
        World w = origin.getWorld();
        int ox = origin.getBlockX(), oy = origin.getBlockY(), oz = origin.getBlockZ();
        int r = Math.min(radius, 16);
        int yLo = oy - 4, yHi = oy + 4;
        int found = 0;
        for (int x = ox - r; x <= ox + r; x++) {
            for (int z = oz - r; z <= oz + r; z++) {
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = yLo; y <= yHi; y++) {
                    if (w.getBlockAt(x, y, z).getType() != Material.CAULDRON) continue;
                    if (w.getBlockAt(x, y + 1, z).getType() != Material.IRON_TRAPDOOR) continue;
                    ToiletEntry e = new ToiletEntry(w.getName(), x, y, z);
                    if (!registry.isOccupied(e)) {
                        int before = registry.size();
                        registry.register(e);
                        if (registry.size() > before) found++;
                    }
                }
            }
        }
        return found;
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player ward, Target target) {
        ToiletRegistry r = registry();
        if (target == null) return false;
        ToiletEntry e = (ToiletEntry) target.opaqueId();
        if (r != null && r.isOccupied(e)) return false;
        World w = Bukkit.getWorld(e.worldName());
        if (w == null) return false;
        org.bukkit.block.Block cauldron = w.getBlockAt(e.x(), e.y(), e.z());

        if (plugin == null) {
            // No Plugin context — fall back to the bare seat path (test/dev).
            return com.storynook.Event_Listeners.Toilet.seatWardForCarry(plugin, ward, cauldron);
        }

        // Determine stash reason BEFORE seating.
        com.storynook.nanny.pantsstash.StashedPants.Reason reason = null;
        com.storynook.PlayerStatsManagement.PlayerStats stats =
                plugin.getPlayerStats(ward.getUniqueId());
        if (com.storynook.Event_Listeners.Toilet.leggingsBlockToilet(ward)) {
            reason = com.storynook.nanny.pantsstash.StashedPants.Reason.PANTS_BLOCK;
        }
        if (stats != null && stats.isDiaperPunishment()) {
            reason = com.storynook.nanny.pantsstash.StashedPants.Reason.MERCY_BREAK;
        }

        // Stash + mark mercy active if needed.
        if (reason != null) {
            com.storynook.nanny.pantsstash.PantsStashService svc = plugin.getPantsStashService();
            if (svc != null) svc.stash(ward, nanny.getData(), reason);
            if (reason == com.storynook.nanny.pantsstash.StashedPants.Reason.MERCY_BREAK) {
                plugin.markMercyBreak(ward.getUniqueId(), 30_000L);
            }
        }

        // Now seat them on the toilet.
        boolean seated = com.storynook.Event_Listeners.Toilet.seatWardForCarry(plugin, ward, cauldron);
        if (!seated) {
            // Roll back the stash + mercy mark since the seat failed.
            if (reason != null) {
                com.storynook.nanny.pantsstash.PantsStashService svc = plugin.getPantsStashService();
                if (svc != null) {
                    if (reason == com.storynook.nanny.pantsstash.StashedPants.Reason.MERCY_BREAK) {
                        svc.restorePlain(ward);
                    } else {
                        svc.restore(ward, plugin);
                    }
                }
                plugin.clearMercyBreak(ward.getUniqueId());
            }
            return false;
        }

        // Schedule the rise: short delay → force dismount → restore.
        if (reason != null) {
            int delayTicks = ((Number) plugin.getGlobalConfig().getOrDefault(
                    "Nanny_Carry_Toilet_Sit_Duration_Ticks", 40)).intValue();
            final com.storynook.nanny.pantsstash.StashedPants.Reason finalReason = reason;
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!ward.isOnline()) {
                    plugin.clearMercyBreak(ward.getUniqueId());
                    com.storynook.nanny.pantsstash.PantsStashService svc = plugin.getPantsStashService();
                    if (svc != null) svc.clearWithoutRestore(ward.getUniqueId());
                    return;
                }
                if (ward.isInsideVehicle()) ward.leaveVehicle();
                com.storynook.nanny.pantsstash.PantsStashService svc = plugin.getPantsStashService();
                if (svc != null) {
                    if (finalReason == com.storynook.nanny.pantsstash.StashedPants.Reason.MERCY_BREAK) {
                        svc.restorePlain(ward);
                    } else {
                        svc.restore(ward, plugin);
                    }
                }
                plugin.clearMercyBreak(ward.getUniqueId());
            }, delayTicks);
        }

        // Channel (a): non-punishment binding diaper — behavior-gated coin-flip
        // removal at the same rise step. Mutually exclusive with PANTS_BLOCK /
        // MERCY_BREAK (a binding diaper can't also be plain pants or a punishment).
        if (reason == null
                && com.storynook.nanny.pantsstash.PantsStashService.isNonPunishmentBindingDiaper(ward, plugin)) {
            int delayTicks = ((Number) plugin.getGlobalConfig().getOrDefault(
                    "Nanny_Carry_Toilet_Sit_Duration_Ticks", 40)).intValue();
            final com.storynook.nanny.NannyData nannyData = nanny.getData();
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!ward.isOnline()) return;
                if (ward.isInsideVehicle()) ward.leaveVehicle();
                // Re-check at fire time — state may have changed during the sit.
                if (!com.storynook.nanny.pantsstash.PantsStashService
                        .isNonPunishmentBindingDiaper(ward, plugin)) return;
                int chance = ((Number) plugin.getGlobalConfig().getOrDefault(
                        "Nanny_Punishment_Coin_Flip_Chance", 33)).intValue();
                long cdSec = ((Number) plugin.getGlobalConfig().getOrDefault(
                        "Nanny_Punishment_Coin_Flip_Cooldown_Seconds", 1800)).longValue();
                boolean onCd = plugin.isUnbindOnCooldown(ward.getUniqueId(), cdSec * 1000L);
                int score = nannyData.getBehaviorScore().getOrDefault(ward.getUniqueId(), 0);
                boolean free = com.storynook.nanny.pantsstash.BindingRemovalPolicy.shouldFree(
                        score, 0, chance, onCd,
                        () -> java.util.concurrent.ThreadLocalRandom.current().nextInt(100));
                plugin.recordUnbindRoll(ward.getUniqueId());   // stamp on every roll
                if (free) {
                    com.storynook.nanny.pantsstash.PantsStashService svc = plugin.getPantsStashService();
                    if (svc != null) svc.freeFromBinding(ward, nannyData, plugin, /*announce*/ true);
                }
                // fail → leave the diaper on, no line (quiet spontaneous miss)
            }, delayTicks);
        }

        return true;
    }
}
