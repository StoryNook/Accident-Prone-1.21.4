package com.storynook.furniture;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.Player;

/**
 * Keeps a bed's "occupied" mark honest. An NPC lying down marks the bed occupied, and nothing
 * clears it when she gets up, after which no player can sleep in it ("this bed is occupied").
 */
public final class BedState {

    private BedState() {}

    /** Clears the occupied mark on both halves of the bed at this spot when nobody is sleeping there. */
    public static void freeIfEmpty(Location at) {
        try {
            if (at == null || at.getWorld() == null) return;
            Block block = at.getBlock();
            if (!(block.getBlockData() instanceof Bed bed)) return;
            for (Player p : at.getWorld().getPlayers()) {
                if (p.isSleeping() && p.getLocation().distanceSquared(at) < 6.25) return;
            }
            clear(block);
            BlockFace toOther = bed.getPart() == Bed.Part.HEAD ? bed.getFacing().getOppositeFace() : bed.getFacing();
            clear(block.getRelative(toOther));
        } catch (RuntimeException e) {
            // a bed is never worth an error
        }
    }

    private static void clear(Block block) {
        if (block.getBlockData() instanceof Bed bed && bed.isOccupied()) {
            // The plain API can read the mark but not set it, so the state is rewritten as text.
            String state = block.getBlockData().getAsString().replace("occupied=true", "occupied=false");
            block.setBlockData(org.bukkit.Bukkit.createBlockData(state), false);
        }
    }
}
