package com.storynook.nanny;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import com.storynook.Plugin;

import net.citizensnpcs.api.npc.NPC;

/**
 * Per-Nanny Citizens2 Navigator wrapper.
 *
 * <p>Runs a 10-tick scan task that:
 * <ol>
 *   <li>Detects when Citizens2 cancels navigation (stuck via stationaryTicks)
 *       and teleports to the destination as a fallback.</li>
 *   <li>Scans a 2-block radius for closed doors/levers while navigating and
 *       opens them; restores them after 60 ticks.</li>
 * </ol>
 *
 * <p>All Citizens2 API calls are guarded by {@code plugin.citizensEnabled}.
 */
public class NannyNavigator {

    private static final Set<Material> DOOR_TYPES = new HashSet<>(Arrays.asList(
        Material.OAK_DOOR, Material.SPRUCE_DOOR, Material.BIRCH_DOOR,
        Material.JUNGLE_DOOR, Material.ACACIA_DOOR, Material.DARK_OAK_DOOR,
        Material.CRIMSON_DOOR, Material.WARPED_DOOR, Material.IRON_DOOR
    ));

    private final Plugin plugin;
    private final NannyEntity entity;
    private final NannyManager manager;
    private final NannyData data;

    private BukkitTask scanTask;

    /** Non-null while navigating to a fixed Location. Null during entity-follow or idle. */
    private Location currentTarget;

    /** Non-null while seeking a specific little — cleared on arrival or little going offline. */
    private UUID seekingLittleUUID;

    /** Block keys already scheduled for restore; prevents double-toggling. */
    private final Set<String> pendingRestore = new HashSet<>();

    public NannyNavigator(Plugin plugin, NannyEntity entity, NannyManager manager, NannyData data) {
        this.plugin = plugin;
        this.entity = entity;
        this.manager = manager;
        this.data = data;
    }

    // -----------------------------------------------------------------------
    // Lifecycle
    // -----------------------------------------------------------------------

