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
    public int priority(PlayerStats stats, NannyData data, Player little) {
        if (stats == null || data == null || little == null) return -1;
        // She is letting a laxative fill the diaper, or leaving a stuck little where they sit.
        if (plugin != null && com.storynook.nanny.HyperMessWait.waiting(plugin, data, stats, little)) return -1;
        // Already mid-change — let ChangeTask hold the latch
        if (Changing.isNannyChangeInProgress(little.getUniqueId())) return -1;
        // Already laid on a table — ChangeTask performs the change in place
        // (with its table speed boost). Re-carrying a seated little would re-mount
        // them while invisible and orphan the lie-down clone on the table.
        ChangingTableRegistry seated = registry();
        if (seated != null && seated.isLittleOnTable(little.getUniqueId())) return -1;
        int thresh = data.getChangeThreshold();
        boolean dirty = stats.getDiaperWetness() > thresh
                     || stats.getDiaperFullness() > thresh;
        if (!dirty) return -1;
        // Only carry them there when she is really going to change them. During a diaper punishment
        // she waits until the diaper is both wet and messy, and a little may be refusing a change:
        // without this she laid them on the table and walked off.
        if (stats.isDiaperPunishment()
                && !(stats.getDiaperWetness() >= 100 && stats.getDiaperFullness() >= 100)) return -1;
        try {
            com.storynook.nanny.NannyCareEngine engine = plugin == null || plugin.getNannyManager() == null
                    ? null : plugin.getNannyManager().getCareEngine();
            if (engine != null && !stats.isDiaperPunishment() && !engine.shouldChangeLittle(data, stats, little)) return -1;
            // She finds out that a change is due by checking (see DiaperCheckTask): no carrying before she has looked.
            if (engine != null && !stats.isDiaperPunishment() && engine.getDiaperChecks() != null
                    && engine.getDiaperChecks().mustCheckFirst(data, little, stats)) return -1;
        } catch (RuntimeException e) {
            // keep the old behaviour when the check itself fails
        }
        int p = 95;
        // +20 (matching ChangeTask's full-fill bonus) so carry-to-table stays
        // above the in-place ChangeTask (90+20=110) at full fill — otherwise a
        // maxed little gets changed where they stand instead of on the table.
        if (stats.getDiaperWetness() >= 100 || stats.getDiaperFullness() >= 100) p += 20;
        return p;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID littleId) {
        ChangingTableRegistry r = registry();
        if (r == null || origin == null) return null;
        ChangingTable t = r.findNearestAvailable(origin, radius);
        if (t == null) {
            if (plugin != null) plugin.getLogger().fine(
                "[carry] no changing table within " + radius + " of little " + littleId);
            return null;
        }
        Location dest = new Location(origin.getWorld(),
                t.anchorX() + 0.5, t.anchorY(), t.anchorZ() + 0.5);
        return new Target(dest, t.id());
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player little, Target target) {
        ChangingTableRegistry r = registry();
        if (r == null || target == null) return false;
        UUID tableId = (UUID) target.opaqueId();
        ChangingTable t = r.findById(tableId);
        if (t == null) return false;                                  // table broken
        // Route through the listener's shared seat path (LaydownPoseNpc clone,
        // sleeping pose, seat anchors, occupancy record with the correct null
        // armorStand UUID). Replicating the teleport here would leave the
        // listener's per-little maps unmanaged and break sneak-to-exit / release.
        com.storynook.furniture.changingtable.ChangingTableListener listener =
                (plugin != null) ? plugin.getChangingTableListener() : null;
        if (listener == null) return false;
        return listener.seatLittleForCarry(little, t, nanny.getData().getOwnerUUID());
    }
}
