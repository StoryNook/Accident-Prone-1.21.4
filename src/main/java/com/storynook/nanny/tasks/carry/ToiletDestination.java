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

    /** See {@link TableDestination} for the same init-order rationale. */
    private final Plugin plugin;
    /** Test seam — production wires `wardId -> plugin.isOnToilet(wardId)`. */
    private final Predicate<UUID> isWardOnToilet;

    public ToiletDestination(Plugin plugin, Predicate<UUID> isWardOnToilet) {
        this.plugin = plugin;
        this.isWardOnToilet = (isWardOnToilet != null) ? isWardOnToilet : (id -> false);
    }

    private ToiletRegistry registry() {
        return plugin != null ? plugin.getToiletRegistry() : null;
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
        ToiletRegistry r = registry();
        if (r == null || origin == null) return null;
        ToiletEntry e = r.findNearestAvailable(origin, radius);
        if (e == null) return null;
        World w = Bukkit.getWorld(e.worldName());
        if (w == null) return null;
        return new Target(e.toLocation(w), e);
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player ward, Target target) {
        ToiletRegistry r = registry();
        if (target == null) return false;
        ToiletEntry e = (ToiletEntry) target.opaqueId();
        if (r != null && r.isOccupied(e)) return false;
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
