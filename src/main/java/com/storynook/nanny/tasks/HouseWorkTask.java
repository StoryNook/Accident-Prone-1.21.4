package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import com.storynook.nanny.house.HouseJob;
import com.storynook.nanny.house.HousePlanner;
import com.storynook.nanny.house.HouseWork;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Background task: furnace work. She asks the planner what the next step of
 * her order is (or of cooking for herself, or of putting away what she still
 * carries), walks to the chest or furnace it names and moves the items there.
 * Priority 30, below every care task and below the supply run.
 *
 * <p>Same shape as {@link SupplyRunTask}: {@link #evaluate} chooses a block and
 * remembers the step per Nanny; the arbiter walks her there; {@link #act} runs
 * once she stands within range and does exactly one step.
 */
public final class HouseWorkTask implements NannyTask {

    private static final long REST_MS = 10_000L;

    private final Plugin plugin;
    private final NannyCareEngine engine;

    /** The step she chose, per Nanny, remembered for {@link #act}. */
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    /** After a step that moved nothing she waits a little before the next one. */
    private final Map<UUID, Long> restUntilMs = new ConcurrentHashMap<>();

    /** One chosen step. {@code hasPos} is false for "hand it to herself". */
    private record Pending(String action, int x, int y, int z, boolean hasPos, String item,
                           int count, String fuel, int fuelCount, boolean forSelf, boolean isJob) {}

    public HouseWorkTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "house_work";
    }

    @Override
    public double actionRangeBlocks() {
        return 2.0;
    }

    // ------------------------------------------------------------------
    // evaluate
    // ------------------------------------------------------------------

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null || data == null || little == null) return null;
        if (engine.getManager() == null) return null;
        HouseWork hw = engine.getManager().getHouseWork();
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (hw == null || scanner == null) return null;
        if (data.isAwayFollowing()) return null;
        UUID id = data.getNannyUUID();
        HomeMap map = scanner.mapFor(id);
        if (map == null || !map.isScanned()) return null;
        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        World world = nannyLoc.getWorld();
        if (data.getHomeWorld() == null || !world.getName().equals(data.getHomeWorld())) return null;
        Long rest = restUntilMs.get(id);
        if (rest != null && System.currentTimeMillis() < rest) return null;

        NannyData.ChestMode mode = data.getChestMode();
        String output;
        int remaining;
        boolean forSelf;
        boolean isJob;
        HouseJob job = hw.activeJob(data);
        String food;
        if (job != null) {
            if (mode == NannyData.ChestMode.INVENTORY_ONLY) return null;
            output = job.getOutput();
            remaining = job.remaining();
            forSelf = false;
            isJob = true;
        } else if (mode != NannyData.ChestMode.INVENTORY_ONLY && (food = hw.foodToCook(data)) != null) {
            output = food;
            remaining = 8;
            forSelf = true;
            isJob = false;
        } else if (hasThingsToPutAway(data) && data.getBuildPlan().isEmpty()) {
            // Left-overs after a stopped or finished order: put them away.
            HomeMap.Pos pos = map.bestSource(HomeScanner.FREE_KEY, nannyLoc.getX(), nannyLoc.getY(),
                    nannyLoc.getZ(), hw.allowedChests(data));
            if (pos == null) return null;
            pending.put(id, new Pending("PUT_AWAY", pos.x, pos.y, pos.z, true, null, 0, null, 0,
                    false, false));
            return new Candidate(30, little, centre(world, pos.x, pos.y, pos.z), this.id());
        } else {
            return null;
        }

        HousePlanner.Step step = HousePlanner.next(hw.inputFor(data, nannyLoc, output, remaining, forSelf));
        if (step.action == HousePlanner.Action.WAIT) {
            hw.setLastReason(id, HousePlanner.Reason.NONE);
            return null;
        }
        if (step.action == HousePlanner.Action.BLOCKED) {
            if (isJob && step.reason != hw.lastReason(id)) {
                hw.setLastReason(id, step.reason);
                java.util.List<String> chain = hw.book().chain(output, k -> 0, 3);
                String raw = chain.isEmpty() ? output : chain.get(chain.size() - 1);
                hw.setLastItem(id, raw);
                String sentence = switch (step.reason) {
                    case NO_INPUT -> "I've run out of " + HouseWork.pretty(raw) + " for the "
                            + HouseWork.pretty(output) + ". Put some in a chest and I'll carry on.";
                    case NO_FUEL -> "I need fuel for the furnace. Coal, charcoal or wood in a chest will do.";
                    case NO_FURNACE -> "There's no furnace here I can use for " + HouseWork.pretty(output) + ".";
                    case NO_ROOM -> "I have nowhere to put the " + HouseWork.pretty(output)
                            + ". I need a chest with some room.";
                    default -> null;
                };
                if (sentence != null) say(data, job, little, sentence);
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_house_blocked", little.getName(),
                            "reason", step.reason.name(), "output", output);
                }
            }
            return null;
        }

        hw.setLastReason(id, HousePlanner.Reason.NONE);
        boolean hasPos = step.pos != null;
        pending.put(id, new Pending(step.action.name(),
                hasPos ? step.pos.x : 0, hasPos ? step.pos.y : 0, hasPos ? step.pos.z : 0, hasPos,
                step.item, step.count, step.fuel, step.fuelCount, forSelf, isJob));
        Location target = hasPos ? centre(world, step.pos.x, step.pos.y, step.pos.z) : nannyLoc;
        return new Candidate(30, little, target, this.id());
    }

    /** Her mining kit: not put away with the rest of the bag. */
    private static boolean isKeptTool(ItemStack stack) {
        Material type = stack.getType();
        return type == Material.TORCH || type.name().endsWith("_PICKAXE");
    }

    private static boolean hasThingsToPutAway(NannyData data) {
        for (ItemStack stack : data.getWorkBag()) {
            if (stack != null && stack.getType() != Material.AIR && !isKeptTool(stack)) return true;
        }
        return false;
    }

    private static Location centre(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getLocation().add(0.5, 0.5, 0.5);
    }

    /** One line from her: to the person who asked when they are online, else to the little. */
    private void say(NannyData data, HouseJob job, Player little, String sentence) {
        if (engine.getManager() == null) return;
        NannyChatEngine ce = engine.getManager().getChatEngine();
        if (ce == null) return;
        Player to = null;
        if (job != null && job.getRequester() != null) to = Bukkit.getPlayer(job.getRequester());
        ce.sayPlain(data, to != null ? to : little, sentence);
    }

    // ------------------------------------------------------------------
    // act
    // ------------------------------------------------------------------

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (engine == null || data == null || nanny == null || engine.getManager() == null) return Result.DONE;
        UUID id = data.getNannyUUID();
        Pending p = pending.get(id);
        if (p == null) return Result.DONE;
        HouseWork hw = engine.getManager().getHouseWork();
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (hw == null || scanner == null) {
            pending.remove(id);
            return Result.DONE;
        }
        try {
            long now = System.currentTimeMillis();
            Location nannyLoc = nanny.getLocation();
            World world = nannyLoc == null ? null : nannyLoc.getWorld();
            Block block = null;
            if (p.hasPos()) {
                if (world == null) return Result.FAIL_RETRY;
                block = world.getBlockAt(p.x(), p.y(), p.z());
                if (!com.storynook.nanny.Protection.mayUse(data, little, block)) {
                    // Treated like a chest that is gone: forget it so she does not walk back.
                    HomeMap refusedMap = scanner.mapFor(id);
                    if (refusedMap != null) refusedMap.remove(p.x(), p.y(), p.z());
                    pending.remove(id);
                    if (com.storynook.nanny.Protection.sayRefusedOnce(id)) say(data, null, little, com.storynook.nanny.Protection.SENTENCE);
                    return Result.FAIL_GIVEUP;
                }
            }
            HomeMap map = scanner.mapFor(id);
            int moved = 0;
            switch (p.action()) {
                case "LOOK" -> {
                    if (block != null) scanner.remember(data, block, now);
                }
                case "FETCH_INPUT", "FETCH_FUEL" -> {
                    if (block == null || !(block.getState() instanceof InventoryHolder holder)) {
                        if (map != null) map.remove(p.x(), p.y(), p.z());
                        pending.remove(id);
                        return Result.FAIL_GIVEUP;
                    }
                    moved = fetch(hw, data, holder.getInventory(), Material.matchMaterial(String.valueOf(p.item())),
                            p.count());
                    scanner.remember(data, block, now);
                }
                case "LOAD" -> {
                    if (block == null || !(block.getState() instanceof org.bukkit.block.Furnace f)) {
                        if (map != null) map.remove(p.x(), p.y(), p.z());
                        pending.remove(id);
                        return Result.FAIL_GIVEUP;
                    }
                    moved = load(hw, data, f.getInventory(), p);
                    scanner.remember(data, block, now);
                }
                case "COLLECT" -> {
                    if (block == null || !(block.getState() instanceof org.bukkit.block.Furnace f)) {
                        if (map != null) map.remove(p.x(), p.y(), p.z());
                        pending.remove(id);
                        return Result.FAIL_GIVEUP;
                    }
                    FurnaceInventory fi = f.getInventory();
                    ItemStack res = fi.getResult();
                    if (res != null && res.getType() != Material.AIR) {
                        int added = hw.addToBag(data, res.clone());
                        if (added >= res.getAmount()) {
                            fi.setResult(null);
                        } else {
                            res.setAmount(res.getAmount() - added);
                            fi.setResult(res);
                        }
                        moved = added;
                    }
                    scanner.remember(data, block, now);
                }
                case "DELIVER" -> moved = deliver(hw, scanner, data, little, p, block, map, now);
                case "PUT_AWAY" -> {
                    if (block == null || !(block.getState() instanceof InventoryHolder holder)) {
                        if (map != null) map.remove(p.x(), p.y(), p.z());
                        pending.remove(id);
                        return Result.FAIL_GIVEUP;
                    }
                    ItemStack[] bag = data.getWorkBag();
                    Inventory inv = holder.getInventory();
                    for (int i = 0; i < bag.length; i++) {
                        ItemStack stack = bag[i];
                        if (stack == null || stack.getType() == Material.AIR) continue;
                        if (isKeptTool(stack)) continue; // her pickaxe and torches stay with her
                        int before = stack.getAmount();
                        Map<Integer, ItemStack> left = inv.addItem(stack.clone());
                        int back = 0;
                        ItemStack rest = null;
                        for (ItemStack l : left.values()) {
                            back += l.getAmount();
                            rest = l;
                        }
                        bag[i] = back > 0 ? rest : null;
                        moved += before - back;
                    }
                    data.markDirty();
                    scanner.remember(data, block, now);
                }
                default -> { }
            }
            if (moved == 0 && !"LOOK".equals(p.action())) {
                restUntilMs.put(id, now + REST_MS);
            }
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_house_step", little == null ? null : little.getName(),
                        "action", p.action(), "item", String.valueOf(p.item()),
                        "count", String.valueOf(moved),
                        "at", p.hasPos() ? p.x() + "," + p.y() + "," + p.z() : "self");
            }
            pending.remove(id);
            return Result.DONE;
        } catch (RuntimeException e) {
            if (plugin != null) {
                plugin.getLogger().warning("[HouseWork] step " + p.action() + " failed: " + e);
            }
            restUntilMs.put(id, System.currentTimeMillis() + REST_MS);
            pending.remove(id);
            return Result.DONE;
        }
    }

    /** Move up to {@code count} plain items of the type from the container into her work bag. */
    private int fetch(HouseWork hw, NannyData data, Inventory container, Material type, int count) {
        if (type == null) return 0;
        int moved = 0;
        for (int i = 0; i < container.getSize() && moved < count; i++) {
            ItemStack stack = container.getItem(i);
            if (stack == null || stack.getType() != type) continue;
            if (stack.hasItemMeta() && stack.getItemMeta().hasCustomModelData()) continue;
            int want = Math.min(count - moved, stack.getAmount());
            ItemStack clone = stack.clone();
            clone.setAmount(want);
            int added = hw.addToBag(data, clone);
            if (added > 0) {
                if (added >= stack.getAmount()) container.setItem(i, null);
                else stack.setAmount(stack.getAmount() - added);
            }
            moved += added;
            if (added < want) break; // the bag is full
        }
        return moved;
    }

    /** Put the input (and fuel) from her bag into the furnace. Never calls update() on the state. */
    private int load(HouseWork hw, NannyData data, FurnaceInventory fi, Pending p) {
        int moved = 0;
        ItemStack smelting = fi.getSmelting();
        if (smelting == null || smelting.getType() == Material.AIR) {
            Material type = p.item() == null ? null : Material.matchMaterial(p.item());
            ItemStack in = type == null ? null : hw.takeFromBag(data, type, p.count());
            if (in != null) {
                fi.setSmelting(in);
                moved = in.getAmount();
            }
        }
        if (p.fuelCount() > 0 && p.fuel() != null) {
            Material fm = Material.matchMaterial(p.fuel());
            if (fm != null) {
                ItemStack fuelSlot = fi.getFuel();
                if (fuelSlot == null || fuelSlot.getType() == Material.AIR) {
                    ItemStack fs = hw.takeFromBag(data, fm, p.fuelCount());
                    if (fs != null) fi.setFuel(fs);
                } else if (fuelSlot.getType() == fm
                        && !(fuelSlot.hasItemMeta() && fuelSlot.getItemMeta().hasCustomModelData())) {
                    int room = fuelSlot.getMaxStackSize() - fuelSlot.getAmount();
                    if (room > 0) {
                        ItemStack more = hw.takeFromBag(data, fm, Math.min(p.fuelCount(), room));
                        if (more != null) {
                            fuelSlot.setAmount(fuelSlot.getAmount() + more.getAmount());
                            fi.setFuel(fuelSlot);
                        }
                    }
                }
            }
        }
        return moved;
    }

    /** Hand the finished items to herself or put them into a chest. */
    private int deliver(HouseWork hw, HomeScanner scanner, NannyData data, Player little, Pending p,
                        Block block, HomeMap map, long now) {
        Material type = p.item() == null ? null : Material.matchMaterial(p.item());
        if (type == null) return 0;
        int moved = 0;
        if (p.forSelf() && !p.hasPos()) {
            boolean freeSlot = false;
            for (ItemStack s : data.getPersonalInventory()) {
                if (s == null) { freeSlot = true; break; }
            }
            if (!freeSlot) return 0;
            ItemStack s = hw.takeFromBag(data, type, 8);
            if (s != null) {
                int amount = s.getAmount(); // read before the call: it may change the stack
                ItemStack notFitted = engine.getInventoryManager().addToPersonalInventory(data, s);
                int back = 0;
                if (notFitted != null) {
                    back = notFitted.getAmount();
                    hw.addToBag(data, notFitted); // did not fit: back into her bag
                }
                moved = amount - back;
            }
            return moved;
        }
        if (block == null || !(block.getState() instanceof InventoryHolder holder)) {
            if (map != null) map.remove(p.x(), p.y(), p.z());
            return 0;
        }
        while (true) {
            ItemStack s = hw.takeFromBag(data, type, 64);
            if (s == null) break;
            int amount = s.getAmount();
            Map<Integer, ItemStack> left = holder.getInventory().addItem(s);
            int back = 0;
            for (ItemStack l : left.values()) back += l.getAmount();
            moved += amount - back;
            if (back > 0) {
                for (ItemStack l : left.values()) hw.addToBag(data, l);
                break;
            }
        }
        scanner.remember(data, block, now);
        if (p.isJob() && moved > 0) {
            List<HouseJob> jobs = hw.jobs(data);
            HouseJob hit = null;
            for (HouseJob j : jobs) {
                if (!j.isDone() && p.item().equals(j.getOutput())) { hit = j; break; }
            }
            if (hit != null) {
                hit.addDelivered(moved);
                boolean done = hit.isDone();
                int wanted = hit.getWanted();
                hw.saveJobs(data, jobs);
                if (done) {
                    say(data, hit, little, "That's all " + String.format("%,d", wanted) + " "
                            + HouseWork.pretty(p.item()) + " done. It's in the chest at "
                            + p.x() + ", " + p.y() + ", " + p.z() + ".");
                }
            }
        }
        return moved;
    }
}
