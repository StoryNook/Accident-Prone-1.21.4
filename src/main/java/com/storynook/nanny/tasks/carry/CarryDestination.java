package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Strategy describing one furniture destination the Nanny can carry a little
 * to. Three implementations: TableDestination, CribDestination,
 * ToiletDestination.
 *
 * <p>Stateless. Implementations may consult registries but must not mutate
 * shared state outside the {@link #deposit} path. The owning CarryTask
 * drives phase / lifecycle.
 */
public interface CarryDestination {

    /** Stable identifier — "table" | "crib" | "toilet". Used in event logs + chat keys. */
    String id();

    /**
     * @return priority for this destination this tick, or -1 if not applicable
     *         for this little right now (e.g. little is not dirty, little is already
     *         on a toilet, etc.).
     */
    int priority(PlayerStats stats, NannyData data, Player little);

    /** Which Nanny capability must be allowed for this destination type. */
    Capability requiredCapability();

    /**
     * Find the nearest available destination of this type within
     * {@code radius} blocks of {@code origin} (typically the little's location).
     *
     * @return a Target carrying the destination Location + an opaque id, or
     *         null if no available furniture of this type in range.
     */
    Target findNearest(Location origin, int radius, UUID littleId);

    /**
     * Same as {@link #findNearest(Location, int, UUID)} but with the Nanny and the little, for
     * destinations whose search depends on her home. The default ignores both.
     */
    default Target findNearest(Location origin, int radius, UUID littleId, NannyData data, Player little) {
        return findNearest(origin, radius, littleId);
    }

    /**
     * Place the little at the destination. The caller has already dismounted
     * the little from the Nanny. Implementations record occupancy / mark on-
     * toilet / addPassenger as appropriate.
     *
     * @return true on successful deposit, false if the target became invalid
     *         (broken, occupied) since {@link #findNearest} returned it.
     */
    boolean deposit(NannyEntity nanny, Player little, Target target);

    /** Destination + opaque key returned from {@link #findNearest}. */
    record Target(Location location, Object opaqueId) {}

    /**
     * Deposit arrival range — strict (carry settles into DEPOSITING the moment
     * the Nanny crosses this distance from the target, expressed as squared
     * blocks). Default 3 blocks (9.0). Toilet overrides to 1.5 (2.25) for
     * smoother visual placement.
     */
    default double arrivalDistSqStrict() { return 9.0; }

    /**
     * Deposit arrival range — settled fallback (used when Citizens nav has
     * stopped and the Nanny is at least within this range). Default 5 blocks
     * (25.0). Toilet overrides to 2.5 (6.25).
     */
    default double arrivalDistSqSettled() { return 25.0; }
}
