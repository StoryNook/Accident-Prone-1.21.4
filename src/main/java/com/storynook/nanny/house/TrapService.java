package com.storynook.nanny.house;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyPolicy;
import com.storynook.nanny.SpeakerRelationship;
import com.storynook.nanny.TrapRequestParser;
import com.storynook.nanny.home.NannyHands;
import com.storynook.nanny.home.SwitchBook;
import com.storynook.nanny.home.SwitchWatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * The honey-block trap as a punishment the owner can order: who is to be put
 * in, who is being held, and when to let them out. One for the whole server.
 *
 * <p>Orders wait for the carry to the trap; holds are the traps she has
 * closed with a lever and must open again. All state is in memory: when the
 * Nanny goes away or the plugin stops, every trap she holds is opened, so
 * nobody is left shut in.
 */
public final class TrapService {

    /** An order older than this is dropped. */
    private static final long ORDER_MAX_AGE_MS = 3 * 60_000L;

    /** Someone told her to put a little in the trap. */
    public record Order(UUID nanny, long createdMs) {}

    /** A lever trap she closed and has to open again. */
    public static final class Hold {
        public final UUID little;
        public final UUID nanny;
        public final String world;
        public final int x, y, z;
        public final boolean lever;
        public final boolean closedWhenOn;
        public volatile long releaseAtMs;
        public volatile boolean releaseNow;

        Hold(UUID little, UUID nanny, String world, int x, int y, int z, boolean lever,
             boolean closedWhenOn, long releaseAtMs) {
            this.little = little;
            this.nanny = nanny;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.lever = lever;
            this.closedWhenOn = closedWhenOn;
            this.releaseAtMs = releaseAtMs;
        }
    }

    private final Plugin plugin;
    private final SwitchWatcher switchWatcher;
    private final Map<UUID, Order> orders = new ConcurrentHashMap<>();
    private final Map<UUID, Hold> holds = new ConcurrentHashMap<>();

    public TrapService(Plugin plugin, SwitchWatcher switchWatcher) {
        this.plugin = plugin;
        this.switchWatcher = switchWatcher;
    }

    /** How long a closed trap stays closed: Nanny.Trap.Hold_Seconds, 10 to 600, default 60. */
    public int holdSeconds() {
        int v = 60;
        if (plugin != null) {
            Object o = plugin.getGlobalConfig().get("Nanny_Trap_Hold_Seconds");
            if (o instanceof Number n) v = n.intValue();
        }
        return Math.max(10, Math.min(600, v));
    }

    // ------------------------------------------------------------------
    // Chat: what she says to an order
    // ------------------------------------------------------------------

    /** Handle an order from chat and return the sentence she says. Never null. */
    public String handleRequest(NannyData data, Player speaker, TrapRequestParser.Request req) {
        if (data == null || speaker == null || req == null) return "I'm not sure what you mean.";
        // By id, not by role: an owner who is also one of her littles still decides this.
        if (data.getOwnerUUID() == null || !data.getOwnerUUID().equals(speaker.getUniqueId())) {
            OfflinePlayer owner = data.getOwnerUUID() == null ? null
                    : Bukkit.getOfflinePlayer(data.getOwnerUUID());
            String ownerName = owner != null && owner.getName() != null ? owner.getName() : "my owner";
            return "Only " + ownerName + " decides that.";
        }
        if (!NannyPolicy.allows(data, Capability.TRAP_USE)) {
            return "I'm not allowed to use traps. You can switch that on in my menu.";
        }

        UUID nannyId = data.getNannyUUID();
        pruneOrders();
        String wanted = req.name();
        Player little = null;
        if (wanted == null && req.kind() == TrapRequestParser.Kind.RELEASE) {
            // "let them out": the one she is holding, if it is only one.
            Player held = null;
            int count = 0;
            for (Hold h : holds.values()) {
                if (!h.nanny.equals(nannyId)) continue;
                count++;
                held = Bukkit.getPlayer(h.little);
            }
            if (count == 1 && held != null) little = held;
        }
        if (little == null) {
            if ("me".equals(wanted)) {
                if (!data.getLittles().contains(speaker.getUniqueId())) {
                    return "You're not one of my littles.";
                }
                little = speaker;
            } else if (wanted != null) {
                little = findLittle(data, wanted);
                if (little == null) return "I don't look after anyone called " + wanted + ".";
            } else {
                List<Player> online = onlineLittlesInHomeWorld(data);
                if (online.size() != 1) return "Who do you mean? Say their name.";
                little = online.get(0);
            }
        }

        UUID id = little.getUniqueId();
        String name = little.getName();
        if (req.kind() == TrapRequestParser.Kind.HOLD) {
            SwitchBook book = switchWatcher == null ? null : switchWatcher.bookFor(data);
            SwitchBook.Entry any = book == null ? null : nearestTrapOf(book, little.getLocation());
            if (any == null) {
                return "I don't know of a trap here. Use it once where I can see, and I'll learn how it works.";
            }
            if (any.cell.isEmpty()) {
                return "I've seen that trap work, but I can't tell where someone would stand in it.";
            }
            if (holds.containsKey(id)) return name + " is already in there.";
            orders.put(id, new Order(nannyId, System.currentTimeMillis()));
            return "All right. Time out for " + name + ".";
        }

        // RELEASE
        Hold hold = holds.get(id);
        if (hold == null) {
            if (orders.remove(id) != null) return "All right, never mind.";
            return name + " isn't in the trap.";
        }
        hold.releaseNow = true;
        return "All right, I'll let " + name + " out.";
    }

    private static SwitchBook.Entry nearestTrapOf(SwitchBook book, Location near) {
        if (near == null) return book.nearestTrap(0, 0, 0);
        return book.nearestTrap(near.getX(), near.getY(), near.getZ());
    }

