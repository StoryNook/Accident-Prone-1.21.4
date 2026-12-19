package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import com.storynook.DesignRegistry;
import com.storynook.Plugin;

/**
 * Per-Nanny supply chain. Provides the smart-filter, personal-inventory,
 * chest-scanning, simulated-crafting, and follow-mode pre-grab APIs that
 * NannyCareEngine and NannyMenu use. Stateless other than the plugin
 * reference — all per-Nanny state lives on {@link NannyData}.
 */
public class NannyInventoryManager {

    private final Plugin plugin;

    /** CustomModelData values the Nanny treats as usable diaper-family items. */
    private static final Set<Integer> DIAPER_MODEL_DATA = new HashSet<>(Arrays.asList(
        626001, 626002, 626003, 626009,             // underwear / thick / pull-up family
        626004, 626005, 626010, 626011,             // pull-up + cousins
        626006, 626007, 626008, 626012, 626013      // diaper / stuffer / tape / parts
    ));

    /**
     * CustomModelData of items that are a clean, ready-to-wear diaper-family item: the four
     * legacy clean items made by {@code items.underwear}. Registered designs are added through
     * {@link DesignRegistry#isAnyCleanCmd}. Stuffers, tape, wet/dirty items and the old
     * hand-built 626006 leggings are NOT clean diapers.
     */
    private static final Set<Integer> CLEAN_DIAPER_MODEL_DATA = new HashSet<>(Arrays.asList(
        626001, 626002, 626003, 626009
    ));

    /** Ingredients of the player diaper recipe (items/underwear.createDiaperRecipe). */
    static final int DIAPER_STUFFERS = 3;
    static final int THICK_STUFFERS = 5;
    static final int DIAPER_TAPE = 2;
    static final int DIAPER_PAPER = 2;

    /** Ingredients of the parts a diaper is made of (items/underwear recipes). */
    static final int TAPE_SLIME = 2;
    static final int TAPE_PAPER = 2;
    static final int PAPER_CANE = 3;

    /** Vanilla materials the Nanny will use to feed littles. */
    private static final Set<Material> FOOD_WHITELIST = new HashSet<>(Arrays.asList(
        Material.BREAD, Material.COOKIE, Material.MELON_SLICE,
        Material.APPLE, Material.GOLDEN_APPLE, Material.COOKED_BEEF,
        Material.COOKED_PORKCHOP, Material.COOKED_CHICKEN,
        Material.BAKED_POTATO, Material.CARROT
    ));

