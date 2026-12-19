package com.storynook.nanny.tasks.carry;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.furniture.Crib;
import com.storynook.furniture.CribRegistry;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.home.HomeScanner;
import com.storynook.nanny.tasks.carry.BedtimePlan.Blocker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Carrying a little to a crib: at night (bedtime), when they ask for bed or a nap, or as a
 * punishment nap. Where she looks for a crib: inside her home when she has one (any free crib
 * with a whole bed in it), else within {@link #BEDTIME_CRIB_RANGE} blocks of the little.
 */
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

    /** How near a free crib must be for bedtime when she has no home. */
    static final int BEDTIME_CRIB_RANGE = 32;

    /** How long a crib search result is reused (the check reads blocks, so not every tick). */
    private static final long SCAN_KEEP_MS = 2000L;

    /** Littles she put to bed (as opposed to a nap), so she knows whom to wake. */
    private final java.util.Set<UUID> bedtime = ConcurrentHashMap.newKeySet();
    /** Littles in the crib for a nap they asked for or were sent to: it lasts its full time. */
    private final java.util.Set<UUID> askedNap = ConcurrentHashMap.newKeySet();
    /** How long each of those naps lasts, in milliseconds. */
    private final Map<UUID, Long> restMs = new ConcurrentHashMap<>();
    /** Punishment naps ordered but not yet started: how long the little is to stay in the crib. */
    private final Map<UUID, Long> punishPending = new ConcurrentHashMap<>();
    /** "I'd like to go to bed", per little, for about two minutes. */
    private final BedtimePlan.Requests requests = new BedtimePlan.Requests();
    private final Map<UUID, Scan> scans = new ConcurrentHashMap<>();
    /** Which bedtime, nap and wake-up lines may be said now (one per event, none repeated within minutes). */
    private final com.storynook.nanny.BedLines bedLines = new com.storynook.nanny.BedLines();

    /** A crib order she carried out: what the check-up compares with where the little really is. */
    public record CribOrder(boolean bed, boolean punishment, long startedMs, long endsMs) {}
    private final Map<UUID, CribOrder> orders = new ConcurrentHashMap<>();

    /**
     * The standing crib order for this little while it still holds: a night's bedtime until it is day,
     * a nap or punishment nap until its time is up. Null when none (or it has ended).
     */
    public CribOrder standingOrder(Player little) {
        if (little == null) return null;
        CribOrder o = orders.get(little.getUniqueId());
        if (o == null) return null;
        boolean over = o.bed() ? !isNight(little.getWorld()) : System.currentTimeMillis() > o.endsMs();
        if (over) { orders.remove(little.getUniqueId()); return null; }
        return o;
    }

    /** The check-up's remedy: send the little back to the crib they left (the normal carry does it). False when she cannot. */
    public boolean returnToCrib(NannyData data, Player little) {
        CribOrder o = standingOrder(little);
        if (o == null || !canOrderPunishmentNap(data, little)) return false;
        UUID id = little.getUniqueId();
        long left = Math.max(10_000L, o.endsMs() - System.currentTimeMillis());
        if (o.punishment()) punishPending.put(id, left);
        requests.ask(id, System.currentTimeMillis());
        return true;
    }

    /** The mark on a little she put in a crib: {@link #BEDTIME} for the night, else when the rest began. */
    private static final long BEDTIME = -1L;
    /** The longest an ordinary daytime rest lasts before she lets them out. */
    static final long NAP_MILLIS = 180_000L;

    /** What the last crib search found for one little. */
    private record Scan(long at, boolean outsideHome, Blocker crib, Crib chosen) {}

    // ------------------------------------------------------------------
    // Asking for bed, and the punishment nap
    // ------------------------------------------------------------------

    /** The answer to "I'm tired". */
    public enum AskResult { ACCEPTED, NO_CRIB, OFF }

    /**
     * The little said they are tired. Accepted when the Naps switch, her mood and carrying allow
     * it and a free crib with a whole bed can be used; she then treats it as bed time for about
     * two minutes, whatever the clock says. NO_CRIB when nothing usable is there (she says so).
     */
    public AskResult askForBed(NannyData data, Player little) {
        if (data == null || little == null) return AskResult.OFF;
        if (!data.isNapsEnabled() || !com.storynook.nanny.NannyPolicy.allows(data, Capability.CRIB_PLACEMENT)
                || !carryEnabled()) {
            return AskResult.OFF;
        }
        Scan s = scan(data, little, true);
        if (s.outsideHome() || s.crib() != Blocker.NONE) return AskResult.NO_CRIB;
        requests.ask(little.getUniqueId(), System.currentTimeMillis());
        return AskResult.ACCEPTED;
    }

    /** True while a punishment nap is ordered but the little has not been put in the crib yet. */
    public boolean napPending(UUID little) {
        return little != null && punishPending.containsKey(little);
    }

    /** True when a punishment nap could start now: a usable crib exists (the caller checks mood and cooldown). */
    public boolean canOrderPunishmentNap(NannyData data, Player little) {
        if (data == null || little == null || !carryEnabled()) return false;
        if (little.isInsideVehicle() || little.isSleeping()) return false;
        UUID id = little.getUniqueId();
        PlayerStats stats = plugin != null ? plugin.getPlayerStats(id) : null;
        if (stats != null && stats.getContainedInCribId() != null) return false;
        if (punishPending.containsKey(id)) return false;   // already on its way: never ordered twice
        Scan s = scan(data, little, true);
        return !s.outsideHome() && s.crib() == Blocker.NONE;
    }

    /** Sends the little to the crib for {@code restMillis}, at any time of day. False when no crib is usable. */
    public boolean orderPunishmentNap(NannyData data, Player little, long restMillis) {
        if (!canOrderPunishmentNap(data, little)) return false;
        UUID id = little.getUniqueId();
        punishPending.put(id, restMillis);
        requests.ask(id, System.currentTimeMillis());
        return true;
    }

    private boolean carryEnabled() {
        return plugin == null || !Boolean.FALSE.equals(plugin.getGlobalConfig().getOrDefault("Nanny_Carry_enabled", true));
    }

    // ------------------------------------------------------------------
    // Priority
    // ------------------------------------------------------------------

    @Override
    public int priority(PlayerStats stats, NannyData data, Player little) {
        if (little == null) return -1;
        UUID id = little.getUniqueId();
        long now = System.currentTimeMillis();
        boolean night = isNight(little.getWorld());
        if (stats != null && stats.getContainedInCribId() != null) {
            Long tag = tagOf(little);
            boolean toBed = bedtime.contains(id) || (tag != null && tag == BEDTIME);
            if (toBed) {
                // Morning: a little she put to bed is let out again.
                if (!night) wake(data, stats, little, "Good morning, " + little.getName() + ". Up you get.", true);
            } else if (tag != null && BedtimePlan.restEnds(askedNap.contains(id), little.getFoodLevel(), tag, now,
                    restMs.getOrDefault(id, NAP_MILLIS))) {
                // A rest she put them down for is over.
                wake(data, stats, little, "There. Up you get, " + little.getName() + ".", false);
            }
            return -1;
        }
        bedtime.remove(id);
        askedNap.remove(id);
        restMs.remove(id);
        untag(little);
        boolean asked = requests.pending(id, now);
        if (!asked) punishPending.remove(id);
        if (!night && !asked) return -1;
        Blocker b = BedtimePlan.firstBlocker(inputs(data, little, asked, night, true, false, false, false,
                scan(data, little, false)));
        return b == Blocker.NONE ? 50 : -1;
    }

    private BedtimePlan.Inputs inputs(NannyData data, Player little, boolean asked, boolean night,
                                      boolean moodAllows, boolean onCooldown, boolean inHighchair, boolean stuck,
                                      Scan s) {
        boolean punished = punishPending.containsKey(little.getUniqueId());
        return new BedtimePlan.Inputs(asked, night, carryEnabled(),
                data == null || data.isBedtimeEnabled(),
                data == null || data.isNapsEnabled() || punished,
                moodAllows, onCooldown, inHighchair, stuck,
                little.isInsideVehicle(), little.isSleeping(), s.outsideHome(), s.crib());
    }

    /**
     * Why she is not taking this little to a crib right now, or null when nothing is in the way
     * (or it is neither night nor asked for). For the "[carry]" log line; the caller logs only
     * when the answer changes.
     */
    public String diagnose(NannyData data, PlayerStats stats, Player little, boolean moodAllows,
                           boolean onCooldown, boolean inHighchair, boolean stuck) {
        if (little == null) return null;
        if (stats != null && stats.getContainedInCribId() != null) return null;
        long now = System.currentTimeMillis();
        boolean asked = requests.pending(little.getUniqueId(), now);
        boolean night = isNight(little.getWorld());
        if (!night && !asked) return null;
        Blocker b = BedtimePlan.firstBlocker(inputs(data, little, asked, night, moodAllows, onCooldown,
                inHighchair, stuck, scan(data, little, false)));
        if (b == Blocker.NONE) return null;
        return b.why + (asked ? " (asked for bed)" : "");
    }

    // ------------------------------------------------------------------
    // Finding a crib
    // ------------------------------------------------------------------

    private HomeScanner scanner() {
        try {
            return plugin == null || plugin.getNannyManager() == null ? null : plugin.getNannyManager().getHomeScanner();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean hasHome(NannyData data) {
        return data != null && data.isHomeSet() && data.getHomeWorld() != null && !data.getHomeWorld().isEmpty();
    }

    /** The crib search for one little, reused for two seconds unless {@code fresh}. */
    private Scan scan(NannyData data, Player little, boolean fresh) {
        UUID id = little.getUniqueId();
        long now = System.currentTimeMillis();
        Scan old = scans.get(id);
        if (!fresh && old != null && now - old.at() < SCAN_KEEP_MS) return old;
        Scan s = doScan(data, little, now);
        scans.put(id, s);
        return s;
    }

    private Scan doScan(NannyData data, Player little, long now) {
        CribRegistry r = registry();
        Location here = little.getLocation();
        if (r == null || here == null || here.getWorld() == null) return new Scan(now, false, Blocker.NO_CRIB, null);
        String world = here.getWorld().getName();
        HomeScanner hs = hasHome(data) ? scanner() : null;
        boolean homeMode = hs != null;
        boolean outside = homeMode && !hs.inHome(data, world, here.getBlockX(), here.getBlockY(), here.getBlockZ());
        List<Crib> near = new ArrayList<>();
        for (Crib c : r.all()) {
            if (!world.equals(c.worldName())) continue;
            if (homeMode) {
                if (!hs.inHome(data, world, c.originX(), c.originY(), c.originZ())) continue;
            } else if (distSq(c, here) > (double) BEDTIME_CRIB_RANGE * BEDTIME_CRIB_RANGE) {
                continue;
            }
            near.add(c);
        }
        near.sort(Comparator.comparingDouble(c -> distSq(c, here)));
        List<BedtimePlan.Cand> cands = new ArrayList<>(near.size());
        for (Crib c : near) cands.add(new BedtimePlan.Cand(c, r.isOccupied(c.id()), c::hasBed));
        BedtimePlan.Pick p = BedtimePlan.pick(cands);
        return new Scan(now, outside, p.blocker(), p.chosen() == null ? null : (Crib) p.chosen().id());
    }

    private static double distSq(Crib c, Location here) {
        double dx = c.originX() + 0.5 - here.getX();
        double dy = c.originY() + 0.5 - here.getY();
        double dz = c.originZ() + 0.5 - here.getZ();
        return dx * dx + dy * dy + dz * dz;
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

    /** Same search as bedtime: inside her home when she has one, else near the little; a whole bed only. */
    @Override
    public Target findNearest(Location origin, int radius, UUID littleId, NannyData data, Player little) {
        if (little == null) return findNearest(origin, radius, littleId);
        Scan s = scan(data, little, true);
        if (s.chosen() == null) return null;
        Location dest = s.chosen().bedHeadLocation();
        return dest == null ? null : new Target(dest, s.chosen().id());
    }

    // ------------------------------------------------------------------
    // Marks and helpers
    // ------------------------------------------------------------------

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

    private void wake(NannyData data, PlayerStats stats, Player little, String line, boolean morning) {
        UUID id = little.getUniqueId();
        bedtime.remove(id);
        askedNap.remove(id);
        restMs.remove(id);
        orders.remove(id);   // she let them out herself: nothing is owed any more
        untag(little);
        CribRegistry r = registry();
        if (r != null) r.releaseLittle(id);
        stats.setContainedInCribId(null);
        try {
            if (little.isSleeping()) little.wakeup(false);
        } catch (RuntimeException e) {
            // they get up by themselves
        }
        // One line per wake-up; none when the night was skipped moments after they were put down.
        if (bedLines.sayWake(id, morning, System.currentTimeMillis())) say(data, little, line);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_bedtime", little.getName(), "action", "wake");
        }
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
        UUID id = little.getUniqueId();
        boolean asked = requests.pending(id, System.currentTimeMillis());
        Long punishMs = punishPending.remove(id);
        requests.clear(id);   // used: one request, one trip
        scans.remove(id);
        // A punishment nap is never the night's sleep, so it is let out when its time is up.
        boolean toBed = isNight(little.getWorld()) && little.getFoodLevel() > 6 && punishMs == null;
        tag(little, toBed ? BEDTIME : System.currentTimeMillis());
        long nowMs = System.currentTimeMillis();
        bedLines.putDown(id, nowMs);
        orders.put(id, new CribOrder(toBed, punishMs != null, nowMs,
                toBed ? 0L : nowMs + (punishMs != null ? punishMs : NAP_MILLIS)));
        if (!toBed && (asked || punishMs != null)) {
            askedNap.add(id);
            restMs.put(id, punishMs != null ? punishMs : NAP_MILLIS);
            if (punishMs == null && bedLines.sayPutDown(id, false, nowMs)) {
                say(nanny.getData(), little, "Nap time, " + little.getName() + ". In you go.");
            }
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_bedtime", little.getName(),
                        "action", punishMs != null ? "punishment_nap" : "nap");
            }
        }
        if (toBed) {
            bedtime.add(id);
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
            if (bedLines.sayPutDown(id, true, nowMs)) {
                say(nanny.getData(), little, "Bedtime, " + little.getName() + ". In you go.");
            }
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_bedtime", little.getName(), "action", "crib");
            }
        }
        return true;
    }
}
