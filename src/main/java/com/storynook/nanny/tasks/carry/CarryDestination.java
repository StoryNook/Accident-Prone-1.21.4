package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Strategy describing one furniture destination the Nanny can carry a ward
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
     *         for this ward right now (e.g. ward is not dirty, ward is already
     *         on a toilet, etc.).
     */
    int priority(PlayerStats stats, NannyData data, Player ward);

    /** Which Nanny capability must be allowed for this destination type. */
    Capability requiredCapability();

    /**
     * Find the nearest available destination of this type within
     * {@code radius} blocks of {@code origin} (typically the ward's location).
     *
     * @return a Target carrying the destination Location + an opaque id, or
     *         null if no available furniture of this type in range.
     */
    Target findNearest(Location origin, int radius, UUID wardId);

    /**
     * Place the ward at the destination. The caller has already dismounted
     * the ward from the Nanny. Implementations record occupancy / mark on-
     * toilet / addPassenger as appropriate.
     *
     * @return true on successful deposit, false if the target became invalid
     *         (broken, occupied) since {@link #findNearest} returned it.
     */
    boolean deposit(NannyEntity nanny, Player ward, Target target);

    /** Destination + opaque key returned from {@link #findNearest}. */
    record Target(Location location, Object opaqueId) {}
}
