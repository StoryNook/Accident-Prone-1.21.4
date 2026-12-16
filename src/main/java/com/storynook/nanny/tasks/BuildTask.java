package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.build.Blueprint;
import com.storynook.nanny.build.BuildPlan;
import com.storynook.nanny.build.BuildPolicy;
import com.storynook.nanny.build.BuildService;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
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
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Background task: building. She works through the plan she is building one
 * block at a time: walks to a chest for what she still needs (or to look into
 * a chest she has never seen), then to the spot the plan names next and places
 * the block there. Priority 26, above the furnace work and below the care
 * tasks.
 *
 * <p>Same shape as {@link HouseWorkTask}: {@link #evaluate} chooses a block
 * position and remembers the step per Nanny; the arbiter walks her there;
 * {@link #act} runs once she stands within range and does exactly one step.
 */
public final class BuildTask implements NannyTask {

    private static final long REST_MS = 10_000L;
    /** After a problem she cannot get past she waits before trying again. */
    private static final long PROBLEM_REST_MS = 30_000L;

    private final Plugin plugin;
    private final NannyCareEngine engine;

    /** The step she chose, per Nanny, remembered for {@link #act}. */
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    /** After a step that moved nothing (or a problem) she waits before the next one. */
    private final Map<UUID, Long> restUntilMs = new ConcurrentHashMap<>();

    /** One chosen step: {@code PLACE}, {@code FETCH} or {@code LOOK}. */
    private record Pending(String action, int x, int y, int z, String item, int count) {}

    public BuildTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "build";
    }

    @Override
    public double actionRangeBlocks() {
        return 4.0;
    }

    // ------------------------------------------------------------------
    // evaluate
    // ------------------------------------------------------------------

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (!BuildService.ENABLED) return null; // held back for a later release
        if (nanny == null || engine == null || data == null || little == null) return null;
        if (engine.getManager() == null) return null;
        BuildService build = engine.getManager().getBuildService();
        HouseWork hw = engine.getManager().getHouseWork();
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (build == null || hw == null || scanner == null) return null;
        if (data.isAwayFollowing()) return null;
        UUID id = data.getNannyUUID();
        if (id == null) return null;
        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        World world = nannyLoc.getWorld();
        if (data.getHomeWorld() == null || !world.getName().equals(data.getHomeWorld())) return null;
        HomeMap map = scanner.mapFor(id);
        if (map == null || !map.isScanned()) return null;
        Long rest = restUntilMs.get(id);
        if (rest != null && System.currentTimeMillis() < rest) return null;

        BuildPlan plan = build.planFor(data);
        if (plan == null) return null;
        Blueprint bp = build.blueprintFor(plan);
        if (bp == null) return null;
        if (plan.isDone(bp.getSteps().size())) {
            build.finish(data, plan, bp);
            int lx = plan.getX() + bp.getSwitchDx();
            int ly = plan.getY() + bp.getSwitchDy();
            int lz = plan.getZ() + bp.getSwitchDz();
            say(data, plan, little, "The " + bp.getName() + " is finished. Its lever is at "
                    + lx + ", " + ly + ", " + lz + ".");
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_build", little.getName(),
                        "action", "done", "plan", bp.getId());
            }
            return null;
        }

        Blueprint.Step step = bp.getSteps().get(plan.getNext());
        if (step == null) return null;
        int x = plan.getX() + step.dx();
        int y = plan.getY() + step.dy();
        int z = plan.getZ() + step.dz();
        Map<String, Integer> bag = hw.bagCounts(data);

        // She carries what the step needs: walk to the spot and place it.
        String item = itemNeeded(step, bag);
        if (item != null) {
            Integer count = bag.get(item);
            if (count != null && count > 0) {
                pending.put(id, new Pending("PLACE", x, y, z, item, 1));
                build.setLastProblem(id, null);
                return new Candidate(26, little, centre(world, x, y, z), this.id());
            }
        }

        // Otherwise she must fetch it: the nearest chest she knows holding it.
        List<String> names = Blueprint.FILLER.equals(step.block())
                ? BuildPolicy.FILLERS
                : List.of(String.valueOf(Blueprint.itemFor(step.block())));
        for (String name : names) {
            if (name == null) continue;
            HomeMap.Pos pos = map.bestSource(name, nannyLoc.getX(), nannyLoc.getY(),
                    nannyLoc.getZ(), hw.allowedChests(data));
            if (pos == null) continue;
            int free = hw.bagFreeItems(data);
            if (free <= 0) {
                return problem(build, data, plan, little,
                        "My bag is full. Take some of it off me and I'll keep building.");
            }
            int need = Blueprint.FILLER.equals(step.block())
                    ? countOf(bp.materialsFrom(plan.getNext()), Blueprint.FILLER)
                    : countOf(bp.materialsFrom(plan.getNext()), name);
            int count = Math.min(need, Math.min(64, free));
            pending.put(id, new Pending("FETCH", pos.x, pos.y, pos.z, name, count));
            return new Candidate(26, little, centre(world, pos.x, pos.y, pos.z), this.id());
        }

        // Nothing known: look into a chest she has never seen.
        HomeMap.Pos unseen = map.nearestUnseenStorage(nannyLoc.getX(), nannyLoc.getY(),
                nannyLoc.getZ(), hw.allowedChests(data));
        if (unseen != null) {
            pending.put(id, new Pending("LOOK", unseen.x, unseen.y, unseen.z, null, 0));
            return new Candidate(26, little, centre(world, unseen.x, unseen.y, unseen.z), this.id());
        }

        // Nothing she can use anywhere: say what is still short.
        return problem(build, data, plan, little, BuildPolicy.shoppingSentence(
                BuildPolicy.missing(bp.materialsFrom(plan.getNext()), build.have(data))));
    }

    /**
     * The item she uses up to place {@code step}: the first building block she
     * carries for a {@link Blueprint#FILLER} step (null when she has none),
     * otherwise what the block itself needs.
     */
    private static String itemNeeded(Blueprint.Step step, Map<String, Integer> bag) {
        if (step == null) return null;
        if (Blueprint.FILLER.equals(step.block())) return BuildPolicy.pickFiller(bag);
        return Blueprint.itemFor(step.block());
    }

    private static int countOf(Map<String, Integer> map, String key) {
        if (map == null || key == null) return 0;
        Integer n = map.get(key);
        return n == null ? 0 : n;
    }

    /**
     * Report a problem she cannot get past (once), rest a little, and do
     * nothing this tick.
     */
    private Candidate problem(BuildService build, NannyData data, BuildPlan plan,
                              Player little, String sentence) {
        UUID id = data.getNannyUUID();
        if (!sentence.equals(build.lastProblem(id))) {
            build.setLastProblem(id, sentence);
            say(data, plan, little, sentence);
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_build", little.getName(),
                        "action", "blocked", "why", sentence);
            }
        }
        restUntilMs.put(id, System.currentTimeMillis() + PROBLEM_REST_MS);
        return null;
    }

    private static Location centre(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getLocation().add(0.5, 0.5, 0.5);
    }

    /** One line from her: to the person who asked when they are online, else to the little. */
    private void say(NannyData data, BuildPlan plan, Player little, String sentence) {
        if (engine.getManager() == null) return;
        NannyChatEngine ce = engine.getManager().getChatEngine();
        if (ce == null) return;
        Player to = null;
        if (plan != null && plan.getRequester() != null) to = Bukkit.getPlayer(plan.getRequester());
        ce.sayPlain(data, to != null ? to : little, sentence);
    }

    // ------------------------------------------------------------------
    // act
    // ------------------------------------------------------------------

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (engine == null || data == null || nanny == null || engine.getManager() == null) {
            return Result.DONE;
        }
        UUID id = data.getNannyUUID();
        Pending p = pending.get(id);
        if (p == null) return Result.DONE;
        BuildService build = engine.getManager().getBuildService();
        HouseWork hw = engine.getManager().getHouseWork();
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (build == null || hw == null || scanner == null) {
            pending.remove(id);
            return Result.DONE;
        }
        try {
            long now = System.currentTimeMillis();
            Location nannyLoc = nanny.getLocation();
            World world = nannyLoc == null ? null : nannyLoc.getWorld();
            if (world == null) return Result.FAIL_RETRY;
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            HomeMap map = scanner.mapFor(id);
            if (("LOOK".equals(p.action()) || "FETCH".equals(p.action()))
                    && !com.storynook.nanny.Protection.mayUse(data, little, block)) {
                // Treated like a chest that is gone: forget it so she does not walk back.
                if (map != null) map.remove(p.x(), p.y(), p.z());
                pending.remove(id);
                if (com.storynook.nanny.Protection.sayRefusedOnce(id)) say(data, null, little, com.storynook.nanny.Protection.SENTENCE);
                return Result.FAIL_GIVEUP;
            }
            switch (p.action()) {
                case "LOOK" -> scanner.remember(data, block, now);
                case "FETCH" -> {
                    if (!(block.getState() instanceof InventoryHolder holder)) {
                        if (map != null) map.remove(p.x(), p.y(), p.z());
                        pending.remove(id);
                        return Result.FAIL_GIVEUP;
                    }
                    int moved = fetch(hw, data, holder.getInventory(),
                            Material.matchMaterial(String.valueOf(p.item())), p.count());
                    scanner.remember(data, block, now);
                    if (moved == 0) restUntilMs.put(id, now + REST_MS);
                }
                case "PLACE" -> {
                    BuildPlan plan = build.planFor(data);
                    if (plan == null) break;
                    Blueprint bp = build.blueprintFor(plan);
                    if (bp == null || plan.getNext() >= bp.getSteps().size()) break;
                    Blueprint.Step step = bp.getSteps().get(plan.getNext());
                    if (step == null) break;
                    if (plan.getX() + step.dx() != p.x() || plan.getY() + step.dy() != p.y()
                            || plan.getZ() + step.dz() != p.z()) {
                        break; // the plan has moved on; the next evaluate will choose again
                    }
                    if (alreadyThere(block, step)) {
                        // Half-built farm resumed: this step is done already.
                        plan.advance();
                        build.save(data, plan);
                        break;
                    }
                    Material type = block.getType();
                    if (!BuildService.replaceable(type)) {
                        String sentence = "Something is in the way at " + p.x() + ", " + p.y()
                                + ", " + p.z() + ". I'll wait.";
                        if (!sentence.equals(build.lastProblem(id))) {
                            build.setLastProblem(id, sentence);
                            say(data, plan, little, sentence);
                        }
                        restUntilMs.put(id, now + PROBLEM_REST_MS);
                        break;
                    }
                    Player builder = null;
                    if (plan.getRequester() != null) builder = Bukkit.getPlayer(plan.getRequester());
                    if (builder == null) builder = little;
                    Material place = placeMaterial(step, p.item());
                    // What she uses up is the ITEM (a water bucket, redstone dust), which is
                    // not always the same thing as the block that ends up in the world.
                    Material itemMat = p.item() == null ? null : Material.matchMaterial(p.item());
                    if (itemMat == null) break;
                    // Asked in the owner's name (the builder if the owner is offline).
                    if (!com.storynook.nanny.Protection.mayPlace(data, builder, block, itemMat)) {
                        say(data, plan, little, "I'm not allowed to build there, so I've stopped.");
                        build.save(data, null);
                        if (TestEvents.isEnabled()) {
                            TestEvents.event("nanny_build", little == null ? data.getName() : little.getName(),
                                    "action", "denied",
                                    "at", p.x() + "," + p.y() + "," + p.z());
                        }
                        break;
                    }
                    // Work out the finished block first (which way it faces, a lever on the
                    // floor), so it goes into the world in one piece. Setting the plain block
                    // and turning it afterwards lets a lever fall off before it is turned.
                    BlockData bd = null;
                    if (!"WATER".equals(step.block())) {
                        bd = place.createBlockData();
                        if (step.facing() != null) {
                            String facing = step.facing().toUpperCase(java.util.Locale.ROOT);
                            if (bd instanceof FaceAttachable fa) {
                                if ("UP".equals(facing)) {
                                    fa.setAttachedFace(FaceAttachable.AttachedFace.FLOOR);
                                } else if ("DOWN".equals(facing)) {
                                    fa.setAttachedFace(FaceAttachable.AttachedFace.CEILING);
                                } else if (bd instanceof Directional dir) {
                                    fa.setAttachedFace(FaceAttachable.AttachedFace.WALL);
                                    dir.setFacing(org.bukkit.block.BlockFace.valueOf(facing));
                                }
                            } else if (bd instanceof Directional dir) {
                                dir.setFacing(org.bukkit.block.BlockFace.valueOf(facing));
                            }
                        }
                    }
                    ItemStack taken = hw.takeFromBag(data, itemMat, 1);
                    if (taken == null) break; // the next evaluate will fetch it
                    if (bd == null) {
                        block.setType(Material.WATER);
                        hw.addToBag(data, new ItemStack(Material.BUCKET));
                    } else {
                        block.setBlockData(bd, true);
                    }
                    int placed = plan.getNext();
                    plan.advance();
                    build.save(data, plan);
                    nanny.faceLocation(centre(world, p.x(), p.y(), p.z()));
                    if (TestEvents.isEnabled()) {
                        TestEvents.event("nanny_build", little == null ? data.getName() : little.getName(),
                                "action", "place",
                                "step", String.valueOf(placed),
                                "block", String.valueOf(step.block()),
                                "at", p.x() + "," + p.y() + "," + p.z());
                    }
                }
                default -> { }
            }
            pending.remove(id);
            return Result.DONE;
        } catch (RuntimeException e) {
            if (plugin != null) {
                plugin.getLogger().warning("[Build] step " + p.action() + " failed: " + e);
            }
            restUntilMs.put(id, System.currentTimeMillis() + REST_MS);
            pending.remove(id);
            return Result.DONE;
        }
    }

    /** True when the block there already is what the step wants. */
    private static boolean alreadyThere(Block block, Blueprint.Step step) {
        Material type = block.getType();
        if (Blueprint.FILLER.equals(step.block())) {
            return BuildPolicy.isFiller(type.name());
        }
        if ("WATER".equals(step.block())) {
            return type == Material.WATER;
        }
        return type.name().equalsIgnoreCase(step.block());
    }

    /** The material she places for the step: the filler she took, or the block itself. */
    private static Material placeMaterial(Blueprint.Step step, String item) {
        if (Blueprint.FILLER.equals(step.block())) {
            Material m = item == null ? null : Material.matchMaterial(item);
            return m == null ? Material.COBBLESTONE : m;
        }
        Material m = Material.matchMaterial(String.valueOf(step.block()));
        return m == null ? Material.COBBLESTONE : m;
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
}