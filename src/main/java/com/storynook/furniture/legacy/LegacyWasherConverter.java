package com.storynook.furniture.legacy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Furnace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.Plugin;
import com.storynook.furniture.washer.WasherData;
import com.storynook.furniture.washer.WasherItem;
import com.storynook.furniture.washer.WasherListener;
import com.storynook.furniture.washer.WasherRules;
import com.storynook.furniture.washer.WasherSpawner;

/**
 * Turns old washers (a FURNACE block carrying the washer marker, plus an item frame holding the model)
 * into current ones (barrier, display, click box), keeping the contents, the burn and cook progress and
 * the facing. Block entities are not entities, so each chunk's furnaces are looked at when the chunk
 * loads (a furnace is only ever touched if its tile-entity data holds the marker) and once over the
 * chunks that are already loaded when the plugin starts. Never on a timer, except to retry a washer
 * that somebody had open.
 *
 * <p>A chunk is checked when both its blocks and its entities have loaded (whichever event comes second
 * does the work), because the item frame is an entity. The decisions live in {@link LegacyWasherRules}.
 * Switch: {@code Furniture.Convert_Old_Furniture}.
 */
public final class LegacyWasherConverter implements Listener {

    private static final String TAG = "[Washer] ";
    private static final int MAX_ATTEMPTS = 6;
    private static final long RETRY_TICKS = 100L;

    private enum Outcome { NOT_OLD, CONVERTED, WAITING, BLOCKED, FAILED }

    private final Plugin plugin;
    private final WasherSpawner spawner;
    private final WasherListener washerListener;
    private final NamespacedKey markerKey;
    private final NamespacedKey frameX;
    private final NamespacedKey frameY;
    private final NamespacedKey frameZ;
    /** The same keys under the plugin's old name (see {@link LegacyWasherRules#LEGACY_NAMESPACE}). */
    private final NamespacedKey legacyMarkerKey = NamespacedKey.fromString(LegacyWasherRules.LEGACY_NAMESPACE + ":custommodeldata");
    private final NamespacedKey legacyFrameX = NamespacedKey.fromString(LegacyWasherRules.LEGACY_NAMESPACE + ":itemframex");
    private final NamespacedKey legacyFrameY = NamespacedKey.fromString(LegacyWasherRules.LEGACY_NAMESPACE + ":itemframey");
    private final NamespacedKey legacyFrameZ = NamespacedKey.fromString(LegacyWasherRules.LEGACY_NAMESPACE + ":itemframez");
    /** Paper's cheap, filtered tile-entity listing, when the server has it. */
    private static final java.lang.reflect.Method FILTERED_TILES = findFilteredTiles();
    /** Spots already reported, so each problem is logged once per run. */
    private final Set<String> reported = new HashSet<>();

    public LegacyWasherConverter(Plugin plugin, WasherSpawner spawner, WasherListener washerListener) {
        this.plugin = plugin;
        this.spawner = spawner;
        this.washerListener = washerListener;
        this.markerKey = new NamespacedKey(plugin, "CustomModelData");
        this.frameX = new NamespacedKey(plugin, "ItemFrameX");
        this.frameY = new NamespacedKey(plugin, "ItemFrameY");
        this.frameZ = new NamespacedKey(plugin, "ItemFrameZ");
    }

    private boolean enabled() {
        Object convert = plugin.getGlobalConfig().get("Convert_Old_Furniture");
        return !(convert instanceof Boolean b && !b);
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        checkChunk(event.getChunk());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        checkChunk(event.getChunk());
    }

