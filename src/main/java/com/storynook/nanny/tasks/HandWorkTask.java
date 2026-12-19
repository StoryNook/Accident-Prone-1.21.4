package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.Protection;
import com.storynook.nanny.farm.HandWork;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import com.storynook.nanny.house.HouseWork;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Background task: working the farm BY HAND at home, the way a player would.
 * She picks ripe crops (wheat, carrots, potatoes, beetroots, nether wart, sweet berries, cocoa)
 * and replants them, breaks melons and pumpkins that grow beside an attached stem, cuts sugar
 * cane, bamboo and cactus above the bottom piece, and takes honey from a full hive with an
 * empty bottle. Kelp is left out on purpose (see {@link HandWork#KELP_SKIPPED}). What she gathers
 * goes into her work bag; existing code puts the bag away in a chest later.
 *
 * <p>Same shape as {@link MakeDiapersTask}: {@link #evaluate} chooses the
 * nearest target and remembers the rest timer per Nanny; the arbiter walks her
 * there; {@link #act} runs once she stands within range and does the work.
 */
public final class HandWorkTask implements NannyTask {

    /** How long she waits after something went wrong. */
    private static final long ERROR_REST_MS = 30_000L;
    /** Target kind: a ripe crop standing on farmland. */
    private static final int KIND_CROP = 0;
    /** Target kind: a hive full of honey. */
    private static final int KIND_HIVE = 1;
    /** Target kind: a sheep with its wool on. */
    private static final int KIND_SHEEP = 2;
    /** Target kind: the bottom piece of a grown sugar cane, bamboo or cactus. */
    private static final int KIND_CANE = 3;
    /** Target kind: a ripe nether wart, sweet berry bush or cocoa pod (found by its own block). */
    private static final int KIND_PLANT = 4;
    /** How far from her home point she looks for sheep (never beyond her home area). */
    private static final double SHEEP_RANGE = 48.0;
    /** Wool from one sheep. */
    private static final int WOOL_PER_SHEEP = 2;

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    /** After this she does not look for work again (nothing ripe at home). */
    private final ConcurrentHashMap<UUID, Long> restUntilMs = new ConcurrentHashMap<>();
    /** The target chosen in {@link #evaluate}: {x, y, z, kind}. */
    private final ConcurrentHashMap<UUID, int[]> targets = new ConcurrentHashMap<>();
    /** The sheep chosen in {@link #evaluate}, when the target is one. */
    private final ConcurrentHashMap<UUID, UUID> sheepTargets = new ConcurrentHashMap<>();

    public HandWorkTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "hand_work";
    }

    @Override
    public double actionRangeBlocks() {
        return HandWork.REACH;
    }

    /** Despawn: drop what is remembered about her. */
    public void forget(UUID nannyId) {
        if (nannyId == null) return;
        restUntilMs.remove(nannyId);
        targets.remove(nannyId);
        sheepTargets.remove(nannyId);
    }

    // ------------------------------------------------------------------
    // evaluate
    // ------------------------------------------------------------------

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null || data == null || little == null) return null;
        if (!data.isHandWork()) return null;
        if (data.isAwayFollowing()) return null;
        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        World world = nannyLoc.getWorld();
        if (data.getHomeWorld() == null || !world.getName().equals(data.getHomeWorld())) return null;
        if (engine.getManager() == null) return null;
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (scanner == null) return null;
        HomeMap map = scanner.mapFor(data.getNannyUUID());
        if (map == null || !map.isScanned()) return null;
        UUID id = data.getNannyUUID();
        Long rest = restUntilMs.get(id);
        if (rest != null && System.currentTimeMillis() < rest) return null;
        HouseWork houseWork = engine.getManager().getHouseWork();
        if (houseWork == null || houseWork.bagFreeItems(data) <= 0) return null;

        double px = nannyLoc.getX();
        double py = nannyLoc.getY();
        double pz = nannyLoc.getZ();
        int[] best = null;
        double bestDist = Double.MAX_VALUE;
        // In a big home she works near her little, so she is easy to find; otherwise near her home point.
        Location littleAt = little.getLocation();
        double[] anchor = littleAt != null && littleAt.getWorld() == world
                && scanner.inHome(data, world.getName(), littleAt.getBlockX(), (int) Math.floor(data.getHomeY()), littleAt.getBlockZ())
                ? new double[] {littleAt.getX(), littleAt.getZ()}
                : new double[] {data.getHomeX(), data.getHomeZ()};

        // a. Ripe crops standing on farmland.
        for (HomeMap.Pos p : map.positions(HomeMap.Kind.FARMLAND)) {
            if (!world.isChunkLoaded(p.x >> 4, p.z >> 4)) continue;
            if (tooFar(anchor, p.x, p.z)) continue;
            if (givenUp(id, p.x, p.y, p.z)) continue;
            Block soil = world.getBlockAt(p.x, p.y, p.z);
            if (soil.getType() != Material.FARMLAND) {
                map.remove(p.x, p.y, p.z);
                continue;
            }
            Block crop = world.getBlockAt(p.x, p.y + 1, p.z);
            if (!isRipeCrop(crop) && fruitBeside(crop) == null) continue;
            double d = centreDistanceSquared(px, py, pz, p.x, p.y + 1, p.z);
            if (d < bestDist) {
                bestDist = d;
                best = new int[]{p.x, p.y + 1, p.z, KIND_CROP};
            }
        }

        // b. Hives full of honey — only when she has an empty bottle to take it with.
        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv != null && inv.countAvailable(data, NannyInventoryManager::isEmptyGlassBottle) > 0) {
            for (HomeMap.Pos p : map.positions(HomeMap.Kind.HIVE)) {
                if (!world.isChunkLoaded(p.x >> 4, p.z >> 4)) continue;
            if (tooFar(anchor, p.x, p.z)) continue;
            if (givenUp(id, p.x, p.y, p.z)) continue;
                Block hive = world.getBlockAt(p.x, p.y, p.z);
                Material type = hive.getType();
                if (type != Material.BEEHIVE && type != Material.BEE_NEST) {
                    map.remove(p.x, p.y, p.z);
                    continue;
                }
                if (!isFullHive(hive)) continue;
                double d = centreDistanceSquared(px, py, pz, p.x, p.y, p.z);
                if (d < bestDist) {
                    bestDist = d;
                    best = new int[]{p.x, p.y, p.z, KIND_HIVE};
                }
            }
        }

        // d. Grown sugar cane, bamboo and cactus (only the bottom piece of a grown stalk is a target).
        for (HomeMap.Kind kind : new HomeMap.Kind[] {HomeMap.Kind.CANE, HomeMap.Kind.BAMBOO, HomeMap.Kind.CACTUS}) {
            Material stalk = kind == HomeMap.Kind.CANE ? Material.SUGAR_CANE
                    : kind == HomeMap.Kind.BAMBOO ? Material.BAMBOO : Material.CACTUS;
            for (HomeMap.Pos p : map.positions(kind)) {
                if (!world.isChunkLoaded(p.x >> 4, p.z >> 4)) continue;
                if (tooFar(anchor, p.x, p.z)) continue;
                if (givenUp(id, p.x, p.y, p.z)) continue;
                if (world.getBlockAt(p.x, p.y, p.z).getType() != stalk) {
                    map.remove(p.x, p.y, p.z);
                    continue;
                }
                int height = caneHeight(world, p.x, p.y, p.z);
                if (height == 0 && kind != HomeMap.Kind.CANE) {
                    map.remove(p.x, p.y, p.z);   // a middle piece, not the bottom one
                    continue;
                }
                if (HandWork.columnTaken(height) <= 0) continue;
                double d = centreDistanceSquared(px, py, pz, p.x, p.y, p.z);
                if (d < bestDist) {
                    bestDist = d;
                    best = new int[]{p.x, p.y, p.z, KIND_CANE};
                }
            }
        }
        // e. Nether wart, sweet berry bushes and cocoa pods: found by their own block, not by farmland.
        for (HomeMap.Kind kind : new HomeMap.Kind[] {HomeMap.Kind.WART, HomeMap.Kind.BERRY, HomeMap.Kind.COCOA}) {
            for (HomeMap.Pos p : map.positions(kind)) {
                if (!world.isChunkLoaded(p.x >> 4, p.z >> 4)) continue;
                if (tooFar(anchor, p.x, p.z)) continue;
                if (givenUp(id, p.x, p.y, p.z)) continue;
                Block plant = world.getBlockAt(p.x, p.y, p.z);
                if (HomeMap.kindOf(plant.getType().name()) != kind) {
                    map.remove(p.x, p.y, p.z);
                    continue;
                }
                if (!isRipeCrop(plant)) continue;
                double d = centreDistanceSquared(px, py, pz, p.x, p.y, p.z);
                if (d < bestDist) {
                    bestDist = d;
                    best = new int[]{p.x, p.y, p.z, KIND_PLANT};
                }
            }
        }
        // c. Sheep with their wool on, in her home area: only when she has shears.
        UUID bestSheep = null;
        if (inv != null && inv.countAvailable(data, HandWorkTask::isShears) > 0) {
            Location home = new Location(world, data.getHomeX(), data.getHomeY(), data.getHomeZ());
            double range = Math.min(SHEEP_RANGE, data.getHomeReach());
            if (world.isChunkLoaded(home.getBlockX() >> 4, home.getBlockZ() >> 4)) {
                for (org.bukkit.entity.Entity e : world.getNearbyEntities(home, range, 8, range)) {
                    if (!(e instanceof org.bukkit.entity.Sheep sheep)) continue;
                    if (!woolly(sheep)) continue;
                    Location at = sheep.getLocation();
                    if (!scanner.inHome(data, world.getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ())) continue;
                    if (tooFar(anchor, at.getBlockX(), at.getBlockZ())) continue;
                    if (givenUp(id, sheep.getEntityId(), 0, 0)) continue;
                    double d = at.distanceSquared(nannyLoc);
                    if (d < bestDist) {
                        bestDist = d;
                        best = new int[]{at.getBlockX(), at.getBlockY(), at.getBlockZ(), KIND_SHEEP};
                        bestSheep = sheep.getUniqueId();
                    }
                }
            }
        }
        if (bestSheep != null && best != null && best[3] == KIND_SHEEP) sheepTargets.put(id, bestSheep);
        else sheepTargets.remove(id);
        if (best == null) {
            // Nothing to do at home: leave her alone for a while.
            restUntilMs.put(id, System.currentTimeMillis() + HandWork.LOOK_AGAIN_MS);
            targets.remove(id);
            return null;
        }
        // The same target for too long without getting to work on it: she cannot reach it. Leave it
        // for a few minutes and look for something else.
        String key = best[3] == KIND_SHEEP && bestSheep != null
                ? org.bukkit.Bukkit.getEntity(bestSheep) == null ? "none" : spot(org.bukkit.Bukkit.getEntity(bestSheep).getEntityId(), 0, 0)
                : spot(best[0], best[3] == KIND_CROP ? best[1] - 1 : best[1], best[2]);
        long nowMs = System.currentTimeMillis();
        if (!key.equals(tryingKey.get(id))) {
            tryingKey.put(id, key);
            tryingSince.put(id, nowMs);
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_hand_target", little.getName(),
                        "what", best[3] == KIND_CROP ? "crop" : best[3] == KIND_PLANT ? "plant"
                                : best[3] == KIND_HIVE ? "hive" : best[3] == KIND_CANE ? "cane" : "sheep",
                        "at", best[0] + "," + best[1] + "," + best[2],
                        "from", nannyLoc.getBlockX() + "," + nannyLoc.getBlockY() + "," + nannyLoc.getBlockZ());
            }
        } else if (nowMs - tryingSince.getOrDefault(id, nowMs) > REACH_PATIENCE_MS) {
            gaveUp.computeIfAbsent(id, k -> new ConcurrentHashMap<>()).put(key, nowMs + GIVE_UP_MS);
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_hand_giveup", little.getName(), "target", key,
                        "from", nannyLoc.getBlockX() + "," + nannyLoc.getBlockY() + "," + nannyLoc.getBlockZ());
            }
            tryingKey.remove(id);
            targets.remove(id);
            sheepTargets.remove(id);
            return null;
        }
        targets.put(id, best);
        return new Candidate(30, little,
                new Location(world, best[0] + 0.5, best[1], best[2] + 0.5), id());
    }

    /** Squared distance from the point to the centre of the block. */
    private static double centreDistanceSquared(double px, double py, double pz,
                                                int x, int y, int z) {
        double dx = (x + 0.5) - px;
        double dy = (y + 0.5) - py;
        double dz = (z + 0.5) - pz;
        return dx * dx + dy * dy + dz * dz;
    }

    /** True when the block is a ripe crop of one she farms by hand. */
    private static boolean isRipeCrop(Block block) {
        if (block == null) return false;
        String name = block.getType().name();
        if (!HandWork.isCrop(name)) return false;
        org.bukkit.block.data.BlockData bd = block.getBlockData();
        if (!(bd instanceof Ageable ageable)) return false;
        return HandWork.ripe(ageable.getAge(), ageable.getMaximumAge());
    }

    /**
     * The fruit block (melon or pumpkin) that this block's attached stem points at, or null when the
     * block is not an attached stem or the block it points at is not exactly that fruit. A pumpkin or
     * melon with no stem pointing at it, a carved pumpkin and a jack o'lantern are never found this way.
     */
    private static Block fruitBeside(Block stem) {
        if (stem == null) return null;
        String name = stem.getType().name();
        if (HandWork.fruitOfAttachedStem(name) == null) return null;
        if (!(stem.getBlockData() instanceof org.bukkit.block.data.Directional facing)) return null;
        Block fruit = stem.getRelative(facing.getFacing());
        return HandWork.isStemFruit(name, fruit.getType().name()) ? fruit : null;
    }

    /**
     * Height of the stalk (sugar cane, bamboo or cactus) whose BOTTOM piece is here; 0 when this is
     * not such a stalk or not its bottom piece.
     */
    private static int caneHeight(World world, int x, int y, int z) {
        Material type = world.getBlockAt(x, y, z).getType();
        if (!HandWork.isColumn(type.name())) return 0;
        if (world.getBlockAt(x, y - 1, z).getType() == type) return 0;
        int h = 1;
        while (h < HandWork.COLUMN_SCAN_CAP && world.getBlockAt(x, y + h, z).getType() == type) h++;
        return h;
    }

    /** Cut the grown stalks (cane, bamboo or cactus, the kind she walked to) in the 5 x 5 square, leaving each bottom piece. */
    private boolean cutCane(NannyEntity nanny, NannyData data, Player little, World world, int[] target) {
        HouseWork houseWork = engine.getManager() == null ? null : engine.getManager().getHouseWork();
        if (houseWork == null) return false;
        int n = 0;
        Material stalk = world.getBlockAt(target[0], target[1], target[2]).getType();
        Material item = HandWork.isColumn(stalk.name()) ? Material.valueOf(HandWork.columnProduce(stalk.name())) : null;
        if (item == null) return false;
        for (int dx = -2; dx <= 2 && n < HandWork.CROPS_PER_VISIT; dx++) {
            for (int dz = -2; dz <= 2 && n < HandWork.CROPS_PER_VISIT; dz++) {
                if (houseWork.bagFreeItems(data) <= 0) return n > 0;
                int x = target[0] + dx, y = target[1], z = target[2] + dz;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                if (world.getBlockAt(x, y, z).getType() != stalk) continue;
                int height = caneHeight(world, x, y, z);
                int take = HandWork.columnTaken(height);
                if (take <= 0) continue;
                if (!Protection.mayBreak(data, little, world.getBlockAt(x, y + 1, z))) continue;
                for (int up = height - 1; up >= 1; up--) world.getBlockAt(x, y + up, z).setType(Material.AIR);
                houseWork.addToBag(data, new ItemStack(item, take));
                n++;
            }
        }
        nannyFace(nanny, world, target[0], target[1], target[2]);
        if (n > 0 && TestEvents.isEnabled()) {
            TestEvents.event("nanny_hand_work", little.getName(), "what", "cane", "count", String.valueOf(n),
                    "item", item.name());
        }
        return n > 0;
    }

    /** How far from her little (or her home point) she goes for hand work. */
    private static final double WORK_RANGE = 64.0;

    private static boolean tooFar(double[] anchor, int x, int z) {
        double dx = x + 0.5 - anchor[0], dz = z + 0.5 - anchor[1];
        return dx * dx + dz * dz > WORK_RANGE * WORK_RANGE;
    }

    /** How long she keeps heading for one target before deciding she cannot reach it. */
    private static final long REACH_PATIENCE_MS = 20_000L;
    /** How long a target she could not reach is left alone. */
    private static final long GIVE_UP_MS = 180_000L;

    private final ConcurrentHashMap<UUID, String> tryingKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> tryingSince = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<String, Long>> gaveUp = new ConcurrentHashMap<>();

    private static String spot(int x, int y, int z) { return x + "," + y + "," + z; }

    private boolean givenUp(UUID id, int x, int y, int z) {
        ConcurrentHashMap<String, Long> m = gaveUp.get(id);
        if (m == null) return false;
        Long until = m.get(spot(x, y, z));
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) { m.remove(spot(x, y, z)); return false; }
        return true;
    }

    private static boolean isShears(ItemStack item) {
        return item != null && item.getType() == Material.SHEARS;
    }

    /** A grown sheep that has not been shorn. */
    private static boolean woolly(org.bukkit.entity.Sheep sheep) {
        return sheep != null && sheep.isValid() && sheep.isAdult() && !sheep.isSheared();
    }

    /** Shear the chosen sheep when she is beside it. True when wool was taken. */
    private boolean shear(NannyEntity nanny, NannyData data, Player little, UUID id) {
        UUID sheepId = sheepTargets.remove(id);
        if (sheepId == null) return false;
        if (!(org.bukkit.Bukkit.getEntity(sheepId) instanceof org.bukkit.entity.Sheep sheep) || !woolly(sheep)) return false;
        Location at = sheep.getLocation();
        Location here = nanny.getLocation();
        if (here == null || here.getWorld() != at.getWorld() || here.distanceSquared(at) > 16.0) return false;
        HouseWork houseWork = engine.getManager() == null ? null : engine.getManager().getHouseWork();
        if (houseWork == null || houseWork.bagFreeItems(data) <= 0) return false;
        if (!Protection.mayUse(data, little, at.getBlock())) return false;
        org.bukkit.DyeColor colour = sheep.getColor() == null ? org.bukkit.DyeColor.WHITE : sheep.getColor();
        Material wool = Material.matchMaterial(colour.name() + "_WOOL");
        if (wool == null) wool = Material.WHITE_WOOL;
        sheep.setSheared(true);
        houseWork.addToBag(data, new ItemStack(wool, WOOL_PER_SHEEP));
        at.getWorld().playSound(at, org.bukkit.Sound.ENTITY_SHEEP_SHEAR, 1.0f, 1.0f);
        nanny.faceLocation(at);
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_hand_work", little.getName(), "what", "wool", "count", String.valueOf(WOOL_PER_SHEEP));
        }
        return true;
    }

    /** True when the block is a hive with all its honey in. */
    private static boolean isFullHive(Block block) {
        if (block == null) return false;
        org.bukkit.block.data.BlockData bd = block.getBlockData();
        if (!(bd instanceof org.bukkit.block.data.type.Beehive hive)) return false;
        return hive.getHoneyLevel() >= hive.getMaximumHoneyLevel();
    }

    // ------------------------------------------------------------------
    // act
    // ------------------------------------------------------------------

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || data == null || little == null) return Result.DONE;
        UUID id = data.getNannyUUID();
        int[] target = targets.get(id);
        if (target == null) return Result.DONE;
        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return Result.DONE;
        World world = nannyLoc.getWorld();
        try {
            boolean did;
            if (target[3] == KIND_SHEEP) {
                did = shear(nanny, data, little, id);
            } else if (target[3] == KIND_CANE) {
                did = cutCane(nanny, data, little, world, target);
            } else if (target[3] == KIND_HIVE) {
                did = takeHoney(nanny, data, little, world, target);
            } else {
                did = harvestCrops(nanny, data, little, world, target, target[3] == KIND_PLANT);
            }
            // Nothing could be done there (not allowed, or it changed): do not come straight back.
            if (!did) restUntilMs.put(id, System.currentTimeMillis() + HandWork.LOOK_AGAIN_MS);
            tryingKey.remove(id);   // she got there: the next target starts its own count
        } catch (RuntimeException e) {
            if (plugin != null) {
                plugin.getLogger().warning("[HandWork] work failed: " + e);
            }
            restUntilMs.put(id, System.currentTimeMillis() + ERROR_REST_MS);
            targets.remove(id);
            return Result.DONE;
        }
        // The next evaluate looks for the next target at once.
        targets.remove(id);
        return Result.DONE;
    }

    /**
     * Pick every ripe crop in the 5 x 5 square around the target, replanting each one. On farmland
     * ({@code otherPlants} false) that also takes melons and pumpkins that grow beside an attached
     * stem; for wart, berries and cocoa ({@code otherPlants} true) only those plants are picked.
     */
    private boolean harvestCrops(NannyEntity nanny, NannyData data, Player little, World world, int[] target,
                                 boolean otherPlants) {
        HouseWork houseWork = engine.getManager() == null ? null : engine.getManager().getHouseWork();
        if (houseWork == null) return false;
        int tx = target[0];
        int ty = target[1];
        int tz = target[2];
        int n = 0;
        for (int dx = -2; dx <= 2 && n < HandWork.CROPS_PER_VISIT; dx++) {
            for (int dz = -2; dz <= 2 && n < HandWork.CROPS_PER_VISIT; dz++) {
                if (houseWork.bagFreeItems(data) <= 0) return n > 0;
                int x = tx + dx;
                int z = tz + dz;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                Block crop = world.getBlockAt(x, ty, z);
                String name = crop.getType().name();
                if (!otherPlants) {
                    // A melon or pumpkin beside an attached stem: break the fruit, never the stem.
                    Block fruit = fruitBeside(crop);
                    if (fruit != null) {
                        if (!world.isChunkLoaded(fruit.getX() >> 4, fruit.getZ() >> 4)) continue;
                        if (!Protection.mayBreak(data, little, fruit)) continue;
                        String fruitName = fruit.getType().name();
                        houseWork.addToBag(data, new ItemStack(Material.valueOf(HandWork.fruitItem(fruitName)),
                                HandWork.fruitAmount(fruitName)));
                        fruit.setType(Material.AIR, true);   // the stem then goes back to a plain stem and grows another
                        n++;
                        continue;
                    }
                }
                if (!isRipeCrop(crop)) continue;
                if (otherPlants != HandWork.isOtherPlant(name)) continue;
                if (!otherPlants && crop.getRelative(org.bukkit.block.BlockFace.DOWN).getType() != Material.FARMLAND) continue;
                // A berry bush is picked by right-clicking it; everything else is broken.
                boolean allowed = HandWork.pickedByUse(name)
                        ? Protection.mayUse(data, little, crop)
                        : Protection.mayBreak(data, little, crop);
                if (!allowed) continue;
                houseWork.addToBag(data,
                        new ItemStack(Material.valueOf(HandWork.produce(name)), HandWork.amount(name)));
                // Replant: the plant block stays (a cocoa pod keeps its log face), and goes back to its start age.
                Ageable ageable = (Ageable) crop.getBlockData();
                ageable.setAge(HandWork.replantAge(name));
                crop.setBlockData(ageable);
                n++;
            }
        }
        nannyFace(nanny, world, tx, ty, tz);
        if (n > 0 && TestEvents.isEnabled()) {
            TestEvents.event("nanny_hand_work", little.getName(), "what", "crop",
                    "count", String.valueOf(n));
        }
        return n > 0;
    }

    /** Take the honey out of one full hive with an empty bottle. */
    private boolean takeHoney(NannyEntity nanny, NannyData data, Player little, World world, int[] target) {
        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv == null) return false;
        int x = target[0];
        int y = target[1];
        int z = target[2];
        if (world.isChunkLoaded(x >> 4, z >> 4)) {
            Block hive = world.getBlockAt(x, y, z);
            if (isFullHive(hive) && Protection.mayUse(data, little, hive)) {
                ItemStack bottle = inv.takeOne(data, NannyInventoryManager::isEmptyGlassBottle);
                if (bottle != null) {
                    org.bukkit.block.data.type.Beehive bee =
                            (org.bukkit.block.data.type.Beehive) hive.getBlockData();
                    bee.setHoneyLevel(0);
                    hive.setBlockData(bee);
                    HouseWork houseWork = engine.getManager() == null ? null : engine.getManager().getHouseWork();
                    int put = houseWork == null ? 0 : houseWork.addToBag(data, new ItemStack(Material.HONEY_BOTTLE, 1));
                    if (put == 0) {
                        inv.storeOrDrop(data, new ItemStack(Material.HONEY_BOTTLE, 1), nanny.getLocation());
                    }
                    nanny.faceLocation(hive.getLocation().add(0.5, 0, 0.5));
                    if (TestEvents.isEnabled()) {
                        TestEvents.event("nanny_hand_work", little.getName(), "what", "honey",
                                "count", "1");
                    }
                    return true;
                }
            }
        }
        return false;
    }

    /** Turn to face the centre of the block she just worked. */
    private void nannyFace(NannyEntity nanny, World world, int x, int y, int z) {
        if (nanny == null) return;
        nanny.faceLocation(new Location(world, x + 0.5, y, z + 0.5));
    }
}
