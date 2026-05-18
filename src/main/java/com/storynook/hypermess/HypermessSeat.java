package com.storynook.hypermess;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;
import java.util.logging.Logger;

/**
 * A live "hypermess" visual: one invisible marker ArmorStand the player
 * is mounted on, plus five tapered BlockDisplay layers (snug white
 * waistband on top, four progressively-wider brown wool layers hanging
 * below) that ride as additional passengers so they follow on vanilla
 * teleport.
 *
 * Spawn order matters (wrong order = visible flicker):
 *   1. Spawn seat ArmorStand at feet+SEAT_Y_OFFSET.
 *   2. Spawn the five BlockDisplays at the seat's location.
 *   3. seat.addPassenger(player).
 *   4. seat.addPassenger(layer) for each of the 5 layers.
 */
public final class HypermessSeat {

    // ---- tunable constants (expect in-game tuning) ----
    /**
     * Seat Y offset above the player's feet. small+marker armor stand
     * mounts the passenger at approximately seat.y+0.4, so a seat at
     * feet-0.4 puts the player back at their original feet position.
     * The diaper layers then go ABOVE the seat (between the player's
     * feet and hips).
     */
    static final double SEAT_Y_OFFSET = -0.4;
    static final Material WAISTBAND_MATERIAL = Material.WHITE_WOOL;
    static final Material SAG_MATERIAL = Material.BROWN_WOOL;
    // ---------------------------------------------------

    /**
     * Five tapered layers describing the diaper silhouette. With the
     * seat at feet-0.4 and the small-marker mount offset of ~+0.4, the
     * player renders at their original feet height. The diaper spans
     * feet to feet+0.6 (hip level): L5 bottom rests on the floor, L1
     * waistband caps it at the hip.
     *
     * yBase is the BOTTOM face of each layer relative to the seat
     * (which sits at feet-0.4). So `seat + yBase = absolute world Y`.
     * Layer 5 bottom: yBase=0.4 → absolute = feet (= floor surface).
     * Layer 1 top:    yBase=0.90+height=0.10 → absolute = feet+0.6.
     */
    private static final LayerGeom[] LAYERS = new LayerGeom[] {
        new LayerGeom(Material.WHITE_WOOL,        0.40f, 0.10f, 0.90f), // snug waistband at hip
        new LayerGeom(Material.LIGHT_GRAY_WOOL,   0.55f, 0.15f, 0.75f), // first hint of staining
        new LayerGeom(Material.BROWN_WOOL,        0.70f, 0.15f, 0.60f), // clearly stained
        new LayerGeom(Material.BROWN_TERRACOTTA,  0.85f, 0.10f, 0.50f), // deeper baked-on stain
        new LayerGeom(Material.MUD,               1.00f, 0.10f, 0.40f), // wet lumpy overflow on floor
    };

    private static final Logger LOG = Logger.getLogger("AccidentProne-Hypermess");

    private final UUID ownerUuid;
    private final ArmorStand seat;
    private final BlockDisplay[] layers;

    private HypermessSeat(UUID ownerUuid, ArmorStand seat, BlockDisplay[] layers) {
        this.ownerUuid = ownerUuid;
        this.seat = seat;
        this.layers = layers;
    }

    public UUID getOwnerUuid() { return ownerUuid; }
    public ArmorStand getSeat() { return seat; }

