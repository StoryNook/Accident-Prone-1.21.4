package com.storynook.nanny.house;

import com.storynook.Plugin;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.SmokingRecipe;

/**
 * The Bukkit side of the Nanny's furnace work: the standing orders, the small
 * bag she carries for the work, what the planner gets to look at, and the
 * sentences she says when asked. One instance serves the whole server and
 * every method is called on the server thread.
 */
public final class HouseWork {

    /** Slots in her work bag. */
    public static final int BAG_SIZE = 9;

    /** Food she may cook for herself when she runs low. */
    public static final List<String> COOKABLE_FOOD = List.of("COOKED_BEEF", "COOKED_PORKCHOP",
            "COOKED_CHICKEN", "COOKED_MUTTON", "COOKED_COD", "COOKED_SALMON", "BAKED_POTATO",
            "COOKED_RABBIT");

    /** At most this many unfinished orders at a time. */
    private static final int MAX_OPEN_JOBS = 3;

    private final Plugin plugin;
    private final HomeScanner scanner;
    private SmeltBook book;
    private final Map<UUID, HousePlanner.Reason> lastReasons = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastItems = new ConcurrentHashMap<>();

    public HouseWork(Plugin plugin, HomeScanner scanner) {
        this.plugin = plugin;
        this.scanner = scanner;
    }

    // ------------------------------------------------------------------
    // Recipes
    // ------------------------------------------------------------------

    /** Which item smelts into which; built once from the server's recipes. */
    public synchronized SmeltBook book() {
        if (book != null) return book;
        SmeltBook built = new SmeltBook();
        book = built;
        try {
            java.util.Iterator<Recipe> it = Bukkit.recipeIterator();
            while (it.hasNext()) {
                Recipe recipe = it.next();
                SmeltBook.Station station;
                if (recipe instanceof FurnaceRecipe) station = SmeltBook.Station.FURNACE;
                else if (recipe instanceof SmokingRecipe) station = SmeltBook.Station.SMOKER;
                else if (recipe instanceof BlastingRecipe) station = SmeltBook.Station.BLAST_FURNACE;
                else continue;
                CookingRecipe<?> cooking = (CookingRecipe<?>) recipe;
                String output = cooking.getResult().getType().name();
                RecipeChoice choice = cooking.getInputChoice();
                if (choice instanceof RecipeChoice.MaterialChoice mc) {
                    for (Material m : mc.getChoices()) built.add(station, m.name(), output);
                } else if (choice instanceof RecipeChoice.ExactChoice ec) {
                    for (ItemStack s : ec.getChoices()) {
                        if (s != null) built.add(station, s.getType().name(), output);
                    }
                }
            }
        } catch (RuntimeException e) {
            warn("Could not read all furnace recipes: " + e);
        }
        return built;
    }

    /** Replace the recipe book (tests). */
    public synchronized void setBookForTests(SmeltBook replacement) {
        this.book = replacement;
    }

    private void warn(String text) {
        try {
            if (plugin != null) plugin.getLogger().warning("[HouseWork] " + text);
        } catch (RuntimeException ignored) {
            // Logging must never break the work.
        }
    }

    // ------------------------------------------------------------------
    // Jobs
    // ------------------------------------------------------------------

    /** Every readable order; bad lines are skipped. */
    public List<HouseJob> jobs(NannyData data) {
        List<HouseJob> list = new ArrayList<>();
        if (data == null) return list;
        for (String line : data.getHouseJobs()) {
            HouseJob job = HouseJob.decode(line);
            if (job != null) list.add(job);
        }
        return list;
    }

    /** The first order that is not finished; null when none. */
    public HouseJob activeJob(NannyData data) {
        for (HouseJob job : jobs(data)) {
            if (!job.isDone()) return job;
        }
        return null;
    }

    /** Store the orders (finished ones are dropped) and have the Nanny's data saved. */
    public void saveJobs(NannyData data, List<HouseJob> jobs) {
        if (data == null) return;
        List<String> lines = new ArrayList<>();
        if (jobs != null) {
            for (HouseJob job : jobs) {
                if (job != null && !job.isDone()) lines.add(job.encode());
            }
        }
        data.setHouseJobs(lines);
        data.markDirty();
    }

