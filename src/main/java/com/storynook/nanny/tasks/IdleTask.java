package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.IdlePolicy;
import com.storynook.nanny.idle.IdlePlan;
import com.storynook.nanny.idle.IdlePlan.Activity;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Background task: what the Nanny does with herself at home when nothing else
 * needs her. Priority 5 — below every care task and every background job, so it
 * only wins when there is genuinely nothing else to do.
 *
 * <p>The target is a <em>place</em>, like {@link SupplyRunTask}:
 * {@link IdlePlan#next} (pure, code only, no AI) picks an {@link Activity},
 * the arbiter walks her there, and {@code act()} settles her in (lie down in
 * the bed, or face the spot) and starts a short pause. Activities that need no
 * walking (look around, glance at the little, a bare pause) are done straight
 * away. While she is walking to a spot {@code evaluate} keeps returning the
 * same candidate so the arbiter does not start walking her somewhere else.
 * Anything with a higher priority (care, jobs, requests from chat or the AI)
 * pre-empts all of this. Right after a diaper check she does not walk over to "check on" the
 * little or glance at them (see {@link IdlePlan.Snapshot#justChecked}): she just did.
 */
public final class IdleTask implements NannyTask {

    /** How long a walking allowance is before she re-decides. */
    private static final long WALK_ALLOWANCE_MS = 60_000L;
    /** A container she has not looked into for this long counts as stale. */
    private static final long STALE_AFTER_MS = 300_000L;
    /** Default pause between activities, seconds (config Nanny.Idle.Pause_Seconds_Min / _Max). */
    private static final int DEFAULT_PAUSE_MIN_SECONDS = 3;
    private static final int DEFAULT_PAUSE_MAX_SECONDS = 8;

    private final NannyCareEngine engine;
    private final Plugin plugin;

    /** What she decided to do, per Nanny, remembered for {@link #act}. */
    private final Map<UUID, Plan> plans = new ConcurrentHashMap<>();
    /** When she may decide again, per Nanny. */
    private final Map<UUID, Long> nextDecisionMs = new ConcurrentHashMap<>();
    /** Shared random source (main thread only). */
    private final Random rng = new Random();
    /** What each Nanny did last and when, for cooldowns and no-repeat. */
    private final Map<UUID, Memory> memories = new ConcurrentHashMap<>();

    /** The chosen behaviour and the place it was chosen for. */
    private record Plan(Activity activity, double x, double y, double z) {}

    /** Per-Nanny history of idle activities. */
    private static final class Memory {
        final Map<Activity, Long> doneAt = new java.util.EnumMap<>(Activity.class);
        Activity last;
    }

    public IdleTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "idle";
    }

    /** sqrt(6.25) — she must be standing at the bed / container / little. */
    @Override
    public double actionRangeBlocks() {
        return 2.5;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null || data == null || little == null) return null;
        if (data.isAwayFollowing()) return null;

        UUID id = data.getNannyUUID();
        if (id == null) return null;

        HomeScanner scanner = engine.getManager() == null ? null : engine.getManager().getHomeScanner();
        if (scanner == null) return null;
        HomeMap map = scanner.mapFor(id);
        if (map == null || !map.isScanned()) return null;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        World world = nannyLoc.getWorld();
        String homeWorld = data.getHomeWorld();
        if (homeWorld == null || !homeWorld.equals(world.getName())) return null;

        long now = System.currentTimeMillis();
        boolean night = IdlePolicy.isNight(world.getTime());
        boolean littlesSettled = littlesSettled(data, nannyLoc);

        if (nanny.isLyingDown()) {
            if (night && littlesSettled) return null;  // stay in bed, nothing to do
            nanny.wakeUp();
        }

        Plan plan = plans.get(id);
        Long until = nextDecisionMs.get(id);
        if (plan == null && until != null && now < until) {
            return null; // pausing where she is until it is time to choose again
        }
        if (plan != null && until != null && now < until) {
            // Pausing at the spot she chose: keep walking her there if she has
            // not arrived yet, otherwise there is nothing for the arbiter to do.
            Location target = new Location(world, plan.x(), plan.y(), plan.z());
            if (target == null) return null;
            // Keep offering the same spot until act() has run there: act() is what
            // ends the plan and starts the pause.
            return new Candidate(5, little, target, id());
        }

        double px = nannyLoc.getX();
        double py = nannyLoc.getY();
        double pz = nannyLoc.getZ();
        Memory mem = memories.computeIfAbsent(id, k -> new Memory());
        HomeMap.Pos bed = freeBed(map, world, px, py, pz);
        HomeMap.Pos stale = map.stalestStorage(px, py, pz, data.getHomeReach() * 2.0,
                now - STALE_AFTER_MS);
        double distanceToLittle = -1.0;
        Location littleLoc = little.getLocation();
        if (littleLoc != null && world.equals(littleLoc.getWorld())) {
            distanceToLittle = nannyLoc.distance(littleLoc);
        }
        boolean strict = data.getMoodTier() == NannyData.MoodTier.STRICT
                || data.getMoodTier() == NannyData.MoodTier.WARDEN;
        Map<Activity, Long> since = new java.util.EnumMap<>(Activity.class);
        for (Map.Entry<Activity, Long> e : mem.doneAt.entrySet()) since.put(e.getKey(), now - e.getValue());
        IdlePlan.Snapshot snap = new IdlePlan.Snapshot(data.isFollowMode(), night, littlesSettled,
                bed != null, stale != null, data.isTidyChests(), data.isHandWork(),
                map.count(HomeMap.Kind.STORAGE) > 0,
                map.count(HomeMap.Kind.FURNACE) + map.count(HomeMap.Kind.CRAFTING_TABLE) > 0,
                map.count(HomeMap.Kind.FARMLAND) > 0, map.count(HomeMap.Kind.DOOR) > 0,
                map.count(HomeMap.Kind.BED) > 0,
                distanceToLittle, little.isSleeping(), strict, since, mem.last,
                engine.getDiaperChecks() == null ? Long.MAX_VALUE : engine.getDiaperChecks().sinceAnyCheckMs(id));
        Activity activity = IdlePlan.next(snap, rng);

        Location target = null;
        switch (activity) {
            case SLEEP -> target = bed == null ? null : blockCentre(world, bed.x, bed.y, bed.z);
            case CHECK_STORAGE -> target = stale == null ? null : blockCentre(world, stale.x, stale.y, stale.z);
            case VISIT_STORAGE -> target = pickSpot(world, map.positions(HomeMap.Kind.STORAGE), 0);
            case VISIT_KITCHEN -> {
                List<HomeMap.Pos> kitchen = new ArrayList<>();
                addAll(kitchen, map.positions(HomeMap.Kind.FURNACE));
                addAll(kitchen, map.positions(HomeMap.Kind.CRAFTING_TABLE));
                target = pickSpot(world, kitchen, 0);
            }
            case VISIT_FARM -> target = pickSpot(world, map.positions(HomeMap.Kind.FARMLAND), 1);
            case VISIT_DOOR -> target = pickSpot(world, map.positions(HomeMap.Kind.DOOR), 0);
            case VISIT_BED -> target = pickSpot(world, map.positions(HomeMap.Kind.BED), 0);
            case CHECK_ON_LITTLE -> target = littleLoc;
            case LOOK_AROUND, GLANCE_AT_LITTLE, PAUSE -> { /* done on the spot below */ }
        }

        if (target == null && activity != Activity.LOOK_AROUND && activity != Activity.GLANCE_AT_LITTLE
                && activity != Activity.PAUSE) {
            // The spot turned out not to be usable (chunk not loaded, block gone): stand a moment instead.
            activity = Activity.PAUSE;
        }
        mem.last = activity;
        mem.doneAt.put(activity, now);
        log(little, activity, target, data.isFollowMode());

        if (target == null) {
            // On-the-spot activity: do it now, then pause before choosing again.
            if (activity == Activity.GLANCE_AT_LITTLE && littleLoc != null) {
                nanny.faceLocation(littleLoc);
            } else if (activity == Activity.LOOK_AROUND) {
                double angle = rng.nextDouble() * Math.PI * 2.0;
                nanny.faceLocation(nannyLoc.clone().add(Math.cos(angle) * 5.0, 1.0 + rng.nextDouble(), Math.sin(angle) * 5.0));
            }
            nextDecisionMs.put(id, now + pauseMs());
            plans.remove(id);
            return null;
        }

        plans.put(id, new Plan(activity, target.getX(), target.getY(), target.getZ()));
        nextDecisionMs.put(id, now + WALK_ALLOWANCE_MS);
        return new Candidate(5, little, target, id());
    }

    /** How long she stops between activities, from config (default 3 to 8 seconds). */
    private long pauseMs() {
        int lo = DEFAULT_PAUSE_MIN_SECONDS;
        int hi = DEFAULT_PAUSE_MAX_SECONDS;
        if (plugin != null) {
            lo = plugin.getConfig().getInt("Nanny.Idle.Pause_Seconds_Min", lo);
            hi = plugin.getConfig().getInt("Nanny.Idle.Pause_Seconds_Max", hi);
        }
        return IdlePlan.pauseMs(rng, lo, hi);
    }

    /** A random known spot in a loaded chunk, raised by {@code up} blocks; null when none is usable. */
    private Location pickSpot(World world, List<HomeMap.Pos> spots, int up) {
        if (spots == null || spots.isEmpty()) return null;
        int start = rng.nextInt(spots.size());
        for (int i = 0; i < spots.size(); i++) {
            HomeMap.Pos p = spots.get((start + i) % spots.size());
            if (!world.isChunkLoaded(p.x >> 4, p.z >> 4)) continue;
            return blockCentre(world, p.x, p.y + up, p.z);
        }
        return null;
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        try {
            if (nanny == null || engine == null || data == null) return Result.DONE;
            UUID id = data.getNannyUUID();
            if (id == null) return Result.DONE;
            Plan plan = plans.get(id);
            if (plan == null) return Result.DONE;

            long now = System.currentTimeMillis();
            Location here = nanny.getLocation();
            World world = here == null ? null : here.getWorld();
            if (world == null) return Result.DONE;
            Location target = new Location(world, plan.x(), plan.y(), plan.z());
            if (target == null) return Result.DONE;

            if (plan.activity() == Activity.SLEEP) {
                if (!nanny.isLyingDown()) {
                    nanny.lieDown(target);
                }
                // Keep the plan so she stays in bed; re-decide in half a minute.
                nextDecisionMs.put(id, now + 30_000L);
                return Result.DONE;
            }

            nanny.faceLocation(target);
            nextDecisionMs.put(id, now + pauseMs());
            plans.remove(id);
            return Result.DONE;
        } catch (RuntimeException e) {
            return Result.DONE;
        }
    }

    /**
     * Whether every little (and the owner) who is online, in her world and
     * within the home radius of her is in bed. Nobody around counts as settled.
     */
    private boolean littlesSettled(NannyData data, Location nannyLoc) {
        List<UUID> ids = new ArrayList<>();
        List<UUID> littles = data.getLittles();
        if (littles != null) ids.addAll(littles);
        UUID owner = data.getOwnerUUID();
        if (owner != null && !ids.contains(owner)) ids.add(owner);
        if (ids.isEmpty()) return true;

        double radius = data.getHomeReach();
        for (UUID uuid : ids) {
            if (uuid == null) continue;
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) continue;
            Location loc = player.getLocation();
            if (loc == null || loc.getWorld() == null) continue;
            if (!nannyLoc.getWorld().equals(loc.getWorld())) continue;
            if (nannyLoc.distanceSquared(loc) > radius * radius) continue;
            if (!player.isSleeping()) return false;
        }
        // Nobody of hers is around: nothing keeps her up.
        return true;
    }

    private static void addAll(List<HomeMap.Pos> into, List<HomeMap.Pos> from) {
        if (from != null) into.addAll(from);
    }

    /** The centre of the remembered block. */
    private static Location blockCentre(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getLocation().add(0.5, 0.5, 0.5);
    }

    /** One line per idle decision (test-events log), so the mix of choices can be measured. */
    private static void log(Player little, Activity activity, Location at, boolean follow) {
        if (!TestEvents.isEnabled()) return;
        TestEvents.event("nanny_idle", little == null ? null : little.getName(),
                "activity", activity.name(),
                "follow", String.valueOf(follow),
                "at", at == null ? "-" : at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ());
    }

    /**
     * The nearest bed she may lie in: not one somebody is sleeping in, and not the bed inside a crib.
     */
    private HomeMap.Pos freeBed(HomeMap map, World world, double px, double py, double pz) {
        HomeMap.Pos best = null;
        double bestDist = Double.MAX_VALUE;
        for (HomeMap.Pos p : map.positions(HomeMap.Kind.BED)) {
            if (!world.isChunkLoaded(p.x >> 4, p.z >> 4)) continue;
            org.bukkit.block.Block block = world.getBlockAt(p.x, p.y, p.z);
            if (!(block.getBlockData() instanceof org.bukkit.block.data.type.Bed bedData)) continue;
            if (bedData.isOccupied()) continue;
            Location at = block.getLocation().add(0.5, 0.0, 0.5);
            boolean taken = false;
            for (Player other : world.getPlayers()) {
                if (other.isSleeping() && other.getLocation().distanceSquared(at) < 4.0) { taken = true; break; }
            }
            if (taken) continue;
            try {
                if (plugin != null && plugin.getCribRegistry() != null
                        && !(plugin.getCribRegistry().findNearestCrib(at, 2)
                                instanceof com.storynook.furniture.CribLookupResult.None)) continue;
            } catch (RuntimeException | LinkageError e) {
                // no crib system: every free bed is fine
            }
            double d = p.distanceSquared(px, py, pz);
            if (d < bestDist) { bestDist = d; best = p; }
        }
        return best;
    }
}
