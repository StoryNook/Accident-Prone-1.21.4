package com.storynook.nanny.home;

import com.storynook.nanny.NannyData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * The Bukkit side of the Nanny's home knowledge: scans her home area a little
 * at a time into a {@link HomeMap}, keeps the map up to date when blocks are
 * placed or broken, and lets her "look around" — peek into the nearest stale
 * container the way a player who lives there would.
 */
public final class HomeScanner {

    /** How far below the home centre the scan reaches. */
    public static final int DOWN = 20;
    /** How far above the home centre the scan reaches. */
    public static final int UP = 10;
    /** A full scan is redone at most this often. */
    public static final long RESCAN_AFTER_MS = 10 * 60_000L;
    /** How close she must be to a container to look into it. */
    public static final double LOOK_DISTANCE = 4.0;
    /** A container is not looked into again before this long. */
    public static final long LOOK_AGAIN_AFTER_MS = 60_000L;
    /** At most this many open-water positions are remembered per home. */
    public static final int MAX_OPEN_WATER = 24;

    /**
     * Pseudo item keys for "what kind of thing did I see in here", added to the
     * remembered contents next to the real item keys so
     * {@link HomeMap#bestSource(String, double, double, double)} can answer
     * "where did I see food?".
     */
    public static final String CAT_DIAPERS = "@diapers";
    public static final String CAT_FOOD = "@food";
    public static final String CAT_WATER = "@water";
    /** Pseudo item key: how many empty slots a (non-furnace) container has. */
    public static final String FREE_KEY = "@free";

    /** How long one item takes in the given station, in milliseconds. */
    public static long cookMs(String station) {
        if ("SMOKER".equals(station) || "BLAST_FURNACE".equals(station)) return 5000L;
        return 10000L;
    }

    /**
     * Maps a stack to the category it belongs to, or null when it belongs to
     * none. Set by {@link com.storynook.nanny.NannyManager} so the Bukkit
     * predicates stay the single source of truth.
     */
    private volatile java.util.function.Function<org.bukkit.inventory.ItemStack, String> categoriser = s -> null;

    /**
     * Install the category lookup. Passing null (or a null function) resets it
     * to "nothing is categorised".
     */
    public void setCategoriser(java.util.function.Function<org.bukkit.inventory.ItemStack, String> categoriser) {
        this.categoriser = categoriser == null ? s -> null : categoriser;
    }

    /**
     * True when a FURNACE block is really a "washer" (a resource pack model
     * with a custom model data tag) rather than a furnace. Set by
     * {@link com.storynook.nanny.NannyManager}; a washer is remembered as
     * {@link HomeMap.Kind#WASHER}, never as a furnace.
     */
    private volatile java.util.function.Predicate<Block> washerCheck = b -> false;

    /** Install the washer check. Passing null resets it to "nothing is a washer". */
    public void setWasherCheck(java.util.function.Predicate<Block> washerCheck) {
        this.washerCheck = washerCheck == null ? b -> false : washerCheck;
    }

    /**
     * True when a water block is really a toilet (an iron trapdoor above it)
     * and must not be remembered as a water source. Set by
     * {@link com.storynook.nanny.NannyManager}.
     */
    private volatile java.util.function.Predicate<Block> toiletCheck = b -> false;

    /** Install the toilet check. Passing null resets it to "nothing is a toilet". */
    public void setToiletCheck(java.util.function.Predicate<Block> toiletCheck) {
        this.toiletCheck = toiletCheck == null ? b -> false : toiletCheck;
    }