    public void start() {
        if (scanTask != null) return;
        scanTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 10L);
    }

    public void stop() {
        if (scanTask != null) {
            scanTask.cancel();
            scanTask = null;
        }
        currentTarget = null;
        seekingLittleUUID = null;
        pendingRestore.clear();
    }

    private void tick() {
        if (!plugin.citizensEnabled || !entity.isSpawned()) return;
        checkNavigationCompleted();
        doBlockInteractionScan();
    }

    // -----------------------------------------------------------------------
    // Navigation API
    // -----------------------------------------------------------------------

    /**
     * Navigates the NPC to a fixed location. Falls back to teleport when
     * Citizens2 is absent.
     */
    public void navigateTo(Location dest) {
        if (dest == null) return;
        entity.wakeUp();
        if (!plugin.citizensEnabled || !entity.isSpawned()) {
            entity.teleportTo(dest);
            return;
        }
        NPC npc = entity.getNpc();
        if (npc == null) return;
        currentTarget = dest;
        npc.getNavigator().getLocalParameters()
            .range(128)
            .speedModifier(1.0f)
            .stationaryTicks(600)
            .distanceMargin(2.5)   // said out loud: these settings stay on the NPC between walks
            .avoidWater(true);  // autonomous tasks (refill, care) must not path through water
        throughDoorsAndGates(npc);
        npc.getNavigator().setTarget(dest);
    }

    /**
     * Walk right up to a spot (the free place beside a chest, hive or work block). The usual walk
     * stops up to 2.5 blocks short, which from beside a block is out of reach of it.
     */
    public void navigateToExact(Location dest) {
        if (dest == null) return;
        entity.wakeUp();
        if (!plugin.citizensEnabled || !entity.isSpawned()) {
            entity.teleportTo(dest);
            return;
        }
        NPC npc = entity.getNpc();
        if (npc == null) return;
        currentTarget = dest;
        npc.getNavigator().getLocalParameters()
            .range(128)
            .speedModifier(1.0f)
            .stationaryTicks(600)
            .distanceMargin(0.7)
            .avoidWater(true);
        throughDoorsAndGates(npc);
        npc.getNavigator().setTarget(dest);
    }

    /**
     * Same as {@link #navigateTo(Location)} but allows pathing through water.
     * Used by water-refill specifically — Citizens NPCs sink in water but the
     * dunk is brief and she fills + returns. Without this, paths to water
     * banks across other water never succeed.
     */
    public void navigateToAllowWater(Location dest) {
        if (dest == null) return;
        entity.wakeUp();
        if (!plugin.citizensEnabled || !entity.isSpawned()) {
            entity.teleportTo(dest);
            return;
        }
        NPC npc = entity.getNpc();
        if (npc == null) return;
        currentTarget = dest;
        npc.getNavigator().getLocalParameters()
            .range(128)
            .speedModifier(1.0f)
            .stationaryTicks(600)
            .avoidWater(false);
        npc.getNavigator().setTarget(dest);
    }

    /**
     * Enters entity-follow mode (NPC walks beside the player continuously).
     * Does not set {@code currentTarget} — there is no fixed destination.
     * Falls back to teleport when Citizens2 is absent.
     *
     * <p>A {@code distanceMargin} of 2.5 keeps her ~2-3 blocks back from the
     * little instead of standing on top of them. Still within the 3-block action
     * range used by {@link NannyCareEngine#isWithinActionRange} so care actions
     * still trigger.
     */
    public void setFollowTarget(Player little) {
        if (little == null) return;
        entity.wakeUp();
        if (!plugin.citizensEnabled || !entity.isSpawned()) {
            entity.teleportTo(little.getLocation());
            return;
        }
        NPC npc = entity.getNpc();
        if (npc == null) return;
        currentTarget = null;
        seekingLittleUUID = null;
        npc.getNavigator().getLocalParameters()
            .range(128)
            .speedModifier(1.0f)
            .stationaryTicks(600)
            .distanceMargin(2.5)
            .avoidWater(false);  // follow mode — accept entering water to stay with the little
        try {
            // Following a moving player stays on the game's own pathfinder (cheaper every tick).
            npc.getNavigator().getLocalParameters().useNewPathfinder(false);
        } catch (Throwable ignored) {
            // an older Citizens without the switch
        }
        npc.getNavigator().setTarget(little, false);
    }

    /**
     * Navigates to the little's current location and marks the Nanny as seeking
     * that little. {@link NannyCareEngine} detects arrival and sends the
     * "Found you!" message.
     */
    public void seekTo(Player little) {
        if (little == null) return;
        seekingLittleUUID = little.getUniqueId();
        navigateTo(little.getLocation());
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) {
            log.log(NannyEventLog.NannyEventType.SEEKING_WARD, little.getUniqueId(), "seekTo");
        }
    }

    public void cancelNavigation() {
        if (!plugin.citizensEnabled || !entity.isSpawned()) return;
        NPC npc = entity.getNpc();
        if (npc == null) return;
        npc.getNavigator().cancelNavigation();
        currentTarget = null;
        seekingLittleUUID = null;
    }

    public boolean isNavigating() {
        if (!plugin.citizensEnabled || !entity.isSpawned()) return false;
        NPC npc = entity.getNpc();
        return npc != null && npc.getNavigator().isNavigating();
    }

    /**
     * True when the navigator currently has a fixed-Location target within
     * {@code radius} blocks of {@code target}. False during entity-follow mode
     * (because {@code currentTarget} is null) and false when idle. Lets callers
     * avoid the cancel/restart cycle of re-issuing {@code navigateTo} every tick
     * while still letting them override a stale entity-follow target.
     */
    /**
     * Every walk uses the game's own pathfinder. (Citizens' pathfinder with its door examiner was
     * tried so she could open gates; it left her standing with a little in her arms, unable to
     * finish a walk indoors. Gates are handled in {@link #tryGate} instead.)
     */
    private static void throughDoorsAndGates(NPC npc) {
        try {
            npc.getNavigator().getLocalParameters().useNewPathfinder(false);
        } catch (Throwable ignored) {
            // an older Citizens without the switch
        }
    }

    // ---- a closed fence gate in the way ----

    private int gateTries;
    private Location gateTriesFor;

    /**
     * Her walk ended short of where she is going. If a closed fence gate lies on the way she goes
     * through it like this: walk up to it, step to the block on its far side (a move of two blocks;
     * the gate is never opened, so no animal gets out), and walk on. True when she is on her way again.
     */
    private boolean tryGate(Location here) {
        try {
            if (currentTarget == null || here == null || here.getWorld() == null) return false;
            if (gateTriesFor == null || gateTriesFor.getWorld() != currentTarget.getWorld()
                    || gateTriesFor.distanceSquared(currentTarget) > 1.0) {
                gateTriesFor = currentTarget.clone();
                gateTries = 0;
            }
            if (gateTries >= 4) return false;
            NPC npc = entity.getNpc();
            if (npc == null) return false;
            Block gate = gateTowards(here, currentTarget);
            if (gate == null) return false;
            gateTries++;
            org.bukkit.block.BlockFace facing = gate.getBlockData() instanceof org.bukkit.block.data.Directional d
                    ? d.getFacing() : org.bukkit.block.BlockFace.NORTH;
            Location centre = gate.getLocation().add(0.5, 0, 0.5);
            double side = (centre.getX() - here.getX()) * facing.getModX()
                    + (centre.getZ() - here.getZ()) * facing.getModZ();
            int sign = side >= 0 ? 1 : -1;
            Location near = centre.clone().add(-sign * facing.getModX(), 0, -sign * facing.getModZ());
            Location far = centre.clone().add(sign * facing.getModX(), 0, sign * facing.getModZ());
            if (!far.getBlock().isPassable() || !far.clone().add(0, 1, 0).getBlock().isPassable()) return false;
            if (here.distanceSquared(near) > 2.25) {
                // not at the gate yet: walk to it (the place she is really going stays remembered)
                npc.getNavigator().getLocalParameters().distanceMargin(0.6);
                npc.getNavigator().setTarget(near);
                return true;
            }
            far.setYaw(here.getYaw());
            far.setPitch(0f);
            entity.teleportTo(far);
            npc.getNavigator().getLocalParameters().distanceMargin(0.7);
            npc.getNavigator().setTarget(currentTarget);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The closed fence gate that best leads from here towards the target (within 10 blocks of her or of the target); null when none. */
    private static Block gateTowards(Location here, Location target) {
        org.bukkit.World world = here.getWorld();
        double direct = here.distance(target);
        Block best = null;
        double bestScore = Double.MAX_VALUE;
        // Round her, and round the place she is going: a fenced field across the yard has its gate
        // near the field, not near her. (Looking only round her left her standing in the house,
        // unable to start a walk to a crop behind a fence.)
        for (Location centre : new Location[] {here, target}) {
            int bx = centre.getBlockX(), by = centre.getBlockY(), bz = centre.getBlockZ();
            for (int dx = -10; dx <= 10; dx++) {
                for (int dz = -10; dz <= 10; dz++) {
                    if (!world.isChunkLoaded((bx + dx) >> 4, (bz + dz) >> 4)) continue;
                    for (int dy = -1; dy <= 1; dy++) {
                        Block b = world.getBlockAt(bx + dx, by + dy, bz + dz);
                        if (!b.getType().name().endsWith("_FENCE_GATE")) continue;
                        if (b.getBlockData() instanceof Openable o && o.isOpen()) continue;
                        Location c = b.getLocation().add(0.5, 0, 0.5);
                        double toTarget = c.distance(target);
                        if (toTarget > direct + 2.0) continue;       // it leads away from where she is going
                        double score = c.distance(here) + toTarget;
                        if (score < bestScore) { bestScore = score; best = b; }
                    }
                }
            }
        }
        return best;
    }

    /** The furthest the stuck fallback may move her in one go. */
    private static final double MAX_HOP = 5.0;

    public boolean isNavigatingToward(Location target, double radius) {
        if (currentTarget == null || target == null) return false;
        if (currentTarget.getWorld() == null
                || !currentTarget.getWorld().equals(target.getWorld())) return false;
        return currentTarget.distanceSquared(target) <= radius * radius;
    }

    public UUID getSeekingLittleUUID() { return seekingLittleUUID; }

    public void clearSeekingLittle() { seekingLittleUUID = null; }

    // -----------------------------------------------------------------------
    // Stuck-teleport fallback
    // -----------------------------------------------------------------------

    /**
     * If {@code currentTarget} is set but Citizens2 is no longer navigating
     * (cancelled due to stationaryTicks or arrival), checks whether the NPC
     * is within 3 blocks of the target. If not, teleports (stuck fallback) and
     * logs STUCK_TELEPORT.
     */
    private void checkNavigationCompleted() {
        if (currentTarget == null || isNavigating()) return;

        Location here = entity.getLocation();
        if (here == null) {
            currentTarget = null;
            return;
        }

        boolean sameWorld = currentTarget.getWorld() != null
                && here.getWorld().equals(currentTarget.getWorld());

        // A short hop only (the far side of a gate or a low wall). From further away she is left
        // where the walk ended and sets off again; being teleported round the home is jarring.
        double gap = sameWorld ? here.distanceSquared(currentTarget) : Double.MAX_VALUE;
        if (gap > 9.0 && com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_walk_short", data.getName(),
                    "from", here.getBlockX() + "," + here.getBlockY() + "," + here.getBlockZ(),
                    "to", currentTarget.getBlockX() + "," + currentTarget.getBlockY() + "," + currentTarget.getBlockZ(),
                    "gap", String.valueOf((int) Math.sqrt(Math.min(gap, 1.0e8))));
        }
        if (sameWorld && gap > 9.0 && tryGate(here)) return;   // on her way again, through a gate
        if (!sameWorld || (gap > 9.0 && gap <= MAX_HOP * MAX_HOP)) {
            entity.teleportTo(currentTarget);
            NannyEventLog log = manager.getEventLog(data.getNannyUUID());
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.STUCK_TELEPORT, null,
                        "dest=" + currentTarget.getBlockX() + ","
                                + currentTarget.getBlockY() + ","
                                + currentTarget.getBlockZ());
            }
        }
        currentTarget = null;

        currentTarget = null;
    }

    // -----------------------------------------------------------------------
    // Door / lever interaction
    // -----------------------------------------------------------------------

    private void doBlockInteractionScan() {
        if (!isNavigating()) return;
        Location loc = entity.getLocation();
        if (loc == null || loc.getWorld() == null) return;

        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    Block block = loc.getWorld().getBlockAt(x + dx, y + dy, z + dz);
                    if (DOOR_TYPES.contains(block.getType())) {
                        handleDoor(block);
                    }
                    // She no longer flips every lever she walks past: a lever can be wired
                    // to anything (a trap, TNT). Switches are used only on purpose, from
                    // what she has learned they do (home/SwitchBook).
                }
            }
        }
    }

    private void handleDoor(Block block) {
        BlockData bd = block.getBlockData();
        if (!(bd instanceof Openable)) return;
        if (((Openable) bd).isOpen()) return;
        // Ask the claim plugins as her owner; a door she may not use stays shut.
        if (!com.storynook.nanny.Protection.mayUse(data, null, block)) return;

        String key = blockKey(block);
        if (pendingRestore.contains(key)) return;

        if (block.getType() == Material.IRON_DOOR && !hasAdjacentLever(block)) {
            // Iron door with no lever — can't open; teleport past after 100 ticks
            pendingRestore.add(key);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                pendingRestore.remove(key);
                if (currentTarget != null) entity.teleportTo(currentTarget);
            }, 100L);
            return;
        }

        ((Openable) bd).setOpen(true);
        block.setBlockData(bd);
        pendingRestore.add(key);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            pendingRestore.remove(key);
            BlockData current = block.getBlockData();
            if (current instanceof Openable) {
                ((Openable) current).setOpen(false);
                block.setBlockData(current);
            }
        }, 60L);
    }

    private void handleLever(Block block) {
        BlockData bd = block.getBlockData();
        if (!(bd instanceof Powerable)) return;

        String key = blockKey(block);
        if (pendingRestore.contains(key)) return;

        boolean wasPowered = ((Powerable) bd).isPowered();
        ((Powerable) bd).setPowered(!wasPowered);
        block.setBlockData(bd);
        pendingRestore.add(key);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            pendingRestore.remove(key);
            BlockData current = block.getBlockData();
            if (current instanceof Powerable) {
                ((Powerable) current).setPowered(wasPowered);
                block.setBlockData(current);
            }
        }, 60L);
    }

    private boolean hasAdjacentLever(Block block) {
        for (BlockFace face : new BlockFace[]{
                BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST,
                BlockFace.WEST, BlockFace.UP, BlockFace.DOWN}) {
            if (block.getRelative(face).getType() == Material.LEVER) return true;
        }
        return false;
    }

    private String blockKey(Block block) {
        return block.getWorld().getName() + ","
                + block.getX() + "," + block.getY() + "," + block.getZ();
    }
}
