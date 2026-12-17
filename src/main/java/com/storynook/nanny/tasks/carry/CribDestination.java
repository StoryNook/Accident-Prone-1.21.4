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
        boolean night = isNight(little.getWorld());
        if (stats != null && stats.getContainedInCribId() != null) {
            Long tag = tagOf(little);
            boolean toBed = bedtime.contains(little.getUniqueId()) || (tag != null && tag == BEDTIME);
            if (toBed) {
                // Morning: a little she put to bed is let out again.
                if (!night) wake(data, stats, little, "Good morning, " + little.getName() + ". Up you get.");
            } else if (tag != null && (little.getFoodLevel() > 6
                    || System.currentTimeMillis() - tag > NAP_MILLIS)) {
                // A rest she put them down for is over.
                wake(data, stats, little, "There. Up you get, " + little.getName() + ".");
            }
            return -1;
        }
        bedtime.remove(little.getUniqueId());
        untag(little);
        if (little.isInsideVehicle()) return -1;
        if (little.getFoodLevel() <= 6) return 60;
        // Bedtime: at night a little who is not asleep goes into a free crib, when one is near.
        if (night && !little.isSleeping()) {
            CribRegistry r = registry();
            if (r != null && r.findNearestAvailableCrib(little.getLocation(), BEDTIME_CRIB_RANGE) != null) return 50;
        }
        return -1;
    }

    /** How near a free crib must be for bedtime. */
    static final int BEDTIME_CRIB_RANGE = 32;

    /** Littles she put to bed (as opposed to a nap for hunger), so she knows whom to wake. */
    private final java.util.Set<UUID> bedtime = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** The mark on a little she put in a crib: {@link #BEDTIME} for the night, else when the rest began. */
    private static final long BEDTIME = -1L;
    /** The longest a daytime rest lasts before she lets them out. */
    static final long NAP_MILLIS = 180_000L;

    private org.bukkit.NamespacedKey tagKey() {
        return plugin == null ? null : new org.bukkit.NamespacedKey(plugin, "nanny_crib");
    }

    /** Kept on the player, so a restart in the night does not leave them shut in. */
    private void tag(Player little, long value) {
        try {
            org.bukkit.NamespacedKey k = tagKey();
            if (k != null) little.getPersistentDataContainer().set(k, org.bukkit.persistence.PersistentDataType.LONG, value);
        } catch (RuntimeException e) {
            // without the mark she still remembers until a restart
        }
    }

    private Long tagOf(Player little) {
        try {
            org.bukkit.NamespacedKey k = tagKey();
            return k == null ? null : little.getPersistentDataContainer().get(k, org.bukkit.persistence.PersistentDataType.LONG);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void untag(Player little) {
        try {
            org.bukkit.NamespacedKey k = tagKey();
            if (k != null && little.getPersistentDataContainer().has(k, org.bukkit.persistence.PersistentDataType.LONG)) {
                little.getPersistentDataContainer().remove(k);
            }
        } catch (RuntimeException e) {
            // nothing to clear
        }
    }

    /** The hours a player can sleep in a bed. */
    static boolean isNightTime(long time) {
        long t = ((time % 24000L) + 24000L) % 24000L;
        return t >= 12542L && t < 23460L;
    }

    private static boolean isNight(org.bukkit.World world) {
        return world != null && isNightTime(world.getTime());
    }

    private void say(NannyData data, Player little, String line) {
        try {
            if (plugin == null || plugin.getNannyManager() == null) return;
            com.storynook.nanny.NannyChatEngine chat = plugin.getNannyManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, little, line);
        } catch (RuntimeException e) {
            // a missing line never stops the care
        }
    }

    private void wake(NannyData data, PlayerStats stats, Player little, String line) {
        bedtime.remove(little.getUniqueId());
        untag(little);
        CribRegistry r = registry();
        if (r != null) r.releaseLittle(little.getUniqueId());
        stats.setContainedInCribId(null);
        try {
            if (little.isSleeping()) little.wakeup(false);
        } catch (RuntimeException e) {
            // they get up by themselves
        }
        say(data, little, line);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_bedtime", little.getName(), "action", "wake");
        }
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
        if (!c.hasBed()) {
            if (plugin != null) plugin.getLogger().info("[carry] crib at " + c.originX() + "," + c.originY() + ","
                    + c.originZ() + " has no whole bed in it; " + little.getName() + " was not put to bed");
            return false;
        }
        Location dest = c.bedHeadLocation();
        if (dest == null) return false;
        com.storynook.furniture.BedState.freeIfEmpty(dest);   // a stale "occupied" mark would refuse them
        little.teleport(dest);
        r.containLittle(little.getUniqueId(), cribId);
        PlayerStats stats = plugin != null ? plugin.getPlayerStats(little.getUniqueId()) : null;
        if (stats != null) stats.setContainedInCribId(cribId);
        boolean toBed = isNight(little.getWorld()) && little.getFoodLevel() > 6;
        tag(little, toBed ? BEDTIME : System.currentTimeMillis());
        if (toBed) {
            bedtime.add(little.getUniqueId());
            // Really tuck them in: lying down and asleep, so the night can pass.
            final Location bedAt = dest.clone();
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                try {
                    if (little.isOnline() && !little.isSleeping() && isNight(little.getWorld())) {
                        little.sleep(bedAt.getBlock().getLocation(), true);
                    }
                } catch (RuntimeException e) {
                    // they are in the crib either way
                }
            }, 3L);
            say(nanny.getData(), little, "Bedtime, " + little.getName() + ". In you go.");
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_bedtime", little.getName(), "action", "crib");
            }
        }
        return true;
    }
}
