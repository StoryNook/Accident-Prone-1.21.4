package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.furniture.toilet.ToiletEntry;
import com.storynook.furniture.toilet.ToiletRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class ToiletDestination implements CarryDestination {

    private final ToiletRegistry registry;
    /** Test seam — production wires `wardId -> plugin.isOnToilet(wardId)`. */
    private final Predicate<UUID> isWardOnToilet;
    /** Test seam — production passes the real Plugin so deposit can mark on-toilet. */
    private final Plugin plugin;

    public ToiletDestination(ToiletRegistry registry, Predicate<UUID> isWardOnToilet, Plugin plugin) {
        this.registry = registry;
        this.isWardOnToilet = (isWardOnToilet != null) ? isWardOnToilet : (id -> false);
        this.plugin = plugin;
    }

    /** Test-only constructor — no Plugin reference, deposit() will skip markOnToilet. */
    public ToiletDestination(ToiletRegistry registry, Predicate<UUID> isWardOnToilet) {
        this(registry, isWardOnToilet, null);
    }

    @Override public String id() { return "toilet"; }
    @Override public Capability requiredCapability() { return Capability.BASIC_CARE; }

    @Override
    public int priority(PlayerStats stats, NannyData data, Player ward) {
        if (stats == null || ward == null) return -1;
        if (isWardOnToilet.test(ward.getUniqueId())) return -1;
        double b = stats.getBladder();
        double w = stats.getBowels();
        if (b < 90 && w < 90) return -1;
        int p = 100;
        if (b >= 99 || w >= 99) p += 10;
        return p;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID wardId) {
        if (registry == null || origin == null) return null;
        ToiletEntry e = registry.findNearestAvailable(origin, radius);
        if (e == null) return null;
        World w = Bukkit.getWorld(e.worldName());
        if (w == null) return null;
        return new Target(e.toLocation(w), e);
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player ward, Target target) {
        if (target == null) return false;
        ToiletEntry e = (ToiletEntry) target.opaqueId();
        if (registry != null && registry.isOccupied(e)) return false;
        World w = Bukkit.getWorld(e.worldName());
        if (w == null) return false;
        Location seat = new Location(w, e.x() + 0.5, e.y() + 0.4, e.z() + 0.5);
        ward.teleport(seat);
        if (plugin != null) {
            plugin.markOnToilet(ward.getUniqueId());
        }
        return true;
    }
}
