package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.furniture.Crib;
import com.storynook.furniture.CribRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class CribDestination implements CarryDestination {

    /** See {@link TableDestination} for the same init-order rationale. */
    private final Plugin plugin;

    public CribDestination(Plugin plugin) {
        this.plugin = plugin;
    }

    private CribRegistry registry() {
        return plugin != null ? plugin.getCribRegistry() : null;
    }

    @Override public String id() { return "crib"; }
    @Override public Capability requiredCapability() { return Capability.CRIB_PLACEMENT; }

    @Override
    public int priority(PlayerStats stats, NannyData data, Player little) {
        if (little == null) return -1;
        if (little.getFoodLevel() > 6) return -1;
        if (little.isInsideVehicle()) return -1;
        if (stats != null && stats.getContainedInCribId() != null) return -1;
        return 60;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID littleId) {
        CribRegistry r = registry();
        if (r == null || origin == null) return null;
        Crib c = r.findNearestAvailableCrib(origin, radius);
        if (c == null) {
            if (plugin != null) plugin.getLogger().fine(
                "[carry] no crib within " + radius + " of little " + littleId);
            return null;
        }
        Location dest = c.bedHeadLocation();
        if (dest == null) return null;
        return new Target(dest, c.id());
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player little, Target target) {
        CribRegistry r = registry();
        if (r == null || target == null) return false;
        UUID cribId = (UUID) target.opaqueId();
        Crib c = r.findById(cribId);
        if (c == null) return false;
        if (!c.hasBed()) return false;
        Location dest = c.bedHeadLocation();
        if (dest == null) return false;
        little.teleport(dest);
        r.containLittle(little.getUniqueId(), cribId);
        return true;
    }
}
