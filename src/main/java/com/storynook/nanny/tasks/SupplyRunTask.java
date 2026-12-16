package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.SupplyRunPolicy;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Background task: walk to a container she remembers holding what she is low on
 * and restock her 18-slot personal inventory, the way a player would. Priority
 * 45 — same tier as the pail deposit: it runs only when no care task (60+) is
 * needed.
 *
 * <p>The target is a <em>place</em>, not the little: {@link HomeMap#bestSource}
 * for the need she is lowest on, falling back to
 * {@link HomeMap#nearestUnseenStorage} so she goes and looks into a container
 * she has never opened. {@code act()} is only reached once the arbiter has
 * walked her to the block; it moves items one at a time and then re-counts the
 * container so her memory is right.
 */
public final class SupplyRunTask implements NannyTask {

    /** Chat category spoken after a successful fetch. */
    private static final String SPEAK_CATEGORY = "supply_run_fetched";
    /** Shared throttle key for that line. */
    private static final String THROTTLE_KEY = "supply_run";
    private static final long THROTTLE_MS = 30_000L;

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    /** What she decided to fetch, per Nanny, remembered for {@link #act}. */
    private final Map<UUID, Target> targets = new ConcurrentHashMap<>();
    /** After a trip that brought nothing back she waits a little before the next one. */
    private final Map<UUID, Long> restUntilMs = new ConcurrentHashMap<>();
    private static final long EMPTY_TRIP_REST_MS = 30_000L;

    /** The chosen need and the container position it was chosen for. */
    private record Target(SupplyRunPolicy.Need need, int x, int y, int z) {}

    public SupplyRunTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "supply_run";
    }

    /** sqrt(4.0) — she must be standing at the container to look into it. */
    @Override
    public double actionRangeBlocks() {
        return 2.0;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null || data == null || little == null) return null;
        if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) return null;
        if (data.isAwayFollowing()) return null;

        HomeScanner scanner = engine.getManager() == null ? null : engine.getManager().getHomeScanner();
        if (scanner == null) return null;
        HomeMap map = scanner.mapFor(data.getNannyUUID());
        if (map == null || !map.isScanned()) return null;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;

        int diapers = 0;
        int food = 0;
        int water = 0;
        for (ItemStack stack : data.getPersonalInventory()) {
            if (stack == null) continue;
            if (NannyInventoryManager.isCleanDiaper(stack)) diapers += stack.getAmount();
            if (NannyInventoryManager.isAnyFood(stack)) food += stack.getAmount();
            if (NannyInventoryManager.isWaterBottle(stack)) water += stack.getAmount();
        }
        SupplyRunPolicy.Need need = SupplyRunPolicy.mostUrgent(diapers, food, water);
        if (need == null) return null;

        boolean freeSlot = false;
        for (ItemStack stack : data.getPersonalInventory()) {
            if (stack == null) { freeSlot = true; break; }
        }
        if (!freeSlot) return null;
        Long restUntil = restUntilMs.get(data.getNannyUUID());
        if (restUntil != null && System.currentTimeMillis() < restUntil) return null;

        double px = nannyLoc.getX();
        double py = nannyLoc.getY();
        double pz = nannyLoc.getZ();
        // First: a container she remembers holding something she is low on, most
        // urgent first (a player fetches what she can get rather than standing
        // around because one thing is missing). Second: a container she has never
        // looked into, so she goes and checks it.
        HomeMap.Pos pos = null;
        SupplyRunPolicy.Need[] order = {
                SupplyRunPolicy.Need.DIAPERS, SupplyRunPolicy.Need.WATER, SupplyRunPolicy.Need.FOOD };
        int[] have = { diapers, water, food };
        for (int i = 0; i < order.length && pos == null; i++) {
            if (have[i] >= order[i].lowMark) continue;
            HomeMap.Pos p = map.bestSource(order[i].category, px, py, pz);
            if (p != null && isAllowed(data, p)) { pos = p; need = order[i]; }
        }
        if (pos == null) pos = map.nearestUnseenStorage(px, py, pz);
        if (pos == null) return null;
        if (!isAllowed(data, pos)) return null;

        World world = nannyLoc.getWorld();
        if (world == null) return null;
        Location target = world.getBlockAt(pos.x, pos.y, pos.z).getLocation().add(0.5, 0.5, 0.5);
        targets.put(data.getNannyUUID(), new Target(need, pos.x, pos.y, pos.z));
        return new Candidate(45, little, target, id());
    }

    /** In SELECTED chest mode only the listed positions may be used. */
    private boolean isAllowed(NannyData data, HomeMap.Pos pos) {
        if (!protectionAllows(data, pos)) return false;
        if (data.getChestMode() != NannyData.ChestMode.SELECTED) return true;
        for (String locStr : data.getSelectedChests()) {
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
    }

    /** False when the claim plugins refuse her owner this container (asked once per five minutes). */
    private static boolean protectionAllows(NannyData data, HomeMap.Pos pos) {
        if (!com.storynook.nanny.Protection.enabled()) return true;
        World w = data.getHomeWorld() == null ? null : org.bukkit.Bukkit.getWorld(data.getHomeWorld());
        if (w == null) return true;
        return com.storynook.nanny.Protection.mayUse(data, null, w.getBlockAt(pos.x, pos.y, pos.z));
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (engine == null || data == null || nanny == null) return Result.DONE;
        NannyInventoryManager inv = engine.getInventoryManager();
        HomeScanner scanner = engine.getManager() == null ? null : engine.getManager().getHomeScanner();
        if (inv == null || scanner == null) return Result.DONE;

        Target target = targets.get(data.getNannyUUID());
        if (target == null) return Result.DONE;
        SupplyRunPolicy.Need need = target.need();

        Location nannyLoc = nanny.getLocation();
        World world = nannyLoc == null ? null : nannyLoc.getWorld();
        if (world == null) return Result.FAIL_RETRY;
        Block block = world.getBlockAt(target.x(), target.y(), target.z());
        HomeMap map = scanner.mapFor(data.getNannyUUID());

        if (!com.storynook.nanny.Protection.mayUse(data, little, block)) {
            // Treated like a container that is gone, so she does not come back for a while.
            if (map != null) map.remove(target.x(), target.y(), target.z());
            return Result.FAIL_GIVEUP;
        }
        if (!(block.getState() instanceof InventoryHolder holder)) {
            // Broken or replaced while she was walking here: forget it.
            if (map != null) map.remove(target.x(), target.y(), target.z());
            return Result.FAIL_GIVEUP;
        }

        int taken = moveItems(data, inv, holder, need);
        // Re-count what is in there now so her memory matches the chest.
        scanner.remember(data, block, System.currentTimeMillis());

        if (taken > 0) {
            speak(little, need);
            logFetch(little, need, taken, target);
            return Result.DONE;
        }
        // She only looked (or it was empty): memory is updated, so the next
        // evaluate picks another container or gives up.
        restUntilMs.put(data.getNannyUUID(), System.currentTimeMillis() + EMPTY_TRIP_REST_MS);
        logFetch(little, need, 0, target);
        return Result.DONE;
    }

    /**
     * Move matching items from the container into her personal inventory, one
     * stack at a time, up to {@link SupplyRunPolicy#toTake}. Stops as soon as
     * she has no free slot and nothing to merge into.
     *
     * @return how many items actually moved
     */
    private int moveItems(NannyData data, NannyInventoryManager inv, InventoryHolder holder,
                          SupplyRunPolicy.Need need) {
        ItemStack[] personal = data.getPersonalInventory();
        int have = 0;
        for (ItemStack stack : personal) {
            if (stack != null && matches(need, stack)) have += stack.getAmount();
        }
        Inventory container = holder.getInventory();
        int inContainer = 0;
        for (ItemStack stack : container.getContents()) {
            if (stack != null && matches(need, stack)) inContainer += stack.getAmount();
        }
        int freeSlots = 0;
        for (ItemStack stack : personal) {
            if (stack == null) freeSlots++;
        }
        int want = SupplyRunPolicy.toTake(need, have, freeSlots, inContainer);
        int moved = 0;
        while (moved < want) {
            int slot = firstMatching(container, need);
            if (slot < 0) break;
            ItemStack stack = container.getItem(slot);
            if (stack == null) break;
            ItemStack one = stack.clone();
            one.setAmount(1);
            if (stack.getAmount() > 1) {
                stack.setAmount(stack.getAmount() - 1);
            } else {
                container.setItem(slot, null);
            }
            int before = countMatching(personal, need);
            ItemStack notFitted = inv.addToPersonalInventory(data, one);
            int after = countMatching(personal, need);
            if (notFitted != null || after <= before) {
                // No room at all: put it back and stop.
                container.addItem(notFitted != null ? notFitted : one);
                break;
            }
            moved += after - before;
        }
        return moved;
    }

    /** The need's predicate, plus the "she may carry this" check. */
    private static boolean matches(SupplyRunPolicy.Need need, ItemStack stack) {
        if (stack == null || !NannyInventoryManager.isUsableItem(stack)) return false;
        Predicate<ItemStack> match = switch (need) {
            case DIAPERS -> NannyInventoryManager::isCleanDiaper;
            case FOOD -> NannyInventoryManager::isAnyFood;
            case WATER -> NannyInventoryManager::isWaterBottle;
        };
        return match.test(stack);
    }

    private static int countMatching(ItemStack[] inventory, SupplyRunPolicy.Need need) {
        int total = 0;
        for (ItemStack stack : inventory) {
            if (stack != null && matches(need, stack)) total += stack.getAmount();
        }
        return total;
    }

    private static int firstMatching(Inventory container, SupplyRunPolicy.Need need) {
        ItemStack[] contents = container.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (matches(need, contents[i])) return i;
        }
        return -1;
    }

    /** One line to the little when she comes back stocked up. */
    private void speak(Player little, SupplyRunPolicy.Need need) {
        if (little == null || engine.getManager() == null) return;
        NannyChatEngine ce = engine.getManager().getChatEngine();
        if (ce == null) return;
        ce.speakIfNearby(little, SPEAK_CATEGORY, THROTTLE_KEY, THROTTLE_MS, NannyChatEngine.PRI_CARE);
    }

    private void logFetch(Player little, SupplyRunPolicy.Need need, int taken, Target target) {
        if (!TestEvents.isEnabled()) return;
        TestEvents.event("nanny_supply_run", little == null ? null : little.getName(),
                "need", need.name(),
                "taken", String.valueOf(taken),
                "at", target.x() + "," + target.y() + "," + target.z());
    }
}