package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.furniture.highchair.Highchair;
import com.storynook.furniture.highchair.HighchairListener;
import com.storynook.furniture.highchair.HighchairRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Mealtime: a hungry little is carried to a free high chair in her home and sat in it. The
 * ordinary feed task then feeds them there, and once they have eaten (or after a few minutes at
 * most) she lifts them out again. With no chair about, nothing changes: she feeds them where
 * they stand.
 */
public final class HighchairDestination implements CarryDestination {

    /** The longest a meal lasts before she lets them out whatever happened. */
    static final long MEAL_MILLIS = 180_000L;
    /** After a meal she does not sit the same little down again for this long. */
    static final long AGAIN_MILLIS = 300_000L;
    /** How near a free chair must be when her home has no reach yet. */
    static final int DEFAULT_RANGE = 32;

    /** See {@link TableDestination} for why the plugin and not the registry is kept. */
    private final Plugin plugin;
    /** Littles she sat down, and when. */
    private final Map<UUID, Long> seatedAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> notBefore = new ConcurrentHashMap<>();

    public HighchairDestination(Plugin plugin) {
        this.plugin = plugin;
    }

    private HighchairRegistry registry() {
        return plugin != null ? plugin.getHighchairRegistry() : null;
    }

    @Override public String id() { return "highchair"; }
    @Override public Capability requiredCapability() { return Capability.BASIC_CARE; }

    /** However things stand, nobody sits in the chair longer than this. */
    static final long HARD_CAP_MILLIS = 900_000L;

    /**
     * Whether she lifts them out now. A finished meal is not enough while she is waiting on a
     * laxative to fill the diaper, or while they are too full to move: they stay in the chair
     * until the change. The hard cap ends it whatever happened.
     */
    static boolean mayLetOut(boolean mealOver, boolean waitingOnMess, boolean stuck, long seatedForMillis) {
        if (seatedForMillis > HARD_CAP_MILLIS) return true;
        return mealOver && !waitingOnMess && !stuck;
    }

    /** Littles she has told they are staying in the chair, so she says it once a sitting. */
    private final java.util.Set<UUID> toldToStay = ConcurrentHashMap.newKeySet();

    /** True when the meal is over: fed, out of food, or it has gone on long enough. */
    static boolean mealOver(int food, int feedThreshold, boolean outOfFood, long seatedForMillis) {
        return food >= feedThreshold || outOfFood || seatedForMillis > MEAL_MILLIS;
    }

    @Override
    public int priority(PlayerStats stats, NannyData data, Player little) {
        HighchairRegistry r = registry();
        if (r == null || data == null || little == null) return -1;
        UUID id = little.getUniqueId();
        long now = System.currentTimeMillis();
        if (r.highchairIdForLittle(id) != null) {
            // In a chair already. One she sat them in is hers to end; their own sitting is left alone.
            Long since = seatedAt.get(id);
            if (since != null && data.getNannyUUID() != null
                    && data.getNannyUUID().equals(r.placerForLittle(id))) {
                boolean over = mealOver(little.getFoodLevel(), data.getFeedThreshold(), data.isOutOf("food"), now - since);
                boolean waiting = plugin != null && stats != null
                        && com.storynook.nanny.HyperMessWait.waiting(plugin, data, stats, little);
                boolean stuck = plugin != null && plugin.getHypermessManager() != null
                        && plugin.getHypermessManager().isStuck(little);
                if (mayLetOut(over, waiting, stuck, now - since)) {
                    letOut(data, little);
                } else if (over && toldToStay.add(id)) {
                    say(data, little, "Not yet, " + little.getName()
                            + ". You stay in that chair until your diaper has been seen to.");
                    if (com.storynook.debug.TestEvents.isEnabled()) {
                        com.storynook.debug.TestEvents.event("nanny_mealtime", little.getName(), "action", "stay",
                                "waiting", String.valueOf(waiting), "stuck", String.valueOf(stuck));
                    }
                }
            }
            return -1;
        }
        seatedAt.remove(id);
        toldToStay.remove(id);
        if (little.isInsideVehicle() || little.isSleeping()) return -1;
        if (little.getFoodLevel() >= data.getFeedThreshold() || data.isOutOf("food")) return -1;
        Long wait = notBefore.get(id);
        if (wait != null && now < wait) return -1;
        Location at = little.getLocation();
        if (at.getWorld() == null) return -1;
        int reach = data.getHomeReach() > 0 ? data.getHomeReach() : DEFAULT_RANGE;
        if (r.findNearestFree(at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), reach) == null) return -1;
        // Just above feeding them where they stand (75, or 85 when starving).
        return 80 + (little.getFoodLevel() <= 4 ? 10 : 0);
    }

    private void letOut(NannyData data, Player little) {
        UUID id = little.getUniqueId();
        seatedAt.remove(id);
        toldToStay.remove(id);
        notBefore.put(id, System.currentTimeMillis() + AGAIN_MILLIS);
        HighchairListener listener = plugin != null ? plugin.getHighchairListener() : null;
        if (listener != null) listener.releaseLittle(id);
        say(data, little, "All done. Down you get, " + little.getName() + ".");
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_mealtime", little.getName(), "action", "done",
                    "food", String.valueOf(little.getFoodLevel()));
        }
    }

    private void say(NannyData data, Player little, String line) {
        try {
            if (plugin == null || plugin.getNannyManager() == null) return;
            com.storynook.nanny.NannyChatEngine chat = plugin.getNannyManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, little, line);
        } catch (RuntimeException e) {
            // a missing line never stops the meal
        }
    }

    @Override
    public Target findNearest(Location origin, int radius, UUID littleId) {
        HighchairRegistry r = registry();
        if (r == null || origin == null || origin.getWorld() == null) return null;
        Highchair h = r.findNearestFree(origin.getWorld().getName(),
                origin.getX(), origin.getY(), origin.getZ(), radius);
        if (h == null) return null;
        Location dest = h.originCenter();
        return dest == null ? null : new Target(dest, h.id());
    }

    @Override
    public boolean deposit(NannyEntity nanny, Player little, Target target) {
        HighchairRegistry r = registry();
        HighchairListener listener = plugin != null ? plugin.getHighchairListener() : null;
        if (r == null || listener == null || target == null) return false;
        Highchair h = r.findById((UUID) target.opaqueId());
        if (h == null) return false;
        // Someone sat down in it while she was on her way.
        for (UUID seated : r.containedLittles()) {
            if (h.id().equals(r.highchairIdForLittle(seated))) return false;
        }
        NannyData data = nanny.getData();
        r.recordSeating(little.getUniqueId(), h.id(), HighchairRegistry.LockMode.LOCKED, data.getNannyUUID());
        listener.spawnSeatAndMount(h, little);
        seatedAt.put(little.getUniqueId(), System.currentTimeMillis());
        say(data, little, "Up you go, " + little.getName() + ". Time to eat.");
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_mealtime", little.getName(), "action", "chair");
        }
        return true;
    }
}
