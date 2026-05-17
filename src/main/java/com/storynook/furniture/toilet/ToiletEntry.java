package com.storynook.furniture.toilet;

import org.bukkit.Location;
import org.bukkit.World;

/**
 * One discovered toilet — a water cauldron with an iron trapdoor directly
 * above it. The cauldron block coordinates are the identity.
 */
public record ToiletEntry(String worldName, int x, int y, int z) {

    public String key() {
        return worldName + "," + x + "," + y + "," + z;
    }

    /** @return the centre of the cauldron block in the live world, or null if the world is unloaded. */
    public Location toLocation(World world) {
        return world == null ? null : new Location(world, x + 0.5, y, z + 0.5);
    }
}
