package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.home.HomeMap;
import com.storynook.nanny.home.HomeScanner;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Background task: making a batch of diapers on request. A player asks her
 * ("Nana, make 10 diapers"), the order is remembered on {@link NannyData} and
 * she works through it at the crafting table in her home, one item at a time:
 * a finished diaper when she has the parts, otherwise the part she is shortest
 * of (a stuffer from wool, tape from slime balls, paper from sugar cane).
 *
 * <p>Same shape as {@link HouseWorkTask}: {@link #evaluate} chooses the
 * crafting table and remembers the rest timer per Nanny; the arbiter walks her
 * there; {@link #act} runs once she stands within range and does one step.
 */
public final class MakeDiapersTask implements NannyTask {

    /** How long she waits before trying again when she is stuck. */
    private static final long REST_MS = 60_000L;
    /** How long she waits after something went wrong. */
    private static final long ERROR_REST_MS = 10_000L;

    private final Plugin plugin;
    private final NannyCareEngine engine;

    /** After this she does not try again (a missing table, a shortage). */
    private final Map<UUID, Long> restUntilMs = new ConcurrentHashMap<>();
    /** The last sentence she said about a shortage, so she does not repeat it. */
    private final Map<UUID, String> lastSaid = new ConcurrentHashMap<>();
    /** What she was short of when she last stood at the table; she goes back only once that has changed. */
    private final Map<UUID, String> blockedWhy = new ConcurrentHashMap<>();

    public MakeDiapersTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "make_diapers";
    }

    /** She keeps looking at the crafting table while she works instead of at the nearest player. */
    @Override
    public boolean holdsGaze() {
        return true;
    }

    @Override
    public double actionRangeBlocks() {
        return 3.0;
    }

    /** Despawn: drop what is remembered about her. */
    public void forget(UUID nannyId) {
        restUntilMs.remove(nannyId);
        lastSaid.remove(nannyId);
    }

    // ------------------------------------------------------------------
    // evaluate
    // ------------------------------------------------------------------

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null || data == null || little == null) return null;
        if (data.getDiaperOrder() <= 0 && data.getThickDiaperOrder() <= 0) return null;
        boolean thick = data.getDiaperOrder() <= 0;
        if (engine.getManager() == null) return null;
        HomeScanner scanner = engine.getManager().getHomeScanner();
        if (scanner == null) return null;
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
        // Still short of the same things: no point walking back to the table (it took her away from
        // the very work that would fetch them). Look again in half a minute.
        String was = blockedWhy.get(id);
        if (was != null && engine.getInventoryManager() != null) {
            if (was.startsWith(engine.getInventoryManager().diaperShortage(data, thick))) {
                restUntilMs.put(id, System.currentTimeMillis() + 30_000L);
                return null;
            }
            blockedWhy.remove(id);
        }

        HomeMap.Pos table = map.nearest(HomeMap.Kind.CRAFTING_TABLE,
                nannyLoc.getX(), nannyLoc.getY(), nannyLoc.getZ());
        if (table == null) {
            say(data, little, "I need a crafting table in my home to make diapers.");
            restUntilMs.put(id, System.currentTimeMillis() + REST_MS);
            return null;
        }
        return new Candidate(32, little, centre(world, table.x, table.y, table.z), id());
    }

    private static Location centre(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getLocation().add(0.5, 0.5, 0.5);
    }

    /** One line from her, said only when it is not what she last said. */
    private void say(NannyData data, Player little, String sentence) {
        if (engine.getManager() == null) return;
        NannyChatEngine ce = engine.getManager().getChatEngine();
        if (ce == null) return;
        if (sentence.equals(lastSaid.get(data.getNannyUUID()))) return;
        lastSaid.put(data.getNannyUUID(), sentence);
        ce.sayPlain(data, little, sentence);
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
        try {
            NannyInventoryManager inv = engine.getInventoryManager();
            if (inv == null) return Result.DONE;
            Location table = tableCentre(nanny, data);
            // Ordinary ones first, then the thick ones she was asked for.
            boolean thick = data.getDiaperOrder() <= 0;
            ItemStack diaper = inv.tryCraftDiaper(data, thick);
            if (diaper != null) {
                keep(data, inv, diaper, nanny.getLocation());
                if (thick) data.setThickDiaperOrder(data.getThickDiaperOrder() - 1);
                else data.setDiaperOrder(data.getDiaperOrder() - 1);
                int left = data.getDiaperOrder() + data.getThickDiaperOrder();
                data.markDirty();
                lastSaid.remove(id);
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_diaper_made",
                            little == null ? null : little.getName(), "left", String.valueOf(left),
                            "kind", thick ? "thick" : "diaper");
                }
                if (table != null) nanny.faceLocation(table);
                if (left <= 0) {
                    say(data, little, "That's the diapers made.");
                }
                return Result.DONE;
            }
            if (inv.tryCraftPart(data, thick)) {
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_diaper_part",
                            little == null ? null : little.getName());
                }
                if (table != null) nanny.faceLocation(table);
                return Result.DONE;
            }
            // Stuck: say what she is missing and leave her alone for a while.
            String why = inv.diaperShortage(data, thick);
            // Not just what is missing: what she is going to do about it.
            String plan = why.contains("honey") ? " I'll keep an eye on the hives."
                    : why.contains("wool") ? " I'll see to the sheep."
                    : why.contains("sugar cane") ? " I'll check the sugar cane." : "";
            if (data.isHandWork() && why.startsWith("I need")) why = why + plan;
            blockedWhy.put(id, why);
            if (why != null) say(data, little, why);
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_diaper_blocked",
                        little == null ? null : little.getName(), "why", String.valueOf(why));
            }
            restUntilMs.put(id, System.currentTimeMillis() + REST_MS);
            return Result.DONE;
        } catch (RuntimeException e) {
            if (plugin != null) {
                plugin.getLogger().warning("[MakeDiapers] step failed: " + e);
            }
            restUntilMs.put(id, System.currentTimeMillis() + ERROR_REST_MS);
            return Result.DONE;
        }
    }

    /** The diaper goes into her personal inventory, else her work bag, else onto the floor at her feet. */
    private void keep(NannyData data, NannyInventoryManager inv, ItemStack diaper, Location where) {
        inv.storeOrDrop(data, diaper, where);
    }

    /**
     * The centre of the crafting table she is working at (the nearest one in her home), or null.
     * (It used to be the block under her own feet, so "look at the table" turned her head about.)
     */
    private Location tableCentre(NannyEntity nanny, NannyData data) {
        Location loc = nanny.getLocation();
        if (loc == null || loc.getWorld() == null || engine.getManager() == null) return null;
        HomeScanner scanner = engine.getManager().getHomeScanner();
        HomeMap map = scanner == null ? null : scanner.mapFor(data.getNannyUUID());
        if (map == null) return null;
        HomeMap.Pos table = map.nearest(HomeMap.Kind.CRAFTING_TABLE, loc.getX(), loc.getY(), loc.getZ());
        if (table == null) return null;
        if (loc.getWorld().getBlockAt(table.x, table.y, table.z).getLocation().distanceSquared(loc) > 36.0) return null;
        return centre(loc.getWorld(), table.x, table.y, table.z);
    }
}
