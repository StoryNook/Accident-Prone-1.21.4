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
    public static final int DOWN = 6;
    /** How far above the home centre the scan reaches. */
    public static final int UP = 10;
    /** A full scan is redone at most this often. */
    public static final long RESCAN_AFTER_MS = 10 * 60_000L;
    /** How close she must be to a container to look into it. */
    public static final double LOOK_DISTANCE = 4.0;
    /** A container is not looked into again before this long. */
    public static final long LOOK_AGAIN_AFTER_MS = 60_000L;

    /**
     * Pseudo item keys for "what kind of thing did I see in here", added to the
     * remembered contents next to the real item keys so
     * {@link HomeMap#bestSource(String, double, double, double)} can answer
     * "where did I see food?".
     */
    public static final String CAT_DIAPERS = "@diapers";
    public static final String CAT_FOOD = "@food";
    public static final String CAT_WATER = "@water";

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

    /** Drop everything known about the Nanny. */
    public void forget(UUID nannyId) {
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
        String signature = worldName + ":" + homeX + "," + homeY + "," + homeZ + ":" + radius;
        String remembered = scannedHomes.get(id);
        if (!signature.equals(remembered)) {
            mapFor(id).clear();
            cursors.remove(id);
            scannedHomes.put(id, signature);
        }

        HomeMap map = mapFor(id);
        HomeScanCursor cursor = cursors.get(id);
        if (cursor == null) {
            if (map.isScanned() && nowMs - map.lastScanMs() < RESCAN_AFTER_MS) return 0;
            // A rescan does NOT clear the map first: stale blocks are removed
            // as the scan passes over them.
            cursor = new HomeScanCursor(homeX, homeY, homeZ, radius, DOWN, UP);
            cursors.put(id, cursor);
        }

        int looked = 0;
        while (looked < blockBudget && cursor.hasNext()) {
            int x = cursor.x();
            int y = cursor.y();
            int z = cursor.z();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                // Never load a chunk just to scan it.
                cursor.skipColumn();
                looked++;
                continue;
            }
            Material m = world.getBlockAt(x, y, z).getType();
            HomeMap.Kind k = HomeMap.kindOf(m.name());
            if (k != null) {
                map.put(k, x, y, z);
            } else if (map.kindAt(x, y, z) != null) {
                map.remove(x, y, z);
            }
            cursor.advance();
            looked++;
        }

        if (!cursor.hasNext()) {
            map.markScanComplete(nowMs);
            cursors.remove(id);
        }
        return looked;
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
            String homeWorld = data.getHomeWorld();
            if (homeWorld == null || !homeWorld.equals(worldName)) continue;
            int homeX = (int) Math.floor(data.getHomeX());
            int homeY = (int) Math.floor(data.getHomeY());
            int homeZ = (int) Math.floor(data.getHomeZ());
            int radius = data.getHomeRadius();
            if (Math.abs(x - homeX) > radius) continue;
            if (Math.abs(z - homeZ) > radius) continue;
            if (y < homeY - DOWN || y > homeY + UP) continue;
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
            rememberContentsOf(holder, pos.x, pos.y, pos.z, map, nowMs);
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
            rememberContentsOf(holder, block.getX(), block.getY(), block.getZ(), map, nowMs);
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
        map.rememberContents(x, y, z, counts, nowMs);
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