    /**
     * What the Nanny makes of the block at {@code block}: the plain material
     * kind, refined with the washer and toilet checks and with the open-water
     * cap. Null when she does not care about it (or when a toilet is involved).
     */
    private HomeMap.Kind kindOfBlock(Block block, HomeMap map) {
        Material m = block.getType();
        HomeMap.Kind k = HomeMap.kindOf(m.name());
        if ((k == HomeMap.Kind.BAMBOO || k == HomeMap.Kind.CACTUS)
                && block.getRelative(org.bukkit.block.BlockFace.DOWN).getType() == m) {
            return null;   // only the bottom piece of a stalk is remembered
        }
        if (k == HomeMap.Kind.FURNACE && m == Material.FURNACE && safeTest(washerCheck, block)) {
            return HomeMap.Kind.WASHER;
        }
        if (m == Material.BARRIER && safeTest(washerCheck, block)) {
            // A current washer: a barrier block that the washer registry knows.
            return HomeMap.Kind.WASHER;
        }
        if (k == HomeMap.Kind.WATER && safeTest(toiletCheck, block)) {
            // A toilet is not a water source.
            return null;
        }
        if (k == null && m == Material.WATER) {
            // Open water: only the surface counts, and only up to a cap so a
            // big lake does not flood her memory.
            if (block.getRelative(org.bukkit.block.BlockFace.UP).getType() == Material.WATER) return null;
            if (map.kindAt(block.getX(), block.getY(), block.getZ()) == HomeMap.Kind.WATER) {
                return HomeMap.Kind.WATER;
            }
            if (map.count(HomeMap.Kind.WATER) < MAX_OPEN_WATER) return HomeMap.Kind.WATER;
            return null;
        }
        return k;
    }

