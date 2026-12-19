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
import com.storynook.nanny.house.TidyPolicy;
import java.util.ArrayList;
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
    /** Config {@code Nanny.Tidy_Pause_Seconds}: how long she rests between two runs of tidy moves. */
    static final int DEFAULT_TIDY_PAUSE_SECONDS = 15;
    /** Config {@code Nanny.Tidy_Moves_Per_Run}: how many tidy moves she makes before she rests. */
    static final int DEFAULT_TIDY_MOVES_PER_RUN = 6;
    /** How many moves ahead she counts for the log line. */
    private static final int REMAINING_CAP = 40;

    private final Plugin plugin;
    private final NannyCareEngine engine;

    /** The step she chose, per Nanny, remembered for {@link #act}. */
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    /** After a step that moved nothing she waits a little before the next one. */
    private final Map<UUID, Long> restUntilMs = new ConcurrentHashMap<>();
    /** The item key she is carrying to tidy, per Nanny. */
    private final Map<UUID, String> tidyKey = new ConcurrentHashMap<>();
    /** The chest ({@code {x, y, z}}) the tidy item must go to, per Nanny. */
    private final Map<UUID, int[]> tidyDest = new ConcurrentHashMap<>();
    /** No new run of tidy moves before this time, per Nanny. */
    private final Map<UUID, Long> tidyNextMs = new ConcurrentHashMap<>();
    /** Moves left in the run she is on, per Nanny (a run is take, walk, put, take, walk, put ... like an armful). */
    private final Map<UUID, Integer> tidyRunLeft = new ConcurrentHashMap<>();

    private long tidyPauseMs() {
        int s = plugin == null ? DEFAULT_TIDY_PAUSE_SECONDS
                : plugin.getConfig().getInt("Nanny.Tidy_Pause_Seconds", DEFAULT_TIDY_PAUSE_SECONDS);
        return Math.max(1, Math.min(600, s)) * 1000L;
    }

    private int tidyMovesPerRun() {
        int n = plugin == null ? DEFAULT_TIDY_MOVES_PER_RUN
                : plugin.getConfig().getInt("Nanny.Tidy_Moves_Per_Run", DEFAULT_TIDY_MOVES_PER_RUN);
        return Math.max(1, Math.min(50, n));
    }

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
        // Following only holds her back while the little is away from home: inside the home area
        // (FollowPolicy) she is not tailing, so she works here, and the moment the little leaves
        // it this returns null again and the arbiter drops whatever she was doing.
        if (data.isAwayFollowing()) {
            noteWhy(data, TidyPolicy.Why.FOLLOWING);
            return null;
        }
        UUID id = data.getNannyUUID();
        HomeMap map = scanner.mapFor(id);
        if (map == null || !map.isScanned()) {
            noteWhy(data, TidyPolicy.Why.NOT_SCANNED);
            return null;
        }
        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        World world = nannyLoc.getWorld();
        if (data.getHomeWorld() == null || !world.getName().equals(data.getHomeWorld())) {
            noteWhy(data, TidyPolicy.Why.NOT_AT_HOME);
            return null;
        }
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
        } else {
            return putAwayOrTidy(data, little, hw, map, nannyLoc, world, id, mode);
        }

        HousePlanner.Step step = HousePlanner.next(hw.inputFor(data, nannyLoc, output, remaining, forSelf));
        if (step.action == HousePlanner.Action.WAIT) {
            hw.setLastReason(id, HousePlanner.Reason.NONE);
            return isJob ? null : putAwayOrTidy(data, little, hw, map, nannyLoc, world, id, mode);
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
            return isJob ? null : putAwayOrTidy(data, little, hw, map, nannyLoc, world, id, mode);
        }

        hw.setLastReason(id, HousePlanner.Reason.NONE);
        boolean hasPos = step.pos != null;
        pending.put(id, new Pending(step.action.name(),
                hasPos ? step.pos.x : 0, hasPos ? step.pos.y : 0, hasPos ? step.pos.z : 0, hasPos,
                step.item, step.count, step.fuel, step.fuelCount, forSelf, isJob));
        Location target = hasPos ? centre(world, step.pos.x, step.pos.y, step.pos.z) : nannyLoc;
        return new Candidate(30, little, target, this.id());
    }

    /**
     * The housekeeping left when there is no order and nothing to cook: put her bag away, each
     * thing where it belongs, or (bag empty) make one small tidying move. Null when there is neither.
     */
    private Candidate putAwayOrTidy(NannyData data, Player little, HouseWork hw, HomeMap map,
                                    Location nannyLoc, World world, UUID id, NannyData.ChestMode mode) {
        if (mode != NannyData.ChestMode.INVENTORY_ONLY && data.getBuildPlan().isEmpty()) {
            // She sorts by what she remembers is in each chest, so a chest she has not looked into
            // yet (every chest, after a restart) is looked into first.
            HomeMap.Pos unseen = map.nearestUnseenStorage(nannyLoc.getX(), nannyLoc.getY(), nannyLoc.getZ(),
                    hw.allowedChests(data));
            if (unseen != null && (hasThingsToPutAway(data) || data.isTidyChests())) {
                if (!hasThingsToPutAway(data)) noteWhy(data, TidyPolicy.Why.LOOKING_FIRST);
                pending.put(id, new Pending("LOOK", unseen.x, unseen.y, unseen.z, true, null, 0, null, 0,
                        false, false));
                return new Candidate(hasThingsToPutAway(data) ? 30 : 8, little,
                        centre(world, unseen.x, unseen.y, unseen.z), this.id());
            }
        }
        if (hasThingsToPutAway(data) && data.getBuildPlan().isEmpty()) {
            // Left-overs after a stopped or finished order: put them away, each thing
            // where it belongs (with the same thing, else the same kind, else nearest).
            String key = tidyKey.get(id);
            int[] d = tidyDest.get(id);
            if (key != null && d != null) {
                for (ItemStack stack : data.getWorkBag()) {
                    if (stack != null && stack.getType() != Material.AIR
                            && key.equals(HomeScanner.itemKey(stack))) {
                        // The thing she is tidying always goes into this chest.
                        pending.put(id, new Pending("PUT_AWAY", d[0], d[1], d[2], true, null, 0, null, 0,
                                false, false));
                        return new Candidate(30, little, centre(world, d[0], d[1], d[2]), this.id());
                    }
                }
                tidyKey.remove(id);
                tidyDest.remove(id);
            }
            ItemStack first = firstToPutAway(data);
            if (first == null) return null;
            List<TidyPolicy.Chest> chests = chests(hw, map, data, nannyLoc);
            int i = TidyPolicy.choose(HomeScanner.itemKey(first), chests);
            if (i < 0) return null;
            TidyPolicy.Chest chest = chests.get(i);
            pending.put(id, new Pending("PUT_AWAY", chest.x(), chest.y(), chest.z(), true, null, 0, null, 0,
                    false, false));
            return new Candidate(30, little, centre(world, chest.x(), chest.y(), chest.z()), this.id());
        } else {
            // Nothing else to do: slowly tidy what is already in the chests, one
            // small move at a time.
            TidyPolicy.Why blocked = TidyPolicy.blocker(!data.isTidyChests(),
                    mode == NannyData.ChestMode.INVENTORY_ONLY, !data.getBuildPlan().isEmpty(),
                    hw.bagFreeItems(data) <= 0);
            if (blocked != null) {
                noteWhy(data, blocked);
                return null;
            }
            long now = System.currentTimeMillis();
            int runLeft = tidyRunLeft.getOrDefault(id, 0);
            if (runLeft <= 0) {
                // Between runs she rests; a run is several moves in a row, like carrying an armful.
                Long next = tidyNextMs.get(id);
                if (next != null && now < next) return null;
                runLeft = tidyMovesPerRun();
            }
            List<TidyPolicy.Chest> chests = chests(hw, map, data, nannyLoc);
            TidyPolicy.Move move = TidyPolicy.nextMove(chests);
            if (move == null) {
                tidyRunLeft.remove(id);
                tidyNextMs.put(id, now + tidyPauseMs());
                noteWhy(data, TidyPolicy.whyNoMove(chests), () -> chestCounts(chests, false));
                return null;
            }
            noteWhy(data, TidyPolicy.Why.TIDYING, () -> chestCounts(chests, true));
            TidyPolicy.Chest from = chests.get(move.from());
            TidyPolicy.Chest to = chests.get(move.to());
            tidyKey.put(id, move.itemKey());
            tidyDest.put(id, new int[] {to.x(), to.y(), to.z()});
            runLeft--;
            if (runLeft > 0) {
                tidyRunLeft.put(id, runLeft);
            } else {
                tidyRunLeft.remove(id);
                tidyNextMs.put(id, now + tidyPauseMs());
            }
            pending.put(id, new Pending("TIDY_TAKE", from.x(), from.y(), from.z(), true,
                    move.itemKey(), 0, null, 0, false, false));
            return new Candidate(8, little, centre(world, from.x(), from.y(), from.z()), this.id());
        }
    }

    /** The last tidy state written to the log, per Nanny: a line is written only when it changes. */
    private final Map<UUID, TidyPolicy.Why> lastWhy = new ConcurrentHashMap<>();

    /**
     * Writes one "[House]" line when the reason she is (not) tidying changes, never every tick:
     * the owner and the server log can then tell why she is not sorting the chests.
     */
    private void noteWhy(NannyData data, TidyPolicy.Why why) {
        noteWhy(data, why, null);
    }

    /** How many chests she knows, has looked into, and (when asked) how many moves she thinks are left. */
    private static String chestCounts(List<TidyPolicy.Chest> chests, boolean withMoves) {
        int known = chests == null ? 0 : chests.size();
        String text = "she knows " + known + " chest" + (known == 1 ? "" : "s") + ", has looked into "
                + TidyPolicy.lookedInto(chests);
        if (withMoves) {
            int left = TidyPolicy.remainingMoves(chests, REMAINING_CAP);
            text += ", about " + left + (left >= REMAINING_CAP ? "+" : "") + " move" + (left == 1 ? "" : "s")
                    + " to go";
        }
        return text;
    }

    private void noteWhy(NannyData data, TidyPolicy.Why why, java.util.function.Supplier<String> detail) {
        if (data == null || why == null) return;
        if (!data.isTidyChests() && why != TidyPolicy.Why.SWITCHED_OFF) why = TidyPolicy.Why.SWITCHED_OFF;
        if (why == lastWhy.put(data.getNannyUUID(), why)) return;
        if (plugin == null) return;
        String extra = "";
        if (detail != null) {
            try {
                extra = " (" + detail.get() + ")";
            } catch (RuntimeException e) {
                extra = "";
            }
        }
        plugin.getLogger().info("[House] " + data.getName()
                + (why.isBlocked() && why != TidyPolicy.Why.ALL_TIDY ? " not tidying: " : " ")
                + why.text() + extra);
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

    /** Per Nanny: chests that took nothing on her last visit ("x,y,z" -> skip until), so she tries another. */
    private final Map<java.util.UUID, Map<String, Long>> noRoomUntil = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Tidies the inside of one chest: split stacks of the same thing are merged, and everything is
     * laid out in order, one group of things after another (diaper supplies, plugin items, food, farm
     * things, mob drops, wood, stone, ores, redstone, tools and gear, decoration, the rest) and the same
     * item side by side. Left alone while a player has it open.
     */
    static void tidyInside(Inventory inv) {
        try {
            if (inv == null || !inv.getViewers().isEmpty()) return;
            List<ItemStack> stacks = new ArrayList<>();
            for (ItemStack stack : inv.getContents()) {
                if (stack == null || stack.getType() == Material.AIR) continue;
                ItemStack rest = stack.clone();
                for (ItemStack have : stacks) {
                    if (rest.getAmount() <= 0) break;
                    if (!have.isSimilar(rest) || have.getAmount() >= have.getMaxStackSize()) continue;
                    int add = Math.min(rest.getAmount(), have.getMaxStackSize() - have.getAmount());
                    have.setAmount(have.getAmount() + add);
                    rest.setAmount(rest.getAmount() - add);
                }
                if (rest.getAmount() > 0) stacks.add(rest);
            }
            if (stacks.size() > inv.getSize()) return;   // cannot happen, but never lose an item
            stacks.sort(java.util.Comparator
                    .comparingInt((ItemStack st) -> TidyPolicy.groupOf(HomeScanner.itemKey(st)).ordinal())
                    .thenComparing(st -> String.valueOf(HomeScanner.itemKey(st)))
                    .thenComparing(st -> -st.getAmount()));
            ItemStack[] laid = new ItemStack[inv.getSize()];
            for (int i = 0; i < stacks.size(); i++) laid[i] = stacks.get(i);
            inv.setContents(laid);
        } catch (RuntimeException e) {
            // a chest left as it was is better than an error
        }
    }

    /** The first thing in her bag she would put away; null when she has none. */
    private static ItemStack firstToPutAway(NannyData data) {
        for (ItemStack stack : data.getWorkBag()) {
            if (stack != null && stack.getType() != Material.AIR && !isKeptTool(stack)) return stack;
        }
        return null;
    }

    /**
     * Every chest she may use, as the tidy policy sees it: how far away it is from
     * her, how many empty slots it has and what she remembers in it.
     */
    private List<TidyPolicy.Chest> chests(HouseWork hw, HomeMap map, NannyData data, Location from) {
        List<TidyPolicy.Chest> out = new ArrayList<>();
        if (hw == null || map == null || from == null) return out;
        Map<String, Long> skip = noRoomUntil.get(data.getNannyUUID());
        long nowMs = System.currentTimeMillis();
        java.util.function.Predicate<HomeMap.Pos> allowed = hw.allowedChests(data);
        for (HomeMap.Pos pos : map.positions(HomeMap.Kind.STORAGE)) {
            if (allowed != null && !allowed.test(pos)) continue;
            if (skip != null) {
                Long until = skip.get(pos.x + "," + pos.y + "," + pos.z);
                if (until != null && nowMs < until) continue;   // it took nothing a moment ago
            }
            Map<String, Integer> contents = map.contentsAt(pos.x, pos.y, pos.z);
            // When she has not looked inside yet there is no "@free" entry: assume room.
            int free = contents == null || contents.isEmpty() ? 1
                    : contents.getOrDefault(HomeScanner.FREE_KEY, 0);
            out.add(new TidyPolicy.Chest(pos.x, pos.y, pos.z,
                    pos.distanceSquared(from.getX(), from.getY(), from.getZ()), free, contents));
        }
        // A double chest is two blocks but one chest.
        return TidyPolicy.mergeDoubleChests(out);
    }

    /** The slot of {@code stack} in the bag, or -1 when it is not there. */
    private static int bagSlot(ItemStack[] bag, ItemStack stack) {
        if (bag == null || stack == null) return -1;
        for (int i = 0; i < bag.length; i++) {
            if (bag[i] == stack) return i;
        }
        return -1;
    }

    /** The index of the chest at this block in the list, or -1 when it is not in it. */
    private static int indexOfChest(List<TidyPolicy.Chest> chests, int x, int y, int z) {
        for (int i = 0; i < chests.size(); i++) {
            TidyPolicy.Chest c = chests.get(i);
            if (c != null && c.x() == x && c.y() == y && c.z() == z) return i;
        }
        return -1;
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
            if (block != null && p.hasPos() && changesChest(p.action())
                    && block.getState() instanceof InventoryHolder watched
                    && watched.getInventory() != null && !watched.getInventory().getViewers().isEmpty()) {
                // A player has it open: leave it alone, and try another chest for a minute.
                noRoomUntil.computeIfAbsent(id, k -> new java.util.concurrent.ConcurrentHashMap<>())
                        .put(p.x() + "," + p.y() + "," + p.z(), now + 60_000L);
                if ("TIDY_TAKE".equals(p.action()) || "PUT_AWAY".equals(p.action())) {
                    tidyKey.remove(id);
                    tidyDest.remove(id);
                }
                restUntilMs.put(id, now + REST_MS);
                pending.remove(id);
                return Result.DONE;
            }
            int moved = 0;
            switch (p.action()) {
                case "LOOK" -> {
                    if (block != null && data.isTidyChests()
                            && block.getState() instanceof InventoryHolder looked) {
                        tidyInside(looked.getInventory());
                    }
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
                case "TIDY_TAKE" -> {
                    if (block == null || !(block.getState() instanceof InventoryHolder holder)) {
                        tidyKey.remove(id);
                        tidyDest.remove(id);
                    } else {
                        Inventory inv = holder.getInventory();
                        if (inv.getViewers().isEmpty()) {
                            for (int i = 0; i < inv.getSize(); i++) {
                                ItemStack stack = inv.getItem(i);
                                if (stack == null || stack.getType() == Material.AIR) continue;
                                if (!p.item().equals(HomeScanner.itemKey(stack))) continue;
                                if (hw.bagFreeItems(data) <= 0) break;
                                int put = hw.addToBag(data, stack);
                                if (put >= stack.getAmount()) {
                                    inv.setItem(i, null);
                                } else if (put > 0) {
                                    stack.setAmount(stack.getAmount() - put);
                                    inv.setItem(i, stack);
                                }
                                moved += put;
                            }
                        }
                        data.markDirty();
                        scanner.remember(data, block, now);
                    }
                    if (moved == 0) {
                        tidyKey.remove(id);
                        tidyDest.remove(id);
                    }
                }
                case "PUT_AWAY" -> {
                    if (block == null || !(block.getState() instanceof InventoryHolder holder)) {
                        if (map != null) map.remove(p.x(), p.y(), p.z());
                        pending.remove(id);
                        return Result.FAIL_GIVEUP;
                    }
                    ItemStack[] bag = data.getWorkBag();
                    Inventory inv = holder.getInventory();
                    // Only the things that belong HERE go in; the rest waits for a
                    // chest that does suit them.
                    List<TidyPolicy.Chest> chests = chests(hw, map, data, nannyLoc);
                    int here = indexOfChest(chests, p.x(), p.y(), p.z());
                    boolean putSomething = false;
                    for (int i = 0; i < bag.length; i++) {
                        ItemStack stack = bag[i];
                        if (stack == null || stack.getType() == Material.AIR) continue;
                        if (isKeptTool(stack)) continue; // her pickaxe and torches stay with her
                        int best = TidyPolicy.choose(HomeScanner.itemKey(stack), chests);
                        String key = tidyKey.get(id);
                        int[] d = tidyDest.get(id);
                        boolean isTidy = key != null && d != null
                                && key.equals(HomeScanner.itemKey(stack))
                                && d[0] == p.x() && d[1] == p.y() && d[2] == p.z();
                        if (!isTidy && best >= 0 && best != here) continue; // belongs in another chest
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
                        putSomething = true;
                    }
                    if (!putSomething && hasThingsToPutAway(data)) {
                        // Nothing fitted: put the first thing away anyway so she is
                        // not going round in circles.
                        ItemStack first = firstToPutAway(data);
                        if (first != null) {
                            int before = first.getAmount();
                            Map<Integer, ItemStack> left = inv.addItem(first.clone());
                            int back = 0;
                            ItemStack rest = null;
                            for (ItemStack l : left.values()) {
                                back += l.getAmount();
                                rest = l;
                            }
                            int slot = bagSlot(bag, first);
                            if (slot >= 0) bag[slot] = back > 0 ? rest : null;
                            moved += before - back;
                        }
                    }
                    if (data.isTidyChests()) tidyInside(inv);
                    data.markDirty();
                    scanner.remember(data, block, now);
                    String key = tidyKey.get(id);
                    if (key != null) {
                        boolean stillHeld = false;
                        for (ItemStack stack : data.getWorkBag()) {
                            if (stack != null && stack.getType() != Material.AIR
                                    && key.equals(HomeScanner.itemKey(stack))) {
                                stillHeld = true;
                                break;
                            }
                        }
                        if (!stillHeld) {
                            tidyKey.remove(id);
                            tidyDest.remove(id);
                        }
                    }
                    if (moved == 0) {
                        // The chest she was tidying into took nothing: stop insisting on it.
                        tidyKey.remove(id);
                        tidyDest.remove(id);
                        noRoomUntil.computeIfAbsent(id, k -> new java.util.concurrent.ConcurrentHashMap<>())
                                .put(p.x() + "," + p.y() + "," + p.z(), now + 120_000L);
                    }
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

    /** True for the steps that take things out of, or put things into, a chest. */
    private static boolean changesChest(String action) {
        return "FETCH_INPUT".equals(action) || "FETCH_FUEL".equals(action) || "TIDY_TAKE".equals(action)
                || "PUT_AWAY".equals(action) || "DELIVER".equals(action);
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
