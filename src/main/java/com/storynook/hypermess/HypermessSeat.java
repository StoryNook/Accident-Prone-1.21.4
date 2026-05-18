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
 * is mounted on, plus two BlockDisplay entities (flat bone waistband +
 * drooping brown wool sag) that ride as additional passengers so they
 * follow on vanilla teleport.
 *
 * Spawn order matters (wrong order = visible flicker):
 *   1. Spawn seat at feet+SEAT_Y_OFFSET.
 *   2. Spawn both BlockDisplays at the seat's location.
 *   3. seat.addPassenger(player).
 *   4. seat.addPassenger(waistband), seat.addPassenger(sag).
 */
public final class HypermessSeat {

    // ---- tunable constants (expect in-game tuning during Task 13) ----
    static final double SEAT_Y_OFFSET = -0.4;
    static final Material WAISTBAND_MATERIAL = Material.BONE_BLOCK;
    static final Material SAG_MATERIAL = Material.BROWN_WOOL;
    // ------------------------------------------------------------------

    private static final Logger LOG = Logger.getLogger("AccidentProne-Hypermess");

    private final UUID ownerUuid;
    private final ArmorStand seat;
    private final BlockDisplay waistband;
    private final BlockDisplay sag;

    private HypermessSeat(UUID ownerUuid, ArmorStand seat, BlockDisplay waistband, BlockDisplay sag) {
        this.ownerUuid = ownerUuid;
        this.seat = seat;
        this.waistband = waistband;
        this.sag = sag;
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

        // 2. Waistband — flat bone slab.
        BlockDisplay waistband = world.spawn(seatLoc, BlockDisplay.class, d -> {
            d.setBlock(WAISTBAND_MATERIAL.createBlockData());
            d.setTransformation(new Transformation(
                new Vector3f(-0.5f, 0f, -0.5f),
                new Quaternionf(new AxisAngle4f(0, 0, 1, 0)),
                new Vector3f(1.0f, 0.3f, 1.0f),
                new Quaternionf(new AxisAngle4f(0, 0, 1, 0))));
            d.setInterpolationDuration(0);
            d.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
            tag(d, pdc, owner, HypermessPdcKeys.ROLE_WAISTBAND);
        });

        // 3. Sag — drooping brown wool cube.
        BlockDisplay sag = world.spawn(seatLoc, BlockDisplay.class, d -> {
            d.setBlock(SAG_MATERIAL.createBlockData());
            d.setTransformation(new Transformation(
                new Vector3f(-0.6f, -1.0f, -0.6f),
                new Quaternionf(new AxisAngle4f(0, 0, 1, 0)),
                new Vector3f(1.2f, 1.0f, 1.2f),
                new Quaternionf(new AxisAngle4f(0, 0, 1, 0))));
            d.setInterpolationDuration(0);
            d.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
            tag(d, pdc, owner, HypermessPdcKeys.ROLE_SAG);
        });

        // 4. Mount player FIRST, then add displays as extra passengers.
        boolean playerMounted = seat.addPassenger(player);
        if (!playerMounted) {
            // Vanilla refused the mount. Log everything we know so next
            // playtest tells us why (we already ejected an existing
            // vehicle above, so the usual cause is something more exotic).
            LOG.warning("[Hypermess] seat.addPassenger(" + player.getName()
                + ") returned false; player.getVehicle()="
                + (player.getVehicle() == null ? "null" : player.getVehicle().getType())
                + ", player.isInsideVehicle()=" + player.isInsideVehicle()
                + ", gameMode=" + player.getGameMode()
                + ", seatLoc=" + seatLoc);
            waistband.remove(); sag.remove(); seat.remove();
            return null;
        }
        seat.addPassenger(waistband);
        seat.addPassenger(sag);

        return new HypermessSeat(owner, seat, waistband, sag);
    }

    private static void tag(org.bukkit.entity.Entity e, HypermessPdcKeys pdc, UUID owner, String role) {
        e.getPersistentDataContainer().set(pdc.ownerUuid, HypermessPdcKeys.STRING, owner.toString());
        e.getPersistentDataContainer().set(pdc.role, HypermessPdcKeys.STRING, role);
    }

    /** Eject passengers and remove all three entities. Safe to call repeatedly. */
    public void dispose() {
        try { if (seat != null) seat.eject(); } catch (Throwable ignored) {}
        try { if (waistband != null) waistband.remove(); } catch (Throwable ignored) {}
        try { if (sag != null) sag.remove(); } catch (Throwable ignored) {}
        try { if (seat != null) seat.remove(); } catch (Throwable ignored) {}
    }

    /**
     * Optional per-tick re-anchor of the two BlockDisplays to the seat's
     * current location. Fallback path if the passenger-stack rendering
     * isn't smooth in 1.21.4. Called from HypermessManager.tick() (Task 9).
     */
    public void reanchor() {
        // No-op until Task 10 decides whether we need this path.
    }
}
