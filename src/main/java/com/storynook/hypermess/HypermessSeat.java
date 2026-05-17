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

    /**
     * Spawn body lives in Task 10. For now, returns null so the manager
     * can compile against the signature without producing live entities.
     */
    public static HypermessSeat spawn(Player player, HypermessPdcKeys pdc) {
        return null;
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