    public NannyInventoryManager(Plugin plugin) {
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------
    // Filter and predicates
    // ---------------------------------------------------------------

    public static boolean isUsableItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasCustomModelData()) {
            int cmd = meta.getCustomModelData();
            if (DIAPER_MODEL_DATA.contains(cmd)) return true;
            // Any registered design (clean CMD) is also a usable diaper item.
            if (DesignRegistry.isAnyCleanCmd(cmd)) return true;
        }
        if (FOOD_WHITELIST.contains(item.getType())) return true;
        if (item.getType() == Material.LEATHER_LEGGINGS) return true;
        // Water bottles are supplies too; without this she could never take one from a chest.
        if (isWaterBottle(item)) return true;
        // Empty bottles too: they were counted in chests but could not be taken out, so she
        // filled a bottle she never picked up, again and again.
        if (isEmptyGlassBottle(item)) return true;
        // Mining help: torches to light the way and pickaxes to dig with.
        if (item.getType() == Material.TORCH) return true;
        if (item.getType().name().endsWith("_PICKAXE")) return true;
        return false;
    }

    public static boolean isCleanDiaper(ItemStack item) {
        if (item == null) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return false;
        int cmd = meta.getCustomModelData();
        // Only a clean item the plugin can put on (Changing.applyChange needs a registered
        // design). Before this, stuffers, tape and wet/dirty items counted as clean diapers.
        return CLEAN_DIAPER_MODEL_DATA.contains(cmd) || DesignRegistry.isAnyCleanCmd(cmd);
    }

    /** The protection type (0 underwear .. 3 thick) of a clean registered item, or -1 when unknown. */
    public static int cleanItemType(ItemStack item) {
        if (item == null) return -1;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return -1;
        DesignRegistry.DesignDef def = DesignRegistry.findByCleanCmd(meta.getCustomModelData());
        return def == null ? -1 : def.category;
    }

    /** A clean item that protects at least as much as this type (used to put a little back in what she chose). */
    public static java.util.function.Predicate<ItemStack> cleanDiaperAtLeast(int type) {
        return item -> isCleanDiaper(item) && cleanItemType(item) >= type;
    }

    /**
     * Detects a soiled diaper item — the SLIME_BALL stand-ins that the change
     * flow ({@link com.storynook.Event_Listeners.Changing#createDirtyDiaperItem})
     * hands to the actor's inventory after a change. Delegates to
     * {@link com.storynook.Event_Listeners.DiaperPail#isPailDepositable} so the
     * pail-eligibility CMD set lives in one place.
     */
    public static boolean isSoiledDiaper(ItemStack item) {
        return com.storynook.Event_Listeners.DiaperPail.isPailDepositable(item);
    }

    public static boolean isAnyFood(ItemStack item) {
        return item != null && FOOD_WHITELIST.contains(item.getType());
    }

    public static boolean isMelonSlice(ItemStack item) {
        return item != null && item.getType() == Material.MELON_SLICE;
    }

    /**
     * A drink the Nanny can give the little to restore hydration.
     * Currently: water-type potion bottles (Material.POTION + PotionType.WATER).
     * Extend this when sippy cups / baby bottles are added — match by their
     * CustomModelData and route them through doHydrate the same way.
     */
    public static boolean isWaterBottle(ItemStack item) {
        if (item == null || item.getType() != Material.POTION) return false;
        ItemMeta meta = item.getItemMeta();
        if (!(meta instanceof org.bukkit.inventory.meta.PotionMeta)) return false;
        org.bukkit.inventory.meta.PotionMeta pm = (org.bukkit.inventory.meta.PotionMeta) meta;
        return pm.getBasePotionType() == org.bukkit.potion.PotionType.WATER;
    }

    /**
     * The empty glass bottle left over after the Nanny gives the little a drink.
     * Filled at a water cauldron / source block. Toilet cauldrons are excluded
     * by the refill scan — see NannyCareEngine.findWaterRefillSource.
     */
    public static boolean isEmptyGlassBottle(ItemStack item) {
        return item != null && item.getType() == Material.GLASS_BOTTLE;
    }

    public static boolean isLeggings(ItemStack item) {
        return item != null && item.getType() == Material.LEATHER_LEGGINGS;
    }

    /**
     * A soiled cloth item the washer can clean: soiled pants
     * (LEATHER_LEGGINGS, CMD 626016/626017/626018) or soiled underwear
     * (SLIME_BALL, CMD 626019/626020/626021). 626015 is the CLEAN pants
     * state and is intentionally excluded.
     */
    public static boolean isWashableSoiled(ItemStack item) {
        if (item == null) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return false;
        int cmd = meta.getCustomModelData();
        if (item.getType() == Material.LEATHER_LEGGINGS) {
            return cmd == 626016 || cmd == 626017 || cmd == 626018;
        }
        if (item.getType() == Material.SLIME_BALL) {
            return cmd == 626019 || cmd == 626020 || cmd == 626021;
        }
        return false;
    }

    /**
     * The clean item the washer produces in its result slot: clean pants
     * (LEATHER_LEGGINGS, CMD 626015) or clean underwear (SLIME_BALL, CMD
     * 626002). Used by the Nanny to recognise a finished wash to retrieve.
     */
    public static boolean isWashedOutput(ItemStack item) {
        if (item == null) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return false;
        int cmd = meta.getCustomModelData();
        if (item.getType() == Material.LEATHER_LEGGINGS) return cmd == 626015;
        if (item.getType() == Material.SLIME_BALL) return cmd == 626002;
        return false;
    }

    // ---------------------------------------------------------------
    // Personal inventory + chest scanning
    // ---------------------------------------------------------------

    public int findInPersonalInventory(NannyData data, Predicate<ItemStack> match) {
        ItemStack[] inv = data.getPersonalInventory();
        for (int i = 0; i < inv.length; i++) {
            if (inv[i] != null && match.test(inv[i])) return i;
        }
        return -1;
    }

    /**
     * The chest blocks she may scan: the ones the chest mode allows, minus any chest the
     * claim plugins refuse her owner (asked once per chest per five minutes).
     */
    private List<Block> chestCandidates(NannyData data, World world) {
        List<Block> out = chestCandidatesByMode(data, world);
        out.removeIf(b -> b != null && b.getType() == Material.CHEST
                && !com.storynook.nanny.Protection.mayUse(data, null, b));
        return out;
    }

    /** Lists the chest blocks the Nanny is allowed to scan for the given mode. */
    private List<Block> chestCandidatesByMode(NannyData data, World world) {
        List<Block> out = new ArrayList<>();
        if (data.getChestMode() == NannyData.ChestMode.SELECTED) {
            for (String locStr : data.getSelectedChests()) {
                Block b = parseChestLocation(world, locStr);
                if (b != null) out.add(b);
            }
            return out;
        }
        if (data.getChestMode() == NannyData.ChestMode.ALL) {
            com.storynook.nanny.home.HomeMap map = scannedHomeMap(data);
            if (map != null) {
                // She knows exactly where her containers are: no guessing.
                for (com.storynook.nanny.home.HomeMap.Pos p
                        : map.positions(com.storynook.nanny.home.HomeMap.Kind.STORAGE)) {
                    out.add(world.getBlockAt(p.x, p.y, p.z));
                }
                return out;
            }
            int r = data.getHomeRadius();
            int hx = (int) data.getHomeX();
            int hy = (int) data.getHomeY();
            int hz = (int) data.getHomeZ();
            // 4-block stride keeps the scan cheap; double-chests are 1 block
            // apart so this still hits at least one half of any pair.
            for (int dx = -r; dx <= r; dx += 4) {
                for (int dz = -r; dz <= r; dz += 4) {
                    for (int dy = -4; dy <= 4; dy++) {
                        out.add(world.getBlockAt(hx + dx, hy + dy, hz + dz));
                    }
                }
            }
        }
        return out;
    }

    private Block parseChestLocation(World world, String locStr) {
        try {
            String[] parts = locStr.split(",");
            return world.getBlockAt(
                Integer.parseInt(parts[0].trim()),
                Integer.parseInt(parts[1].trim()),
                Integer.parseInt(parts[2].trim())
            );
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Locates and removes one matching item, checking the personal inventory
     * first then any configured chests. Returns the removed ItemStack with
     * {@code amount=1}, or {@code null} if none found.
     */
    public ItemStack takeOne(NannyData data, Predicate<ItemStack> match) {
        int slot = findInPersonalInventory(data, match);
        if (slot >= 0) {
            ItemStack inSlot = data.getPersonalInventory()[slot];
            ItemStack one = inSlot.clone();
            one.setAmount(1);
            if (inSlot.getAmount() > 1) inSlot.setAmount(inSlot.getAmount() - 1);
            else data.getPersonalInventory()[slot] = null;
            data.markDirty();
            return one;
        }
        if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) return null;
        World world = Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return null;

        for (Block block : chestCandidates(data, world)) {
            if (block == null || block.getType() != Material.CHEST) continue;
            BlockState state = block.getState();
            if (!(state instanceof Chest)) continue;
            Inventory inv = ((Chest) state).getInventory();
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (stack == null || !isUsableItem(stack) || !match.test(stack)) continue;
                ItemStack one = stack.clone();
                one.setAmount(1);
                if (stack.getAmount() > 1) stack.setAmount(stack.getAmount() - 1);
                else inv.setItem(i, null);
                return one;
            }
        }
        for (com.storynook.furniture.changingtable.ChangingTable t : homeTables(data, world)) {
            Inventory store = tableStore(t);
            if (store == null) continue;
            for (int i = 0; i < store.getSize(); i++) {
                ItemStack stack = store.getItem(i);
                if (stack == null || !isUsableItem(stack) || !match.test(stack)) continue;
                ItemStack one = stack.clone();
                one.setAmount(1);
                if (stack.getAmount() > 1) { stack.setAmount(stack.getAmount() - 1); store.setItem(i, stack); }
                else store.setItem(i, null);
                plugin.getChangingTableInventoryManager().saveNow(t);
                return one;
            }
        }
        return null;
    }

    /**
     * Puts the item into her personal inventory. Returns null when everything
     * fitted, otherwise the stack that is left over (the same object, its
     * amount already reduced by what was merged); the caller must not lose it.
     */
    public ItemStack addToPersonalInventory(NannyData data, ItemStack item) {
        if (item == null) return null;
        data.clearOutOf(); // restocked: let the waiting tasks try again
        ItemStack[] inv = data.getPersonalInventory();
        for (int i = 0; i < inv.length; i++) {
            if (inv[i] == null) { inv[i] = item; data.markDirty(); return null; }
            if (inv[i].isSimilar(item) && inv[i].getAmount() < inv[i].getMaxStackSize()) {
                int room = inv[i].getMaxStackSize() - inv[i].getAmount();
                int add = Math.min(room, item.getAmount());
                inv[i].setAmount(inv[i].getAmount() + add);
                item.setAmount(item.getAmount() - add);
                data.markDirty();
                if (item.getAmount() <= 0) return null;
            }
        }
        return item;
    }

    /**
     * Keeps the item no matter what: personal inventory first, then her work
     * bag, and what still does not fit is dropped at {@code where} (or, when
     * that is null, at her own spot). Returns true when it was kept in her
     * inventory or bag, false when it was dropped on the ground (or, only if
     * no place at all is known, could not be placed).
     */
    public boolean storeOrDrop(NannyData data, ItemStack item, Location where) {
        if (item == null || item.getAmount() <= 0) return true;
        ItemStack left = addToPersonalInventory(data, item);
        if (left == null) return true;
        int amount = left.getAmount();
        NannyManager mgr = plugin == null ? null : plugin.getNannyManager();
        com.storynook.nanny.house.HouseWork hw = mgr == null ? null : mgr.getHouseWork();
        if (hw != null) {
            int put = hw.addToBag(data, left); // copies the stack, leaves ours alone
            if (put >= amount) return true;
            left.setAmount(amount - put);
        }
        Location at = where != null ? where : dropLocation(data);
        if (at == null || at.getWorld() == null) return false;
        at.getWorld().dropItemNaturally(at, left);
        return false;
    }

    /** Where she is now, else her last known spot, else her home world's spawn; null if none. */
    private Location dropLocation(NannyData data) {
        try {
            NannyManager mgr = plugin == null ? null : plugin.getNannyManager();
            if (mgr != null) {
                NannyEntity e = mgr.getActiveNannies().get(data.getNannyUUID());
                Location here = e == null ? null : e.getLocation();
                if (here != null && here.getWorld() != null) return here;
            }
            String last = data.getLastWorld();
            World lw = last == null || last.isEmpty() ? null : Bukkit.getWorld(last);
            if (lw != null) return new Location(lw, data.getLastX(), data.getLastY(), data.getLastZ());
            String home = data.getHomeWorld();
            World hw = home == null ? null : Bukkit.getWorld(home);
            return hw == null ? null : hw.getSpawnLocation();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** True when something she makes can be kept: a free slot, a free bag slot or a drop spot. */
    private boolean canKeepNewItem(NannyData data) {
        for (ItemStack s : data.getPersonalInventory()) {
            if (s == null) return true;
        }
        ItemStack[] bag = data.getWorkBag();
        if (bag != null) {
            for (ItemStack s : bag) {
                if (s == null || s.getType() == Material.AIR) return true;
            }
        }
        return dropLocation(data) != null;
    }

    // ---------------------------------------------------------------
    // Counting + consumption helpers (used by crafting)
    // ---------------------------------------------------------------

    public int countAvailable(NannyData data, Predicate<ItemStack> match) {
        int total = 0;
        for (ItemStack stack : data.getPersonalInventory()) {
            if (stack != null && match.test(stack)) total += stack.getAmount();
        }
        if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) return total;
        World world = Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return total;
        for (Block block : chestCandidates(data, world)) {
            if (block == null || block.getType() != Material.CHEST) continue;
            BlockState state = block.getState();
            if (!(state instanceof Chest)) continue;
            Inventory inv = ((Chest) state).getInventory();
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (s != null && match.test(s)) total += s.getAmount();
            }
        }
        for (com.storynook.furniture.changingtable.ChangingTable t : homeTables(data, world)) {
            Inventory store = tableStore(t);
            if (store == null) continue;
            for (ItemStack s : store.getContents()) {
                if (s != null && match.test(s)) total += s.getAmount();
            }
        }
        return total;
    }

    /**
     * The changing tables in her home, for supplies kept in their own storage. Empty when she may
     * only use her own inventory.
     */
    private List<com.storynook.furniture.changingtable.ChangingTable> homeTables(NannyData data, World world) {
        List<com.storynook.furniture.changingtable.ChangingTable> out = new ArrayList<>();
        try {
            if (data == null || world == null || data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) return out;
            if (plugin.getChangingTableRegistry() == null || plugin.getChangingTableInventoryManager() == null) return out;
            com.storynook.nanny.home.HomeScanner scanner = plugin.getNannyManager() == null ? null
                    : plugin.getNannyManager().getHomeScanner();
            for (com.storynook.furniture.changingtable.ChangingTable t : plugin.getChangingTableRegistry().all()) {
                if (!world.getName().equals(t.worldName())) continue;
                if (scanner != null && !scanner.inHome(data, world.getName(), t.anchorX(), t.anchorY(), t.anchorZ())) continue;
                out.add(t);
            }
        } catch (RuntimeException | LinkageError e) {
            // no changing tables on this server
        }
        return out;
    }

    private Inventory tableStore(com.storynook.furniture.changingtable.ChangingTable t) {
        return plugin.getChangingTableInventoryManager().storageOf(t);
    }

    private void consumeFromAnywhere(NannyData data, Material mat, int amount) {
        int remaining = amount;
        ItemStack[] inv = data.getPersonalInventory();
        for (int i = 0; i < inv.length && remaining > 0; i++) {
            if (inv[i] != null && inv[i].getType() == mat) {
                int take = Math.min(remaining, inv[i].getAmount());
                inv[i].setAmount(inv[i].getAmount() - take);
                if (inv[i].getAmount() <= 0) inv[i] = null;
                remaining -= take;
                if (take > 0) data.markDirty();
            }
        }
        if (remaining <= 0) return;
        if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) return;
        World world = Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return;
        for (Block block : chestCandidates(data, world)) {
            if (remaining <= 0) break;
            if (block == null || block.getType() != Material.CHEST) continue;
            BlockState state = block.getState();
            if (!(state instanceof Chest)) continue;
            Inventory chest = ((Chest) state).getInventory();
            for (int i = 0; i < chest.getSize() && remaining > 0; i++) {
                ItemStack s = chest.getItem(i);
                if (s == null || s.getType() != mat) continue;
                int take = Math.min(remaining, s.getAmount());
                s.setAmount(s.getAmount() - take);
                if (s.getAmount() <= 0) chest.setItem(i, null);
                remaining -= take;
            }
        }
        for (com.storynook.furniture.changingtable.ChangingTable t : homeTables(data, world)) {
            if (remaining <= 0) break;
            Inventory store = tableStore(t);
            if (store == null) continue;
            boolean took = false;
            for (int i = 0; i < store.getSize() && remaining > 0; i++) {
                ItemStack s = store.getItem(i);
                if (s == null || s.getType() != mat) continue;
                int take = Math.min(remaining, s.getAmount());
                s.setAmount(s.getAmount() - take);
                store.setItem(i, s.getAmount() <= 0 ? null : s);
                remaining -= take;
                took = true;
            }
            if (took) plugin.getChangingTableInventoryManager().saveNow(t);
        }
    }

    /** Like {@link #consumeFromAnywhere} but for items picked by a test, not just by material. */
    private void consumeMatching(NannyData data, Predicate<ItemStack> match, int amount) {
        int remaining = amount;
        ItemStack[] inv = data.getPersonalInventory();
        for (int i = 0; i < inv.length && remaining > 0; i++) {
            if (inv[i] != null && match.test(inv[i])) {
                int take = Math.min(remaining, inv[i].getAmount());
                inv[i].setAmount(inv[i].getAmount() - take);
                if (inv[i].getAmount() <= 0) inv[i] = null;
                remaining -= take;
                if (take > 0) data.markDirty();
            }
        }
        if (remaining <= 0) return;
        if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) return;
        World world = Bukkit.getWorld(data.getHomeWorld());
        if (world == null) return;
        for (Block block : chestCandidates(data, world)) {
            if (remaining <= 0) break;
            if (block == null || block.getType() != Material.CHEST) continue;
            BlockState state = block.getState();
            if (!(state instanceof Chest)) continue;
            Inventory chest = ((Chest) state).getInventory();
            for (int i = 0; i < chest.getSize() && remaining > 0; i++) {
                ItemStack s = chest.getItem(i);
                if (s == null || !match.test(s)) continue;
                int take = Math.min(remaining, s.getAmount());
                s.setAmount(s.getAmount() - take);
                if (s.getAmount() <= 0) chest.setItem(i, null);
                remaining -= take;
            }
        }
    }

    /**
     * The Nanny's home map, but only once a full scan has finished — until then
     * the callers fall back to their own brute-force search. Null when the
     * plugin/manager is not available or anything goes wrong.
     */
    private com.storynook.nanny.home.HomeMap scannedHomeMap(NannyData data) {
        try {
            if (plugin == null) return null;
            NannyManager manager = plugin.getNannyManager();
            if (manager == null) return null;
            com.storynook.nanny.home.HomeScanner scanner = manager.getHomeScanner();
            if (scanner == null) return null;
            com.storynook.nanny.home.HomeMap map = scanner.mapFor(data.getNannyUUID());
            return map.isScanned() ? map : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean craftingTableInRange(NannyData data) {
        com.storynook.nanny.home.HomeMap map = scannedHomeMap(data);
        if (map != null) {
            return !map.positions(com.storynook.nanny.home.HomeMap.Kind.CRAFTING_TABLE).isEmpty();
        }
        String homeWorld = data.getHomeWorld();
        if (homeWorld == null || homeWorld.isEmpty()) return false;
        World world = Bukkit.getWorld(homeWorld);
        if (world == null) return false;
        int r = data.getHomeRadius();
        int hx = (int) data.getHomeX();
        int hy = (int) data.getHomeY();
        int hz = (int) data.getHomeZ();
        for (int dx = -r; dx <= r; dx += 4) {
            for (int dz = -r; dz <= r; dz += 4) {
                for (int dy = -4; dy <= 4; dy++) {
                    if (world.getBlockAt(hx + dx, hy + dy, hz + dz).getType() == Material.CRAFTING_TABLE) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------
    // Simulated crafting
    // ---------------------------------------------------------------

    /**
     * Crafts bread (3 wheat) or cookies (2 wheat + 1 cocoa) if a crafting
     * table is in range and ingredients are available. Returns the crafted
     * ItemStack, or {@code null} if disallowed by mode / no table / no
     * ingredients.
     */
    public ItemStack tryCraftFood(NannyData data) {
        NannyData.CraftingMode mode = data.getCraftingMode();
        if (mode == NannyData.CraftingMode.NONE) return null;
        if (!craftingTableInRange(data)) return null;

        int wheat = countAvailable(data, s -> s.getType() == Material.WHEAT);
        if (wheat >= 3) {
            consumeFromAnywhere(data, Material.WHEAT, 3);
            return new ItemStack(Material.BREAD, 1);
        }
        int cocoa = countAvailable(data, s -> s.getType() == Material.COCOA_BEANS);
        if (wheat >= 2 && cocoa >= 1) {
            consumeFromAnywhere(data, Material.WHEAT, 2);
            consumeFromAnywhere(data, Material.COCOA_BEANS, 1);
            return new ItemStack(Material.COOKIE, 8);
        }
        return null;
    }

    /**
     * For craftingMode in {ALL, EVIL}. Crafts a basic diaper from the same
     * ingredients a player needs ({@code underwear.createDiaperRecipe}): 3 diaper
     * stuffers (CMD 626007), 2 tape (CMD 626008) and 2 paper. Returns the plugin's
     * own {@code underwear.Diaper()} item, or {@code null} if disallowed / no table /
     * not enough ingredients (nothing is consumed then). EVIL-specific recipes (Curse of Binding, laxative food)
     * are deferred to Phase 5.
     */
    public ItemStack tryCraftDiaper(NannyData data) {
        return tryCraftDiaper(data, false);
    }

    /** The same for either kind: a thick diaper takes 5 stuffers ({@code underwear.createThickDiaperRecipe}). */
    public ItemStack tryCraftDiaper(NannyData data, boolean thick) {
        final int stuffersWanted = thick ? THICK_STUFFERS : DIAPER_STUFFERS;
        if (data.getCraftingMode() != NannyData.CraftingMode.ALL
                && data.getCraftingMode() != NannyData.CraftingMode.EVIL) return null;
        if (!craftingTableInRange(data)) return null;

        Predicate<ItemStack> isStuffer = stack -> {
            ItemMeta m = stack.getItemMeta();
            return m != null && m.hasCustomModelData() && m.getCustomModelData() == 626007;
        };
        Predicate<ItemStack> isTape = stack -> {
            ItemMeta m = stack.getItemMeta();
            return m != null && m.hasCustomModelData() && m.getCustomModelData() == 626008;
        };
        // Same ingredients as the player recipe: shape "TST"," S ","PSP" = 3 stuffers, 2 tape, 2 paper.
        if (countAvailable(data, isStuffer) < stuffersWanted) return null;
        if (countAvailable(data, isTape) < DIAPER_TAPE) return null;
        if (countAvailable(data, s -> s.getType() == Material.PAPER) < DIAPER_PAPER) return null;

        for (int i = 0; i < stuffersWanted; i++) takeOne(data, isStuffer);
        for (int i = 0; i < DIAPER_TAPE; i++) takeOne(data, isTape);
        consumeFromAnywhere(data, Material.PAPER, DIAPER_PAPER);

        // The plugin's own Diaper item (a registered design); Changing.applyChange reads
        // its CustomModelData to set the little's underwear type.
        // Always a plain diaper, also in "evil" crafting mode. Whether one gets Curse of Binding is
        // decided when it is put on (see ChangeTask): a punishment always, an ordinary change now and then.
        return thick ? com.storynook.items.underwear.ThickDiaper() : com.storynook.items.underwear.Diaper();
    }

    /** The same diaper without Curse of Binding (and without the lore line that names it). */
    public static ItemStack withoutCurse(ItemStack diaper) {
        if (diaper == null) return null;
        ItemMeta meta = diaper.getItemMeta();
        if (meta == null || !meta.hasEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE)) return diaper;
        meta.removeEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE);
        if (meta.hasLore()) {
            java.util.List<String> lore = new java.util.ArrayList<>(meta.getLore());
            lore.removeIf(line -> line != null
                    && org.bukkit.ChatColor.stripColor(line).trim().equalsIgnoreCase("Curse of Binding"));
            meta.setLore(lore.isEmpty() ? null : lore);
        }
        diaper.setItemMeta(meta);
        return diaper;
    }

    /** The same diaper with Curse of Binding on it. */
    public static ItemStack withCurse(ItemStack diaper) {
        if (diaper == null) return null;
        ItemMeta meta = diaper.getItemMeta();
        if (meta == null || meta.hasEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE)) return diaper;
        meta.addEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE, 1, true);
        meta.setLore(java.util.Arrays.asList(net.md_5.bungee.api.ChatColor.RED + "Curse of Binding"));
        diaper.setItemMeta(meta);
        return diaper;
    }

    /** One ordinary change in this many gets a cursed diaper from an "evil" Nanny who may bind. */
    public static final int EVIL_CURSE_ONE_IN = 8;

    /**
     * Crafts ONE part of a diaper she is shortest of, from raw materials, and
     * puts it into her personal inventory: a stuffer from 1 white wool, tape
     * from 2 slime balls (or honey bottles) and 2 paper, paper from 3 sugar
     * cane. Same gates as {@link #tryCraftDiaper}: crafting mode ALL or EVIL
     * and a crafting table in her home. Returns true when something was made.
     */
    public boolean tryCraftPart(NannyData data) {
        return tryCraftPart(data, false);
    }

    public boolean tryCraftPart(NannyData data, boolean thick) {
        final int stuffersWanted = thick ? THICK_STUFFERS : DIAPER_STUFFERS;
        if (data.getCraftingMode() != NannyData.CraftingMode.ALL
                && data.getCraftingMode() != NannyData.CraftingMode.EVIL) return false;
        if (!craftingTableInRange(data)) return false;
        // Check there is somewhere to put the part BEFORE the ingredients are used up.
        if (!canKeepNewItem(data)) return false;

        int stuffers = countAvailable(data, isDiaperStuffer());
        int tape = countAvailable(data, isDiaperTape());
        int wool = countAvailable(data, s -> s.getType() == Material.WHITE_WOOL);
        int slime = countAvailable(data, isPlainSlimeBall());
        int honey = countAvailable(data, s -> s.getType() == Material.HONEY_BOTTLE);
        int paper = countAvailable(data, s -> s.getType() == Material.PAPER);
        int cane = countAvailable(data, s -> s.getType() == Material.SUGAR_CANE);

        // a. A stuffer: 1 white wool (items/underwear.createDiaperStufferRecipe).
        if (stuffers < stuffersWanted && wool >= 1
                && com.storynook.items.underwear.DiaperStuffer != null) {
            consumeFromAnywhere(data, Material.WHITE_WOOL, 1);
            storeOrDrop(data, com.storynook.items.underwear.DiaperStuffer.clone(), null);
            return true;
        }
        // b. Tape: 2 slime balls (or honey bottles) + 2 paper
        // (items/underwear.createTapeRecipe).
        if (tape < DIAPER_TAPE && paper >= TAPE_PAPER
                && com.storynook.items.underwear.Tape != null
                && (slime >= TAPE_SLIME || honey >= TAPE_SLIME)) {
            if (slime >= TAPE_SLIME) {
                // Only PLAIN slime balls: tape and diapers are slime-ball items too and must
                // never be used up as raw slime.
                consumeMatching(data, isPlainSlimeBall(), TAPE_SLIME);
            } else if (honey >= TAPE_SLIME) {
                consumeFromAnywhere(data, Material.HONEY_BOTTLE, TAPE_SLIME);
                // The empty bottles come back to her.
                storeOrDrop(data, new ItemStack(Material.GLASS_BOTTLE, TAPE_SLIME), null);
            }
            consumeFromAnywhere(data, Material.PAPER, TAPE_PAPER);
            storeOrDrop(data, com.storynook.items.underwear.Tape.clone(), null);
            return true;
        }
        // c. Paper: 3 sugar cane give 3 paper.
        int tapesShort = Math.max(0, DIAPER_TAPE - tape);
        int paperNeeded = DIAPER_PAPER + TAPE_PAPER * tapesShort;
        if (paper < paperNeeded && cane >= PAPER_CANE) {
            consumeFromAnywhere(data, Material.SUGAR_CANE, PAPER_CANE);
            storeOrDrop(data, new ItemStack(Material.PAPER, PAPER_CANE), null);
            return true;
        }
        return false;
    }

    /**
     * What she still lacks for the next diaper, in raw materials, as one
     * sentence she can say.
     */
    public String diaperShortage(NannyData data) {
        return diaperShortage(data, false);
    }

    public String diaperShortage(NannyData data, boolean thick) {
        final int stuffersWanted = thick ? THICK_STUFFERS : DIAPER_STUFFERS;
        if (data.getCraftingMode() != NannyData.CraftingMode.ALL
                && data.getCraftingMode() != NannyData.CraftingMode.EVIL) {
            return "I'm not set to craft those. You can change my crafting setting in my menu.";
        }
        if (!craftingTableInRange(data)) {
            return "I need a crafting table in my home to make diapers.";
        }
        int stuffers = countAvailable(data, isDiaperStuffer());
        int tape = countAvailable(data, isDiaperTape());
        int wool = countAvailable(data, s -> s.getType() == Material.WHITE_WOOL);
        int slime = countAvailable(data, isPlainSlimeBall());
        int honey = countAvailable(data, s -> s.getType() == Material.HONEY_BOTTLE);
        int paper = countAvailable(data, s -> s.getType() == Material.PAPER);
        int cane = countAvailable(data, s -> s.getType() == Material.SUGAR_CANE);

        int stuffersShort = Math.max(0, stuffersWanted - stuffers);
        int tapesShort = Math.max(0, DIAPER_TAPE - tape);
        int paperNeeded = DIAPER_PAPER + TAPE_PAPER * tapesShort;

        List<String> parts = new ArrayList<>();
        int woolNeeded = Math.max(0, stuffersShort - wool);
        if (woolNeeded > 0) parts.add(woolNeeded + " more white wool");
        // A tape takes 2 honey bottles or 2 slime balls (not one of each), so she asks for either.
        int tapesPossible = slime / TAPE_SLIME + honey / TAPE_SLIME;
        int stickyNeeded = Math.max(0, tapesShort - tapesPossible) * TAPE_SLIME;
        if (stickyNeeded > 0) stickyNeeded -= Math.max(slime % TAPE_SLIME, honey % TAPE_SLIME);
        if (stickyNeeded > 0) {
            parts.add(stickyNeeded + " more honey " + (stickyNeeded == 1 ? "bottle" : "bottles") + " or slime balls");
        }
        int caneNeeded = Math.max(0, paperNeeded - paper);
        if (caneNeeded > 0) parts.add(caneNeeded + " more sugar cane");
        if (parts.isEmpty()) return "I have what I need.";
        return "I need " + joinWithAnd(parts) + (thick ? " to make a thick diaper." : " to make a diaper.");
    }

    /** "a, b and c". */
    private static String joinWithAnd(List<String> parts) {
        if (parts.size() == 1) return parts.get(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size() - 1; i++) {
            sb.append(parts.get(i)).append(", ");
        }
        sb.append(" and ").append(parts.get(parts.size() - 1));
        return sb.toString();
    }

    /** A diaper stuffer: the BARRIER with CustomModelData 626007. */
    private static Predicate<ItemStack> isDiaperStuffer() {
        return stack -> {
            ItemMeta m = stack.getItemMeta();
            return m != null && m.hasCustomModelData() && m.getCustomModelData() == 626007;
        };
    }

    /** Tape: the SLIME_BALL with CustomModelData 626008. */
    private static Predicate<ItemStack> isDiaperTape() {
        return stack -> {
            ItemMeta m = stack.getItemMeta();
            return m != null && m.hasCustomModelData() && m.getCustomModelData() == 626008;
        };
    }

    /** A plain slime ball: no CustomModelData at all (tape is a slime ball with one). */
    private static Predicate<ItemStack> isPlainSlimeBall() {
        return stack -> {
            if (stack.getType() != Material.SLIME_BALL) return false;
            ItemMeta m = stack.getItemMeta();
            return m == null || !m.hasCustomModelData();
        };
    }

    /**
     * Phase 5b: crafts a laxative-tagged food item for force-feed actions.
     * Only valid when craftingMode == EVIL (gated by NannyPolicy elsewhere).
     * Recipe: 1 bread + 1 cocoa beans + 1 sugar.
     *
     * @return the laxative ItemStack, or null when ingredients/table missing
     */
    public ItemStack tryCraftLaxative(NannyData data) {
        if (data.getCraftingMode() != NannyData.CraftingMode.EVIL) return null;
        if (!craftingTableInRange(data)) return null;

        if (countAvailable(data, s -> s.getType() == Material.BREAD) < 1) return null;
        if (countAvailable(data, s -> s.getType() == Material.COCOA_BEANS) < 1) return null;
        if (countAvailable(data, s -> s.getType() == Material.SUGAR) < 1) return null;

        consumeFromAnywhere(data, Material.BREAD, 1);
        consumeFromAnywhere(data, Material.COCOA_BEANS, 1);
        consumeFromAnywhere(data, Material.SUGAR, 1);

        ItemStack lax = new ItemStack(Material.BREAD, 1);
        ItemMeta meta = lax.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(net.md_5.bungee.api.ChatColor.DARK_PURPLE + "Laxative");
            meta.setLore(java.util.Arrays.asList(
                    net.md_5.bungee.api.ChatColor.GRAY + "Mysterious side effects."));
            meta.getPersistentDataContainer().set(
                    new org.bukkit.NamespacedKey(plugin, "laxative_effect"),
                    org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            lax.setItemMeta(meta);
        }
        return lax;
    }

    // ---------------------------------------------------------------
    // Follow-mode pre-grab
    // ---------------------------------------------------------------

    /**
     * Tops up the Nanny's personal inventory to {@code >= 3} clean diapers
     * and {@code >= 3} food before she leaves home in follow mode. Pulls
     * from chests / crafts as needed. Returns true if both minimums are
     * met after the top-up.
     */
    public boolean prepareFollowSupplies(NannyData data) {
        int diaperShortfall = 3 - countAvailable(data, NannyInventoryManager::isCleanDiaper);
        while (diaperShortfall > 0) {
            ItemStack got = takeOne(data, NannyInventoryManager::isCleanDiaper);
            if (got == null) {
                ItemStack crafted = tryCraftDiaper(data);
                if (crafted == null) break;
                got = crafted;
            }
            // Chest item or crafted: if she cannot carry it, it goes to her bag or the floor; stop then.
            if (!storeOrDrop(data, got, null)) break;
            diaperShortfall--;
        }
        int foodShortfall = 3 - countAvailable(data, NannyInventoryManager::isAnyFood);
        while (foodShortfall > 0) {
            ItemStack got = takeOne(data, NannyInventoryManager::isAnyFood);
            if (got == null) {
                ItemStack crafted = tryCraftFood(data);
                if (crafted == null) break;
                got = crafted;
            }
            if (!storeOrDrop(data, got, null)) break;
            foodShortfall--;
        }
        return countAvailable(data, NannyInventoryManager::isCleanDiaper) >= 3
            && countAvailable(data, NannyInventoryManager::isAnyFood) >= 3;
    }
}