    /** Add an order; false when she already has three open ones. */
    public boolean addJob(NannyData data, HouseJob job) {
        if (data == null || job == null) return false;
        List<HouseJob> jobs = jobs(data);
        int open = 0;
        for (HouseJob j : jobs) {
            if (!j.isDone()) open++;
        }
        if (open >= MAX_OPEN_JOBS) return false;
        jobs.add(job);
        saveJobs(data, jobs);
        return true;
    }

    /** Remove every order; returns how many there were. */
    public int cancelJobs(NannyData data) {
        if (data == null) return 0;
        int n = jobs(data).size();
        saveJobs(data, new ArrayList<>());
        return n;
    }

    // ------------------------------------------------------------------
    // Work bag
    // ------------------------------------------------------------------

    /** Material name -> total carried. */
    public Map<String, Integer> bagCounts(NannyData data) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (data == null) return counts;
        for (ItemStack s : data.getWorkBag()) {
            if (s == null || s.getType() == Material.AIR) continue;
            counts.merge(s.getType().name(), s.getAmount(), Integer::sum);
        }
        return counts;
    }

    /** Empty slots times 64: a simple measure of how much more she can carry. */
    public int bagFreeItems(NannyData data) {
        if (data == null) return 0;
        int free = 0;
        for (ItemStack s : data.getWorkBag()) {
            if (s == null || s.getType() == Material.AIR) free++;
        }
        return free * 64;
    }

    public boolean bagEmpty(NannyData data) {
        if (data == null) return true;
        for (ItemStack s : data.getWorkBag()) {
            if (s != null && s.getType() != Material.AIR && s.getAmount() > 0) return false;
        }
        return true;
    }

    /** Put the stack into the bag; returns how many items went in. The given stack is not changed. */
    public int addToBag(NannyData data, ItemStack stack) {
        if (data == null || stack == null || stack.getType() == Material.AIR) return 0;
        int left = stack.getAmount();
        if (left <= 0) return 0;
        ItemStack[] bag = data.getWorkBag();
        int max = stack.getMaxStackSize();
        for (int i = 0; i < bag.length && left > 0; i++) {
            ItemStack s = bag[i];
            if (s == null || !s.isSimilar(stack) || s.getAmount() >= max) continue;
            int add = Math.min(left, max - s.getAmount());
            s.setAmount(s.getAmount() + add);
            left -= add;
        }
        for (int i = 0; i < bag.length && left > 0; i++) {
            if (bag[i] != null && bag[i].getType() != Material.AIR) continue;
            int add = Math.min(left, max);
            ItemStack copy = stack.clone();
            copy.setAmount(add);
            bag[i] = copy;
            left -= add;
        }
        int put = stack.getAmount() - left;
        if (put > 0) data.markDirty();
        return put;
    }

    /** Take up to {@code max} (and one stack at most) of the type out of the bag; null when none. */
    public ItemStack takeFromBag(NannyData data, Material type, int max) {
        if (data == null || type == null || max <= 0) return null;
        ItemStack[] bag = data.getWorkBag();
        int limit = Math.min(max, type.getMaxStackSize());
        ItemStack result = null;
        int taken = 0;
        for (int i = 0; i < bag.length && taken < limit; i++) {
            ItemStack s = bag[i];
            if (s == null || s.getType() != type) continue;
            if (result != null && !s.isSimilar(result)) continue;
            int take = Math.min(limit - taken, s.getAmount());
            if (result == null) {
                result = s.clone();
                result.setAmount(0);
            }
            taken += take;
            if (take >= s.getAmount()) bag[i] = null;
            else s.setAmount(s.getAmount() - take);
        }
        if (result == null || taken <= 0) return null;
        result.setAmount(taken);
        data.markDirty();
        return result;
    }

    // ------------------------------------------------------------------
    // Planner input
    // ------------------------------------------------------------------

    /** Which chests she may use: null = all, otherwise a test per position. */
    public Predicate<HomeMap.Pos> allowedChests(NannyData data) {
        Predicate<HomeMap.Pos> base = allowedByMode(data);
        if (data == null || !com.storynook.nanny.Protection.enabled()) return base;
        final org.bukkit.World world;
        try {
            world = data.getHomeWorld() == null ? null : org.bukkit.Bukkit.getWorld(data.getHomeWorld());
        } catch (RuntimeException e) {
            return base;
        }
        if (world == null) return base;
        // Also drop chests the claim plugins refuse her owner (cached, so cheap).
        return pos -> (base == null || base.test(pos))
                && com.storynook.nanny.Protection.mayUse(data, null, world.getBlockAt(pos.x, pos.y, pos.z));
    }

    private Predicate<HomeMap.Pos> allowedByMode(NannyData data) {
        if (data == null) return p -> false;
        NannyData.ChestMode mode = data.getChestMode();
        if (mode == NannyData.ChestMode.ALL) return null;
        if (mode != NannyData.ChestMode.SELECTED) return p -> false;
        final List<String> listed = new ArrayList<>(data.getSelectedChests());
        return pos -> {
            for (String locStr : listed) {
                if (locStr == null) continue;
                String[] parts = locStr.split(",");
                if (parts.length < 3) continue;
                try {
                    int x = Integer.parseInt(parts[0].trim());
                    int y = Integer.parseInt(parts[1].trim());
                    int z = Integer.parseInt(parts[2].trim());
                    if (x == pos.x && y == pos.y && z == pos.z) return true;
                } catch (NumberFormatException e) {
                    // A malformed entry simply does not match anything.
                }
            }
            return false;
        };
    }

    /** Everything the planner needs to decide her next step. */
    public HousePlanner.Input inputFor(NannyData data, Location nannyLoc, String output,
                                       int remaining, boolean forSelf) {
        HousePlanner.Input in = new HousePlanner.Input();
        in.output = output;
        in.remaining = remaining;
        in.forSelf = forSelf;
        in.map = scanner.mapFor(data.getNannyUUID());
        in.book = book();
        in.bag = bagCounts(data);
        in.bagFreeItems = bagFreeItems(data);
        if (nannyLoc != null) {
            in.px = nannyLoc.getX();
            in.py = nannyLoc.getY();
            in.pz = nannyLoc.getZ();
        }
        in.nowMs = System.currentTimeMillis();
        in.allowed = allowedChests(data);
        return in;
    }

    // ------------------------------------------------------------------
    // Cooking for herself
    // ------------------------------------------------------------------

    /** What she could cook for herself, or null when she has enough food or nothing to cook. */
    public String foodToCook(NannyData data) {
        if (data == null) return null;
        int food = 0;
        for (ItemStack s : data.getPersonalInventory()) {
            if (s != null && NannyInventoryManager.isAnyFood(s)) food += s.getAmount();
        }
        if (food >= 2) return null;
        HomeMap map = scanner.mapFor(data.getNannyUUID());
        Map<String, Integer> bag = bagCounts(data);
        Map<String, Integer> storage = map.storageTotals();
        List<HomeMap.Pos> furnaces = map.positions(HomeMap.Kind.FURNACE);
        for (String name : COOKABLE_FOOD) {
            try {
                if (!NannyInventoryManager.isAnyFood(new ItemStack(Material.valueOf(name)))) continue;
            } catch (IllegalArgumentException e) {
                continue;
            }
            List<String> inputs = book().inputsFor(name);
            if (bag.getOrDefault(name, 0) > 0) return name;
            for (String in : inputs) {
                if (bag.getOrDefault(in, 0) > 0 || storage.getOrDefault(in, 0) > 0) return name;
            }
            for (HomeMap.Pos pos : furnaces) {
                HomeMap.FurnaceState s = map.furnaceAt(pos.x, pos.y, pos.z);
                if (s == null) continue;
                if (name.equals(s.resultKey) && s.resultCount > 0) return name;
                if (s.inputCount > 0 && s.inputKey != null && inputs.contains(s.inputKey)) return name;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Last reason she could not go on
    // ------------------------------------------------------------------

    public HousePlanner.Reason lastReason(UUID nannyId) {
        HousePlanner.Reason r = nannyId == null ? null : lastReasons.get(nannyId);
        return r == null ? HousePlanner.Reason.NONE : r;
    }

    public void setLastReason(UUID nannyId, HousePlanner.Reason reason) {
        if (nannyId == null) return;
        if (reason == null) lastReasons.remove(nannyId);
        else lastReasons.put(nannyId, reason);
    }

    public String lastItem(UUID nannyId) {
        return nannyId == null ? null : lastItems.get(nannyId);
    }

    public void setLastItem(UUID nannyId, String item) {
        if (nannyId == null) return;
        if (item == null) lastItems.remove(nannyId);
        else lastItems.put(nannyId, item);
    }

    /** Drop everything remembered about the Nanny. */
    public void forget(UUID nannyId) {
        if (nannyId == null) return;
        lastReasons.remove(nannyId);
        lastItems.remove(nannyId);
    }

    // ------------------------------------------------------------------
    // Talking
    // ------------------------------------------------------------------

    /** "SMOOTH_STONE" -> "smooth stone"; null -> "". */
    public static String pretty(String materialName) {
        if (materialName == null) return "";
        return materialName.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    private static String num(int n) {
        return String.format("%,d", n);
    }

    /** Carry out a request and return the sentence she says; never null. */
    public String handleRequest(NannyData data, Player asker, HouseRequestParser.Request req) {
        if (data == null || req == null) return "I'm not sure what you mean.";
        UUID id = data.getNannyUUID();
        switch (req.kind()) {
            case MAKE: {
                HomeMap map = scanner.mapFor(id);
                if (data.getHomeWorld() == null || data.getHomeWorld().isEmpty()) {
                    return "I need a home set before I can do furnace work.";
                }
                // Still looking around (just arrived or just restarted): take the order
                // anyway; the task starts as soon as she knows the place.
                if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) {
                    return "I'm not allowed to use the chests here, so I can't do furnace work. "
                            + "You can change that in my menu.";
                }
                String output = req.output();
                Map<String, Integer> totals = map.storageTotals();
                List<String> chain = book().chain(output, k -> 0, 3);
                int known = 0;
                for (int i = 1; i < chain.size(); i++) {
                    known += totals.getOrDefault(chain.get(i), 0);
                }
                int count = req.count();
                if (count <= 0) {
                    count = known > 0 ? Math.min(known, 64) : 64;
                }
                HouseJob job = new HouseJob(output, count, asker == null ? null : asker.getUniqueId(),
                        System.currentTimeMillis());
                if (!addJob(data, job)) {
                    return "I already have three furnace jobs going. Ask me to stop the furnace work "
                            + "first if you want something else.";
                }
                String lastItem = chain.isEmpty() ? output : chain.get(chain.size() - 1);
                StringBuilder sb = new StringBuilder();
                sb.append("All right, ").append(num(count)).append(' ').append(pretty(output)).append('.');
                if (known == 0) {
                    sb.append(" I haven't seen any ").append(pretty(lastItem))
                            .append(" in the chests yet, so I'll need some.");
                } else if (known < count) {
                    sb.append(" I know of ").append(num(known)).append(' ').append(pretty(lastItem))
                            .append(" so far, so I'll need more.");
                }
                if (FuelBook.pick(totals, count) == null) {
                    sb.append(" I don't know of any fuel either.");
                }
                setLastReason(id, HousePlanner.Reason.NONE);
                return sb.toString();
            }
            case CANCEL: {
                int n = cancelJobs(data);
                if (n == 0) return "I have no furnace work to stop.";
                String s = "Stopping the furnace work.";
                if (!bagEmpty(data)) s += " I'll put away what I'm carrying.";
                return s;
            }
            case STATUS: {
                HouseJob job = activeJob(data);
                if (job == null) return "I have no furnace work at the moment.";
                StringBuilder sb = new StringBuilder();
                sb.append(num(job.getDelivered())).append(" of ").append(num(job.getWanted()))
                        .append(' ').append(pretty(job.getOutput())).append(" done.");
                switch (lastReason(id)) {
                    case NO_INPUT -> sb.append(" I've run out of ").append(pretty(lastItem(id))).append('.');
                    case NO_FUEL -> sb.append(" I'm out of fuel.");
                    case NO_FURNACE -> sb.append(" There is no furnace I can use for it.");
                    case NO_ROOM -> sb.append(" I have nowhere to put it.");
                    default -> { }
                }
                return sb.toString();
            }
            default:
                return "I'm not sure what you mean.";
        }
    }
}
