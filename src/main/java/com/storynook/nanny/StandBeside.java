package com.storynook.nanny;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import com.storynook.nanny.home.HomeMap;

/**
 * Where she stands to work at a block. A task aims at the chest, hive, furnace, crafting table or
 * cauldron itself; walking "to" a solid block ends with her standing on top of it. This gives the
 * free spot next to it instead.
 */
public final class StandBeside {

    private StandBeside() {}

    private static final BlockFace[] SIDES = {BlockFace.SOUTH, BlockFace.NORTH, BlockFace.EAST, BlockFace.WEST};

    /** The spot beside the target when it is something she works AT; otherwise the target itself. */
    public static Location of(Location target) {
        try {
            if (target == null || target.getWorld() == null) return target;
            Block block = target.getBlock();
            if (!workedFromBeside(block.getType())) return target;
            for (BlockFace side : SIDES) {
                Block spot = block.getRelative(side);
                if (!spot.isPassable() || spot.isLiquid()) continue;
                if (!spot.getRelative(BlockFace.UP).isPassable()) continue;
                Block floor = spot.getRelative(BlockFace.DOWN);
                if (floor.isPassable() || floor.isLiquid()) continue;
                return new Location(target.getWorld(), spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            }
            return target;
        } catch (RuntimeException e) {
            return target;
        }
    }

    static boolean workedFromBeside(Material type) {
        if (type == null) return false;
        if (type == Material.CAULDRON) return true;
        HomeMap.Kind kind = HomeMap.kindOf(type.name());
        return kind == HomeMap.Kind.STORAGE || kind == HomeMap.Kind.FURNACE
                || kind == HomeMap.Kind.CRAFTING_TABLE || kind == HomeMap.Kind.HIVE
                || kind == HomeMap.Kind.WATER;
    }
}
