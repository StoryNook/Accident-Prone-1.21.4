package com.storynook.nanny.tasks.carry;

import com.storynook.Plugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * Carries a little at the Nanny's hip instead of on top of her head.
 *
 * <p>A rider of a player-shaped NPC sits at her head (about 2.7 blocks up). So the little rides a
 * free-standing invisible marker ArmorStand (the same kind of seat the high chair, the toilet and
 * {@code Sit} use) that is NOT her passenger. Every tick it is moved to her hip with Paper's
 * passenger-retaining teleport ({@link PassengerTeleport}); the little rides along.
 *
 * <p>If that teleport is not available, throws, or the helper cannot be spawned, the carry falls
 * back to the old head carry, once and for the rest of the session.
 *
 * <p>Lifecycle: the helper is tagged {@link #TAG}, not persistent, removed by {@link #remove()}
 * (set-down, task end, quit, death, world change, teleport, her despawn, chunk unload, disable) and
 * swept by tag at enable and when chunk entities load. Its own timer removes it when the little is
 * no longer riding it, when she is gone, or when the carry task has not called {@link #touch} for
 * {@link #STALE_MS} (a pre-empted carry).
 */
public final class HipSeat {

    // ---- Constants the owner may need to nudge (blocks, degrees) ----

    /** Scoreboard tag on every helper. */
    public static final String TAG = "accidentprone.carry_seat";
    /** Sideways offset to her right: SIDE_BASE + SIDE_PER_SCALE * littleScale (0.40 at the usual 0.75). */
    public static final double SIDE_BASE = 0.25;
    public static final double SIDE_PER_SCALE = 0.20;
    /** How far in front of her centre the seat sits. */
    public static final double FORWARD = 0.10;
    /**
     * Height of the seat above her feet. A marker ArmorStand has a zero mount offset (the high chair
     * seats at floor+1.08 and the little's seat is at the stand's Y), so this is where the little
     * sits: about her hip.
     */
    public static final double SEAT_HEIGHT = 0.95;
    /** The little's scale is clamped to this range before it is used. */
    public static final double SCALE_MIN = 0.1, SCALE_MAX = 4.0;
    /** She must have moved this far (blocks) or turned this far (degrees) before the helper is moved. */
    public static final double MOVE_EPSILON = 0.005;
    public static final float YAW_EPSILON = 1.0f;
    /** A seat the carry task has not touched for this long is removed (the task acts every 2 s). */
    public static final long STALE_MS = 10_000L;
    /** How many refused teleports in a row count as a failure. */
    public static final int MAX_REFUSED = 10;

    /** A position and body yaw (Minecraft yaw: 0 faces +Z, 90 faces -X). */
    public record Pos(double x, double y, double z, float yaw) {}

    /**
     * Where the helper goes: her position plus a step to her right and one forward, at hip height,
     * rotated with her body yaw. Pure; no server needed.
     */
    public static Pos hipPosition(double x, double y, double z, float yaw, double littleScale) {
        double s = Math.max(SCALE_MIN, Math.min(SCALE_MAX, Double.isNaN(littleScale) ? 0.75 : littleScale));
        double side = SIDE_BASE + SIDE_PER_SCALE * s;
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad), fz = Math.cos(rad);     // forward
        double rx = -Math.cos(rad), rz = -Math.sin(rad);    // to her right
        return new Pos(x + rx * side + fx * FORWARD, y + SEAT_HEIGHT, z + rz * side + fz * FORWARD, yaw);
    }

    /** True when the helper has to move: she moved or turned more than the tiny epsilons. */
    public static boolean shouldMove(Pos last, Pos next) {
        if (last == null) return true;
        double dx = next.x() - last.x(), dy = next.y() - last.y(), dz = next.z() - last.z();
        if (dx * dx + dy * dy + dz * dz > MOVE_EPSILON * MOVE_EPSILON) return true;
        float dyaw = Math.abs(((next.yaw() - last.yaw() + 540f) % 360f) - 180f);
        return dyaw > YAW_EPSILON;
    }

    // ---- Registry and session state ----

    private static final Map<UUID, HipSeat> BY_HELPER = new ConcurrentHashMap<>();
    private static final Map<UUID, HipSeat> BY_LITTLE = new ConcurrentHashMap<>();
    /** Non-null once hip carry has been found unavailable; then every carry uses her head. */
    private static volatile String disabledReason;
    /** True only while the helper is being teleported (so teleport listeners ignore the rider's move). */
    private static volatile boolean moving;

    /** Why hip carry is off for this session, or null. */
    public static String disabledReason() { return disabledReason; }

    /** True while one of our own teleports is in progress. */
    public static boolean isMoving() { return moving; }

    private static synchronized void disableForSession(Plugin plugin, String reason) {
        if (disabledReason != null) return;
        disabledReason = reason;
        if (plugin != null) {
            plugin.getLogger().info("[carry] hip carry not available here (" + reason
                    + "); carrying the old way.");
        }
    }

    /** Test seam. */
    static void resetSessionForTest() { disabledReason = null; BY_HELPER.clear(); BY_LITTLE.clear(); }

    // ---- The one "is the little carried" check ----

    /** True when this entity is one of our helpers. */
    public static boolean isSeat(Entity e) {
        return e != null && BY_HELPER.containsKey(e.getUniqueId());
    }

    /**
     * True when {@code little} is carried by {@code carrier}: riding her directly (head carry) or
     * riding her hip seat. Every "is the little my passenger" check goes through here.
     */
    public static boolean isCarriedBy(Entity carrier, Player little) {
        if (carrier == null || little == null) return false;
        Entity vehicle = little.getVehicle();
        if (vehicle != null) {
            if (vehicle.getUniqueId().equals(carrier.getUniqueId())) return true;
            HipSeat seat = BY_HELPER.get(vehicle.getUniqueId());
            if (seat != null) return seat.carrierId.equals(carrier.getUniqueId());
        }
        return carrier.getPassengers().contains(little);
    }

    /** Marks the seat this little rides as still in use by the carry task. */
    public static void touchFor(UUID little) {
        HipSeat s = little == null ? null : BY_LITTLE.get(little);
        if (s != null) s.touch();
    }

    /** Removes the hip seat this little rides (or sat on), if any. */
    public static void removeFor(UUID little) {
        HipSeat s = little == null ? null : BY_LITTLE.get(little);
        if (s != null) s.remove();
    }

    /** Removes every hip seat held by this carrier entity (her despawn). */
    public static void removeByCarrier(UUID carrierEntity) {
        for (HipSeat s : new ArrayList<>(BY_HELPER.values())) {
            if (s.carrierId.equals(carrierEntity)) s.remove();
        }
    }

    /** Removes every hip seat (plugin disable). */
    public static void removeAll() {
        for (HipSeat s : new ArrayList<>(BY_HELPER.values())) s.remove();
    }

    /** Removes tagged helpers in {@code entities} that no live seat owns (leftovers of a crash or reload). */
    public static int sweep(Iterable<? extends Entity> entities) {
        int n = 0;
        List<Entity> doomed = new ArrayList<>();
        for (Entity e : entities) {
            if (e.getScoreboardTags().contains(TAG) && !BY_HELPER.containsKey(e.getUniqueId())) doomed.add(e);
        }
        for (Entity e : doomed) {
            try { e.eject(); e.remove(); n++; } catch (RuntimeException ignored) { /* already gone */ }
        }
        return n;
    }

    /** Sweeps every loaded world (plugin enable). */
    public static int sweepAllWorlds() {
        int n = 0;
        for (org.bukkit.World w : Bukkit.getWorlds()) n += sweep(w.getEntitiesByClass(ArmorStand.class));
        return n;
    }

    /** Removes the seats whose helper stands in this chunk. */
    public static void removeInChunk(org.bukkit.World world, int cx, int cz) {
        for (HipSeat s : new ArrayList<>(BY_HELPER.values())) {
            Location l = s.helper.getLocation();
            if (l.getWorld() == world && (l.getBlockX() >> 4) == cx && (l.getBlockZ() >> 4) == cz) s.remove();
        }
    }

    /**
     * Seats {@code little} on a new helper at her hip. Returns null (nothing left behind) when hip
     * carry is switched off here, unavailable, or the helper cannot be made; the caller then uses
     * the head carry.
     */
    public static HipSeat mount(Plugin plugin, Entity carrier, Player little, double scale) {
        if (carrier == null || little == null || disabledReason != null) return null;
        PassengerTeleport.Result tp = PassengerTeleport.get();
        if (!tp.available()) {
            disableForSession(plugin, tp.reason());
            return null;
        }
        removeFor(little.getUniqueId());
        Location c = carrier.getLocation();
        Pos p = hipPosition(c.getX(), c.getY(), c.getZ(), c.getYaw(), scale);
        Location at = new Location(c.getWorld(), p.x(), p.y(), p.z(), p.yaw(), 0f);
        ArmorStand helper;
        try {
            helper = c.getWorld().spawn(at, ArmorStand.class, a -> {
                a.setVisible(false);
                a.setMarker(true);
                a.setGravity(false);
                a.setInvulnerable(true);
                a.setSilent(true);
                a.setPersistent(false);
                a.setRemoveWhenFarAway(false);
                a.addScoreboardTag(TAG);
            });
        } catch (Throwable t) {
            disableForSession(plugin, "could not spawn the seat: " + t.getClass().getSimpleName());
            return null;
        }
        boolean seated;
        try { seated = helper.addPassenger(little); } catch (Throwable t) { seated = false; }
        if (!seated) {
            try { helper.remove(); } catch (RuntimeException ignored) { /* gone */ }
            return null;
        }
        HipSeat seat = new HipSeat(plugin, carrier, little, helper, tp.handle(), scale, p);
        BY_HELPER.put(helper.getUniqueId(), seat);
        BY_LITTLE.put(little.getUniqueId(), seat);
        try { little.setRotation(p.yaw(), 0f); } catch (Throwable ignored) { /* they face as they were */ }
        seat.start();
        return seat;
    }

    // ---- Instance ----

    private final Plugin plugin;
    private final UUID carrierId;
    private final UUID littleId;
    private final ArmorStand helper;
    private final PassengerTeleport.Handle handle;
    private final double scale;
    private Pos last;
    private int refused;
    private boolean removed;
    private volatile long lastTouchMs = System.currentTimeMillis();
    private BukkitTask task;

    private HipSeat(Plugin plugin, Entity carrier, Player little, ArmorStand helper,
                    PassengerTeleport.Handle handle, double scale, Pos start) {
        this.plugin = plugin;
        this.carrierId = carrier.getUniqueId();
        this.littleId = little.getUniqueId();
        this.helper = helper;
        this.handle = handle;
        this.scale = scale;
        this.last = start;
    }

    private void start() {
        if (plugin != null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    /** The carry task calls this on every act; a seat nobody touches for {@link #STALE_MS} removes itself. */
    public void touch() { lastTouchMs = System.currentTimeMillis(); }

    /** True while the helper exists and has not been removed. */
    public boolean isActive() { return !removed && helper.isValid(); }

    private void tick() {
        if (removed) return;
        Entity carrier = Bukkit.getEntity(carrierId);
        Player little = Bukkit.getPlayer(littleId);
        if (carrier == null || !carrier.isValid() || little == null || !little.isOnline() || little.isDead()
                || !helper.isValid() || !helper.getPassengers().contains(little)
                || System.currentTimeMillis() - lastTouchMs > STALE_MS) {
            remove();
            return;
        }
        Location c = carrier.getLocation();
        if (c.getWorld() != helper.getWorld()) { remove(); return; }
        Pos next = hipPosition(c.getX(), c.getY(), c.getZ(), c.getYaw(), scale);
        if (!shouldMove(last, next)) return;
        boolean ok;
        moving = true;
        try {
            ok = handle.teleport(helper, new Location(c.getWorld(), next.x(), next.y(), next.z(), next.yaw(), 0f));
        } catch (Throwable t) {
            moving = false;
            fallBackToHead(carrier, little, "the passenger teleport failed: " + t.getClass().getSimpleName());
            return;
        } finally {
            moving = false;
        }
        if (ok) {
            refused = 0;
            last = next;
        } else if (++refused >= MAX_REFUSED) {
            fallBackToHead(carrier, little, "the server refused to move the seat");
        }
    }

    private void fallBackToHead(Entity carrier, Player little, String reason) {
        disableForSession(plugin, reason);
        remove();
        try { carrier.addPassenger(little); } catch (Throwable ignored) { /* the carry task regrabs */ }
    }

    /** Takes the little off the seat and removes the helper. Safe to call twice. */
    public void remove() {
        if (removed) return;
        removed = true;
        if (task != null) task.cancel();
        BY_HELPER.remove(helper.getUniqueId());
        BY_LITTLE.remove(littleId, this);
        try { helper.eject(); } catch (RuntimeException ignored) { /* gone */ }
        try { helper.remove(); } catch (RuntimeException ignored) { /* gone */ }
    }
}