    private static Player findLittle(NannyData data, String wanted) {
        String w = wanted.toLowerCase(Locale.ROOT);
        Player prefix = null;
        for (UUID u : data.getLittles()) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            String n = p.getName().toLowerCase(Locale.ROOT);
            if (n.equals(w)) return p;
            if (prefix == null && n.startsWith(w)) prefix = p;
        }
        return prefix;
    }

    private static List<Player> onlineLittlesInHomeWorld(NannyData data) {
        List<Player> out = new ArrayList<>();
        for (UUID u : data.getLittles()) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            if (data.getHomeWorld() != null && !data.getHomeWorld().equals(p.getWorld().getName())) continue;
            out.add(p);
        }
        return out;
    }

    private void pruneOrders() {
        long now = System.currentTimeMillis();
        orders.values().removeIf(o -> now - o.createdMs() > ORDER_MAX_AGE_MS);
    }

    // ------------------------------------------------------------------
    // Used by the carry destination
    // ------------------------------------------------------------------

    /** The waiting order for the little, or null (also when it has run out). */
    public Order orderFor(UUID little) {
        if (little == null) return null;
        Order o = orders.get(little);
        if (o == null) return null;
        if (System.currentTimeMillis() - o.createdMs() > ORDER_MAX_AGE_MS) {
            orders.remove(little, o);
            return null;
        }
        return o;
    }

    public void clearOrder(UUID little) {
        if (little != null) orders.remove(little);
    }

    /** The trap she knows nearest the point whose cell is known, or null. */
    public SwitchBook.Entry trapFor(NannyData data, Location near) {
        if (data == null || switchWatcher == null) return null;
        SwitchBook book = switchWatcher.bookFor(data);
        if (book == null) return null;
        double px = near == null ? 0 : near.getX();
        double py = near == null ? 0 : near.getY();
        double pz = near == null ? 0 : near.getZ();
        SwitchBook.Entry best = null;
        double bestDist = Double.MAX_VALUE;
        for (SwitchBook.Entry e : book.entries()) {
            if (e.kind != SwitchBook.Kind.TRAP || e.cell.isEmpty()) continue;
            double d = e.at.distanceSquared(px, py, pz);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    /**
     * Operate the trap's switch. A lever is flipped to the closed position and
     * a hold is recorded so she opens it again; a button is a pulse and needs
     * no hold. True when the switch was operated.
     */
    public boolean close(NannyData data, Player little, SwitchBook.Entry trap) {
        if (data == null || little == null || trap == null) return false;
        World world = data.getHomeWorld() == null ? null : Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return false;
        Block block = world.getBlockAt(trap.at.x, trap.at.y, trap.at.z);
        boolean operated;
        if (trap.lever) {
            // Already in the closed position counts: she still opens it later.
            operated = NannyHands.flipLever(block, trap.closedWhenOn)
                    || (block.getType() == org.bukkit.Material.LEVER
                        && NannyHands.isOn(block) == trap.closedWhenOn);
            if (operated) {
                holds.put(little.getUniqueId(), new Hold(little.getUniqueId(), data.getNannyUUID(),
                        world.getName(), trap.at.x, trap.at.y, trap.at.z, true, trap.closedWhenOn,
                        System.currentTimeMillis() + holdSeconds() * 1000L));
            }
        } else {
            operated = NannyHands.pressButton(plugin, block);
        }
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_trap", little.getName(),
                    "action", "close",
                    "at", trap.at.x + "," + trap.at.y + "," + trap.at.z,
                    "lever", String.valueOf(trap.lever));
        }
        return operated;
    }

    // ------------------------------------------------------------------
    // Used by the release task
    // ------------------------------------------------------------------

    /** A hold of this Nanny that is due: told to let go, out of time, or its little is offline. */
    public Hold dueHold(UUID nannyId, long now) {
        if (nannyId == null) return null;
        for (Hold h : holds.values()) {
            if (!h.nanny.equals(nannyId)) continue;
            if (h.releaseNow || now >= h.releaseAtMs || Bukkit.getPlayer(h.little) == null) return h;
        }
        return null;
    }

    /** Open the trap and drop the hold. True when the lever was flipped. */
    public boolean open(Hold hold) {
        if (hold == null) return false;
        holds.remove(hold.little, hold);
        boolean flipped = false;
        try {
            World world = Bukkit.getWorld(hold.world);
            if (world != null) {
                flipped = NannyHands.flipLever(world.getBlockAt(hold.x, hold.y, hold.z),
                        !hold.closedWhenOn);
            }
        } catch (RuntimeException e) {
            if (plugin != null) plugin.getLogger().warning("[Trap] could not open trap: " + e);
        }
        if (TestEvents.isEnabled()) {
            Player p = Bukkit.getPlayer(hold.little);
            TestEvents.event("nanny_trap", p == null ? null : p.getName(),
                    "action", "open",
                    "at", hold.x + "," + hold.y + "," + hold.z,
                    "lever", "true");
        }
        return flipped;
    }

    // ------------------------------------------------------------------
    // Shutting down
    // ------------------------------------------------------------------

    /** The Nanny goes away: open every trap she holds, then drop her orders and holds. */
    public void forget(UUID nannyId) {
        if (nannyId == null) return;
        for (Hold h : new ArrayList<>(holds.values())) {
            if (h.nanny.equals(nannyId)) open(h);
        }
        orders.values().removeIf(o -> o.nanny().equals(nannyId));
    }

    /** The plugin stops: open every trap that is held closed. */
    public void releaseAll() {
        for (Hold h : new ArrayList<>(holds.values())) open(h);
        holds.clear();
        orders.clear();
    }
}
