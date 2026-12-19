package com.storynook.nanny;

import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import com.storynook.nanny.home.HomeMap;

/**
 * Where she stands to work at a block. A task aims at the chest, hive, furnace, crafting table or
 * cauldron itself; walking "to" a solid block ends with her standing on top of it. This gives the
 * free spot next to it instead.
 *
 * <p>First the free spot right beside it (on its level or up to two lower). When there is none (a
 * chest three or four blocks up in a stack, a shelf with no floor beside it), the nearest floor spot
 * within reach of it, found by {@link StandSpots}, like a player standing on the floor opening a
 * chest above his head. The answer is cached per block for {@link #CACHE_MS}, so the search runs
 * once per container, not once per tick.
 */
public final class StandBeside {

    private StandBeside() {}

    private static final BlockFace[] SIDES = {BlockFace.SOUTH, BlockFace.NORTH, BlockFace.EAST, BlockFace.WEST};
    /** How long a found spot (or "none") is remembered. */
    static final long CACHE_MS = 30_000L;
    private static final int CACHE_MAX = 512;

    /** Feet block of the spot, or {@code NONE} marker; with the time it expires. */
    private record Spot(int x, int y, int z, boolean found, long until) {}

    private static final ConcurrentHashMap<String, Spot> CACHE = new ConcurrentHashMap<>();

    /** The spot beside the target when it is something she works AT; otherwise the target itself. */
    public static Location of(Location target) {
        try {
            if (target == null || target.getWorld() == null) return target;
            Block block = target.getBlock();
            if (!workedFromBeside(block.getType())) return target;
            World world = target.getWorld();
            String key = world.getName() + ":" + block.getX() + "," + block.getY() + "," + block.getZ()
                    + ":" + block.getType().name();
            long now = System.currentTimeMillis();
            Spot cached = CACHE.get(key);
            if (cached == null || cached.until() < now) {
                if (CACHE.size() > CACHE_MAX) CACHE.clear();
                cached = search(block, now);
                CACHE.put(key, cached);
            }
            if (!cached.found()) return target;
            return new Location(world, cached.x() + 0.5, cached.y(), cached.z() + 0.5);
        } catch (RuntimeException e) {
            return target;
        }
    }

    private static Spot search(Block block, long now) {
        long until = now + CACHE_MS;
        // Beside it on its own level, or one or two steps lower (a bee nest on a tree trunk, a chest on a shelf).
        for (int down = 0; down <= 2; down++) {
            for (BlockFace side : SIDES) {
                Block spot = block.getRelative(side).getRelative(BlockFace.DOWN, down);
                if (!spot.isPassable() || spot.isLiquid()) continue;
                if (!spot.getRelative(BlockFace.UP).isPassable()) continue;
                Block floor = spot.getRelative(BlockFace.DOWN);
                if (floor.isPassable() || floor.isLiquid()) continue;
                return new Spot(spot.getX(), spot.getY(), spot.getZ(), true, until);
            }
        }
        // Not beside it: the nearest floor spot a player could reach it from (a chest high in a stack).
        World world = block.getWorld();
        int[] at = StandSpots.find(new StandSpots.Terrain() {
            @Override
            public boolean passable(int x, int y, int z) {
                return world.getBlockAt(x, y, z).isPassable();
            }

            @Override
            public boolean liquid(int x, int y, int z) {
                return world.getBlockAt(x, y, z).isLiquid();
            }
        }, block.getX(), block.getY(), block.getZ());
        if (at == null) return new Spot(0, 0, 0, false, until);
        return new Spot(at[0], at[1], at[2], true, until);
    }

    static boolean workedFromBeside(Material type) {
        if (type == null) return false;
        if (type == Material.CAULDRON) return true;
        // A current washer is a barrier block (the model is a display entity over it); nothing else
        // she works at is a barrier, so the target is always the washer.
        if (type == Material.BARRIER) return true;
        HomeMap.Kind kind = HomeMap.kindOf(type.name());
        return kind == HomeMap.Kind.STORAGE || kind == HomeMap.Kind.FURNACE
                || kind == HomeMap.Kind.CRAFTING_TABLE || kind == HomeMap.Kind.HIVE
                || kind == HomeMap.Kind.WATER;
    }
}
