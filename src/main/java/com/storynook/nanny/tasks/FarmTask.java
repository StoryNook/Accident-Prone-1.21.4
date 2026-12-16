package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.farm.FarmBook;
import com.storynook.nanny.farm.FarmPolicy;
import com.storynook.nanny.farm.FarmService;
import com.storynook.nanny.home.NannyHands;
import com.storynook.nanny.house.HouseWork;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Background task: run a farm she knows. She goes to its switch, uses it (a
 * lever goes back after 8 seconds), picks up the produce lying on the ground,
 * and plants again from the seeds she picked up. Priority 28. A run is a small
 * state machine kept per Nanny; any run older than 3 minutes is dropped.
 */
public final class FarmTask implements NannyTask {

    private enum State { GO_SWITCH, WAIT_LEVER, COLLECT, REPLANT }

    private static final long MAX_RUN_MS = 180_000L;
    private static final int MAX_PICKUPS = 40;
    private static final int MAX_PLANT_PER_ACT = 16;
    private static final int MAX_SPOTS = 600;
    private static final double REACH = 3.0;

    /** One run in progress. */
    private static final class Run {
        final FarmBook.Farm farm;
        final String worldName;
        final long startMs;
        State state = State.GO_SWITCH;
        long untilMs;
        boolean leverBefore;
        boolean leverFlipped;
        int picked;
        int pickups;
        int planted;
        boolean pickupStuck;
        List<int[]> spots;

        Run(FarmBook.Farm farm, String worldName, long now) {
            this.farm = farm;
            this.worldName = worldName;
            this.startMs = now;
        }
    }

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;
    private final Map<UUID, Run> runs = new ConcurrentHashMap<>();