    public static HypermessSeat spawn(Player player, HypermessPdcKeys pdc) {
        if (player == null || !player.isOnline()) {
            LOG.warning("[Hypermess] spawn aborted: player null or offline");
            return null;
        }
        if (player.getWorld() == null) {
            LOG.warning("[Hypermess] spawn aborted for " + player.getName() + ": world is null");
            return null;
        }

        // If the player is already a passenger of something else (toilet
        // armor stand, vehicle, mount), eject them first so our addPassenger
        // call below succeeds. Without this the mount silently fails and
        // the player never gets stuck.
        org.bukkit.entity.Entity existingVehicle = player.getVehicle();
        if (existingVehicle != null) {
            LOG.info("[Hypermess] " + player.getName() + " was a passenger of "
                + existingVehicle.getType() + " (uuid=" + existingVehicle.getUniqueId()
                + ") at hypermess spawn time; ejecting before mount.");
            try { existingVehicle.eject(); } catch (Throwable t) {
                LOG.warning("[Hypermess] eject of existing vehicle failed: " + t);
            }
        }

        Location feet = player.getLocation();
        Location seatLoc = feet.clone().add(0, SEAT_Y_OFFSET, 0);
        org.bukkit.World world = feet.getWorld();
        UUID owner = player.getUniqueId();

        // 1. Seat ArmorStand
        ArmorStand seat;
        try {
            // small+marker armor stand. Original successful test used
            // this; the non-small variant (without setSmall) mounts the
            // passenger with a different Y offset that buries them.
            seat = world.spawn(seatLoc, ArmorStand.class, s -> {
                s.setVisible(false);
                s.setGravity(false);
                s.setMarker(true);
                s.setSmall(true);
                s.setSilent(true);
                s.setInvulnerable(true);
                s.setBasePlate(false);
                s.setRemoveWhenFarAway(false);
                tag(s, pdc, owner, HypermessPdcKeys.ROLE_SEAT);
            });
        } catch (Throwable t) {
            LOG.warning("[Hypermess] world.spawn(ArmorStand) failed for "
                + player.getName() + " at " + seatLoc + ": " + t);
            return null;
        }

        // 2. Spawn the 5 tapered BlockDisplay layers.
        BlockDisplay[] layers = new BlockDisplay[LAYERS.length];
        for (int i = 0; i < LAYERS.length; i++) {
            final LayerGeom g = LAYERS[i];
            final String role = (i == 0) ? HypermessPdcKeys.ROLE_WAISTBAND
                                         : HypermessPdcKeys.ROLE_SAG;
            try {
                layers[i] = world.spawn(seatLoc, BlockDisplay.class, d -> {
                    d.setBlock(g.material.createBlockData());
                    d.setTransformation(new Transformation(
                        new Vector3f(-g.width / 2f, g.yBase, -g.width / 2f),
                        new Quaternionf(new AxisAngle4f(0, 0, 1, 0)),
                        new Vector3f(g.width, g.height, g.width),
                        new Quaternionf(new AxisAngle4f(0, 0, 1, 0))));
                    d.setInterpolationDuration(0);
                    d.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
                    tag(d, pdc, owner, role);
                });
            } catch (Throwable t) {
                LOG.warning("[Hypermess] world.spawn(BlockDisplay layer " + i + ") failed for "
                    + player.getName() + ": " + t);
                // Clean up anything we did spawn before bailing.
                for (int j = 0; j < i; j++) {
                    try { layers[j].remove(); } catch (Throwable ignored) {}
                }
                seat.remove();
                return null;
            }
        }

        // 3. Mount player FIRST, then add the displays as extra passengers.
        boolean playerMounted = seat.addPassenger(player);
        if (!playerMounted) {
            // Vanilla refused the mount. Log everything we know so the
            // next playtest tells us why (we already ejected an existing
            // vehicle above, so the usual cause is something more exotic).
            LOG.warning("[Hypermess] seat.addPassenger(" + player.getName()
                + ") returned false; player.getVehicle()="
                + (player.getVehicle() == null ? "null" : player.getVehicle().getType())
                + ", player.isInsideVehicle()=" + player.isInsideVehicle()
                + ", gameMode=" + player.getGameMode()
                + ", seatLoc=" + seatLoc);
            for (BlockDisplay layer : layers) {
                try { layer.remove(); } catch (Throwable ignored) {}
            }
            seat.remove();
            return null;
        }
        for (BlockDisplay layer : layers) {
            seat.addPassenger(layer);
        }

        // Diagnostic: log where the player actually ended up after the
        // mount so we can derive the true small+marker mount Y offset
        // empirically rather than guessing. Remove after geometry is dialed in.
        final Location debugFeetBefore = feet;
        final Location debugSeat = seatLoc;
        org.bukkit.Bukkit.getScheduler().runTask(player.getServer().getPluginManager().getPlugin("Accident-Prone"), () -> {
            try {
                Location after = player.getLocation();
                LOG.info("[Hypermess] mount geometry for " + player.getName()
                    + ": feet before mount y=" + String.format("%.3f", debugFeetBefore.getY())
                    + ", seat y=" + String.format("%.3f", debugSeat.getY())
                    + ", player y after mount=" + String.format("%.3f", after.getY())
                    + " (delta from seat=" + String.format("%.3f", after.getY() - debugSeat.getY()) + ")");
            } catch (Throwable ignored) {}
        });

        return new HypermessSeat(owner, seat, layers);
    }

    private static void tag(org.bukkit.entity.Entity e, HypermessPdcKeys pdc, UUID owner, String role) {
        e.getPersistentDataContainer().set(pdc.ownerUuid, HypermessPdcKeys.STRING, owner.toString());
        e.getPersistentDataContainer().set(pdc.role, HypermessPdcKeys.STRING, role);
    }

    /** Eject passengers and remove the seat + every layer. Safe to call repeatedly. */
    public void dispose() {
        try { if (seat != null) seat.eject(); } catch (Throwable ignored) {}
        if (layers != null) {
            for (BlockDisplay layer : layers) {
                try { if (layer != null) layer.remove(); } catch (Throwable ignored) {}
            }
        }
        try { if (seat != null) seat.remove(); } catch (Throwable ignored) {}
    }

    /**
     * Optional per-tick re-anchor of the BlockDisplay layers to the
     * seat's current location. Fallback path if the passenger-stack
     * rendering isn't smooth in 1.21.4. Called from HypermessManager.tick().
     */
    public void reanchor() {
        // No-op: layers ride as passengers; vanilla moves them with the seat.
    }

    private static final class LayerGeom {
        final Material material;
        final float width;   // extent in x and z
        final float height;  // extent in y
        final float yBase;   // bottom face of the layer relative to the seat

        LayerGeom(Material material, float width, float height, float yBase) {
            this.material = material;
            this.width = width;
            this.height = height;
            this.yBase = yBase;
        }
    }
}
