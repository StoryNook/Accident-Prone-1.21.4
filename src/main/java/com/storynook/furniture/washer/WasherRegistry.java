package com.storynook.furniture.washer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * The washers in loaded chunks, indexed by id, by chunk and by their barrier block. Entries come in
 * when a chunk's entities load and go out when the chunk unloads. No Bukkit types, so it is
 * unit-testable.
 */
public final class WasherRegistry {

    private final Map<UUID, Washer> byId = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> byChunk = new ConcurrentHashMap<>();
    private final Map<String, UUID> byBlock = new ConcurrentHashMap<>();

    public void register(Washer w) {
        Washer old = byId.put(w.id(), w);
        if (old != null) byBlock.remove(blockKey(old.worldName(), old.x(), old.y(), old.z()));
        byChunk.computeIfAbsent(chunkKey(w.worldName(), w.x() >> 4, w.z() >> 4),
                k -> ConcurrentHashMap.newKeySet()).add(w.id());
        byBlock.put(blockKey(w.worldName(), w.x(), w.y(), w.z()), w.id());
    }

    public void unregister(UUID id) {
        Washer w = byId.remove(id);
        if (w == null) return;
        Set<UUID> set = byChunk.get(chunkKey(w.worldName(), w.x() >> 4, w.z() >> 4));
        if (set != null) set.remove(id);
        byBlock.remove(blockKey(w.worldName(), w.x(), w.y(), w.z()), id);
    }

    public Washer findById(UUID id) {
        return id == null ? null : byId.get(id);
    }

    public Washer findByBlock(String world, int x, int y, int z) {
        UUID id = byBlock.get(blockKey(world, x, y, z));
        return id == null ? null : byId.get(id);
    }

    public Collection<Washer> all() {
        return new ArrayList<>(byId.values());
    }

    public int size() {
        return byId.size();
    }

    public Collection<Washer> inChunk(String world, int cx, int cz) {
        Set<UUID> ids = byChunk.get(chunkKey(world, cx, cz));
        ArrayList<Washer> out = new ArrayList<>();
        if (ids == null) return out;
        for (UUID id : ids) {
            Washer w = byId.get(id);
            if (w != null) out.add(w);
        }
        return out;
    }

    /** Forget every washer of a chunk; returns the ones that were registered. */
    public Collection<Washer> unregisterChunk(String world, int cx, int cz) {
        Collection<Washer> gone = inChunk(world, cx, cz);
        for (Washer w : gone) unregister(w.id());
        byChunk.remove(chunkKey(world, cx, cz));
        return gone;
    }

    /** The nearest washer within {@code radius} (block centres) that {@code accept} lets through; null if none. */
    public Washer findNearest(String world, double ox, double oy, double oz, double radius, Predicate<Washer> accept) {
        double bestSq = radius * radius;
        Washer best = null;
        for (Washer w : byId.values()) {
            if (!world.equals(w.worldName())) continue;
            double dx = w.x() + 0.5 - ox, dy = w.y() + 0.5 - oy, dz = w.z() + 0.5 - oz;
            double d = dx * dx + dy * dy + dz * dz;
            if (d > bestSq) continue;
            if (accept != null && !accept.test(w)) continue;
            bestSq = d;
            best = w;
        }
        return best;
    }

    private static String chunkKey(String world, int cx, int cz) {
        return world + "|" + cx + "|" + cz;
    }

    private static String blockKey(String world, int x, int y, int z) {
        return world + "|" + x + "|" + y + "|" + z;
    }
}