    public FarmTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "farm";
    }

    @Override
    public double actionRangeBlocks() {
        return 3.0;
    }

    private FarmService service() {
        return engine == null || engine.getManager() == null ? null : engine.getManager().getFarmService();
    }

    /** Despawn: drop the run and put a lever she left flipped back. */
    public void forget(UUID nannyId) {
        Run r = runs.remove(nannyId);
        if (r != null) restoreLever(r);
    }

    private void restoreLever(Run r) {
        if (!r.leverFlipped) return;
        r.leverFlipped = false;
        try {
            World w = Bukkit.getWorld(r.worldName);
            if (w == null) return;
            NannyHands.flipLever(w.getBlockAt(r.farm.at.x, r.farm.at.y, r.farm.at.z), r.leverBefore);
        } catch (RuntimeException ignored) {
            // Nothing more can be done here.
        }
    }

    private void drop(UUID id, NannyData data, boolean giveUp) {
        Run r = runs.remove(id);
        if (r == null) return;
        restoreLever(r);
        FarmService svc = service();
        if (giveUp && svc != null) svc.abandon(data, r.farm, System.currentTimeMillis());
    }

    // ------------------------------------------------------------------
    // evaluate
    // ------------------------------------------------------------------

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || data == null || little == null) return null;
        FarmService svc = service();
        if (svc == null) return null;
        UUID id = data.getNannyUUID();
        Run r = runs.get(id);
        Location here = nanny.getLocation();
        long now = System.currentTimeMillis();
        boolean homeWorld = here != null && here.getWorld() != null
                && here.getWorld().getName().equals(data.getHomeWorld());
        if (r != null && (data.isAwayFollowing() || !homeWorld || now - r.startMs > MAX_RUN_MS)) {
            drop(id, data, true);
            r = null;
        }
        if (data.isAwayFollowing() || !homeWorld) return null;
        World world = here.getWorld();

        if (r == null) {
            FarmBook.Farm farm = svc.due(data, world, now);
            if (farm == null) return null;
            r = new Run(farm, world.getName(), now);
            runs.put(id, r);
        }

        switch (r.state) {
            case GO_SWITCH:
                return centre(little, world, r.farm.at.x, r.farm.at.y, r.farm.at.z);
            case WAIT_LEVER:
                if (now < r.untilMs) return null;
                return centre(little, world, r.farm.at.x, r.farm.at.y, r.farm.at.z);
            case COLLECT: {
                if (now < r.untilMs || svc.isWatching(r.farm)) return null;
                HouseWork hw = engine.getManager().getHouseWork();
                if (!r.pickupStuck && r.pickups < MAX_PICKUPS && hw != null && hw.bagFreeItems(data) > 0) {
                    Item nearest = nearestItem(world, r.farm, here);
                    if (nearest != null) {
                        return new Candidate(28, little, nearest.getLocation(), id());
                    }
                }
                r.state = State.REPLANT;
                // fall through
            }
            default:
                return replantCandidate(svc, nanny, data, little, r, world, here, now);
        }
    }

    private Candidate centre(Player little, World world, int x, int y, int z) {
        return new Candidate(28, little, new Location(world, x + 0.5, y + 0.5, z + 0.5), id());
    }

    private Item nearestItem(World world, FarmBook.Farm f, Location here) {
        double cx = (f.minX + f.maxX + 1) / 2.0, cy = (f.minY + f.maxY + 1) / 2.0, cz = (f.minZ + f.maxZ + 1) / 2.0;
        double hx = (f.maxX - f.minX + 1) / 2.0 + 2, hy = (f.maxY - f.minY + 1) / 2.0 + 2, hz = (f.maxZ - f.minZ + 1) / 2.0 + 2;
        Collection<org.bukkit.entity.Entity> found = world.getNearbyEntities(new Location(world, cx, cy, cz), hx, hy, hz,
                e -> e instanceof Item it && FarmPolicy.isProduce(it.getItemStack().getType().name()));
        Item best = null;
        double bestD = Double.MAX_VALUE;
        for (org.bukkit.entity.Entity e : found) {
            double d = e.getLocation().distanceSquared(here);
            if (d < bestD) {
                bestD = d;
                best = (Item) e;
            }
        }
        return best;
    }

    private Candidate replantCandidate(FarmService svc, NannyEntity nanny, NannyData data, Player little,
                                       Run r, World world, Location here, long now) {
        HouseWork hw = engine.getManager().getHouseWork();
        Map<String, Integer> bag = hw == null ? Map.of() : hw.bagCounts(data);
        if (r.spots == null) r.spots = findSpots(r.farm, world, bag);
        int[] best = null;
        double bestD = Double.MAX_VALUE;
        for (int[] s : r.spots) {
            if (cropAt(world, s, bag) == null) continue;
            double d = here.distanceSquared(new Location(world, s[0] + 0.5, s[1] + 0.5, s[2] + 0.5));
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        if (best != null) {
            return new Candidate(28, little, new Location(world, best[0] + 0.5, best[1] + 0.5, best[2] + 0.5), id());
        }
        finish(svc, data, little, r, now);
        return null;
    }

    /** Free spots (air over the right soil) in the box, for the seeds she carries. */
    private List<int[]> findSpots(FarmBook.Farm f, World world, Map<String, Integer> bag) {
        List<int[]> spots = new ArrayList<>();
        boolean anySeed = false;
        for (String item : bag.keySet()) {
            if (FarmPolicy.cropFor(item) != null) anySeed = true;
        }
        if (!anySeed) return spots;
        int minY = Math.max(f.minY, world.getMinHeight() + 1);
        int maxY = Math.min(f.maxY, world.getMaxHeight() - 1);
        for (int x = f.minX; x <= f.maxX && spots.size() < MAX_SPOTS; x++) {
            for (int z = f.minZ; z <= f.maxZ && spots.size() < MAX_SPOTS; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = minY; y <= maxY && spots.size() < MAX_SPOTS; y++) {
                    if (world.getBlockAt(x, y, z).getType() != Material.AIR) continue;
                    Material below = world.getBlockAt(x, y - 1, z).getType();
                    if (below == Material.FARMLAND || below == Material.SOUL_SAND) {
                        spots.add(new int[] {x, y, z});
                    }
                }
            }
        }
        return spots;
    }

    /**
     * The seed item she can plant at the spot right now, or null when the spot
     * is taken or she has no seed for the soil there.
     */
    private String cropAt(World world, int[] s, Map<String, Integer> bag) {
        if (world.getBlockAt(s[0], s[1], s[2]).getType() != Material.AIR) return null;
        String below = world.getBlockAt(s[0], s[1] - 1, s[2]).getType().name();
        for (Map.Entry<String, Integer> e : bag.entrySet()) {
            if (e.getValue() <= 0) continue;
            String crop = FarmPolicy.cropFor(e.getKey());
            if (crop == null) continue;
            if (below.equals(FarmPolicy.soilFor(crop))) return e.getKey();
        }
        return null;
    }

    private void finish(FarmService svc, NannyData data, Player little, Run r, long now) {
        UUID id = data.getNannyUUID();
        runs.remove(id);
        restoreLever(r);
        FarmBook.Farm fresh = svc.finishRun(data, r.farm, now);
        String name = fresh.produce.isEmpty() ? "farm" : fresh.name() + " farm";
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_farm", little.getName(),
                    "action", "done",
                    "farm", fresh.name(),
                    "picked", String.valueOf(r.picked),
                    "planted", String.valueOf(r.planted));
        }
        NannyChatEngine chat = engine.getManager().getChatEngine();
        if (chat == null) return;
        if (r.picked > 0) {
            chat.sayPlain(data, little, "The " + name + " is done. I got " + r.picked + " from it.");
        } else if (fresh.lastYield > 0 && !fresh.chests.isEmpty()) {
            chat.sayPlain(data, little, "The " + name + " is done. It's all in the collection chest.");
        }
    }

    // ------------------------------------------------------------------
    // act
    // ------------------------------------------------------------------

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || data == null) return Result.DONE;
        UUID id = data.getNannyUUID();
        try {
            Run r = runs.get(id);
            FarmService svc = service();
            if (r == null || svc == null) return Result.DONE;
            Location here = nanny.getLocation();
            if (here == null || here.getWorld() == null) return Result.DONE;
            long now = System.currentTimeMillis();
            if (now - r.startMs > MAX_RUN_MS) {
                drop(id, data, true);
                return Result.DONE;
            }
            switch (r.state) {
                case GO_SWITCH:
                    return useSwitch(svc, nanny, data, little, r, here.getWorld(), now);
                case WAIT_LEVER: {
                    if (now < r.untilMs) return Result.DONE;
                    restoreLever(r);
                    r.state = State.COLLECT;
                    r.untilMs = now + 6000L;
                    return Result.DONE;
                }
                case COLLECT:
                    return pickUp(data, r, here);
                default:
                    return plant(data, r, here);
            }
        } catch (RuntimeException e) {
            drop(id, data, true);
            return Result.DONE;
        }
    }

    private Result useSwitch(FarmService svc, NannyEntity nanny, NannyData data, Player little,
                             Run r, World world, long now) {
        FarmBook.Farm f = r.farm;
        Block block = world.getBlockAt(f.at.x, f.at.y, f.at.z);
        boolean ok = f.lever ? block.getType() == Material.LEVER
                : block.getType().name().endsWith("_BUTTON");
        if (!ok) {
            runs.remove(data.getNannyUUID());
            svc.forgetFarm(data, f);
            return Result.FAIL_GIVEUP;
        }
        if (!com.storynook.nanny.Protection.mayUse(data, little, block)) {
            // Not hers to touch: give this farm up for a while and say so once.
            drop(data.getNannyUUID(), data, true);
            NannyChatEngine refusedChat = engine.getManager().getChatEngine();
            if (refusedChat != null && little != null && com.storynook.nanny.Protection.sayRefusedOnce(data.getNannyUUID())) {
                refusedChat.sayPlain(data, little, com.storynook.nanny.Protection.SENTENCE);
            }
            return Result.DONE;
        }
        nanny.faceLocation(block.getLocation().add(0.5, 0.5, 0.5));
        svc.beginRun(data, f);
        if (f.lever) {
            r.leverBefore = NannyHands.isOn(block);
            r.leverFlipped = NannyHands.flipLever(block, !r.leverBefore);
            r.state = State.WAIT_LEVER;
            r.untilMs = now + 8000L;
        } else {
            NannyHands.pressButton(plugin, block);
            r.state = State.COLLECT;
            r.untilMs = now + 12000L;
        }
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_farm", little == null ? data.getName() : little.getName(),
                    "action", "run",
                    "farm", f.name(),
                    "at", f.at.x + "," + f.at.y + "," + f.at.z);
        }
        return Result.DONE;
    }

    private Result pickUp(NannyData data, Run r, Location here) {
        HouseWork hw = engine.getManager().getHouseWork();
        if (hw == null) {
            r.pickupStuck = true;
            return Result.DONE;
        }
        World world = here.getWorld();
        Collection<org.bukkit.entity.Entity> found = world.getNearbyEntities(here, REACH, REACH, REACH,
                e -> e instanceof Item it && FarmPolicy.isProduce(it.getItemStack().getType().name()));
        boolean any = false;
        for (org.bukkit.entity.Entity e : found) {
            if (r.pickups >= MAX_PICKUPS) break;
            Item item = (Item) e;
            ItemStack stack = item.getItemStack();
            int amount = stack.getAmount();
            int put = hw.addToBag(data, stack);
            if (put <= 0) {
                r.pickupStuck = true;
                continue;
            }
            any = true;
            r.picked += put;
            r.pickups++;
            if (put >= amount) {
                item.remove();
            } else {
                ItemStack left = stack.clone();
                left.setAmount(amount - put);
                item.setItemStack(left);
                r.pickupStuck = true;
            }
        }
        if (!any) r.pickupStuck = true;
        return Result.DONE;
    }

    private Result plant(NannyData data, Run r, Location here) {
        HouseWork hw = engine.getManager().getHouseWork();
        if (hw == null || r.spots == null) return Result.DONE;
        World world = here.getWorld();
        int done = 0;
        List<int[]> refused = new ArrayList<>();
        for (int[] s : r.spots) {
            if (done >= MAX_PLANT_PER_ACT) break;
            Location c = new Location(world, s[0] + 0.5, s[1] + 0.5, s[2] + 0.5);
            if (c.distanceSquared(here) > REACH * REACH) continue;
            String seed = cropAt(world, s, hw.bagCounts(data));
            if (seed == null) continue;
            Material crop = Material.matchMaterial(FarmPolicy.cropFor(seed));
            Material seedMat = Material.matchMaterial(seed);
            if (crop == null || seedMat == null) continue;
            if (!com.storynook.nanny.Protection.mayPlace(data, null, world.getBlockAt(s[0], s[1], s[2]), crop)) {
                refused.add(s); // never planted here again this run
                continue;
            }
            ItemStack taken = hw.takeFromBag(data, seedMat, 1);
            if (taken == null) continue;
            world.getBlockAt(s[0], s[1], s[2]).setType(crop);
            r.planted++;
            done++;
        }
        if (!refused.isEmpty()) {
            r.spots.removeAll(refused);
            NannyChatEngine refusedChat = engine.getManager().getChatEngine();
            Player refusedTo = data.getOwnerUUID() == null ? null : Bukkit.getPlayer(data.getOwnerUUID());
            if (refusedChat != null && refusedTo != null
                    && com.storynook.nanny.Protection.sayRefusedOnce(data.getNannyUUID())) {
                refusedChat.sayPlain(data, refusedTo, com.storynook.nanny.Protection.SENTENCE);
            }
        }
        return Result.DONE;
    }
}
