package com.storynook.furniture.toilet;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.Location;

/**
 * Registry of known toilets — water cauldrons with iron trapdoors directly
 * above them. Discovery is passive (see ToiletDiscoveryListener, added in a
 * follow-up task); on server restart the registry rebuilds itself as players
 * reload chunks / interact with toilets.
 *
 * <p>Occupancy is delegated to the caller's predicate so the registry doesn't
 * depend on Plugin directly — in production the predicate cross-references
 * {@code Plugin.playersOnToilet}, in tests it's a fake.
 */
public final class ToiletRegistry {

    private final Map<String, ToiletEntry> byKey = new ConcurrentHashMap<>();
    private final Predicate<ToiletEntry> occupiedOracle;

    public ToiletRegistry(Predicate<ToiletEntry> occupiedOracle) {
        this.occupiedOracle = (occupiedOracle != null) ? occupiedOracle : (e -> false);
    }

    public void register(ToiletEntry entry) {
        if (entry == null) return;
        byKey.put(entry.key(), entry);
    }

    public void unregister(ToiletEntry entry) {
        if (entry == null) return;
        byKey.remove(entry.key());
    }

    public boolean isOccupied(ToiletEntry entry) {
        return entry != null && occupiedOracle.test(entry);
    }

    public int size() { return byKey.size(); }

    public Collection<ToiletEntry> all() { return byKey.values(); }

    /**
     * @return the nearest registered toilet within {@code radius} blocks of
     *         {@code origin} that is in the same world and is not currently
     *         occupied. Null if none.
     */
    public ToiletEntry findNearestAvailable(Location origin, int radius) {
        if (origin == null || origin.getWorld() == null) return null;
        String worldName = origin.getWorld().getName();
        double radiusSq = (double) radius * radius;
        ToiletEntry best = null;
        double bestSq = Double.MAX_VALUE;
        for (ToiletEntry e : byKey.values()) {
            if (!worldName.equals(e.worldName())) continue;
            if (isOccupied(e)) continue;
            double dx = e.x() + 0.5 - origin.getX();
            double dy = e.y()       - origin.getY();
            double dz = e.z() + 0.5 - origin.getZ();
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > radiusSq) continue;
            if (d2 < bestSq) { bestSq = d2; best = e; }
        }
        return best;
    }
}