    /** Run a check predicate; a failing check counts as "no". */
    private static boolean safeTest(java.util.function.Predicate<Block> check, Block block) {
        try {
            return check.test(block);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Opens a chest's lid while she is in it (null in tests and when not wired). */
    private volatile ChestLids lids;

    /** Install the lid animator. Null switches it off. */
    public void setLids(ChestLids lids) {
        this.lids = lids;
    }

    /** She is at this container: show it (lid open for a moment). */
    private void showLid(Block block) {
        ChestLids l = lids;
        if (l != null && block != null) l.touch(block);
    }

    private final Logger logger;
    private final Map<UUID, HomeMap> maps = new ConcurrentHashMap<>();
    private final Map<UUID, HomeScanCursor> cursors = new ConcurrentHashMap<>();
    /** The home (world + block x,y,z + radius) each Nanny's map was scanned for. */
    private final Map<UUID, String> scannedHomes = new ConcurrentHashMap<>();

    public HomeScanner(Logger logger) {
        this.logger = logger;
    }

    /** The Nanny's home map, created empty on first use. */
    public HomeMap mapFor(UUID nannyId) {
        return maps.computeIfAbsent(nannyId, id -> new HomeMap());
    }

    // ---- the home area that grows with use (see HomeArea) ----

    /** A square of home nobody has used for this many days, and that holds nothing she remembers, drops out. */
    public static volatile int shrinkAfterDays = 7;

    private static final long DAY_MS = 86_400_000L;

    private final Map<UUID, HomeArea> areas = new ConcurrentHashMap<>();
    private final Map<UUID, String> areaHomes = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastExpireDay = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> rescanSoon = ConcurrentHashMap.newKeySet();
    /** Nannies whose current scan is the one-time look over their old radius. */
    private final java.util.Set<UUID> seeding = ConcurrentHashMap.newKeySet();

    /**
     * Her growing home area, or null when she uses the fixed radius (or has no home). A moved home
     * point starts a new area.
     */
    public HomeArea areaFor(NannyData data) {
        if (data == null || !data.isHomeAuto()) return null;
        String world = data.getHomeWorld();
        if (world == null || world.isEmpty()) return null;
        int hx = (int) Math.floor(data.getHomeX());
        int hz = (int) Math.floor(data.getHomeZ());
        String signature = world + ":" + hx + "," + hz;
        UUID id = data.getNannyUUID();
        HomeArea area = areas.get(id);
        if (area == null || !signature.equals(areaHomes.get(id))) {
            boolean moved = area != null;
            area = moved ? new HomeArea(hx, hz) : HomeArea.decode(hx, hz, data.getHomeAreaLines());
            if (moved) {
                data.setHomeAreaLines(new java.util.ArrayList<>());
                data.markDirty();
            }
            areas.put(id, area);
            areaHomes.put(id, signature);
        }
        int cells = area.size();
        if (cells != data.getHomeReachCells()) data.setHomeReach(area.reach(hx, hz), cells);
        return area;
    }

    /** Her owner moved or cleared her home: the grown area belongs to the old place. */
    public void resetArea(NannyData data) {
        if (data == null) return;
        areas.remove(data.getNannyUUID());
        areaHomes.remove(data.getNannyUUID());
        data.setHomeAreaLines(new java.util.ArrayList<>());
        data.setHomeAreaSeeded(true);
        seeding.remove(data.getNannyUUID());
        data.markDirty();
    }

    private void saveArea(NannyData data, HomeArea area) {
        data.setHomeAreaLines(area.encode());
        data.markDirty();
    }

    /**
     * Someone of her household did something at this block (built, broke, opened, slept, farmed).
     * A square next to her home joins it. True when her home grew.
     */
    public boolean noteUse(NannyData data, String worldName, int x, int z, long nowMs) {
        HomeArea area = areaFor(data);
        if (area == null || worldName == null || !worldName.equals(data.getHomeWorld())) return false;
        if (!area.use(x, z, nowMs / DAY_MS)) return false;
        rescanSoon.add(data.getNannyUUID());
        saveArea(data, area);
        return true;
    }

    /** The owner adds the square they stand on. True when something changed. */
    public boolean addCell(NannyData data, String worldName, int x, int z, long nowMs) {
        HomeArea area = areaFor(data);
        if (area == null || worldName == null || !worldName.equals(data.getHomeWorld())) return false;
        if (!area.add(x, z, nowMs / DAY_MS)) return false;
        rescanSoon.add(data.getNannyUUID());
        saveArea(data, area);
        return true;
    }

    /** The owner takes the square they stand on out of her home. True when something changed. */
    public boolean removeCell(NannyData data, String worldName, int x, int z) {
        HomeArea area = areaFor(data);
        if (area == null || worldName == null || !worldName.equals(data.getHomeWorld())) return false;
        if (!area.remove(x, z)) return false;
        HomeArea a = area;
        mapFor(data.getNannyUUID()).removeIf(p -> !a.contains(p.x, p.z));
        saveArea(data, area);
        return true;
    }

    /**
     * Whether a block next to her home shows that the place is built on and belongs with it: the
     * things she remembers (not water, and not sugar cane, which also grows wild) and fences.
     */
    static boolean pullsHomeOut(Material type) {
        if (type == null) return false;
        String name = type.name();
        if (name.endsWith("_FENCE") || name.endsWith("_FENCE_GATE")) return true;
        HomeMap.Kind kind = HomeMap.kindOf(name);
        // Water, cane, bamboo, cactus, berries, wart and cocoa are also found in the wild.
        return kind != null && kind != HomeMap.Kind.WATER && kind != HomeMap.Kind.CANE
                && kind != HomeMap.Kind.BAMBOO && kind != HomeMap.Kind.CACTUS && kind != HomeMap.Kind.BERRY
                && kind != HomeMap.Kind.WART && kind != HomeMap.Kind.COCOA;
    }

    /** Once a day: squares nobody used for a while, and that hold nothing she remembers, drop out. */
    private void expireArea(NannyData data, HomeArea area, HomeMap map, long nowMs) {
        long day = nowMs / DAY_MS;
        UUID id = data.getNannyUUID();
        Long last = lastExpireDay.get(id);
        if (last != null && last == day) return;
        lastExpireDay.put(id, day);
        int gone = area.expire(day, shrinkAfterDays,
                (cx, cz) -> map.anyIn(cx * HomeArea.CELL, cz * HomeArea.CELL,
                        cx * HomeArea.CELL + HomeArea.CELL - 1, cz * HomeArea.CELL + HomeArea.CELL - 1));
        if (gone > 0) map.removeIf(p -> !area.contains(p.x, p.z));
        saveArea(data, area);
    }

    /** Drop everything known about the Nanny. */
    public void forget(UUID nannyId) {
        areas.remove(nannyId);
        areaHomes.remove(nannyId);
        lastExpireDay.remove(nannyId);
        rescanSoon.remove(nannyId);
        maps.remove(nannyId);
        cursors.remove(nannyId);
        scannedHomes.remove(nannyId);
    }

    /**
     * Look at up to {@code blockBudget} blocks of the Nanny's home area. Must
     * be called on the server thread. Returns the number of blocks looked at.
     */
    public int scanStep(NannyData data, int blockBudget, long nowMs) {
        String worldName = data.getHomeWorld();
        if (worldName == null || worldName.isEmpty()) return 0;
        World world = Bukkit.getWorld(worldName);
        if (world == null) return 0;

        UUID id = data.getNannyUUID();
        int homeX = (int) Math.floor(data.getHomeX());
        int homeY = (int) Math.floor(data.getHomeY());
        int homeZ = (int) Math.floor(data.getHomeZ());
        int radius = data.getHomeRadius();

        // A moved home invalidates everything known about the old one.
        // A growing area keeps what is known while it grows; only a moved home point starts over.
        HomeArea area = areaFor(data);
        String signature = worldName + ":" + homeX + "," + homeY + "," + homeZ + ":"
                + (area != null ? "auto" : String.valueOf(radius));
        String remembered = scannedHomes.get(id);
        if (!signature.equals(remembered)) {
            mapFor(id).clear();
            cursors.remove(id);
            scannedHomes.put(id, signature);
        }

        HomeMap map = mapFor(id);
        HomeScanCursor cursor = cursors.get(id);
        if (cursor == null) {
            boolean soon = rescanSoon.remove(id);
            if (map.isScanned() && nowMs - map.lastScanMs() < RESCAN_AFTER_MS && !soon) return 0;
            // A rescan does NOT clear the map first: stale blocks are removed
            // as the scan passes over them.
            if (area != null && !data.isHomeAreaSeeded()) {
                // A Nanny from before the growing area: look over her old radius once, and every
                // square that holds something she would remember becomes part of her home.
                seeding.add(id);
                cursor = new HomeScanCursor(homeX, homeY, homeZ, radius, DOWN, UP);
            } else if (area != null) {
                seeding.remove(id);
                expireArea(data, area, map, nowMs);
                // The ring of squares just outside is looked over too: what is built there joins home.
                int[] b = area.bounds();
                int ring = HomeArea.NEAR * HomeArea.CELL;
                cursor = HomeScanCursor.box(b[0] - ring, b[2] + ring, b[1] - ring, b[3] + ring, homeY, DOWN, UP);
            } else {
                cursor = new HomeScanCursor(homeX, homeY, homeZ, radius, DOWN, UP);
            }
            cursors.put(id, cursor);
        }

        int looked = 0;
        while (looked < blockBudget && cursor.hasNext()) {
            int x = cursor.x();
            int y = cursor.y();
            int z = cursor.z();
            boolean seedingNow = area != null && seeding.contains(id);
            boolean outside = area != null && !seedingNow && !area.contains(x, z);
            if (!world.isChunkLoaded(x >> 4, z >> 4) || (outside && !area.near(x, z))) {
                // Never load a chunk just to scan it; and the box round a grown area has gaps.
                cursor.skipColumn();
                looked++;
                continue;
            }
            if (outside) {
                // Next to home: something built here makes the square part of home (when the
                // household may use it; another player's claim stays out).
                Block built = world.getBlockAt(x, y, z);
                if (pullsHomeOut(built.getType()) && com.storynook.nanny.Protection.wouldAllowUse(data, built)
                        && area.use(x, z, nowMs / DAY_MS)) {
                    rescanSoon.add(id);   // go round again: the square beyond may join next
                    saveArea(data, area);
                    cursor.skipColumn();  // its blocks are recorded on that next round
                } else {
                    cursor.advance();
                }
                looked++;
                continue;
            }
            HomeMap.Kind k = kindOfBlock(world.getBlockAt(x, y, z), map);
            if (k != null && seedingNow && !area.contains(x, z)) {
                area.include(x, z, nowMs / DAY_MS);
            }
            if (k != null && (area == null || area.contains(x, z))) {
                map.put(k, x, y, z);
            } else if (map.kindAt(x, y, z) != null) {
                map.remove(x, y, z);
            }
            cursor.advance();
            looked++;
        }

        if (!cursor.hasNext()) {
            if (area != null && seeding.remove(id)) {
                data.setHomeAreaSeeded(true);
                saveArea(data, area);
            }
            map.markScanComplete(nowMs);
            cursors.remove(id);
        }
        return looked;
    }

    /**
     * True when the position lies inside the Nanny's home area: same world,
     * within the radius on x and z, and within {@link #DOWN} below /
     * {@link #UP} above the home y. False when she has no home.
     */
    public boolean inHome(NannyData data, String worldName, int x, int y, int z) {
        if (data == null) return false;
        String homeWorld = data.getHomeWorld();
        if (homeWorld == null || homeWorld.isEmpty()) return false;
        if (worldName == null || !homeWorld.equals(worldName)) return false;
        int homeX = (int) Math.floor(data.getHomeX());
        int homeY = (int) Math.floor(data.getHomeY());
        int homeZ = (int) Math.floor(data.getHomeZ());
        HomeArea area = areaFor(data);
        if (area != null) return area.contains(x, z) && y >= homeY - DOWN && y <= homeY + UP;
        int radius = data.getHomeRadius();
        if (Math.abs(x - homeX) > radius) return false;
        if (Math.abs(z - homeZ) > radius) return false;
        return y >= homeY - DOWN && y <= homeY + UP;
    }

    /**
     * Keep every Nanny's map up to date after a block changed in the world.
     * Like the coordinate-based overload, but the kind is decided from the
     * block itself (washer and toilet checks, open-water cap), so it is the
     * one to use for placed blocks.
     */
    public void onBlockChanged(Collection<NannyData> nannies, Block block) {
        if (nannies == null || nannies.isEmpty()) return;
        if (block == null || block.getWorld() == null) return;
        String worldName = block.getWorld().getName();
        if (worldName == null || worldName.isEmpty()) return;
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        for (NannyData data : nannies) {
            if (!inHome(data, worldName, x, y, z)) continue;
            HomeMap map = mapFor(data.getNannyUUID());
            HomeMap.Kind kind = kindOfBlock(block, map);
            if (kind != null) {
                map.put(kind, x, y, z);
            } else {
                map.remove(x, y, z);
            }
        }
    }

    /**
     * Keep every Nanny's map up to date after a block changed in the world.
     * Cheap: integer comparisons only, no world access.
     */
    public void onBlockChanged(Collection<NannyData> nannies, String worldName,
                               int x, int y, int z, Material newType) {
        if (nannies == null || nannies.isEmpty()) return;
        if (worldName == null || worldName.isEmpty()) return;
        HomeMap.Kind kind = HomeMap.kindOf(newType.name());
        for (NannyData data : nannies) {
            if (!inHome(data, worldName, x, y, z)) continue;
            HomeMap map = mapFor(data.getNannyUUID());
            if (kind != null) {
                map.put(kind, x, y, z);
            } else {
                map.remove(x, y, z);
            }
        }
    }

    /**
     * Player-like memory: if she stands in her home world, peek into the
     * nearest container whose contents she has not seen for a while. At most
     * one container per call. Returns true when contents were remembered.
     */
    public boolean lookAround(NannyData data, Location nannyLocation, long nowMs) {
        String worldName = data.getHomeWorld();
        if (worldName == null || worldName.isEmpty()) return false;
        if (nannyLocation == null || nannyLocation.getWorld() == null) return false;
        if (!worldName.equals(nannyLocation.getWorld().getName())) return false;

        HomeMap map = mapFor(data.getNannyUUID());
        HomeMap.Pos pos = map.stalestStorage(nannyLocation.getX(), nannyLocation.getY(),
                nannyLocation.getZ(), LOOK_DISTANCE, nowMs - LOOK_AGAIN_AFTER_MS);
        if (pos == null) return false;

        World world = nannyLocation.getWorld();
        Block block = world.getBlockAt(pos.x, pos.y, pos.z);
        if (block.getState() instanceof InventoryHolder holder) {
            showLid(block);
            rememberContentsOf(holder, pos.x, pos.y, pos.z, map, nowMs);
            rememberFurnaceState(block, map, nowMs);
            return true;
        }
        // The block is no longer a container: forget it.
        map.remove(pos.x, pos.y, pos.z);
        return false;
    }

    /**
     * Count what the container at {@code block} holds right now and store it in
     * the Nanny's memory. Called after a supply run so what she remembers
     * matches what is actually in there. Does nothing when the block is not a
     * container any more.
     */
    public void remember(NannyData data, Block block, long nowMs) {
        if (data == null || block == null) return;
        HomeMap map = mapFor(data.getNannyUUID());
        if (block.getState() instanceof InventoryHolder holder) {
            showLid(block);
            rememberContentsOf(holder, block.getX(), block.getY(), block.getZ(), map, nowMs);
            rememberFurnaceState(block, map, nowMs);
        } else {
            map.remove(block.getX(), block.getY(), block.getZ());
        }
    }

    /** Count the holder's stacks (item keys plus categories) and remember them. */
    private void rememberContentsOf(InventoryHolder holder, int x, int y, int z,
                                    HomeMap map, long nowMs) {
        Map<String, Integer> counts = new HashMap<>();
        java.util.function.Function<org.bukkit.inventory.ItemStack, String> cat = categoriser;
        for (ItemStack stack : holder.getInventory().getContents()) {
            String key = itemKey(stack);
            if (key == null) continue;
            counts.merge(key, stack.getAmount(), Integer::sum);
            if (cat != null) {
                String category = cat.apply(stack);
                if (category != null) {
                    counts.merge(category, stack.getAmount(), Integer::sum);
                }
            }
        }
        if (!(holder instanceof org.bukkit.block.Furnace)) {
            int empty = 0;
            for (ItemStack stack : holder.getInventory().getStorageContents()) {
                if (stack == null || stack.getType() == Material.AIR) empty++;
            }
            if (empty > 0) counts.put(FREE_KEY, empty);
        }
        map.rememberContents(x, y, z, counts, nowMs);
        // Either half of a double chest opens the whole chest, so the other half is now known too.
        if (holder.getInventory() instanceof org.bukkit.inventory.DoubleChestInventory dci) {
            for (org.bukkit.inventory.Inventory side : new org.bukkit.inventory.Inventory[] {
                    dci.getLeftSide(), dci.getRightSide()}) {
                Location at = side == null ? null : side.getLocation();
                if (at == null || (at.getBlockX() == x && at.getBlockY() == y && at.getBlockZ() == z)) continue;
                if (map.kindAt(at.getBlockX(), at.getBlockY(), at.getBlockZ()) == HomeMap.Kind.STORAGE) {
                    map.rememberContents(at.getBlockX(), at.getBlockY(), at.getBlockZ(), counts, nowMs);
                }
            }
        }
    }

    /** What is in a furnace right now (input, fuel, result, expected finish time). */
    private void rememberFurnaceState(Block block, HomeMap map, long nowMs) {
        if (!(block.getState() instanceof org.bukkit.block.Furnace f)) return;
        if (map.kindAt(block.getX(), block.getY(), block.getZ()) != HomeMap.Kind.FURNACE) return;
        org.bukkit.inventory.FurnaceInventory fi = f.getInventory();
        ItemStack in = fi.getSmelting();
        ItemStack fuel = fi.getFuel();
        ItemStack out = fi.getResult();
        String station = block.getType().name();
        String inKey = stackName(in);
        int inCount = inKey == null ? 0 : in.getAmount();
        String fuelKey = stackName(fuel);
        int fuelCount = fuelKey == null ? 0 : fuel.getAmount();
        String outKey = stackName(out);
        int outCount = outKey == null ? 0 : out.getAmount();
        long doneAt = 0;
        if (inCount > 0 && (f.getBurnTime() > 0 || fuelCount > 0)) {
            doneAt = nowMs + (long) inCount * cookMs(station) + 2000L;
        }
        map.rememberFurnace(block.getX(), block.getY(), block.getZ(),
                new HomeMap.FurnaceState(station, inKey, inCount, fuelKey, fuelCount,
                        outKey, outCount, nowMs, doneAt));
    }

    /** The material name of a stack; null for null or air. */
    private static String stackName(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return null;
        return stack.getType().name();
    }

    /**
     * A stable key for an item: the material name, plus {@code #} and the
     * custom model data when the item has one (e.g. {@code SLIME_BALL#626009},
     * {@code BREAD}). Null for null or air.
     */
    public static String itemKey(ItemStack stack) {
        if (stack == null) return null;
        Material type = stack.getType();
        if (type == null || type == Material.AIR) return null;
        String name = type.name();
        if (stack.hasItemMeta() && stack.getItemMeta().hasCustomModelData()) {
            return name + "#" + stack.getItemMeta().getCustomModelData();
        }
        return name;
    }
}