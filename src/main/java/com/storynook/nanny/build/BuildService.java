package com.storynook.nanny.build;

import com.storynook.Plugin;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.farm.FarmBook;
import com.storynook.nanny.farm.FarmService;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import com.storynook.nanny.house.HouseWork;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * The Bukkit side of the Nanny's building: the build she is working on right
 * now (kept in her saved data), what she has to work with, whether a spot is
 * fit for a plan, and the sentences she says when asked. One instance serves
 * the whole server and every method is called on the server thread.
 *
 * <p>She does not walk or place anything here yet; this class only keeps the
 * plan and answers the questions.
 */
public final class BuildService {

    /**
     * Farm building is finished and tested but held back for a later release.
     * While this is false she does not take build requests and never builds.
     */
    public static final boolean ENABLED = false;

    /**
     * The blocks a plan may be built into: empty space and the small plants
     * that grow over it. Compared by name so a name missing in some version
     * cannot break compiling.
     */
    private static final List<String> REPLACEABLE = List.of(
            "SHORT_GRASS", "TALL_GRASS", "FERN", "LARGE_FERN", "SNOW",
            "DEAD_BUSH", "DANDELION", "POPPY");

    private final Plugin plugin;
    private final HomeScanner scanner;
    private final HouseWork houseWork;
    private final FarmService farmService;

    /** The last problem she could not get past, per Nanny (said only once). */
    private final Map<UUID, String> lastProblems = new ConcurrentHashMap<>();

    public BuildService(Plugin plugin, HomeScanner scanner, HouseWork houseWork,
                        FarmService farmService) {
        this.plugin = plugin;
        this.scanner = scanner;
        this.houseWork = houseWork;
        this.farmService = farmService;
    }

    // ------------------------------------------------------------------
    // The build in progress
    // ------------------------------------------------------------------

    /**
     * The build she is working on, or null when she is not building. Also null
     * (and the saved value cleared) when the plan it names is one she does not
     * know any more.
     */
    public BuildPlan planFor(NannyData data) {
        if (data == null) return null;
        BuildPlan plan = BuildPlan.decode(data.getBuildPlan());
        if (plan == null) return null;
        if (BlueprintLibrary.get(plan.getBlueprintId()) == null) {
            // A plan she cannot draw any more is not worth keeping.
            save(data, null);
            return null;
        }
        return plan;
    }

    /** Store the build (or none) and have the Nanny's data saved. */
    public void save(NannyData data, BuildPlan plan) {
        if (data == null) return;
        data.setBuildPlan(plan == null ? "" : plan.encode());
        data.markDirty();
    }

    /**
     * The plan turned the way the build was turned, or null when the id is
     * unknown.
     */
    public Blueprint blueprintFor(BuildPlan plan) {
        if (plan == null) return null;
        Blueprint base = BlueprintLibrary.get(plan.getBlueprintId());
        return base == null ? null : base.rotated(plan.getTurns());
    }

    // ------------------------------------------------------------------
    // What she has to work with
    // ------------------------------------------------------------------

