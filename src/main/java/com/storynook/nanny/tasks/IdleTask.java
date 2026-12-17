package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.IdlePolicy;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * {@link IdlePolicy#choose} picks one of SLEEP / CHECK_STORAGE / KEEP_COMPANY /
 * POTTER / STAY, the arbiter walks her there, and {@code act()} settles her in
 * (lie down in the bed, or face the way she was pottering). While she is
 * pausing at a spot {@code evaluate} keeps returning the same candidate so the
 * arbiter does not start walking her somewhere else.
 */
public final class IdleTask implements NannyTask {

    /** How long a walking allowance is before she re-decides. */
    private static final long WALK_ALLOWANCE_MS = 60_000L;
    /** A container she has not looked into for this long counts as stale. */
    private static final long STALE_AFTER_MS = 300_000L;
    /** Beyond this distance she goes to keep the little company. */
    private static final double COMPANY_DISTANCE = 10.0;

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    /** What she decided to do, per Nanny, remembered for {@link #act}. */
    private final Map<UUID, Plan> plans = new ConcurrentHashMap<>();
    /** When she may decide again, per Nanny. */
    private final Map<UUID, Long> nextDecisionMs = new ConcurrentHashMap<>();
    /** Decision counter per Nanny, used as the policy's roll. */
    private final Map<UUID, Integer> rolls = new ConcurrentHashMap<>();

    /** The chosen behaviour and the place it was chosen for. */
    private record Plan(String choice, double x, double y, double z) {}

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
        int roll = roll(id);
        HomeMap.Pos bed = freeBed(map, world, px, py, pz);
        HomeMap.Pos stale = map.stalestStorage(px, py, pz, data.getHomeRadius() * 2.0,
                now - STALE_AFTER_MS);
        double distanceToLittle = -1.0;
        Location littleLoc = little.getLocation();
        if (littleLoc != null && world.equals(littleLoc.getWorld())) {
            distanceToLittle = nannyLoc.distance(littleLoc);
        }
        IdlePolicy.Choice choice = IdlePolicy.choose(night, littlesSettled, bed != null,
                stale != null, distanceToLittle, roll);

        Location target;
        switch (choice) {
            case SLEEP -> target = bed == null ? null : blockCentre(world, bed.x, bed.y, bed.z);
            case CHECK_STORAGE -> target = stale == null ? null : blockCentre(world, stale.x, stale.y, stale.z);
            case KEEP_COMPANY -> target = littleLoc;
            case POTTER -> {
                List<HomeMap.Pos> known = new ArrayList<>();
                addAll(known, map.positions(HomeMap.Kind.CRAFTING_TABLE));
                addAll(known, map.positions(HomeMap.Kind.FURNACE));
                addAll(known, map.positions(HomeMap.Kind.STORAGE));
                addAll(known, map.positions(HomeMap.Kind.BED));
                if (known.isEmpty()) {
                    // Nothing to potter about with: stand still instead.
                    choice = IdlePolicy.Choice.STAY;
                    target = null;
                } else {
                    HomeMap.Pos potterPos = known.get(Math.floorMod(roll, known.size()));
                    target = blockCentre(world, potterPos.x, potterPos.y, potterPos.z);
                }
            }
            case STAY -> {
                // Nothing to do: stand where she is and think again later.
                nextDecisionMs.put(id, now + IdlePolicy.pauseMs(IdlePolicy.Choice.STAY, roll));
                plans.remove(id);
                return null;
            }
            default -> {
                return null;
            }
        }
        if (target == null) return null;

        plans.put(id, new Plan(choice.name(), target.getX(), target.getY(), target.getZ()));
        nextDecisionMs.put(id, now + WALK_ALLOWANCE_MS);
        return new Candidate(5, little, target, id());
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

            if ("SLEEP".equals(plan.choice())) {
                if (!nanny.isLyingDown()) {
                    nanny.lieDown(target);
                }
                log(little, plan.choice(), target);
                // Keep the plan so she stays in bed; re-decide in half a minute.
                nextDecisionMs.put(id, now + 30_000L);
                return Result.DONE;
            }

            nanny.faceLocation(target);
            log(little, plan.choice(), target);
            nextDecisionMs.put(id, now + IdlePolicy.pauseMs(
                    IdlePolicy.Choice.valueOf(plan.choice()), lastRoll(id)));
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

        double radius = data.getHomeRadius();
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

    /** The roll for this Nanny, started from her id so Nannies do not move in step. */
    private int roll(UUID id) {
        Integer roll = rolls.get(id);
        if (roll == null) {
            roll = id.hashCode();
            rolls.put(id, roll);
        }
        int next = roll + 1;
        rolls.put(id, next);
        return roll;
    }

    /** The roll of the decision that was made last, without advancing it. */
    private int lastRoll(UUID id) {
        Integer roll = rolls.get(id);
        return roll == null ? id.hashCode() : roll - 1;
    }

    private static void addAll(List<HomeMap.Pos> into, List<HomeMap.Pos> from) {
        if (from != null) into.addAll(from);
    }

    /** The centre of the remembered block. */
    private static Location blockCentre(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getLocation().add(0.5, 0.5, 0.5);
    }

    private static void log(Player little, String choice, Location at) {
        if (!TestEvents.isEnabled()) return;
        TestEvents.event("nanny_idle", little == null ? null : little.getName(),
                "choice", choice,
                "at", at.getX() + "," + at.getY() + "," + at.getZ());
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
