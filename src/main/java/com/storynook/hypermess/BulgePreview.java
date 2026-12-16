package com.storynook.hypermess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.storynook.Plugin;
import com.storynook.effects.PlayerEffects;
import com.storynook.debug.TestEvents;

/**
 * PROTOTYPE of the rounded, growing hyper mess bulge. Driven only by "/debug bulge"; nothing in the
 * game turns it on. It exists so the look and the movement can be judged before the real feature
 * (HypermessManager, still switched off) is rebuilt on it.
 *
 * Levels 0..6: the bulge hangs behind the hips and follows the walking player. Two ways to follow,
 * switchable for comparison: "glue" (default: game clients are told the pieces ride the player, so
 * they move perfectly smoothly, while the server keeps them separate and teleports still work),
 * "ride" (the pieces really ride the player; plugins can then no longer teleport the player) and
 * "follow" (the pieces are moved to the player every tick; trails behind). Levels 7..10: the bulge rests on the ground and
 * the player sits on top of it, lifted off the floor and unable to walk.
 */
public final class BulgePreview implements Listener {
    public static final String TAG = "ap_bulge";
    public static final String SEAT_TAG = "ap_bulge_seat";

    /** A plain, even texture: stretched wool showed every seam between the pieces. */
    private static final Material MATERIAL = Material.WHITE_CONCRETE;
    /** The turned box of each slice is this much lower at top and bottom, so the two never flicker. */
    private static final float TURNED_INSET = 0.006f;
    /** In "glue" mode the viewers are reminded this often (ticks), which also covers players who just came near. */
    private static final int GLUE_RESEND_TICKS = 20;
    private static final double GLUE_VIEW_DISTANCE = 64.0;
    /** Ticks a size change takes to animate. */
    private static final int GROW_TICKS = 15;
    /** Ticks between levels of "/debug bulge grow". */
    private static final int GROW_STEP_TICKS = 40;

    private static final class State {
        int level;
        /** "glue", "ride" or "follow". Really riding pieces make Bukkit refuse to teleport the player (tested). */
        String mode = FakeMount.available() ? "glue" : "follow";
        boolean lifted;
        boolean busy; // true while we move the player on or off the seat ourselves
        final List<BlockDisplay> parts = new ArrayList<>();
        ArmorStand seat;
        Location ground;
        float lastYaw = Float.NaN;
        double rideHeight = Double.NaN;
        long growNextTick;
        boolean glueNew = true;
    }

    private final Plugin plugin;
    private final Map<UUID, State> states = new HashMap<>();
    private BukkitTask task;
    private long tick;

