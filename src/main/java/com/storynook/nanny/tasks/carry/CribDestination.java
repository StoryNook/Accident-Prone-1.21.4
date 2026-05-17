package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.furniture.Crib;
import com.storynook.furniture.CribRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class CribDestination implements CarryDestination {

    private final CribRegistry registry;

    public CribDestination(CribRegistry registry) {
        this.registry = registry;
    }

    @Override public String id() { return "crib"; }
    @Override public Capability requiredCapability() { return Capability.CRIB_PLACEMENT; }

    @Override
    public int priority(PlayerStats stats, NannyData data, Player ward) {
        if (ward == null) return -1;
        if (ward.getFoodLevel() > 6) return -1;
        if (ward.isInsideVehicle()) return -1;
        if (stats != null && stats.getContainedInCribId() != null) return -1;
        return 60;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID wardId) {
        if (registry == null || origin == null) return null;
        Crib c = registry.findNearestAvailableCrib(origin, radius);
        if (c == null) return null;
        Location dest = c.bedHeadLocation();
        if (dest == null) return null;
        return new Target(dest, c.id());
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player ward, Target target) {
        if (registry == null || target == null) return false;
        UUID cribId = (UUID) target.opaqueId();
        Crib c = registry.findById(cribId);
        if (c == null) return false;
        if (!c.hasBed()) return false;
        Location dest = c.bedHeadLocation();
        if (dest == null) return false;
        ward.teleport(dest);
        registry.containWard(ward.getUniqueId(), cribId);
        return true;
    }
}
