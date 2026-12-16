package com.storynook.nanny.farm;

import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.SpeakerRelationship;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import com.storynook.nanny.home.SwitchBook;
import com.storynook.nanny.home.SwitchWatcher;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Teaches the Nanny the farms in her home and runs them when asked. She
 * learns a farm by watching: when a player uses a lever or button in her home,
 * she looks for twelve seconds at what comes out (crops or other produce),
 * where it goes and what moves. A switch that gave produce is a farm.
 *
 * <p>She is told what to do with a farm in chat ({@link #handleRequest}); the
 * work itself is done by {@code tasks/FarmTask}. Everything runs on the
 * server thread, and every event handler returns at once when no watch is open.
 */
public final class FarmService implements Listener {

    /** How long a watch lasts (12 seconds). */
    public static final int WATCH_TICKS = 240;
    /** How far from the switch the farm may be, on each axis. */
    public static final int WATCH_RADIUS = 16;
    /** A ripe farm needs at least this many ripe plants... */
    private static final int MIN_RIPE = 4;
    /** ...and at least this share of all its plants ripe. */
    private static final double RIPE_FRACTION = 0.7;

    private final Plugin plugin;
    private final HomeScanner scanner;
    private final SwitchWatcher switches;
    private final Supplier<Collection<NannyData>> nannies;

    /** One book per Nanny, loaded from her saved farms on first use. */
    private final Map<UUID, FarmBook> books = new ConcurrentHashMap<>();
    /** Watches still open; server thread only. */
    private final List<Watch> open = new ArrayList<>();
    /** The farm she was told to run now, per Nanny. */
    private final Map<UUID, HomeMap.Pos> pending = new ConcurrentHashMap<>();
    /** For each kept farm, when to look at it again (ms); missing means now. */
    private final Map<UUID, Map<HomeMap.Pos, Long>> nextCheck = new ConcurrentHashMap<>();

    public FarmService(Plugin plugin, HomeScanner scanner, SwitchWatcher switches,
                       Supplier<Collection<NannyData>> nannies) {
        this.plugin = plugin;
        this.scanner = scanner;
        this.switches = switches;
        this.nannies = nannies;
    }

    /** One watch: a switch in use and what was seen around it. */
    private static final class Watch {
        final String worldName;
        final int x, y, z;
        final boolean lever;
        final List<NannyData> owners;
        final Map<String, Integer> tally = new LinkedHashMap<>();
        final List<int[]> points = new ArrayList<>();
        final Set<HomeMap.Pos> chests = new LinkedHashSet<>();
        boolean mechanical;
        boolean ended;

        Watch(String worldName, int x, int y, int z, boolean lever, List<NannyData> owners) {
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.lever = lever;
            this.owners = owners;
        }

        boolean near(String world, int px, int py, int pz) {
            return worldName.equals(world)
                    && Math.abs(px - x) <= WATCH_RADIUS
                    && Math.abs(py - y) <= WATCH_RADIUS
                    && Math.abs(pz - z) <= WATCH_RADIUS;
        }
    }

    // ------------------------------------------------------------------
    // Books
    // ------------------------------------------------------------------

    /** The Nanny's farm book, created from her saved lines on first use. */
    public FarmBook bookFor(NannyData data) {
        if (data == null) return new FarmBook();
        return books.computeIfAbsent(data.getNannyUUID(),
                id -> FarmBook.decodeAll(data.getFarms()));
    }

    private void save(NannyData data, FarmBook book) {
        data.setFarms(book.encodeAll());
        data.markDirty();
    }

    /** Drop what is known about the Nanny (and any watch of hers). */
    public void forget(UUID nannyId) {
        books.remove(nannyId);
        pending.remove(nannyId);
        nextCheck.remove(nannyId);
        open.removeIf(w -> {
            for (NannyData d : w.owners) {
                if (d.getNannyUUID().equals(nannyId)) return true;
            }
            return false;
        });
    }

    /** Every produce name over all her farms (upper case, no repeats). */
    public Set<String> knownProduce(NannyData data) {
        Set<String> out = new LinkedHashSet<>();
        for (FarmBook.Farm f : bookFor(data).farms()) {
            for (String p : f.produce) {
                if (p != null) out.add(p.toUpperCase(Locale.ROOT));
            }
        }
        return out;
    }

    /** She forgets a farm whose switch is gone. */
    public void forgetFarm(NannyData data, FarmBook.Farm farm) {
        if (data == null || farm == null) return;
        FarmBook book = bookFor(data);
        book.remove(farm.at.x, farm.at.y, farm.at.z);
        save(data, book);
        List<String> jobs = new ArrayList<>(data.getFarmJobs());
        if (jobs.remove(key(farm.at))) data.setFarmJobs(jobs);
        pending.remove(data.getNannyUUID(), farm.at);
    }

    private static String key(HomeMap.Pos p) {
        return p.x + "," + p.y + "," + p.z;
    }

    private static HomeMap.Pos parseKey(String s) {
        if (s == null) return null;
        String[] f = s.trim().split(",", -1);
        if (f.length != 3) return null;
        try {
            return new HomeMap.Pos(Integer.parseInt(f[0].trim()),
                    Integer.parseInt(f[1].trim()), Integer.parseInt(f[2].trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Watching
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        try {
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
            if (event.getHand() != EquipmentSlot.HAND) return;
            if (event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return;
            Block block = event.getClickedBlock();
            if (block == null) return;
            Material type = block.getType();
            boolean lever = type == Material.LEVER;
            if (!lever && !type.name().endsWith("_BUTTON")) return;
            openWatch(block, lever, null);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[FarmService] failed to watch a switch: " + e.getMessage());
        }
    }

    /**
     * Opens a watch for the switch unless one is already open. {@code extra}
     * (may be null) is a Nanny who is always among the owners. Returns the
     * watch or null when nothing was opened.
     */
    private Watch openWatch(Block block, boolean lever, NannyData extra) {
        World world = block.getWorld();
        if (world == null) return null;
        String worldName = world.getName();
        int x = block.getX(), y = block.getY(), z = block.getZ();
        List<NannyData> owners = new ArrayList<>();
        Collection<NannyData> all = nannies.get();
        if (all != null) {
            for (NannyData d : all) {
                if (d != null && scanner.inHome(d, worldName, x, y, z)) owners.add(d);
            }
        }
        if (extra != null && !owners.contains(extra)) owners.add(extra);
        if (owners.isEmpty()) return null;
        for (Watch w : open) {
            if (w.worldName.equals(worldName) && w.x == x && w.y == y && w.z == z) return null;
        }
        Watch watch = new Watch(worldName, x, y, z, lever, owners);
        open.add(watch);
        Bukkit.getScheduler().runTaskLater(plugin, () -> finish(watch), WATCH_TICKS);
        return watch;
    }

    /** She uses a farm herself: watch it so the yield is measured. */
    public void beginRun(NannyData data, FarmBook.Farm farm) {
        if (data == null || farm == null) return;
        World world = data.getHomeWorld() == null ? null : Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return;
        Block block = world.getBlockAt(farm.at.x, farm.at.y, farm.at.z);
        openWatch(block, farm.lever, data);
    }

    /** True while a watch of this farm's switch is still open. */
    public boolean isWatching(FarmBook.Farm farm) {
        if (farm == null || open.isEmpty()) return false;
        for (Watch w : open) {
            if (w.x == farm.at.x && w.y == farm.at.y && w.z == farm.at.z) return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (open.isEmpty()) return;
        try {
            org.bukkit.inventory.ItemStack stack = event.getEntity().getItemStack();
            String name = stack.getType().name();
            if (!FarmPolicy.isProduce(name)) return;
            Location at = event.getLocation();
            if (at.getWorld() == null) return;
            String world = at.getWorld().getName();
            int bx = at.getBlockX(), by = at.getBlockY(), bz = at.getBlockZ();
            for (Watch w : open) {
                if (!w.near(world, bx, by, bz)) continue;
                w.tally.merge(name, stack.getAmount(), Integer::sum);
                w.points.add(new int[] {bx, by, bz});
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[FarmService] failed to note an item: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (open.isEmpty()) return;
        noteMechanical(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (open.isEmpty()) return;
        noteMechanical(event.getBlock());
    }

    private void noteMechanical(Block block) {
        try {
            if (block == null || block.getWorld() == null) return;
            String world = block.getWorld().getName();
            for (Watch w : open) {
                if (!w.near(world, block.getX(), block.getY(), block.getZ())) continue;
                w.mechanical = true;
                w.points.add(new int[] {block.getX(), block.getY(), block.getZ()});
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[FarmService] failed to note a machine: " + e.getMessage());
        }
    }

    /** Produce moving into a chest or barrel near a watch marks a collection chest. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemMove(InventoryMoveItemEvent event) {
        if (open.isEmpty()) return;
        try {
            if (!FarmPolicy.isProduce(event.getItem().getType().name())) return;
            // Asking the inventory for its location is cheaper than asking for its holder.
            Location at = event.getDestination().getLocation();
            if (at == null || at.getWorld() == null) return;
            Material kind = at.getBlock().getType();
            if (kind != Material.CHEST && kind != Material.TRAPPED_CHEST && kind != Material.BARREL) return;
            String world = at.getWorld().getName();
            for (Watch w : open) {
                if (w.near(world, at.getBlockX(), at.getBlockY(), at.getBlockZ())) {
                    w.chests.add(new HomeMap.Pos(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
                }
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[FarmService] failed to note a chest: " + e.getMessage());
        }
    }

    /** The watch is over: record what it saw in every owning Nanny's book. */
    private void finish(Watch watch) {
        try {
            open.remove(watch);
            if (watch.ended) return;
            watch.ended = true;
            List<String> produce = new ArrayList<>(watch.tally.keySet());
            produce.sort((a, b) -> Integer.compare(watch.tally.get(b), watch.tally.get(a)));
            int total = 0;
            for (int n : watch.tally.values()) total += n;
            HomeMap.Pos at = new HomeMap.Pos(watch.x, watch.y, watch.z);

            for (NannyData data : watch.owners) {
                SwitchBook.Entry known = switches.bookFor(data).get(watch.x, watch.y, watch.z);
                if (known != null && known.kind == SwitchBook.Kind.TRAP) continue;
                FarmBook book = bookFor(data);
                FarmBook.Farm old = book.get(watch.x, watch.y, watch.z);
                if (watch.tally.isEmpty()) {
                    if (old == null) continue;
                    book.put(new FarmBook.Farm(old.at, old.lever, old.produce,
                            old.minX, old.minY, old.minZ, old.maxX, old.maxY, old.maxZ,
                            old.chests, 0));
                    save(data, book);
                    continue;
                }
                int[] box = FarmPolicy.box(watch.points, 2);
                if (box == null) continue;
                if (old != null) {
                    // A later run may show only part of the field; never shrink the box.
                    box[0] = Math.min(box[0], old.minX);
                    box[1] = Math.min(box[1], old.minY);
                    box[2] = Math.min(box[2], old.minZ);
                    box[3] = Math.max(box[3], old.maxX);
                    box[4] = Math.max(box[4], old.maxY);
                    box[5] = Math.max(box[5], old.maxZ);
                }
                List<HomeMap.Pos> chests = new ArrayList<>(watch.chests);
                if (chests.isEmpty() && old != null) chests = new ArrayList<>(old.chests);
                book.put(new FarmBook.Farm(at, watch.lever, produce,
                        box[0], box[1], box[2], box[3], box[4], box[5], chests, total));
                save(data, book);
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_farm_learned", data.getName(),
                            "at", key(at),
                            "produce", String.join("+", produce),
                            "yield", String.valueOf(total),
                            "chests", String.valueOf(chests.size()));
                }
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[FarmService] failed to finish a watch: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Is it ready?
    // ------------------------------------------------------------------

    /** {ripe, growing} counted over the farm's box; unloaded chunks are skipped. */
    public int[] readiness(FarmBook.Farm farm, World world) {
        int ripe = 0, growing = 0;
        if (farm == null || world == null) return new int[] {0, 0};
        int minY = Math.max(farm.minY, world.getMinHeight());
        int maxY = Math.min(farm.maxY, world.getMaxHeight() - 1);
        for (int x = farm.minX; x <= farm.maxX; x++) {
            for (int z = farm.minZ; z <= farm.maxZ; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = minY; y <= maxY; y++) {
                    Block b = world.getBlockAt(x, y, z);
                    Material type = b.getType();
                    if (type == Material.AIR) continue;
                    String name = type.name();
                    if (FarmPolicy.isAgeCrop(name)) {
                        if (b.getBlockData() instanceof Ageable a) {
                            if (a.getAge() >= a.getMaximumAge()) ripe++;
                            else growing++;
                        }
                    } else if (FarmPolicy.isStackCrop(name)) {
                        if (b.getRelative(0, -1, 0).getType() == type) continue; // not the base
                        if (b.getRelative(0, 1, 0).getType() == type) ripe++;
                        else growing++;
                    } else if (FarmPolicy.isFruitBlock(name)) {
                        ripe++;
                    }
                }
            }
        }
        return new int[] {ripe, growing};
    }

    /** True when the farm is worth running; a box with no crops at all counts as ready. */
    public boolean ready(FarmBook.Farm farm, World world) {
        int[] r = readiness(farm, world);
        if (r[0] + r[1] == 0) return true;
        return FarmPolicy.ready(r[0], r[1], MIN_RIPE, RIPE_FRACTION);
    }

    // ------------------------------------------------------------------
    // Jobs
    // ------------------------------------------------------------------

    /**
     * The farm she should run now: the one she was told to run, else the first
     * kept farm that is due and ripe. Null when there is none.
     */
    public FarmBook.Farm due(NannyData data, World world, long now) {
        if (data == null || world == null) return null;
        UUID id = data.getNannyUUID();
        FarmBook book = bookFor(data);
        HomeMap.Pos p = pending.get(id);
        if (p != null) {
            FarmBook.Farm f = book.get(p.x, p.y, p.z);
            if (f != null) return f;
            pending.remove(id);
        }
        List<String> jobs = data.getFarmJobs();
        if (jobs.isEmpty()) return null;
        Map<HomeMap.Pos, Long> checks = nextCheck.computeIfAbsent(id, k -> new ConcurrentHashMap<>());
        for (String job : new ArrayList<>(jobs)) {
            HomeMap.Pos jp = parseKey(job);
            if (jp == null) continue;
            FarmBook.Farm f = book.get(jp.x, jp.y, jp.z);
            if (f == null) continue;
            Long next = checks.get(jp);
            if (next != null && now < next) continue;
            if (ready(f, world)) return f;
            checks.put(jp, now + FarmPolicy.nextCheckMs(false, 0));
        }
        return null;
    }

    /**
     * She gives up on a run she could not finish: the pending order is dropped
     * and a kept farm is looked at again in a minute.
     */
    public void abandon(NannyData data, FarmBook.Farm farm, long now) {
        if (data == null || farm == null) return;
        pending.remove(data.getNannyUUID(), farm.at);
        nextCheck.computeIfAbsent(data.getNannyUUID(), k -> new ConcurrentHashMap<>())
                .put(farm.at, now + FarmPolicy.nextCheckMs(false, 0));
    }

    /**
     * The run is over: the next look at the kept farm depends on what the run
     * gave, and a pending order is cleared. Returns the farm as she now knows
     * it (with the yield the watch saw), or the given one.
     */
    public FarmBook.Farm finishRun(NannyData data, FarmBook.Farm farm, long now) {
        if (data == null || farm == null) return farm;
        UUID id = data.getNannyUUID();
        FarmBook.Farm fresh = bookFor(data).get(farm.at.x, farm.at.y, farm.at.z);
        if (fresh == null) fresh = farm;
        pending.remove(id, farm.at);
        nextCheck.computeIfAbsent(id, k -> new ConcurrentHashMap<>())
                .put(farm.at, now + FarmPolicy.nextCheckMs(true, fresh.lastYield));
        return fresh;
    }

    // ------------------------------------------------------------------
    // Requests
    // ------------------------------------------------------------------

    private static final String NONE_KNOWN =
            "I don't know any farms here. Use a farm's switch once where I can see and I'll learn how it works.";

    private static String label(FarmBook.Farm f) {
        return f.produce.isEmpty() ? "farm" : f.name() + " farm";
    }

    private static String listOf(List<FarmBook.Farm> farms) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < farms.size(); i++) {
            if (i > 0) sb.append(i == farms.size() - 1 ? " and " : ", ");
            sb.append("the ").append(label(farms.get(i)));
        }
        return sb.toString();
    }

    /** Carry out a request and return the sentence she says; never null. */
    public String handleRequest(NannyData data, Player speaker, FarmRequestParser.Request req) {
        if (data == null || req == null) return "I'm not sure what you mean.";
        if (speaker != null && data.relationshipOf(speaker.getUniqueId()) == SpeakerRelationship.VISITOR) {
            return "I only do that for my family.";
        }
        FarmBook book = bookFor(data);
        List<FarmBook.Farm> all = book.farms();
        List<String> jobs = data.getFarmJobs();

        if (req.kind() == FarmRequestParser.Kind.LIST) {
            if (all.isEmpty()) return NONE_KNOWN;
            String text = "I know " + listOf(all) + ".";
            List<FarmBook.Farm> kept = new ArrayList<>();
            for (FarmBook.Farm f : all) {
                if (jobs.contains(key(f.at))) kept.add(f);
            }
            if (!kept.isEmpty()) text += " I'm keeping " + listOf(kept) + " going.";
            return text;
        }

        if (all.isEmpty()) return NONE_KNOWN;
        FarmBook.Farm farm;
        if (req.produce() != null) {
            farm = book.byProduce(req.produce());
            if (farm == null) {
                return "I don't know a "
                        + com.storynook.nanny.house.HouseWork.pretty(req.produce()) + " farm.";
            }
        } else if (all.size() == 1) {
            farm = all.get(0);
        } else {
            return "Which farm? I know " + listOf(all) + ".";
        }

        UUID id = data.getNannyUUID();
        String name = label(farm);
        switch (req.kind()) {
            case RUN -> {
                pending.put(id, farm.at);
                return "All right, I'll run the " + name + ".";
            }
            case KEEP -> {
                List<String> next = new ArrayList<>(jobs);
                if (!next.contains(key(farm.at))) next.add(key(farm.at));
                data.setFarmJobs(next);
                data.markDirty();
                Map<HomeMap.Pos, Long> checks = nextCheck.get(id);
                if (checks != null) checks.remove(farm.at);
                return "I'll keep an eye on the " + name + " and run it when it's ready.";
            }
            default -> {
                List<String> next = new ArrayList<>(jobs);
                boolean wasKept = next.remove(key(farm.at));
                boolean wasPending = pending.remove(id, farm.at);
                if (wasKept) {
                    data.setFarmJobs(next);
                    data.markDirty();
                }
                if (!wasKept && !wasPending) return "I'm not running the " + name + ".";
                return "All right, I'll leave the " + name + " alone.";
            }
        }
    }
}