    public BulgePreview(Plugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::run, 1L, 1L);
    }

    public void shutdown() {
        if (task != null) task.cancel();
        for (UUID id : new ArrayList<>(states.keySet())) remove(id);
    }

    // ------------------------------------------------------------ debug command

    /** Handles "/debug bulge <what>" for one player and returns the line to show the sender. */
    public String debug(Player p, String what) {
        UUID id = p.getUniqueId();
        switch (what) {
            case "off":
                remove(id);
                return "Bulge removed for " + p.getName() + ".";
            case "glue":
            case "ride":
            case "follow": {
                State s = states.get(id);
                if (s == null) return "No bulge yet. Use /debug bulge <0-10> first.";
                if (what.equals("glue") && !FakeMount.available()) return "'glue' is not available on this server.";
                if (s.mode.equals("glue")) glue(p, s, false);
                s.mode = what;
                if (!what.equals("ride")) for (BlockDisplay d : s.parts) p.removePassenger(d);
                s.rideHeight = Double.NaN;
                s.lastYaw = Float.NaN;
                s.glueNew = true;
                apply(p, s, false);
                return "Bulge of " + p.getName() + " now uses '" + s.mode + "'.";
            }
            case "tp": {
                State s = states.get(id);
                Location to = p.getLocation().add(3, 0, 0);
                int passengers = p.getPassengers().size();
                boolean ok = p.teleport(to);
                String mode = s == null ? "none" : (s.lifted ? "lifted" : s.mode);
                TestEvents.event("bulge_tp", p.getName(), "ok", String.valueOf(ok), "mode", mode,
                        "passengers", String.valueOf(passengers),
                        "passengersAfter", String.valueOf(p.getPassengers().size()));
                return "Teleport 3 blocks: " + (ok ? "worked" : "REFUSED") + " (mode " + mode + ", "
                        + passengers + " pieces riding before, " + p.getPassengers().size() + " after).";
            }
            case "grow": {
                State s = states.computeIfAbsent(id, k -> new State());
                s.level = 0;
                s.growNextTick = tick + GROW_STEP_TICKS;
                apply(p, s, false);
                return "Bulge of " + p.getName() + " grows from 0 to " + BulgeMath.MAX_LEVEL + ".";
            }
            default: {
                int level;
                try {
                    level = BulgeMath.clamp(Integer.parseInt(what));
                } catch (NumberFormatException e) {
                    return null;
                }
                State s = states.computeIfAbsent(id, k -> new State());
                s.level = level;
                s.growNextTick = 0;
                apply(p, s, true);
                return "Bulge of " + p.getName() + " set to " + level
                        + (BulgeMath.lifted(level) ? " (lifted, cannot walk)." : " (walking, '" + s.mode + "').");
            }
        }
    }

    // ------------------------------------------------------------ building and resizing

    private void apply(Player p, State s, boolean animate) {
        Location feet = p.getLocation();
        if (s.parts.isEmpty()) {
            Location at = feet.clone();
            at.setYaw(0);
            at.setPitch(0);
            for (int i = 0; i < BulgeMath.SLICES * 2; i++) {
                s.parts.add(p.getWorld().spawn(at, BlockDisplay.class, d -> {
                    d.setBlock(MATERIAL.createBlockData());
                    d.setPersistent(false);
                    d.addScoreboardTag(TAG);
                    d.setShadowRadius(0f);
                    d.setTeleportDuration(2);
                    d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                            new Vector3f(0.01f, 0.01f, 0.01f), new Quaternionf()));
                }));
            }
            animate = true;
        }
        boolean lift = BulgeMath.lifted(s.level);
        if (lift) {
            if (!s.lifted) {
                // Coming to rest: the pieces stop following and stay where the player stood.
                for (BlockDisplay d : s.parts) p.removePassenger(d);
                if (s.mode.equals("glue")) glue(p, s, false);
                s.ground = feet.clone();
                s.ground.setPitch(0);
                s.ground.setYaw((float) PlayerEffects.bodyYaw(p));
                for (BlockDisplay d : s.parts) d.teleport(s.ground);
            }
            s.lifted = true;
            seat(p, s);
        } else if (s.lifted) {
            unseat(p, s);
            s.lifted = false;
            s.glueNew = true;
            s.rideHeight = Double.NaN;
            s.lastYaw = Float.NaN;
        }
        shape(s, lift ? 0.0 : rideOffset(s), animate ? GROW_TICKS : 0);
    }

    /** Vertical correction while the pieces ride the player (they sit at the top of the head). */
    private static double rideOffset(State s) {
        return !s.mode.equals("follow") && !Double.isNaN(s.rideHeight) ? -s.rideHeight : 0.0;
    }

    /** Tells everyone near that the pieces ride the player (on), or that nothing does (off). */
    private void glue(Player p, State s, boolean on) {
        int[] ids = new int[on ? s.parts.size() : 0];
        for (int i = 0; i < ids.length; i++) ids[i] = s.parts.get(i).getEntityId();
        for (Player viewer : p.getWorld().getPlayers()) {
            if (viewer.getLocation().distanceSquared(p.getLocation()) > GLUE_VIEW_DISTANCE * GLUE_VIEW_DISTANCE) continue;
            if (!FakeMount.send(viewer, p.getEntityId(), ids) && on) {
                s.mode = "follow";
                return;
            }
        }
    }

    private void shape(State s, double yOffset, int ticks) {
        float th = (float) BulgeMath.sliceThickness(s.level);
        float back = (float) BulgeMath.back(s.level);
        for (int i = 0; i < BulgeMath.SLICES; i++) {
            float w = (float) BulgeMath.sliceWidth(s.level, i);
            float cy = (float) (BulgeMath.sliceCentreY(s.level, i) + yOffset);
            for (int turned = 0; turned < 2; turned++) {
                BlockDisplay d = s.parts.get(i * 2 + turned);
                if (!d.isValid()) continue;
                Quaternionf rot = new Quaternionf();
                float h = th;
                if (turned == 1) {
                    rot.rotateY((float) Math.toRadians(45));
                    h = Math.max(0.01f, th - 2 * TURNED_INSET);
                }
                // Turn and scale the block about its own centre, then put that centre behind the hips.
                Vector3f half = rot.transform(new Vector3f(w / 2f, h / 2f, w / 2f));
                Vector3f move = new Vector3f(0f, cy, -back).sub(half);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(ticks);
                d.setTransformation(new Transformation(move, rot, new Vector3f(w, h, w), new Quaternionf()));
            }
        }
    }

    private void seat(Player p, State s) {
        s.busy = true;
        try {
            if (s.seat != null) {
                s.seat.eject();
                s.seat.remove();
            }
            Location at = s.ground.clone().add(0, BulgeMath.seatY(s.level), 0);
            s.seat = p.getWorld().spawn(at, ArmorStand.class, a -> {
                a.setVisible(false);
                a.setGravity(false);
                a.setMarker(true);
                a.setSmall(true);
                a.setSilent(true);
                a.setInvulnerable(true);
                a.setBasePlate(false);
                a.setPersistent(false);
                a.addScoreboardTag(TAG);
                a.addScoreboardTag(SEAT_TAG);
            });
            Entity old = p.getVehicle();
            if (old != null) old.eject();
            s.seat.addPassenger(p);
        } finally {
            s.busy = false;
        }
    }

    private void unseat(Player p, State s) {
        s.busy = true;
        try {
            if (s.seat != null) {
                s.seat.eject();
                s.seat.remove();
                s.seat = null;
            }
            if (s.ground != null && p.isOnline()) {
                Location back = s.ground.clone();
                back.setYaw(p.getLocation().getYaw());
                back.setPitch(p.getLocation().getPitch());
                p.teleport(back);
            }
        } finally {
            s.busy = false;
        }
    }

    private void remove(UUID id) {
        State s = states.remove(id);
        if (s == null) return;
        Player p = plugin.getServer().getPlayer(id);
        if (s.lifted && p != null) unseat(p, s);
        if (s.seat != null) s.seat.remove();
        for (BlockDisplay d : s.parts) d.remove();
        s.parts.clear();
    }

    // ------------------------------------------------------------ every tick

    private void run() {
        tick++;
        if (states.isEmpty()) return;
        for (Map.Entry<UUID, State> e : new ArrayList<>(states.entrySet())) {
            Player p = plugin.getServer().getPlayer(e.getKey());
            State s = e.getValue();
            if (p == null || !p.isOnline()) {
                remove(e.getKey());
                continue;
            }
            if (s.growNextTick != 0 && tick >= s.growNextTick) {
                if (s.level >= BulgeMath.MAX_LEVEL) {
                    s.growNextTick = 0;
                } else {
                    s.level++;
                    s.growNextTick = tick + GROW_STEP_TICKS;
                    apply(p, s, true);
                }
            }
            if (s.lifted) {
                // Held on the seat: put the player back if something took them off.
                if (s.seat != null && s.seat.isValid() && p.getVehicle() == null) {
                    s.busy = true;
                    try { s.seat.addPassenger(p); } finally { s.busy = false; }
                }
                continue;
            }
            float yaw = (float) PlayerEffects.bodyYaw(p);
            if (s.mode.equals("glue")) {
                boolean turned = Float.isNaN(s.lastYaw) || Math.abs(yaw - s.lastYaw) > 1.5f;
                // The server still has to keep the pieces near the player, or clients would lose sight of them.
                boolean sync = tick % 10 == 0;
                Location at = p.getLocation();
                at.setYaw(yaw);
                at.setPitch(0);
                for (BlockDisplay d : s.parts) {
                    if (!d.isValid()) continue;
                    if (sync) d.teleport(at); else if (turned) d.setRotation(yaw, 0f);
                }
                if (turned || sync) s.lastYaw = yaw;
                double h = p.getHeight();
                if (Double.isNaN(s.rideHeight) || Math.abs(h - s.rideHeight) > 0.01) {
                    s.rideHeight = h;
                    shape(s, rideOffset(s), 2);
                }
                if (tick % GLUE_RESEND_TICKS == 0 || s.glueNew) {
                    s.glueNew = false;
                    glue(p, s, true);
                }
            } else if (s.mode.equals("ride")) {
                boolean turned = Float.isNaN(s.lastYaw) || Math.abs(yaw - s.lastYaw) > 1.5f;
                double h = Double.NaN;
                for (BlockDisplay d : s.parts) {
                    if (!d.isValid()) continue;
                    if (d.getVehicle() == null) p.addPassenger(d);
                    if (turned) d.setRotation(yaw, 0f);
                    if (Double.isNaN(h) && d.getVehicle() != null) h = d.getLocation().getY() - p.getLocation().getY();
                }
                if (turned) s.lastYaw = yaw;
                // The riding height changes with the pose (sneaking), so the pieces are shifted to match.
                if (!Double.isNaN(h) && (Double.isNaN(s.rideHeight) || Math.abs(h - s.rideHeight) > 0.01)) {
                    s.rideHeight = h;
                    shape(s, rideOffset(s), 2);
                }
            } else {
                Location at = p.getLocation();
                at.setYaw(yaw);
                at.setPitch(0);
                for (BlockDisplay d : s.parts) if (d.isValid()) d.teleport(at);
            }
        }
    }

    // ------------------------------------------------------------ listeners

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        if (!e.getDismounted().getScoreboardTags().contains(SEAT_TAG)) return;
        State s = states.get(e.getEntity().getUniqueId());
        if (s != null && s.lifted && !s.busy) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        remove(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) {
            if (!en.getScoreboardTags().contains(TAG)) continue;
            boolean ours = false;
            for (State s : states.values()) {
                if (s.seat == en || s.parts.contains(en)) { ours = true; break; }
            }
            if (!ours) en.remove();
        }
    }
}