    /** Looks for marked furnaces; the work itself is done one tick later, not inside the load event. */
    private void checkChunk(Chunk chunk) {
        if (!enabled()) return;
        List<int[]> found = markedFurnaces(chunk);
        if (found.isEmpty()) return;
        World world = chunk.getWorld();
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (int[] p : found) convert(world, p[0], p[1], p[2], 0);
        });
    }

    /** Positions of the furnaces in a loaded chunk that carry the marker. Cheap: only furnaces are looked at. */
    private List<int[]> markedFurnaces(Chunk chunk) {
        List<int[]> out = new ArrayList<>();
        if (!chunk.isLoaded() || !chunk.isEntitiesLoaded()) return out;
        for (BlockState bs : furnacesIn(chunk)) {
            if (!(bs instanceof Furnace f)) continue;
            if (markedAsWasher(f.getPersistentDataContainer(), bs.getType().name())) {
                out.add(new int[] {bs.getX(), bs.getY(), bs.getZ()});
            }
        }
        return out;
    }

    private boolean markedAsWasher(PersistentDataContainer pdc, String material) {
        Integer current = pdc.get(markerKey, PersistentDataType.INTEGER);
        Integer legacy = legacyMarkerKey == null ? null : pdc.get(legacyMarkerKey, PersistentDataType.INTEGER);
        return LegacyWasherRules.isOldWasher(material, current, legacy);
    }

    private static java.lang.reflect.Method findFilteredTiles() {
        try {
            return Chunk.class.getMethod("getTileEntities", java.util.function.Predicate.class, boolean.class);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** The furnaces of a chunk. On Paper only the furnaces are looked at; elsewhere every tile entity is listed. */
    @SuppressWarnings("unchecked")
    private static Iterable<BlockState> furnacesIn(Chunk chunk) {
        if (FILTERED_TILES != null) {
            try {
                java.util.function.Predicate<Block> onlyFurnaces = b -> b.getType() == Material.FURNACE;
                return (Iterable<BlockState>) FILTERED_TILES.invoke(chunk, onlyFurnaces, false);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // fall through to the plain listing
            }
        }
        List<BlockState> all = new ArrayList<>();
        for (BlockState bs : chunk.getTileEntities()) {
            if (bs.getType() == Material.FURNACE) all.add(bs);
        }
        return all;
    }

    /** Enable-time pass over chunks that are already loaded. Logs one summary line. */
    public void scanLoadedChunks() {
        if (!enabled()) return;
        int chunks = 0, converted = 0, waiting = 0, blocked = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Chunk ch : w.getLoadedChunks()) {
                chunks++;
                for (int[] p : markedFurnaces(ch)) {
                    switch (convert(w, p[0], p[1], p[2], 0)) {
                        case CONVERTED -> converted++;
                        case WAITING -> waiting++;
                        case BLOCKED, FAILED -> blocked++;
                        default -> { }
                    }
                }
            }
        }
        plugin.getLogger().info(TAG + "Enable scan of " + chunks + " loaded chunks: converted " + converted
                + " old washers, " + blocked + " left as they were, " + waiting + " waiting.");
    }

    private Outcome convert(World world, int x, int y, int z, int attempt) {
        if (!enabled()) return Outcome.NOT_OLD;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return Outcome.NOT_OLD;
        Block block = world.getBlockAt(x, y, z);
        if (block.getType() != Material.FURNACE) return Outcome.NOT_OLD;          // already done (idempotent)
        if (!(block.getState() instanceof Furnace furnace)) return Outcome.NOT_OLD;
        PersistentDataContainer pdc = furnace.getPersistentDataContainer();
        if (!markedAsWasher(pdc, block.getType().name())) return Outcome.NOT_OLD;
        String where = world.getName() + " " + x + " " + y + " " + z;

        BlockData oldData = block.getBlockData();
        BlockFace facing = oldData instanceof Directional d ? d.getFacing() : BlockFace.SELF;
        float yaw = WasherRules.yawForFacing(facing.name());
        FurnaceInventory fi = furnace.getInventory();
        LegacyWasherRules.Verdict verdict = LegacyWasherRules.decide(!fi.getViewers().isEmpty(), yaw);
        if (verdict == LegacyWasherRules.Verdict.BLOCKED_FACING) {
            reportOnce(where, "Old washer at " + where + " left as it was: its facing (" + facing + ") is not a horizontal one.");
            return Outcome.BLOCKED;
        }
        if (verdict == LegacyWasherRules.Verdict.WAIT_VIEWERS || !frameChunksReady(world, block, facing, pdc)) {
            retryLater(world, x, y, z, attempt, where);
            return Outcome.WAITING;
        }
        // Read everything first; nothing is changed until it is all in hand.
        ItemStack in = copy(fi.getSmelting());
        ItemStack fuel = copy(fi.getFuel());
        ItemStack out = copy(fi.getResult());
        int burn = furnace.getBurnTime();
        int cook = furnace.getCookTime();
        int cookTotal = furnace.getCookTimeTotal();
        Integer fx = frameCoord(pdc, frameX, legacyFrameX);
        Integer fy = frameCoord(pdc, frameY, legacyFrameY);
        Integer fz = frameCoord(pdc, frameZ, legacyFrameZ);
        WasherData data = new WasherData(in, fuel, out, LegacyWasherRules.carryProgress(burn, cook, cookTotal));

        // Empty the furnace first so that replacing it can never also drop what the washer now holds.
        fi.clear();
        try {
            spawner.spawn(block, yaw, null, data);
        } catch (RuntimeException ex) {
            restoreFurnace(block, oldData, in, fuel, out, burn, cook, fx, fy, fz);
            reportOnce(where, "Could not convert the old washer at " + where + ": " + ex + " (left as it was).");
            return Outcome.FAILED;
        }

        int frames = removeFrames(world, block, facing, fx, fy, fz);
        washerListener.noteBlockChanged(block);
        plugin.getLogger().info(TAG + "Converted old washer at " + where + " (facing " + (int) yaw + ", " + frames
                + " item frame removed).");
        return Outcome.CONVERTED;
    }

    private void retryLater(World world, int x, int y, int z, int attempt, String where) {
        if (attempt + 1 >= MAX_ATTEMPTS) {
            reportOnce(where, "Old washer at " + where + " is still in use or not fully loaded; it will be tried again the next time its chunk loads.");
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> convert(world, x, y, z, attempt + 1), RETRY_TICKS);
    }

    /** The item frame sits in the cell in front of the furnace, possibly in the next chunk: its entities must be loaded. */
    private boolean frameChunksReady(World world, Block block, BlockFace facing, PersistentDataContainer pdc) {
        Block front = block.getRelative(facing);
        if (!entitiesReady(world, front.getX() >> 4, front.getZ() >> 4)) return false;
        Integer fx = frameCoord(pdc, frameX, legacyFrameX);
        Integer fz = frameCoord(pdc, frameZ, legacyFrameZ);
        return fx == null || fz == null || entitiesReady(world, fx >> 4, fz >> 4);
    }

    private static Integer frameCoord(PersistentDataContainer pdc, NamespacedKey current, NamespacedKey legacy) {
        Integer v = pdc.get(current, PersistentDataType.INTEGER);
        if (v == null && legacy != null) v = pdc.get(legacy, PersistentDataType.INTEGER);
        return v;
    }

    private static boolean entitiesReady(World world, int cx, int cz) {
        Chunk c = world.getChunkAt(cx, cz);
        return c.isLoaded() && c.isEntitiesLoaded();
    }

    private void restoreFurnace(Block block, BlockData oldData, ItemStack in, ItemStack fuel, ItemStack out,
                                int burn, int cook, Integer fx, Integer fy, Integer fz) {
        try {
            if (block.getType() != Material.FURNACE) block.setBlockData(oldData, false);
            if (block.getState() instanceof Furnace f) {
                FurnaceInventory fi = f.getInventory();
                fi.setSmelting(in);
                fi.setFuel(fuel);
                fi.setResult(out);
                f.setBurnTime((short) burn);
                f.setCookTime((short) cook);
                PersistentDataContainer p = f.getPersistentDataContainer();
                p.set(markerKey, PersistentDataType.INTEGER, WasherRules.MODEL);
                if (fx != null) p.set(frameX, PersistentDataType.INTEGER, fx);
                if (fy != null) p.set(frameY, PersistentDataType.INTEGER, fy);
                if (fz != null) p.set(frameZ, PersistentDataType.INTEGER, fz);
                f.update(true, false);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning(TAG + "Could not put the old washer back after a failed conversion at "
                    + block.getWorld().getName() + " " + block.getX() + " " + block.getY() + " " + block.getZ()
                    + "; its items were: " + in + " / " + fuel + " / " + out + " (" + e + ")");
        }
    }

    /** Removes the item frames that hold the washer model at the stored frame cell and the one in front. */
    private int removeFrames(World world, Block block, BlockFace facing, Integer fx, Integer fy, Integer fz) {
        Set<Long> cells = new HashSet<>();
        List<int[]> list = new ArrayList<>();
        Block front = block.getRelative(facing);
        list.add(new int[] {front.getX(), front.getY(), front.getZ()});
        if (fx != null && fy != null && fz != null) list.add(new int[] {fx, fy, fz});
        int removed = 0;
        for (int[] c : list) {
            if (!cells.add(((long) c[0] * 31 + c[1]) * 31 + c[2])) continue;
            Location centre = new Location(world, c[0] + 0.5, c[1] + 0.5, c[2] + 0.5);
            for (Entity e : world.getNearbyEntities(centre, 0.6, 0.6, 0.6)) {
                if (!(e instanceof ItemFrame frame)) continue;
                Location l = frame.getLocation();
                if (l.getBlockX() != c[0] || l.getBlockY() != c[1] || l.getBlockZ() != c[2]) continue;
                if (!WasherItem.isWasherItem(frame.getItem())) continue;   // some other frame: never ours to remove
                frame.remove();
                removed++;
            }
        }
        return removed;
    }

    private void reportOnce(String where, String message) {
        if (reported.add(where + message)) plugin.getLogger().info(TAG + message);
    }

    private static ItemStack copy(ItemStack s) {
        return s == null || s.getType() == Material.AIR ? null : s.clone();
    }
}
