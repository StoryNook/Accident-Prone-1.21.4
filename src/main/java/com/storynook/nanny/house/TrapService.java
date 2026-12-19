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
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.home.HomeMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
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
 * <p>Orders wait for the carry to the trap (in memory only); holds are the
 * traps she has closed with a lever and must open again. Holds are also saved
 * in the Nanny's data, so a restart or crash does not forget them. A welfare
 * check every cycle ({@link #tick}) opens a trap at once when its Nanny is
 * gone, its little left the server or is in danger, and helps a little out
 * who is still stuck after the trap was opened. When the Nanny goes away or
 * the plugin stops, every trap she holds is opened.
 */
public final class TrapService {

    /**
     * Held back for a later release. She learns which way a lever closes a trap by watching it used,
     * and in play that came out wrong about half the time: she "let out" a little by shutting the
     * trap on them. While this is false she takes no trap orders, never chooses a trap as a
     * discipline, does not act on a little standing in one, and never touches a trap's switch.
     */
    public static final boolean ENABLED = false;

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
        /** The feet positions of the trap's cell (may be empty). */
        public final List<HomeMap.Pos> cell;
        /** True when she only found the little in there; false when she or the owner put them in. */
        public final boolean noticed;

        Hold(UUID little, UUID nanny, String world, int x, int y, int z, boolean lever,
             boolean closedWhenOn, long releaseAtMs, List<HomeMap.Pos> cell, boolean noticed) {
            this.cell = cell == null ? List.of() : List.copyOf(cell);
            this.noticed = noticed;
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
    /** Nannies whose saved holds have been read, and the data to write them back to. */
    private final Map<UUID, NannyData> loaded = new ConcurrentHashMap<>();
    /** Little -> a trap just opened for them; checked again after a few seconds. */
    private final Map<UUID, StepIn> stepIns = new ConcurrentHashMap<>();
    /** Nanny -> when she last looked for someone already shut in. */
    private final Map<UUID, Long> lastNotice = new ConcurrentHashMap<>();

    /** How long after opening a trap she checks the little got out. */
    static final long STEP_IN_DELAY_MS = 8_000L;
    /** How often she looks for a little already shut in. */
    static final long NOTICE_EVERY_MS = 10_000L;

    private record StepIn(UUID little, UUID nanny, String world, List<HomeMap.Pos> cell, long openedAtMs) {}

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
        if (!ENABLED) return "I don't use traps.";
        ensureLoaded(data);
        // By id, not by role: an owner who is also one of her littles still decides this.
        if (data.getOwnerUUID() == null || !data.getOwnerUUID().equals(speaker.getUniqueId())) {
            if (req.kind() == TrapRequestParser.Kind.RELEASE) {
                Hold mine = holds.get(speaker.getUniqueId());
                String wantedName = req.name();
                boolean forSelf = wantedName == null || "me".equals(wantedName)
                        || wantedName.equalsIgnoreCase(speaker.getName());
                if (mine != null && mine.nanny.equals(data.getNannyUUID()) && forSelf) {
                    return heldLittleAsks(data, speaker, mine);
                }
            }
            OfflinePlayer owner = data.getOwnerUUID() == null ? null
                    : Bukkit.getOfflinePlayer(data.getOwnerUUID());
            String ownerName = owner != null && owner.getName() != null ? owner.getName() : "my owner";
            return "Only " + ownerName + " decides that.";
        }
        // Letting someone out is care, so only putting someone in needs the permission.
        if (req.kind() == TrapRequestParser.Kind.HOLD && !NannyPolicy.allows(data, Capability.TRAP_USE)) {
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
        letOutNow(hold);
        return "All right, I'll let " + name + " out.";
    }

    /** Ask for the trap to be opened at the next chance; the time is saved too, so a restart keeps it. */
    private void letOutNow(Hold hold) {
        hold.releaseNow = true;
        hold.releaseAtMs = Math.min(hold.releaseAtMs, System.currentTimeMillis());
        persist(hold.nanny);
    }

    /** The held little asks to be let out: soft moods and a hold she only noticed say yes. */
    private String heldLittleAsks(NannyData data, Player little, Hold hold) {
        String name = little.getName();
        NannyData.MoodTier tier = data.getMoodTier() == null ? NannyData.MoodTier.CARING : data.getMoodTier();
        if (tier == NannyData.MoodTier.CUSTOM) tier = data.getCustomTone();
        boolean soft = tier == NannyData.MoodTier.SWEET || tier == NannyData.MoodTier.CARING;
        if (hold.noticed || soft) {
            letOutNow(hold);
            return "All right, " + name + ". Out you come.";
        }
        long left = Math.max(1L, (hold.releaseAtMs - System.currentTimeMillis() + 999L) / 1000L);
        return "Not yet, " + name + ". " + left + " more seconds.";
    }

    /**
     * Whether the chat line should be answered by the trap code for this Nanny. "Let me out"
     * and "i'm stuck" only count when the speaker is really held by her; otherwise they are
     * ordinary talk.
     */
    public boolean shouldHandle(NannyData data, Player speaker, TrapRequestParser.Request req) {
        if (data == null || speaker == null || req == null) return false;
        if (!ENABLED) return false;
        ensureLoaded(data);
        if (req.kind() == TrapRequestParser.Kind.RELEASE && "me".equals(req.name())) {
            Hold h = holds.get(speaker.getUniqueId());
            return h != null && h.nanny.equals(data.getNannyUUID());
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Saved holds
    // ------------------------------------------------------------------

    /** Read the Nanny's saved holds the first time she is seen. */
    public void ensureLoaded(NannyData data) {
        if (data == null || data.getNannyUUID() == null) return;
        if (!ENABLED) return;
        if (loaded.putIfAbsent(data.getNannyUUID(), data) != null) return;
        for (String line : data.getTrapHolds()) {
            TrapHold th = TrapHold.decode(line);
            if (th == null) continue;
            holds.putIfAbsent(th.little(), new Hold(th.little(), data.getNannyUUID(), th.world(),
                    th.x(), th.y(), th.z(), th.lever(), th.closedWhenOn(), th.releaseAtMs(),
                    th.cell(), th.noticed()));
        }
    }

    /** Write the Nanny's holds back to her data. */
    private void persist(UUID nannyId) {
        NannyData data = loaded.get(nannyId);
        if (data == null) return;
        List<String> lines = new ArrayList<>();
        for (Hold h : holds.values()) {
            if (!h.nanny.equals(nannyId)) continue;
            lines.add(new TrapHold(h.little, h.world, h.x, h.y, h.z, h.lever, h.closedWhenOn,
                    h.releaseAtMs, h.noticed, h.cell).encode());
        }
        data.setTrapHolds(lines);
        data.markDirty();
    }

    /** True while the little is held in a trap or an order for it is waiting. */
    public boolean holding(UUID little) {
        return little != null && (holds.containsKey(little) || orderFor(little) != null);
    }

    /** True when she knows a trap with a known cell and the little is not held or ordered already. */
    public boolean canOrderHold(NannyData data, Player little) {
        if (data == null || little == null) return false;
        if (!ENABLED) return false;
        ensureLoaded(data);
        UUID id = little.getUniqueId();
        if (holds.containsKey(id) || orderFor(id) != null) return false;
        return trapFor(data, little.getLocation()) != null;
    }

    /**
     * Her own decision to put a little in the trap: the same order the owner's
     * "put X in the trap" makes. False (and nothing done) when she knows no
     * trap or the little is already held or ordered.
     */
    public boolean orderHold(NannyData data, Player little) {
        if (!canOrderHold(data, little)) return false;
        orders.put(little.getUniqueId(), new Order(data.getNannyUUID(), System.currentTimeMillis()));
        return true;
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
        if (!ENABLED || data == null || switchWatcher == null) return null;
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
        ensureLoaded(data);
        World world = data.getHomeWorld() == null ? null : Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return false;
        Block block = world.getBlockAt(trap.at.x, trap.at.y, trap.at.z);
        // She asks the claim plugins first. Closing is the only trap step that asks:
        // letting a player OUT (open, below) never does.
        if (!com.storynook.nanny.Protection.mayUse(data, little, block)) return false;
        boolean operated;
        if (trap.lever) {
            // Already in the closed position counts: she still opens it later.
            operated = NannyHands.flipLever(block, trap.closedWhenOn)
                    || (block.getType() == org.bukkit.Material.LEVER
                        && NannyHands.isOn(block) == trap.closedWhenOn);
            if (operated) {
                holds.put(little.getUniqueId(), new Hold(little.getUniqueId(), data.getNannyUUID(),
                        world.getName(), trap.at.x, trap.at.y, trap.at.z, true, trap.closedWhenOn,
                        System.currentTimeMillis() + holdSeconds() * 1000L, trap.cell, false));
                persist(data.getNannyUUID());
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

    /**
     * Open the trap and drop the hold. True when the lever was flipped. The
     * little is checked again a few seconds later, in case they are stuck.
     */
    public boolean open(Hold hold) {
        return open(hold, true);
    }

    private boolean open(Hold hold, boolean checkLater) {
        if (hold == null) return false;
        holds.remove(hold.little, hold);
        persist(hold.nanny);
        if (checkLater) {
            stepIns.put(hold.little, new StepIn(hold.little, hold.nanny, hold.world, hold.cell,
                    System.currentTimeMillis()));
        }
        boolean flipped = false;
        // Releasing a held player always wins over protection plugins: this deliberately
        // does NOT call Protection.mayUse, so nobody can be left locked in by a claim.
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
            if (h.nanny.equals(nannyId)) open(h, false);
        }
        orders.values().removeIf(o -> o.nanny().equals(nannyId));
        stepIns.values().removeIf(s -> s.nanny().equals(nannyId));
        NannyData data = loaded.remove(nannyId);
        if (data != null) data.setTrapHolds(null);
        lastNotice.remove(nannyId);
    }

    /** The plugin stops: open every trap that is held closed. */
    public void releaseAll() {
        for (Hold h : new ArrayList<>(holds.values())) open(h, false);
        holds.clear();
        orders.clear();
        stepIns.clear();
        for (NannyData data : loaded.values()) data.setTrapHolds(null);
    }

    // ------------------------------------------------------------------
    // Welfare check, once per cycle
    // ------------------------------------------------------------------

    /**
     * Called every cycle with the spawned Nannies. Opens traps nobody should be
     * shut in (Nanny gone, little offline or in danger), helps out a little who
     * is still stuck after a trap was opened, and notices a little someone else
     * shut in. Each part is on its own so a failure in one does not stop the rest.
     */
    public void tick(Collection<NannyEntity> active, long now) {
        if (!ENABLED) return;
        Map<UUID, NannyEntity> spawned = new HashMap<>();
        if (active != null) {
            for (NannyEntity e : active) {
                if (e == null || e.getData() == null || !e.isSpawned()) continue;
                spawned.put(e.getData().getNannyUUID(), e);
                ensureLoaded(e.getData());
            }
        }
        try {
            loadAllSaved();
        } catch (RuntimeException e) {
            warn("could not read saved holds: " + e);
        }
        try {
            welfareCheck(spawned, now);
        } catch (RuntimeException e) {
            warn("welfare check failed: " + e);
        }
        try {
            stepInCheck(spawned, now);
        } catch (RuntimeException e) {
            warn("step-in check failed: " + e);
        }
        try {
            noticeCheck(spawned, now);
        } catch (RuntimeException e) {
            warn("notice check failed: " + e);
        }
    }

    private void warn(String text) {
        if (plugin != null) plugin.getLogger().warning("[Trap] " + text);
    }

    /** Nannies that are not spawned still have saved holds that must be found and opened. */
    private void loadAllSaved() {
        if (plugin == null || plugin.getNannyManager() == null) return;
        for (NannyData data : new ArrayList<>(plugin.getNannyManager().getAllNannies().values())) {
            if (data != null && !data.getTrapHolds().isEmpty()) ensureLoaded(data);
        }
    }

    private static boolean chunkLoaded(Hold h) {
        World world = Bukkit.getWorld(h.world);
        return world != null && world.isChunkLoaded(h.x >> 4, h.z >> 4);
    }

    private void say(UUID nannyId, Player to, String line) {
        try {
            NannyData data = loaded.get(nannyId);
            if (data == null || plugin == null || plugin.getNannyManager() == null) return;
            NannyChatEngine chat = plugin.getNannyManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, to, line);
        } catch (RuntimeException e) {
            // A line that fails to show is not worth stopping the rescue.
        }
    }

    private void welfareCheck(Map<UUID, NannyEntity> spawned, long now) {
        for (Hold h : new ArrayList<>(holds.values())) {
            Player little = Bukkit.getPlayer(h.little);
            boolean online = little != null && little.isOnline();
            boolean nannyHere = spawned.containsKey(h.nanny);
            if (!online || !nannyHere) {
                // Nobody is there to open it later: open it now, without walking.
                if (chunkLoaded(h)) {
                    open(h, online);
                    event(little, "opened_alone", h);
                }
                continue;
            }
            if (inDanger(little) && chunkLoaded(h)) {
                open(h, true);
                say(h.nanny, little, "That's enough of that. Out you come, " + little.getName() + ".");
                event(little, "opened_danger", h);
            }
        }
    }

    private static boolean inDanger(Player p) {
        return p.getHealth() <= 6.0 || p.getFireTicks() > 0
                || p.getRemainingAir() < p.getMaximumAir() / 2;
    }

    private void stepInCheck(Map<UUID, NannyEntity> spawned, long now) {
        for (StepIn s : new ArrayList<>(stepIns.values())) {
            if (now - s.openedAtMs() < STEP_IN_DELAY_MS) continue;
            stepIns.remove(s.little(), s);
            Player little = Bukkit.getPlayer(s.little());
            if (little == null || !little.isOnline() || s.cell().isEmpty()) continue;
            Location at = little.getLocation();
            if (at.getWorld() == null || !at.getWorld().getName().equals(s.world())) continue;
            int bx = at.getBlockX(), by = at.getBlockY(), bz = at.getBlockZ();
            boolean stuck = s.cell().contains(new HomeMap.Pos(bx, by, bz))
                    || s.cell().contains(new HomeMap.Pos(bx, by + 1, bz))
                    || s.cell().contains(new HomeMap.Pos(bx, by - 1, bz));
            if (!stuck) continue;
            NannyEntity nanny = spawned.get(s.nanny());
            Location target = nanny == null ? null : nanny.getLocation();
            if (target == null || target.getWorld() == null) continue;
            target = target.clone();
            target.setYaw(at.getYaw());
            target.setPitch(at.getPitch());
            little.teleport(target);
            say(s.nanny(), little, "Stuck? Here, I've got you, " + little.getName() + ".");
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_trap", little.getName(), "action", "helped_out");
            }
        }
    }

    private void noticeCheck(Map<UUID, NannyEntity> spawned, long now) {
        if (switchWatcher == null) return;
        for (NannyEntity e : spawned.values()) {
            NannyData data = e.getData();
            Long last = lastNotice.get(data.getNannyUUID());
            if (last != null && now - last < NOTICE_EVERY_MS) continue;
            lastNotice.put(data.getNannyUUID(), now);
            SwitchBook book = switchWatcher.bookFor(data);
            if (book == null) continue;
            boolean hasTrap = false;
            for (SwitchBook.Entry en : book.entries()) {
                if (en.kind == SwitchBook.Kind.TRAP) {
                    hasTrap = true;
                    break;
                }
            }
            if (!hasTrap || data.getHomeWorld() == null) continue;
            World world = Bukkit.getWorld(data.getHomeWorld());
            if (world == null) continue;
            for (UUID id : data.getLittles()) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || !p.isOnline() || !world.equals(p.getWorld())) continue;
                if (holds.containsKey(id) || orders.containsKey(id)) continue;
                Location at = p.getLocation();
                // Honey lets feet sink a little below the block line, so round to the
                // nearest block height instead of always rounding down.
                int feetY = (int) Math.floor(at.getY() + 0.5);
                SwitchBook.Entry trap = book.trapHolding(at.getBlockX(), feetY, at.getBlockZ());
                if (trap == null || !trap.lever) continue;
                Block lever = world.getBlockAt(trap.at.x, trap.at.y, trap.at.z);
                if (lever.getType() != org.bukkit.Material.LEVER
                        || NannyHands.isOn(lever) != trap.closedWhenOn) continue;
                holds.put(id, new Hold(id, data.getNannyUUID(), world.getName(), trap.at.x, trap.at.y,
                        trap.at.z, true, trap.closedWhenOn, now + holdSeconds() * 1000L, trap.cell, true));
                persist(data.getNannyUUID());
                say(data.getNannyUUID(), p, "I see you in there, " + p.getName()
                        + ". I'll let you out in a little while.");
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_trap", p.getName(), "action", "noticed",
                            "at", trap.at.x + "," + trap.at.y + "," + trap.at.z);
                }
            }
        }
    }

    private static void event(Player little, String action, Hold h) {
        if (!TestEvents.isEnabled()) return;
        TestEvents.event("nanny_trap", little == null ? null : little.getName(),
                "action", action, "at", h.x + "," + h.y + "," + h.z);
    }
}
