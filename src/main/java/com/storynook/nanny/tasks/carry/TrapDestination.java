package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyManager;
import com.storynook.nanny.home.SwitchBook;
import com.storynook.nanny.house.TrapService;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Carry a little into the honey-block trap the owner ordered, close it and
 * leave them there. The order stays until the little is put in (or it runs
 * out after three minutes).
 */
public final class TrapDestination implements CarryDestination {

    /** Resolved at each call: the manager is built before the plugin has finished starting. */
    private final Plugin plugin;

    public TrapDestination(Plugin plugin) {
        this.plugin = plugin;
    }

    private NannyManager manager() {
        return plugin != null ? plugin.getNannyManager() : null;
    }

    private TrapService service() {
        NannyManager m = manager();
        return m != null ? m.getTrapService() : null;
    }

    @Override public String id() { return "trap"; }
    @Override public Capability requiredCapability() { return Capability.TRAP_USE; }

    @Override
    public int priority(PlayerStats stats, NannyData data, Player little) {
        TrapService s = service();
        if (s == null || little == null || data == null) return -1;
        TrapService.Order o = s.orderFor(little.getUniqueId());
        if (o == null || !o.nanny().equals(data.getNannyUUID())) return -1;
        if (little.isInsideVehicle()) return -1;
        return 70;
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID littleId) {
        TrapService s = service();
        NannyManager m = manager();
        if (s == null || m == null || littleId == null) return null;
        TrapService.Order o = s.orderFor(littleId);
        if (o == null) return null;
        NannyData data = m.getAllNannies().get(o.nanny());
        SwitchBook.Entry trap = data == null ? null : s.trapFor(data, origin);
        World world = data == null || data.getHomeWorld() == null ? null
                : plugin.getServer().getWorld(data.getHomeWorld());
        if (trap == null || world == null) {
            s.clearOrder(littleId);
            return null;
        }
        com.storynook.nanny.home.HomeMap.Pos spot = trap.cell.get(0);
        return new Target(new Location(world, spot.x + 0.5, spot.y, spot.z + 0.5), trap);
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player little, Target target) {
        TrapService s = service();
        NannyManager m = manager();
        if (s == null || m == null || nanny == null || little == null || target == null
                || !(target.opaqueId() instanceof SwitchBook.Entry trap)) {
            return false;
        }
        NannyData data = nanny.getData();
        // Ask before the little is moved in: if she may not use the switch, nobody is shut in.
        org.bukkit.World switchWorld = data.getHomeWorld() == null ? null
                : org.bukkit.Bukkit.getWorld(data.getHomeWorld());
        if (switchWorld != null && !com.storynook.nanny.Protection.mayUse(data, little,
                switchWorld.getBlockAt(trap.at.x, trap.at.y, trap.at.z))) {
            s.clearOrder(little.getUniqueId());
            NannyChatEngine refusedChat = m.getChatEngine();
            if (refusedChat != null && com.storynook.nanny.Protection.sayRefusedOnce(data.getNannyUUID())) {
                refusedChat.sayPlain(data, little, com.storynook.nanny.Protection.SENTENCE);
            }
            return false;
        }
        Location dest = target.location().clone();
        dest.setYaw(little.getLocation().getYaw());
        dest.setPitch(little.getLocation().getPitch());
        little.teleport(dest);
        s.close(data, little, trap);
        s.clearOrder(little.getUniqueId());
        NannyChatEngine chat = m.getChatEngine();
        if (chat != null) {
            chat.sayPlain(data, little, "In you go, " + little.getName()
                    + ". You can come out when your time is up.");
        }
        return true;
    }
}