    /**
     * Everything she can use for a build: her work bag plus what is in the
     * chests of her home, added together.
     */
    public Map<String, Integer> have(NannyData data) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (data == null) return counts;
        for (Map.Entry<String, Integer> e : houseWork.bagCounts(data).entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            counts.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        for (Map.Entry<String, Integer> e : scanner.mapFor(data.getNannyUUID()).storageTotals().entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            counts.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        return counts;
    }

    /** True for the blocks a plan may be built into (air and small plants). */
    public static boolean replaceable(Material type) {
        if (type == null) return false;
        if (type.isAir()) return true;
        String name = type.name();
        return name != null && REPLACEABLE.contains(name);
    }

    // ------------------------------------------------------------------
    // Whether the spot is fit
    // ------------------------------------------------------------------

    /**
     * Why the site at {@code (ox, oy, oz)} will not do, or null when it is
     * fine. Never loads a chunk: a position that is not loaded yet is simply
     * too far away to judge.
     */
    public String siteProblem(World world, Blueprint blueprint, int ox, int oy, int oz) {
        if (world == null || blueprint == null) return null;
        for (Blueprint.Step step : blueprint.getSteps()) {
            if (step == null) continue;
            int x = ox + step.dx();
            int y = oy + step.dy();
            int z = oz + step.dz();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                return "That spot is too far away for me to see properly.";
            }
            if (!replaceable(world.getBlockAt(x, y, z).getType())) {
                return "There isn't room there. Something is in the way at "
                        + x + ", " + y + ", " + z + ".";
            }
            if (step.dy() == 0) {
                if (!world.getBlockAt(x, y - 1, z).getType().isSolid()) {
                    return "The ground isn't flat and solid there (" + x + ", " + y + ", " + z + ").";
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // When a build is finished
    // ------------------------------------------------------------------

    /**
     * She has finished a build, so she knows this farm without having to watch
     * it: the farm is added to her book and the build is forgotten.
     */
    public void finish(NannyData data, BuildPlan plan, Blueprint blueprint) {
        if (data == null || plan == null || blueprint == null) return;
        int ox = plan.getX();
        int oy = plan.getY();
        int oz = plan.getZ();
        int[] bounds = blueprint.bounds();
        HomeMap.Pos at = new HomeMap.Pos(ox + blueprint.getSwitchDx(),
                oy + blueprint.getSwitchDy(), oz + blueprint.getSwitchDz());
        FarmBook.Farm farm = new FarmBook.Farm(at, blueprint.isLever(), blueprint.getProduce(),
                ox + bounds[0] - 2, oy + bounds[1] - 2, oz + bounds[2] - 2,
                ox + bounds[3] + 2, oy + bounds[4] + 2, oz + bounds[5] + 2,
                List.of(), 0);
        FarmBook book = farmService.bookFor(data);
        book.put(farm);
        data.setFarms(book.encodeAll());
        data.markDirty();
        save(data, null);
    }

    // ------------------------------------------------------------------
    // Last problem
    // ------------------------------------------------------------------

    /** The last problem she could not get past, or null. */
    public String lastProblem(UUID nannyId) {
        return nannyId == null ? null : lastProblems.get(nannyId);
    }

    /** Remember the last problem she could not get past. */
    public void setLastProblem(UUID nannyId, String problem) {
        if (nannyId == null) return;
        if (problem == null) lastProblems.remove(nannyId);
        else lastProblems.put(nannyId, problem);
    }

    /** Drop everything remembered about the Nanny. */
    public void forget(UUID nannyId) {
        if (nannyId == null) return;
        lastProblems.remove(nannyId);
    }

    // ------------------------------------------------------------------
    // Talking
    // ------------------------------------------------------------------

    /** "I can build a sugar cane farm and a bamboo farm. ..." */
    private static String listSentence() {
        List<String> names = new ArrayList<>();
        for (Blueprint b : BlueprintLibrary.all()) {
            if (b == null || b.getName() == null) continue;
            names.add("a " + b.getName());
        }
        StringBuilder sb = new StringBuilder("I can build ");
        if (names.isEmpty()) {
            sb.append("nothing yet");
        } else if (names.size() == 1) {
            sb.append(names.get(0));
        } else {
            for (int i = 0; i < names.size() - 1; i++) {
                sb.append(names.get(i));
                if (i < names.size() - 2) sb.append(", ");
            }
            sb.append(" and ").append(names.get(names.size() - 1));
        }
        sb.append(". Stand where you want it, face the way it should go, and ask.");
        return sb.toString();
    }

    /** Carry out a request and return the sentence she says; never null. */
    public String handleRequest(NannyData data, Player speaker, BuildRequestParser.Request req) {
        if (data == null || req == null) return "I'm not sure what you mean.";
        switch (req.kind()) {
            case LIST:
                return listSentence();
            case NEEDS: {
                BuildPlan plan = planFor(data);
                if (plan == null) return "I'm not building anything.";
                Blueprint blueprint = blueprintFor(plan);
                if (blueprint == null) return "I'm not building anything.";
                return BuildPolicy.shoppingSentence(BuildPolicy.missing(
                        blueprint.materialsFrom(plan.getNext()), have(data)));
            }
            case STOP: {
                BuildPlan plan = planFor(data);
                if (plan == null) return "I'm not building anything.";
                Blueprint blueprint = blueprintFor(plan);
                int total = blueprint == null ? 0 : blueprint.getSteps().size();
                save(data, null);
                return "All right, I'll stop. " + plan.getNext() + " of " + total
                        + " blocks are placed.";
            }
            case BUILD: {
                String id = req.blueprintId();
                if (id == null) return "Which farm? " + listSentence();
                BuildPlan current = planFor(data);
                if (current != null) {
                    Blueprint building = blueprintFor(current);
                    String name = building == null ? current.getBlueprintId() : building.getName();
                    return "I'm still building the " + name + ". Ask me to stop building first.";
                }
                Blueprint base = BlueprintLibrary.get(id);
                if (base == null) return "Which farm? " + listSentence();
                if (data.getChestMode() == NannyData.ChestMode.INVENTORY_ONLY) {
                    return "I'm not allowed to use the chests here, so I can't fetch what I'd "
                            + "need. You can change that in my menu.";
                }
                if (speaker == null) return "I only build inside my home area.";
                Location loc = speaker.getLocation();
                if (loc == null || loc.getWorld() == null) {
                    return "I only build inside my home area.";
                }
                int x = loc.getBlock().getX();
                int y = loc.getBlock().getY();
                int z = loc.getBlock().getZ();
                if (!scanner.inHome(data, loc.getWorld().getName(), x, y, z)) {
                    return "I only build inside my home area.";
                }
                int turns = BuildPolicy.quarterTurnsFor(loc.getYaw());
                Blueprint rotated = base.rotated(turns);
                String problem = siteProblem(loc.getWorld(), rotated, x, y, z);
                if (problem != null) return problem;
                BuildPlan plan = new BuildPlan(id, x, y, z, turns, speaker.getUniqueId());
                save(data, plan);
                return "All right, a " + rotated.getName() + ". "
                        + BuildPolicy.shoppingSentence(BuildPolicy.missing(
                                rotated.materials(), have(data)));
            }
            default:
                return "I'm not sure what you mean.";
        }
    }
}