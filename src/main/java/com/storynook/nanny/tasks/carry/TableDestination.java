package com.storynook.nanny.tasks.carry;

import com.storynook.Event_Listeners.Changing;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.furniture.changingtable.ChangingTable;
import com.storynook.furniture.changingtable.ChangingTableRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class TableDestination implements CarryDestination {

    /**
     * Holds the {@link Plugin} reference rather than the registry directly,
     * because the destinations are constructed inside {@code NannyManager.init()}
     * — which runs BEFORE {@code Plugin.onEnable} initialises the furniture
     * registries. A constructor-time registry lookup would capture null and
     * findNearest/deposit would silently fail forever. Resolving via the
     * plugin at each call works once onEnable completes.
     */
    private final Plugin plugin;

    public TableDestination(Plugin plugin) {
        this.plugin = plugin;
    }

    private ChangingTableRegistry registry() {
        return plugin != null ? plugin.getChangingTableRegistry() : null;
    }

    @Override public String id() { return "table"; }
    @Override public Capability requiredCapability() { return Capability.BASIC_CARE; }

    @Override
    public int priority(PlayerStats stats, NannyData data, Player ward) {
        if (stats == null || data == null || ward == null) return -1;
        // Already mid-change — let ChangeTask hold the latch
        if (Changing.isNannyChangeInProgress(ward.getUniqueId())) return -1;
        int thresh = data.getChangeThreshold();
        boolean dirty = stats.getDiaperWetness() > thresh
                     || stats.getDiaperFullness() > thresh;
        if (!dirty) return -1;
        int p = 95;
        if (stats.getDiaperWetness() >= 100 || stats.getDiaperFullness() >= 100) p += 5;
        return p;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID wardId) {
        ChangingTableRegistry r = registry();
        if (r == null || origin == null) return null;
        ChangingTable t = r.findNearestAvailable(origin, radius);
        if (t == null) return null;
        Location dest = new Location(origin.getWorld(),
                t.anchorX() + 0.5, t.anchorY(), t.anchorZ() + 0.5);
        return new Target(dest, t.id());
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player ward, Target target) {
        ChangingTableRegistry r = registry();
        if (r == null || target == null) return false;
        UUID tableId = (UUID) target.opaqueId();
        ChangingTable t = r.findById(tableId);
        if (t == null) return false;                                  // table broken
        // recordOccupancy takes (wardUuid, tableId, placerUuid, armorStandUuid).
        // armorStandUuid is a placeholder — the seat ArmorStand is created by
        // the listener's existing seat-placement path; for a carry deposit we
        // pass UUID.randomUUID() and the listener will reconcile on the next
        // interaction with the table.
        r.recordOccupancy(ward.getUniqueId(), tableId,
                nanny.getData().getOwnerUUID(), UUID.randomUUID());
        ward.teleport(target.location());
        return true;
    }
}
