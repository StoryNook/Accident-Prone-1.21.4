package com.storynook.nanny;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Event_Listeners.FeedingAction;
import com.storynook.Commands.EquipArmor;
import com.storynook.nanny.tasks.ChangeTask;
import com.storynook.nanny.tasks.DepositSoiledTask;
import com.storynook.nanny.tasks.DisciplineTask;
import com.storynook.nanny.tasks.EquipDiaperTask;
import com.storynook.nanny.tasks.FeedTask;
import com.storynook.nanny.tasks.HydrateTask;
import com.storynook.nanny.tasks.RefillBottleTask;
import com.storynook.nanny.tasks.Result;

/**
 * Per-tick polling loop that drives autonomous Nanny care actions.
 *
 * <p>Runs at 40 ticks (matching {@code UpdateStats}). For each active Nanny ×
 * each online little, builds a candidate list from every registered
 * {@link com.storynook.nanny.tasks.NannyTask} and dispatches the winning task
 * via {@link NannyTaskArbiter}. The four care behaviors (change, equip, feed,
 * hydrate) are registered as task classes under {@code com.storynook.nanny.tasks}.
 *
 * <p>All Phase C tasks (refill, deposit, crib placement, passive discipline) are
 * now first-class {@link com.storynook.nanny.tasks.NannyTask} entries on the
 * arbiter. {@code tryReactiveScans} and {@code tryOreSpotting} stay inline as
 * observation/chat side-effects that don't compete for the navigator.
 *
 * <p>See spec docs/superpowers/specs/2026-05-16-nanny-task-dispatch-design.md.
 */
public class NannyCareEngine {

    private final Plugin plugin;
    private final NannyManager manager;
    private final NannyInventoryManager inventoryManager;
    private final NannyTaskArbiter arbiter = new NannyTaskArbiter();
    /** Which Nannies have had "look at the nearest player" switched off for their work. */
    private final GazeHold gaze = new GazeHold();
    private com.storynook.nanny.tasks.carry.CribDestination cribDestination;
    private com.storynook.nanny.tasks.FarmTask farmTask;
    /** Making the diapers a player asked for, one at a time. */
    private com.storynook.nanny.tasks.MakeDiapersTask makeDiapersTask;
    /**
     * HydrateTask instance held for direct invocation by
     * {@link #triggerPunishmentOverdose(NannyData, Player)} — the punishment
     * pathway forces hydration regardless of threshold and bypasses the
     * arbiter. Still registered in arbiter (separate instance is fine; tasks
     * are stateless).
     */
    private HydrateTask hydrateTask;
    private ChangeTask changeTask;
    private FeedTask feedTask;
    /** "nanny:little:kind" -> epoch millis of the last accepted care request (repeat guard). */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> recentCareRequests =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CARE_REQUEST_REPEAT_MS = 20_000L;
    private static final long CARE_REQUEST_KEEP_MS = 60_000L;
    /** Arbiter TTL units are care cycles (~2 s each); 15 is about 30 seconds. */
    private static final int CARE_REQUEST_TTL = 15;
    /** littleUUID → epoch millis of last hypnotize attempt; throttle to once per 5 min. */
    private final java.util.Map<java.util.UUID, Long> lastHypnotize = new java.util.HashMap<>();
    /** littleUUID → epoch millis of last punishment-mode water overdose. */
    private final java.util.Map<java.util.UUID, Long> lastOverdoseWater = new java.util.HashMap<>();
    /** littleUUID → epoch millis of last punishment-mode laxative overdose. */
    private final java.util.Map<java.util.UUID, Long> lastOverdoseLax   = new java.util.HashMap<>();
    private static final long OVERDOSE_WATER_COOLDOWN_MS = 20_000L;
    private static final long OVERDOSE_LAX_COOLDOWN_MS   = 60_000L;
    /** RNG for fractional overdose multiplier rounding (see {@link NannyAwarenessHelper#roundOverdoseDoses}). */
    private static final java.util.Random OVERDOSE_RNG = new java.util.Random();
    /** "nannyUUID:missing" → epoch millis of last low-supplies warning; throttle to once per 5 min. */
    private final java.util.Map<String, Long> lastLowSupplyWarn = new java.util.HashMap<>();
    private static final long LOW_SUPPLY_COOLDOWN_MS = 5 * 60 * 1000L;
    private BukkitTask task;
    /** Floating "out of ..." icon above each Nanny's head. */
    private final NannyNeedIcon needIcon;
    /** 2-tick task that keeps the need icons glued to their Nannies. */
    private BukkitTask iconTask;
    /** The fast task that pulls leashed littles (see {@link #leashTick}). */
    private BukkitTask leashTask;
    private int leashRun;
    private final java.util.Map<UUID, LeashPull.Stuck> leashStuck = new java.util.HashMap<>();
    private final java.util.Map<UUID, Long> leashSnapLogAt = new java.util.HashMap<>();
    /** Each Nanny's footsteps while someone is leashed to her (by Nanny id), and each little's progress along them. */
    private final java.util.Map<UUID, LeashTrailState> leashTrails = new java.util.HashMap<>();
    private final java.util.Map<UUID, Integer> leashProgress = new java.util.HashMap<>();
    /** Longest gap between two "snapped back" log lines for the same little. */
    private static final long LEASH_SNAP_LOG_GAP_MS = 30_000L;
    /**
     * Blocks of the home area looked at per tick, shared by every Nanny so a
     * server full of Nannies can never stall the main thread.
     */
    private static final int HOME_SCAN_BUDGET_PER_TICK = 6000;
    /** Rotating start index so every Nanny gets a turn with the scan budget. */
    private int homeScanStart = 0;

    /** The periodic double check of what she has set up (see CheckUp). */
    private final CheckUpWiring checkUp;
    /** Her diaper checks: when each is due and what she found out (see DiaperCheckPlan). */
    private final DiaperCheckWiring diaperChecks;

    public NannyCareEngine(Plugin plugin, NannyManager manager, NannyInventoryManager inventoryManager) {
        this.plugin = plugin;
        this.manager = manager;
        this.checkUp = new CheckUpWiring(plugin, manager);
        this.diaperChecks = new DiaperCheckWiring(plugin);
        this.inventoryManager = inventoryManager;
        this.needIcon = new NannyNeedIcon(plugin);
        // Phase B Tasks 13–16: route all four care behaviors through the arbiter.
        // The legacy cascade in evaluateAndAct is fully replaced in Task 17.
        this.changeTask = new ChangeTask(plugin, this);
        arbiter.register(this.changeTask);
        arbiter.register(new EquipDiaperTask(plugin, this));
        this.feedTask = new FeedTask(plugin, this);
        arbiter.register(this.feedTask);
        this.hydrateTask = new HydrateTask(plugin, this);
        arbiter.register(this.hydrateTask);
        // Phase C Task 18: background refill is now first-class.
        arbiter.register(new RefillBottleTask(plugin, this));
        // Restock from a container she remembers holding what she is low on.
        arbiter.register(new com.storynook.nanny.tasks.SupplyRunTask(plugin, this));
        // Furnace work on request (smelting, cooking for herself) and putting left-overs away.
        arbiter.register(new com.storynook.nanny.tasks.HouseWorkTask(plugin, this));
        // Dig out the rest of an ore vein the player she follows has started.
        arbiter.register(new com.storynook.nanny.tasks.MineHelpTask(plugin, this));
        // Run a farm she knows when asked, or when a kept farm is ripe.
        this.farmTask = new com.storynook.nanny.tasks.FarmTask(plugin, this);
        arbiter.register(this.farmTask);
        // Make the diapers a player asked for, one at a time, at her crafting table.
        this.makeDiapersTask = new com.storynook.nanny.tasks.MakeDiapersTask(plugin, this);
        arbiter.register(this.makeDiapersTask);
        // Work the farm by hand at home: pick ripe crops, replant, take honey.
        arbiter.register(new com.storynook.nanny.tasks.HandWorkTask(plugin, this));
        // Build a small farm from a plan, one block at a time.
        arbiter.register(new com.storynook.nanny.tasks.BuildTask(plugin, this));
        // Nothing else to do at home: potter about, check chests, keep company, sleep at night.
        arbiter.register(new com.storynook.nanny.tasks.IdleTask(plugin, this));
        // Phase C Task 19: background pail deposit is now first-class.
        arbiter.register(new DepositSoiledTask(plugin, this));
        // Laundry: retrieve finished washes (60) then load soiled items (35).
        // See docs/superpowers/plans/2026-05-24-nanny-laundry-washer.md.
        arbiter.register(new com.storynook.nanny.tasks.LaundryRetrieveTask(plugin, this));
        arbiter.register(new com.storynook.nanny.tasks.LaundryLoadTask(plugin, this));
        // Carry-to-furniture: replaces the legacy CribPlacementTask teleport
        // behavior. Single arbiter-registered task driving a 3-phase state
        // machine over three destination strategies (table / crib / toilet).
        // See docs/superpowers/specs/2026-05-16-nanny-carry-to-furniture-design.md.
        // Each destination holds a Plugin reference (NOT a registry reference)
        // because NannyManager.init() runs BEFORE Plugin.onEnable initialises
        // changingTableRegistry / cribRegistry / toiletRegistry. The destinations
        // lazy-resolve the registries at each call so they see the live values
        // once onEnable has wired them up.
        this.cribDestination = new com.storynook.nanny.tasks.carry.CribDestination(plugin);
        java.util.List<com.storynook.nanny.tasks.carry.CarryDestination> carryDests = java.util.List.of(
            new com.storynook.nanny.tasks.carry.TableDestination(plugin),
            this.cribDestination,
            new com.storynook.nanny.tasks.carry.HighchairDestination(plugin),
            new com.storynook.nanny.tasks.carry.ToiletDestination(
                plugin, littleId -> plugin.isOnToilet(littleId)),
            new com.storynook.nanny.tasks.carry.TrapDestination(plugin));
        arbiter.register(new com.storynook.nanny.tasks.CarryTask(plugin, carryDests));
        // Lets a little out of the trap she closed (time up, told to, or little gone).
        arbiter.register(new com.storynook.nanny.tasks.TrapReleaseTask(plugin, this));
        // Phase C Task 21: passive discipline pulse at lowest priority.
        arbiter.register(new DisciplineTask(plugin, this));
        // She checks a little's diaper now and then (priority 56: above house work and idling).
        arbiter.register(new com.storynook.nanny.tasks.DiaperCheckTask(plugin, this));
    }

    // ---------------------------------------------------------------
    // Public engine surface for extracted task classes (Tasks 13–21).
    // Each getter is consumed by one or more *Task classes in the
    // com.storynook.nanny.tasks package; the engine still owns the
    // underlying field. Task 24 considers re-privatising any helper
    // not used outside the engine after the extraction is complete.
    // ---------------------------------------------------------------

    public NannyInventoryManager getInventoryManager() { return inventoryManager; }

    public NannyManager getManager() { return manager; }

    /** Her diaper checks (when they are due, what she found out). */
    public DiaperCheckWiring getDiaperChecks() { return diaperChecks; }

    public NannyTaskArbiter getArbiter() { return arbiter; }

    /** The crib destination (bedtime, naps, punishment naps); null before the engine is set up. */
    public com.storynook.nanny.tasks.carry.CribDestination getCribDestination() { return cribDestination; }

    /** Drops the arbiter state (active task, injected tasks, cooldowns) of a despawned Nanny. */
    public void forgetNanny(UUID nannyUUID) {
        checkUp.forget(nannyUUID);
        diaperChecks.forget(nannyUUID);
        arbiter.removeNanny(nannyUUID);
        gaze.forget(nannyUUID);
        if (makeDiapersTask != null) makeDiapersTask.forget(nannyUUID);
    }

    /** The floating "out of ..." icon helper (see {@link NannyNeedIcon}). */
    public NannyNeedIcon getNeedIcon() { return needIcon; }

    public void start() {
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 40L);
        // Keep the need icons tracking their Nannies every 2 ticks.
        if (iconTask == null) {
            iconTask = Bukkit.getScheduler().runTaskTimer(plugin, needIcon::follow, 2L, 2L);
        }
        // The leash is pulled every 2 ticks (the 2 second care tick is far too slow for a lead).
        // Cheap: a Nanny with nobody leashed costs one empty-map check.
        if (leashTask == null) {
            leashTask = Bukkit.getScheduler().runTaskTimer(plugin, this::leashTick, 2L, 2L);
        }
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (leashTask != null) {
            leashTask.cancel();
            leashTask = null;
        }
        cancelIconTask();
    }

    /**
     * Stops the icon follow task and removes every floating need icon. Safe to
     * call more than once and safe to call when the engine never started.
     */
    public void shutdownIcons() {
        cancelIconTask();
        needIcon.clearAll();
    }

    private void cancelIconTask() {
        if (iconTask != null) {
            iconTask.cancel();
            iconTask = null;
        }
    }

    // ---------------------------------------------------------------
    // Public adapters for DisciplineDispatcher
    // ---------------------------------------------------------------

    public void publicForceFeedLaxative(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doForceFeedLaxative(e, data, little, true);
    }

    /** The same dose without her usual remark (the caller says its own line). */
    public void publicForceFeedLaxativeQuiet(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doForceFeedLaxative(e, data, little, false);
    }

    /**
     * The dose for a little who held it after she told them to use their diaper (see {@link DiaperOrderLaxative}):
     * the same code as her punishment dose, without her usual remark (the order's line says it). True when given.
     * The caller has checked the gap since her last dose; the cap is checked again inside.
     */
    public boolean giveOrderLaxative(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        return e != null && doForceFeedLaxative(e, data, little, false);
    }

    /**
     * The one dose path for the "use your diaper" order: a laxative as before, or a diuretic (her cap and the
     * capability checked inside, no item needed). {@code ignoreGap} waives the minimum gap between her doses (the
     * burst, see {@link DiaperOrderLaxative#burst}); the cap is never waived. True when given.
     */
    public boolean giveOrderDose(NannyData data, org.bukkit.entity.Player little, DiaperOrderLaxative.Dose kind, boolean ignoreGap) {
        if (kind == DiaperOrderLaxative.Dose.DIURETIC) {
            NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
            return e != null && doForceFeedDiuretic(e, data, little, false, ignoreGap);
        }
        return giveOrderLaxative(data, little);
    }

    public void publicForceFeedDiuretic(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doForceFeedDiuretic(e, data, little, true, false);
    }

    /** A diuretic dose of hers: capability, her cap and gap (see {@link DiuWiring}); no item, so no stock is touched. */
    private boolean doForceFeedDiuretic(NannyEntity entity, NannyData data, Player little, boolean speak, boolean ignoreGap) {
        if (!NannyPolicy.allows(data, Capability.FORCE_FEED_DIURETIC)) return false;
        if (DiuWiring.blocker(plugin, data, little, ignoreGap) != null) return false;
        if (speak) speakDiscipline(little, "force_fed_diuretic");
        if (!DiuWiring.give(plugin, data, little, ignoreGap)) return false;
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.FORCE_FED_DIURETIC, little.getUniqueId(), "diuretic");
        return true;
    }

    public void publicLeash(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doLeash(e, data, little);
    }

    public void publicEquipBindingLeggings(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doEquipBindingLeggings(e, data, little);
    }

    public void publicHypnotize(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doHypnotize(e, data, little);
    }

    // ---------------------------------------------------------------
    // Per-tick evaluation
    // ---------------------------------------------------------------

    private void tick() {
        if (!plugin.citizensEnabled) return;
        tickHomeKnowledge();
        tickTraps();
        tickMining();
        for (NannyEntity entity : manager.getActiveNannies().values()) {
            NannyData data = entity.getData();

            // Drop the "out of ..." icon the moment she is restocked.
            refreshNeedIcon(entity, data);

            checkHomeEnforcement(entity, data);
            checkFollowBoundary(entity, data);
            ensureFollowing(entity, data);

            boolean evaluated = false;
            for (UUID littleUUID : data.getLittles()) {
                Player little = Bukkit.getPlayer(littleUUID);
                if (little == null || !little.isOnline()) continue;
                evaluateAndAct(entity, data, little);
                checkUp.maybeRun(entity, data, little);
                evaluated = true;
            }
            Player owner = Bukkit.getPlayer(data.getOwnerUUID());
            if (owner != null && owner.isOnline() && !data.getLittles().contains(owner.getUniqueId())) {
                evaluateAndAct(entity, data, owner);
                evaluated = true;
            }
            // Nobody to care for this tick: she has no work to watch, so her eyes are free again.
            if (!evaluated) updateGaze(entity, data.getNannyUUID(), false);
        }
    }

    /**
     * Welfare check for traps (see TrapService.tick): nobody is left shut in.
     * Never lets a failure here stop her care work.
     */
    /** A Nanny despawns: drop her farm run and put back a lever she left flipped. */
    public void forgetFarmRun(UUID nannyId) {
        if (farmTask != null) farmTask.forget(nannyId);
    }

    private void tickTraps() {
        try {
            com.storynook.nanny.house.TrapService traps = manager.getTrapService();
            if (traps == null) return;
            traps.tick(new java.util.ArrayList<>(manager.getActiveNannies().values()),
                    System.currentTimeMillis());
        } catch (Throwable t) {
            plugin.getLogger().warning("[Trap] welfare check failed: " + t);
        }
    }

    /**
     * Mining help: torches and danger call-outs while she follows an owner who
     * is mining. Never lets a failure here stop her care work.
     */
    private void tickMining() {
        try {
            com.storynook.nanny.mining.MineHelp mining = manager.getMineHelp();
            if (mining == null) return;
            mining.tick(new java.util.ArrayList<>(manager.getActiveNannies().values()),
                    System.currentTimeMillis());
        } catch (Throwable t) {
            plugin.getLogger().warning("[MineHelp] tick failed: " + t);
        }
    }

    /**
     * Keeps every Nanny's home knowledge (chests, furnaces, beds, doors, ...)
     * up to date: a slice of the shared per-tick block budget is spent on each
     * Nanny in turn, and every spawned Nanny gets to look into the nearest
     * container she has not seen for a while. Never lets a failure here stop
     * her care work.
     */
    private void tickHomeKnowledge() {
        try {
            com.storynook.nanny.home.HomeScanner scanner = manager.getHomeScanner();
            if (scanner == null) return;
            java.util.List<NannyEntity> entities =
                    new java.util.ArrayList<>(manager.getActiveNannies().values());
            if (entities.isEmpty()) return;
            long now = System.currentTimeMillis();
            int budget = HOME_SCAN_BUDGET_PER_TICK;
            int start = homeScanStart % entities.size();
            homeScanStart++;
            for (int i = 0; i < entities.size(); i++) {
                NannyEntity entity = entities.get((start + i) % entities.size());
                if (entity == null) continue;
                NannyData data = entity.getData();
                if (data != null && budget > 0) {
                    int looked = scanner.scanStep(data, budget, now);
                    budget -= looked;
                    if (looked > 0 && scanner.mapFor(data.getNannyUUID()).isScanned()
                            && com.storynook.debug.TestEvents.isEnabled()) {
                        com.storynook.nanny.home.HomeMap map = scanner.mapFor(data.getNannyUUID());
                        com.storynook.debug.TestEvents.event("nanny_home_scan", data.getName(),
                                "storage", String.valueOf(map.positions(com.storynook.nanny.home.HomeMap.Kind.STORAGE).size()),
                                "furnace", String.valueOf(map.positions(com.storynook.nanny.home.HomeMap.Kind.FURNACE).size()),
                                "crafting", String.valueOf(map.positions(com.storynook.nanny.home.HomeMap.Kind.CRAFTING_TABLE).size()),
                                "bed", String.valueOf(map.positions(com.storynook.nanny.home.HomeMap.Kind.BED).size()),
                                "door", String.valueOf(map.positions(com.storynook.nanny.home.HomeMap.Kind.DOOR).size()));
                    }
                }
                if (data != null && entity.isSpawned() && entity.getLocation() != null) {
                    scanner.lookAround(data, entity.getLocation(), now);
                }
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[NannyCareEngine] home knowledge tick failed: " + e.getMessage());
        }
    }

    /**
     * Clears the floating "out of ..." icon as soon as the Nanny has been
     * restocked with whatever she was flagged as missing.
     */
    private void refreshNeedIcon(NannyEntity entity, NannyData data) {
        if (data == null) return;
        UUID nannyId = data.getNannyUUID();
        if (nannyId == null || !needIcon.isShowing(nannyId)) return;
        String kind = needIcon.kindFor(nannyId);
        if (kind == null) return;
        java.util.function.Predicate<ItemStack> match;
        switch (kind) {
            case "diapers": match = NannyInventoryManager::isCleanDiaper; break;
            case "food":    match = NannyInventoryManager::isAnyFood;     break;
            case "water":   match = NannyInventoryManager::isWaterBottle; break;
            default:        return;
        }
        if (inventoryManager.countAvailable(data, match) > 0) {
            needIcon.clear(nannyId);
        }
    }

    /**
     * Puts a diaper on the little and hands back what they were wearing, so nothing is lost:
     * a clean or lightly used item goes to the little (at their feet if their inventory is
     * full); a soiled one goes into her bag, else a pail within 30 blocks, else to the little.
     * The same rules as a change at the table ({@code ChangeTask}).
     */
    public void equipReturningWorn(NannyData data, Player little, ItemStack diaper) {
        ItemStack soiled = null, clean = null;
        com.storynook.PlayerStatsManagement.PlayerStats worn = plugin.getPlayerStats(little.getUniqueId());
        if (worn != null) {
            int type = worn.getUnderwearType();
            int wet = (int) worn.getDiaperWetness(), mess = (int) worn.getDiaperFullness();
            soiled = com.storynook.Event_Listeners.Changing.createDirtyDiaperItem(
                    little, type, wet, mess, (int) worn.getRashPoints());
            if (soiled == null) clean = com.storynook.Event_Listeners.Changing.createCleanReturnItem(type, wet, mess);
        }
        EquipArmor.applyEquip(little, diaper);
        ItemStack back = clean;
        if (soiled != null) {
            ItemStack left = getInventoryManager().addToPersonalInventory(data, soiled);
            if (left != null && !com.storynook.Event_Listeners.DiaperPail.deposit(little.getLocation(), 30.0, left)) back = left;
        }
        if (back == null) return;
        for (ItemStack drop : little.getInventory().addItem(back).values()) {
            little.getWorld().dropItemNaturally(little.getLocation(), drop);
        }
    }

    /** Switches her "look at the nearest player" off or on as {@link GazeHold} says. */
    private void updateGaze(NannyEntity entity, UUID nannyId, boolean wantHold) {
        switch (gaze.update(nannyId, wantHold)) {
            case SUPPRESS -> entity.setLookClose(false);
            case RESTORE -> entity.setLookClose(true);
            default -> { }
        }
    }

    private void evaluateAndAct(NannyEntity entity, NannyData data, Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null) return;

        // Bind the per-Nanny navigator to the arbiter (idempotent — set every
        // tick because the navigator can be re-created if the Nanny is despawned
        // and respawned). The arbiter is the only caller of navigator.navigateTo
        // for task-driven nav; lifecycle nav (checkHomeEnforcement,
        // checkFollowBoundary) still calls the navigator directly but gates on
        // arbiter.isIdle().
        final UUID nannyId = data.getNannyUUID();
        arbiter.setNavigator(nannyId, manager.getNavigator(nannyId));

        // Build candidates across all registered tasks. Any registered task winning
        // means we dispatch through the arbiter — no per-task whitelist needed.
        java.util.List<NannyTaskArbiter.ScoredCandidate> sorted =
                arbiter.buildAndSortCandidatesAt(nannyId, entity.getLocation(), entity, data, java.util.List.of(little));
        arbiter.applyLatch(nannyId, sorted);

        NannyTaskArbiter.ActiveTaskRef active = arbiter.getActiveTask(nannyId);
        // Decided every tick from the task she has now, so LookClose is back the tick that task
        // ends or is replaced, whatever the reason.
        boolean inReach = active != null && arbiter.withinActionRange(nannyId, entity);
        updateGaze(entity, nannyId, inReach && active.task().holdsGaze());
        if (active != null) {
            if (inReach) {
                Result r = active.task().act(entity, data, little);
                arbiter.applyActResult(nannyId, r);
            } else {
                arbiter.navigateToActiveTarget(nannyId);
            }
        }
        arbiter.tickTransientTTL(nannyId);

        // Side-effects (not arbitrated): seek-arrival check + chat-tag scans.
        checkSeekArrival(entity, data, little);
        tryReactiveScans(entity, data, little);
        // Ore call-outs moved to mining/MineHelp.spotOre (only ore in plain view, with a direction,
        // and the player chooses which kinds). The older tryOreSpotting below saw through stone.
    }

    // ---------------------------------------------------------------
    // Action methods
    // ---------------------------------------------------------------

    private void doForceFeedLaxative(NannyEntity entity, NannyData data, Player little) {
        doForceFeedLaxative(entity, data, little, true);
    }

    private boolean doForceFeedLaxative(NannyEntity entity, NannyData data, Player little, boolean speak) {
        if (!NannyPolicy.allows(data, Capability.FORCE_FEED_LAXATIVE)) return false;
        // Cascade: craft → ephemeral spawn. Punishment items are never warned
        // about ("low on laxative" would tip the player off) and the spawned
        // version never enters the Nanny's persistent inventory, so players
        // can't loot it from her.
        ItemStack lax = inventoryManager.tryCraftLaxative(data);
        if (lax == null) lax = spawnLaxative();
        if (lax == null) return false;
        // At her own cap, or with the little away from her home, she gives none: she keeps it (and the stock) for later.
        if (LaxWiring.doseBlocker(plugin, data, little) != null) return false;
        if (speak) speakDiscipline(little, "force_fed_lax");
        giveLaxative(data, little, lax, LaxRecord.Why.PUNISHMENT);
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.FORCE_FED, little.getUniqueId(), "laxative");
        return true;
    }

    private void doEquipBindingLeggings(NannyEntity entity, NannyData data, Player little) {
        if (!NannyPolicy.allows(data, Capability.BINDING_LEGGINGS)) return;
        // The lock is her saved order (the dispatcher saved it when she chose this); the item only shows it.
        LockWiring.order(data, little.getUniqueId(), LockingPants.BINDING);

        // Cascade: inventory → craft → ephemeral spawn (never enters inventory).
        ItemStack diaper = inventoryManager.takeOne(data, NannyInventoryManager::isCleanDiaper);
        if (diaper == null) diaper = inventoryManager.tryCraftDiaper(data);
        if (diaper == null) diaper = spawnDefaultDiaper();
        if (diaper == null) return;
        speakDiscipline(little, "bound_in_diaper");   // said once, when she first orders the lock
        equipReturningWorn(data, little, diaper);
        // The worn item is rebuilt from the stats by the equip (with the display mark, silently). With pants over the
        // diaper, or no visible underwear, there is no item to mark: the lock stands all the same.
        LockWiring.remarkWornDiaper(plugin, little);
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.EQUIPPED_WARD, little.getUniqueId(), "binding");
        plugin.getLogger().info("[Discipline] " + little.getName() + " bound in a locked diaper by " + data.getName());
    }

    /**
     * The second lock: the locking pants go on over the locked diaper. She makes sure the diaper lock is on (silently:
     * she announces the pants), puts the pants in the leggings slot and leaves the diaper (type, wetness, fullness)
     * exactly as it is. What the little wore there is handed back.
     */
    private void doEquipLockingPants(NannyEntity entity, NannyData data, Player little) {
        if (!NannyPolicy.allows(data, Capability.LOCKING_PANTS)) return;
        java.util.UUID id = little.getUniqueId();
        boolean lockedToo = NannyPolicy.allows(data, Capability.BINDING_LEGGINGS)
                && LockWiring.order(data, id, LockingPants.BINDING);
        LockWiring.putOnPants(plugin, data, little);
        speakDiscipline(little, "locking_pants_on");
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.LOCKING_PANTS_ON, id, "");
        plugin.getLogger().info("[Discipline] " + little.getName() + " locked in Locking Pants by " + data.getName()
                + (lockedToo ? " (diaper lock ordered with them)" : ""));
    }

    public void publicEquipLockingPants(NannyData data, org.bukkit.entity.Player little) {
        NannyEntity e = manager.getActiveNannies().get(data.getNannyUUID());
        if (e != null) doEquipLockingPants(e, data, little);
    }

    /**
     * Takes the locking pants off (the diaper lock stays until its own release) and forgets the pants order. When
     * {@code announce}, she says so once. The diaper item is shown again with its lock mark.
     */
    public boolean releaseLockingPants(NannyData data, Player little, boolean announce) {
        if (data == null || little == null) return false;
        boolean off = LockWiring.takeOffPants(plugin, little);
        boolean cleared = LockWiring.clearOrder(data, little.getUniqueId(), LockingPants.ACTION);
        if (!off && !cleared) return false;
        if (announce) speakPostAction(little, "locking_pants_off");
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.LOCKING_PANTS_OFF, little.getUniqueId(), "");
        plugin.getLogger().info("[Discipline] " + little.getName() + ": " + data.getName() + " took the Locking Pants off"
                + (LockWiring.bindingOn(data, little.getUniqueId()) ? " (the diaper lock stays)" : ""));
        return true;
    }

    /** The check-up's silent put-back of ordered locking pants that went missing. No speech. */
    public boolean restoreLockingPants(NannyData data, Player little) {
        if (!LockWiring.pantsOn(data, little.getUniqueId()) || LockWiring.wearsLockingPants(plugin, little)) return false;
        LockWiring.putOnPants(plugin, data, little);
        return true;
    }

    /**
     * After her own change the worn items are rebuilt from the stats: the locking pants (taken off for the change, put
     * back on, looking clean now) and the diaper's display mark come back, silently. The locks themselves are her saved
     * orders and never depended on the items, so a change never frees the little.
     */
    public void carryLocks(NannyData data, Player little, boolean hadLockingPants) {
        java.util.UUID id = little.getUniqueId();
        if (hadLockingPants && LockWiring.pantsOn(data, id)) {
            LockWiring.putOnPants(plugin, data, little);
            plugin.getLogger().info("[Discipline] " + little.getName() + ": " + data.getName() + " put the Locking Pants back on after the change");
        } else if (LockWiring.bindingOn(data, id)) {
            LockWiring.remarkWornDiaper(plugin, little);
        }
    }

    /** The check-up's silent re-mark of the shown diaper item (the lock never depended on it). */
    public boolean remarkBinding(NannyData data, Player little) {
        return NannyPolicy.allows(data, Capability.BINDING_LEGGINGS) && LockWiring.remarkWornDiaper(plugin, little);
    }

    /**
     * Leash discipline: ties the little to the Nanny like a lead. Bukkit does not allow leashing
     * Players ({@code Player.setLeashHolder} throws), so this records a leash-until timestamp and
     * {@link #leashTick} does the pulling: free movement inside {@code Nanny.Leash.Length_Blocks},
     * a tug toward her past it, a snap back to her side when that cannot work (see {@link LeashPull}).
     * No home is needed and nothing slows the little; if they are already farther than the length when
     * it starts, the first pull (or snap) brings them in.
     */
    private void doLeash(NannyEntity entity, NannyData data, Player little) {
        if (!NannyPolicy.allows(data, Capability.LEASH_WARD)) return;
        if (data.isLeashed(little.getUniqueId())) return; // already on the leash

        // Configurable duration. Default 10 min. Loaded into globalConfig as
        // Nanny_Leash_Duration_Minutes (see Plugin.loadGlobalConfig).
        Object durObj = plugin.getGlobalConfig().getOrDefault("Nanny_Leash_Duration_Minutes", 10);
        int durationMin = (durObj instanceof Number) ? ((Number) durObj).intValue() : 10;
        long until = System.currentTimeMillis() + Math.max(1L, durationMin) * 60_000L;

        speakDiscipline(little, "leashed_ward");
        data.getLeashedUntil().put(little.getUniqueId(), until);
        data.markDirty();

        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.LEASHED_WARD, little.getUniqueId(),
                "duration_min=" + durationMin);
    }

    /** Leash length in blocks (Nanny.Leash.Length_Blocks, default 6, kept between 2 and 32). */
    private double leashLength() {
        Object o = plugin.getGlobalConfig().getOrDefault("Nanny_Leash_Length_Blocks", 6);
        int n = (o instanceof Number) ? ((Number) o).intValue() : 6;
        return Math.max(2, Math.min(32, n));
    }

    /**
     * Every 2 ticks: pulls each leashed little toward her Nanny (see {@link LeashPull}), draws the
     * visible line every 4th run and releases leashes whose timer ran out. Does nothing for a Nanny
     * with nobody leashed (her trail is dropped too).
     */
    private void leashTick() {
        if (!plugin.citizensEnabled) return;
        boolean draw = (++leashRun & 1) == 0;
        double length = -1;
        long now = System.currentTimeMillis();
        for (NannyEntity entity : manager.getActiveNannies().values()) {
            NannyData data = entity.getData();
            if (data.getLeashedUntil().isEmpty()) {
                if (!leashTrails.isEmpty()) leashTrails.remove(data.getNannyUUID());
                continue;
            }
            if (length < 0) length = leashLength();
            // Her footsteps, for leading the little through doorways (one position read per Nanny).
            LeashTrailState trail = null;
            org.bukkit.entity.Entity npc = entity.getNpcEntity();
            if (npc != null && npc.isValid()) {
                Location l = npc.getLocation();
                trail = leashTrails.computeIfAbsent(data.getNannyUUID(), k -> new LeashTrailState());
                if (trail.world != l.getWorld()) { trail.trail.clear(); trail.world = l.getWorld(); }
                trail.trail.offer(l.getX(), l.getY(), l.getZ());
            }
            for (UUID id : new java.util.ArrayList<>(data.getLeashedUntil().keySet())) {
                try {
                    leashStep(entity, data, id, length, draw, now, trail);
                } catch (Throwable t) {
                    plugin.getLogger().warning("[Discipline] leash step failed: " + t);
                }
            }
        }
    }

    /** One Nanny's footsteps and the world they were taken in. */
    private static final class LeashTrailState {
        org.bukkit.World world;
        final LeashTrail trail = new LeashTrail();
    }

    private void leashStep(NannyEntity entity, NannyData data, UUID littleId, double length, boolean draw, long now,
                           LeashTrailState ts) {
        Long until = data.getLeashedUntil().get(littleId);
        if (until == null || until == 0L) return;
        if (now >= until) {
            manager.releaseLeash(data.getNannyUUID(), littleId);
            leashStuck.remove(littleId);
            leashSnapLogAt.remove(littleId);
            leashProgress.remove(littleId);
            return;
        }
        Player little = Bukkit.getPlayer(littleId);
        if (little == null || !little.isOnline() || little.isDead()) return;
        org.bukkit.entity.Entity npc = entity.getNpcEntity();
        // She is away (despawned or unloaded): pause the pull. The timer keeps running.
        if (npc == null || !npc.isValid()) return;

        Location a = npc.getLocation();
        Location b = little.getLocation();
        boolean held = leashHeld(little, npc);
        boolean same = a.getWorld() != null && a.getWorld().equals(b.getWorld());
        double dist = same ? a.distance(b) : 0;

        // Where to pull: straight at her when she is in view, else toward her trail (see LeashRoute).
        // Costs one ray trace when she is more than 2.5 blocks away, up to three more when she is out of view.
        double effective = dist;
        double tx = a.getX(), tz = a.getZ();
        boolean routed = false;
        LeashTrail trail = ts != null && same && ts.world == a.getWorld() ? ts.trail : null;
        if (!held && same && trail != null && !trail.isEmpty() && dist > 2.5) {
            org.bukkit.World w = b.getWorld();
            double lx = b.getX(), ly = b.getY(), lz = b.getZ();
            int cached = leashProgress.getOrDefault(littleId, trail.oldest());
            LeashRoute.Choice c = LeashRoute.choose(trail, cached, lx, ly, lz,
                    () -> clearLine(w, lx, ly + 1.2, lz, a.getX(), a.getY() + 1.2, a.getZ()),
                    seq -> clearLine(w, lx, ly + 1.2, lz, trail.x(seq), trail.y(seq) + 1.2, trail.z(seq)));
            if (c.kind() == LeashRoute.Kind.HER) {
                leashProgress.put(littleId, trail.newest());
            } else {
                routed = true;
                leashProgress.put(littleId, c.seq());
                tx = trail.x(c.seq());
                tz = trail.z(c.seq());
                effective = LeashTrail.dist(lx, ly, lz, trail.x(c.seq()), trail.y(c.seq()), trail.z(c.seq()))
                        + trail.pathLengthFrom(c.seq(), a.getX(), a.getY(), a.getZ(), lx, ly, lz);
            }
        }

        LeashPull.Decision d = LeashPull.decide(held, same, dist, effective, length);
        LeashPull.Stuck stuck = leashStuck.computeIfAbsent(littleId, k -> new LeashPull.Stuck());
        String why = routed ? "too far along her path" : "too far";
        if (!same && d.action() == LeashPull.Action.SNAP_BACK) why = "other world";

        if (d.action() != LeashPull.Action.NONE && little.isInsideVehicle()) {
            // A boat, minecart or mount cannot be tugged: put them on their feet and bring them in.
            little.leaveVehicle();
            if (d.action() == LeashPull.Action.TUG) { d = LeashPull.Decision.SNAP; why = "in a vehicle"; }
        }

        double ux = 0, uz = 0;
        boolean step = false;
        if (d.action() == LeashPull.Action.TUG) {
            double dx = tx - b.getX(), dz = tz - b.getZ();
            double h = Math.sqrt(dx * dx + dz * dz);
            boolean hold = false;
            if (h > 0.01) {
                ux = dx / h;
                uz = dz / h;
                // Never lead them off an edge: look at the ground a step ahead.
                org.bukkit.World w = b.getWorld();
                int fy = (int) Math.floor(b.getY() + 0.01);
                boolean[] hazard = new boolean[1];
                int drop = dropColumn(w, (int) Math.floor(b.getX() + ux * 1.2), fy, (int) Math.floor(b.getZ() + uz * 1.2), hazard);
                if (hazardAt(w, (int) Math.floor(b.getX() + ux * 1.2), fy, (int) Math.floor(b.getZ() + uz * 1.2))) hazard[0] = true;
                hold = LeashGround.holdAtEdge(drop, hazard[0]);
                if (!hold) {
                    // A one-block step right in front of the little is hopped; anything lower is walked.
                    org.bukkit.block.Block st = w.getBlockAt((int) Math.floor(b.getX() + ux * 0.7), fy,
                            (int) Math.floor(b.getZ() + uz * 0.7));
                    if (!st.isPassable()) {
                        step = LeashGround.isStep(st.getBoundingBox().getMaxY() - b.getY(),
                                st.getRelative(org.bukkit.block.BlockFace.UP).isPassable()
                                        && st.getRelative(org.bukkit.block.BlockFace.UP, 2).isPassable());
                    }
                }
            }
            if (hold) {
                // Held at the edge: no push; after about 2 seconds she has them placed beside her instead.
                if (stuck.heldAtEdge(2)) { d = LeashPull.Decision.SNAP; why = "big drop ahead"; }
            } else {
                stuck.edgeClear();
                if (stuck.tugged(b.getX(), b.getY(), b.getZ(), 2)) { d = LeashPull.Decision.SNAP; why = "stuck"; }
            }
            if (hold && d.action() == LeashPull.Action.TUG) { ux = 0; uz = 0; }
        }
        if (d.action() != LeashPull.Action.TUG) stuck.reset();

        if (d.action() == LeashPull.Action.TUG) {
            if (ux != 0 || uz != 0) {
                double s = LeashGround.strength(d.strength(), a.getY(), b.getY());
                org.bukkit.util.Vector v = little.getVelocity();
                // No downward push and no launch: only the step hop ever adds upward speed.
                double vy = LeashGround.vertical(v.getY(), little.isOnGround(), step);
                little.setVelocity(new org.bukkit.util.Vector(ux * s, vy, uz * s));
            }
            LeashFallListener.guard().pulled(littleId, now);
        } else if (d.action() == LeashPull.Action.SNAP_BACK) {
            Location dest = snapSpot(a, trail);
            dest.setYaw(b.getYaw());
            dest.setPitch(b.getPitch());
            LeashFallListener.guard().pulled(littleId, now);
            little.teleport(dest);
            little.setFallDistance(0f);
            little.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            leashProgress.remove(littleId);
            Long last = leashSnapLogAt.get(littleId);
            if (last == null || now - last >= LEASH_SNAP_LOG_GAP_MS) {
                leashSnapLogAt.put(littleId, now);
                plugin.getLogger().info("[Discipline] " + data.getName() + " snapped " + little.getName()
                        + " back to her side on the leash (" + why
                        + (same ? String.format(", %.1f blocks, length %.0f", dist, length) : "") + ")");
            }
            return;
        }

        if (draw && LeashPull.drawLine(held, same, dist, length)) {
            Location from = a.clone().add(0, 1.0, 0);
            Location to = b.clone().add(0, 1.0, 0);
            int steps = LeashPull.linePoints(dist);
            double sx = (to.getX() - from.getX()) / steps, sy = (to.getY() - from.getY()) / steps,
                    sz = (to.getZ() - from.getZ()) / steps;
            org.bukkit.World w = b.getWorld();
            for (int i = 0; i <= steps; i++) {
                w.spawnParticle(org.bukkit.Particle.CRIT, from.getX() + sx * i, from.getY() + sy * i,
                        from.getZ() + sz * i, 1, 0, 0, 0, 0);
            }
        }
    }

    /** True when no solid block lies on the straight line between the two points (one ray trace). */
    private static boolean clearLine(org.bukkit.World w, double fx, double fy, double fz, double tx, double ty, double tz) {
        double dx = tx - fx, dy = ty - fy, dz = tz - fz;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 0.5) return true;
        return w.rayTraceBlocks(new Location(w, fx, fy, fz), new org.bukkit.util.Vector(dx / len, dy / len, dz / len),
                len, org.bukkit.FluidCollisionMode.NEVER, true) == null;
    }

    private static boolean hazardType(Material m) {
        return m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE || m == Material.MAGMA_BLOCK
                || m == Material.CACTUS || m == Material.CAMPFIRE || m == Material.SOUL_CAMPFIRE;
    }

    /** Fire or lava where the little would stand or have their head. */
    private static boolean hazardAt(org.bukkit.World w, int x, int feetY, int z) {
        return hazardType(w.getBlockAt(x, feetY, z).getType()) || hazardType(w.getBlockAt(x, feetY + 1, z).getType());
    }

    /**
     * How far one would fall in this column from a floor at feetY-1: open blocks below it until ground
     * (a scan of 6 reaching nothing counts as 6). Water counts as ground; a hazard or the void sets {@code hazard}.
     */
    private static int dropColumn(org.bukkit.World w, int x, int feetY, int z, boolean[] hazard) {
        int minY = w.getMinHeight();
        for (int i = 1; i <= 6; i++) {
            int y = feetY - i;
            if (y < minY) { hazard[0] = true; return 6; }
            org.bukkit.block.Block bl = w.getBlockAt(x, y, z);
            if (hazardType(bl.getType())) { hazard[0] = true; return i - 1; }
            if (bl.isLiquid() || !bl.isPassable()) return i - 1;
        }
        return 6;
    }

    private static final int[][] BESIDE = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};

    /**
     * Where a snapped-back little is placed: a safe spot BEHIND her on the path she just walked (about
     * 2 blocks back, then the points around it), else beside her; her own spot if nothing is usable.
     * Safe means solid ground, two blocks of headroom, not in a door/trapdoor/gate, no lava or fire,
     * and preferably no drop of more than 3 blocks right next to it (see {@link LeashSpot}).
     */
    private static Location snapSpot(Location her, LeashTrail trail) {
        org.bukkit.World w = her.getWorld();
        int hy = her.getBlockY();
        // Candidate list, best first: trail points (each as is, then one block up for slabs/stairs), then beside her.
        java.util.List<int[]> cands = new java.util.ArrayList<>();
        if (trail != null && !trail.isEmpty()) {
            int s0 = trail.seqBehind(2.0, her.getX(), her.getY(), her.getZ());
            for (int s : new int[] {s0, s0 + 1, s0 - 1}) {
                if (s < trail.oldest() || s > trail.newest()) continue;
                int bx = (int) Math.floor(trail.x(s)), by = (int) Math.floor(trail.y(s)), bz = (int) Math.floor(trail.z(s));
                cands.add(new int[] {bx, by, bz});
                cands.add(new int[] {bx, by + 1, bz});
            }
        }
        int bx = her.getBlockX(), bz = her.getBlockZ();
        for (int dy : new int[] {0, 1, -1}) for (int[] o : BESIDE) cands.add(new int[] {bx + o[0], hy + dy, bz + o[1]});
        int pick = LeashSpot.choose(cands.size(), i -> {
            int[] c = cands.get(i);
            // Never somewhere far above or below her, or far off: it would only be tugged again.
            if (Math.abs(c[1] - her.getY()) > 3 || Math.abs(c[0] + 0.5 - her.getX()) > 6 || Math.abs(c[2] + 0.5 - her.getZ()) > 6)
                return LeashSpot.Quality.BAD;
            return spotQuality(w, c[0], c[1], c[2]);
        });
        if (pick < 0) return her.clone();
        int[] c = cands.get(pick);
        return new Location(w, c[0] + 0.5, c[1], c[2] + 0.5);
    }

    private static LeashSpot.Quality spotQuality(org.bukkit.World w, int x, int y, int z) {
        org.bukkit.block.Block feet = w.getBlockAt(x, y, z);
        org.bukkit.block.Block head = feet.getRelative(org.bukkit.block.BlockFace.UP);
        org.bukkit.block.Block floor = feet.getRelative(org.bukkit.block.BlockFace.DOWN);
        if (!feet.isPassable() || feet.isLiquid() || !head.isPassable() || head.isLiquid()) return LeashSpot.Quality.BAD;
        if (floor.isPassable() || floor.isLiquid() || hazardType(floor.getType())) return LeashSpot.Quality.BAD;
        if (hazardType(feet.getType()) || hazardType(head.getType())) return LeashSpot.Quality.BAD;
        if (isDoorway(feet.getType()) || isDoorway(head.getType())) return LeashSpot.Quality.BAD;
        boolean[] hazard = new boolean[1];
        for (int[] o : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            hazard[0] = false;
            if (LeashGround.holdAtEdge(dropColumn(w, x + o[0], y, z + o[1], hazard), hazard[0])) return LeashSpot.Quality.EDGE;
        }
        return LeashSpot.Quality.GOOD;
    }

    private static boolean isDoorway(Material m) {
        return org.bukkit.Tag.DOORS.isTagged(m) || org.bukkit.Tag.TRAPDOORS.isTagged(m) || org.bukkit.Tag.FENCE_GATES.isTagged(m);
    }

    /**
     * True when the leash must not fight what the little is in: asleep, in a crib, on a changing table,
     * in a trap, being changed, on a mercy-break carry, carried by a Nanny or seated in one of our
     * seats (high chair, toilet). A boat, minecart or a mount does NOT count; the leash frees them.
     */
    private boolean leashHeld(Player little, org.bukkit.entity.Entity npc) {
        UUID id = little.getUniqueId();
        if (little.isSleeping() || little.getGameMode() == org.bukkit.GameMode.SPECTATOR) return true;
        com.storynook.PlayerStatsManagement.PlayerStats st = plugin.getPlayerStats(id);
        if (st != null && st.getContainedInCribId() != null) return true;
        if (com.storynook.Event_Listeners.Changing.isNannyChangeInProgress(id) || plugin.isMercyBreakActive(id)) return true;
        com.storynook.furniture.changingtable.ChangingTableRegistry tables = plugin.getChangingTableRegistry();
        if (tables != null && tables.tableIdForLittle(id) != null) return true;
        com.storynook.nanny.house.TrapService trap = manager.getTrapService();
        if (trap != null && trap.holding(id)) return true;
        org.bukkit.entity.Entity v = little.getVehicle();
        if (v == null) return npc.getPassengers().contains(little);
        if (com.storynook.nanny.tasks.carry.HipSeat.isCarriedBy(npc, little)
                || com.storynook.nanny.tasks.carry.HipSeat.isSeat(v)) return true;
        if (v instanceof org.bukkit.entity.Vehicle) return false;                        // boat, minecart
        if (v instanceof org.bukkit.entity.Mob && !v.hasMetadata("NPC")) return false;   // a mount
        return true;                                                                      // one of our seats
    }

    private void doHypnotize(NannyEntity entity, NannyData data, Player little) {
        if (!NannyPolicy.allows(data, Capability.HYPNOSIS_USE)) return;
        // Permission 1 means caregivers only: she acts for her owner, so the owner has to be one of the little's caregivers
        // (or the little's own Nanny: an owner is always allowed on themselves).
        PlayerStats hypnoStats = plugin.getPlayerStats(little.getUniqueId());
        if (hypnoStats == null || !com.storynook.Event_Listeners.HypnoAudience.nannyMayHypnotize(hypnoStats.getHypnoPermission(),
                data.getOwnerUUID() != null && (data.getOwnerUUID().equals(little.getUniqueId())
                        || (hypnoStats.getCaregivers() != null
                        && hypnoStats.getCaregivers().contains(data.getOwnerUUID()))))) return;
        // No clock and no spoken line when the word could not be added anyway (the limits, no opt-in).
        if (!com.storynook.Event_Listeners.Hypno.mayCast(little, String.valueOf(data.getNannyUUID()))) return;
        // Cascade: inventory → ephemeral spawn. The spawned clock is used
        // in-process only and never added back to the Nanny's persistent
        // inventory, so players can't pick it off her.
        ItemStack clock = inventoryManager.takeOne(data, item -> {
            if (item == null || item.getType() != org.bukkit.Material.CLOCK) return false;
            ItemMeta m = item.getItemMeta();
            return m != null && m.getPersistentDataContainer().has(
                    new org.bukkit.NamespacedKey(plugin, "hypnosis"),
                    org.bukkit.persistence.PersistentDataType.BYTE);
        });
        boolean fromInventory = clock != null;
        if (clock == null) clock = spawnHypnoClock(plugin.getPlayerStats(little.getUniqueId()));
        if (clock == null) return;
        speakDiscipline(little, "hypnotized_ward");
        boolean fired = com.storynook.Event_Listeners.Hypno.applyHypnosis(little, clock,
                String.valueOf(data.getNannyUUID()));
        // Return the clock to inventory only if it came from there.
        if (fromInventory) inventoryManager.storeOrDrop(data, clock, entity.getLocation());
        if (fired) {
            NannyEventLog log = manager.getEventLog(data.getNannyUUID());
            if (log != null) log.log(NannyEventLog.NannyEventType.HYPNOTIZED_WARD, little.getUniqueId(),
                    fromInventory ? "clock" : "spawned");
        }
    }

    // ---------------------------------------------------------------
    // Punishment-item spawn helpers
    //
    // The Nanny conjures these in-process when she can't pull or craft one.
    // They MUST NOT enter NannyData.personalInventory — otherwise a player
    // could open her supplies tab and walk away with a hypno clock, cursed
    // diaper, or laxative. Build, use immediately, let GC collect.
    // ---------------------------------------------------------------

    private ItemStack spawnHypnoClock(PlayerStats target) {
        ItemStack clock = new ItemStack(Material.CLOCK, 1);
        ItemMeta meta = clock.getItemMeta();
        if (meta == null) return null;
        org.bukkit.persistence.PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(new org.bukkit.NamespacedKey(plugin, "hypnosis"),
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        String word = plugin.getRandomNannyHypnoWord();
        // Not a word they already have active (a second cast of the same word added nothing).
        for (int tries = 0; tries < 12 && word != null && target != null
                && HypnoWords.hasWord(target.getHypnoTriggers(), word, java.time.LocalDateTime.now()); tries++) {
            word = plugin.getRandomNannyHypnoWord();
        }
        if (word == null || word.isEmpty()) word = "still";
        pdc.set(new org.bukkit.NamespacedKey(plugin, "HypnoTriggerWord"),
                org.bukkit.persistence.PersistentDataType.STRING, word);
        // 50/50 wetting vs messing, but only pick messing when the global Messing
        // flag is on — otherwise a "messing" trigger fires the hypno-mess message
        // on a player whose bowels never accumulate, which reads as broken.
        boolean messingAllowed = Boolean.TRUE.equals(plugin.getGlobalConfig().get("Messing"));
        String type = (messingAllowed && ThreadLocalRandom.current().nextBoolean()) ? "messing" : "wetting";
        pdc.set(new org.bukkit.NamespacedKey(plugin, "HypnoType"),
                org.bukkit.persistence.PersistentDataType.STRING, type);
        clock.setItemMeta(meta);
        return clock;
    }

    private ItemStack spawnDefaultDiaper() {
        // The plugin's own Thick Diaper item (a registered design), cursed in
        // doEquipBindingLeggings. The old hand-built leggings with CMD 626006 were not a
        // registered design, so Changing.applyChange left the little counted as wearing
        // nothing (see conjureDiaper).
        return com.storynook.items.underwear.ThickDiaper();
    }

    // ---------------------------------------------------------------
    // Provided supplies (stricter moods never run out). See SupplyPolicy.
    // Conjured items are used immediately and never enter her inventory.
    // ---------------------------------------------------------------

    /**
     * Where the item for this act comes from. Never throws; a missing scoreboard counts as
     * score 0.
     */
    public SupplyPolicy.Source supplySource(NannyData data, Player little, boolean hasOwn,
                                            Capability harshCapability) {
        String mood = (data == null || data.getMoodTier() == null) ? null : data.getMoodTier().name();
        int score = 0;
        try {
            BehaviorScoreboard sb = manager == null ? null : manager.getBehaviorScoreboard();
            if (sb != null && data != null && little != null) score = sb.getScore(data, little.getUniqueId());
        } catch (RuntimeException ignored) {
            score = 0;
        }
        boolean harshAllowed = NannyPolicy.allows(data, harshCapability);
        return SupplyPolicy.choose(mood, plugin.isProvidedSuppliesEnabled(),
                plugin.getProvidedSuppliesMoods(), hasOwn, score,
                plugin.getProvidedSuppliesHarshBelowScore(), harshAllowed);
    }

    /**
     * Null-safe wrapper for the tasks: with no engine, or if the engine throws or returns
     * null, behave as today (OWN when she has an item, otherwise NONE).
     */
    public static SupplyPolicy.Source supplySourceOrDefault(NannyCareEngine engine, NannyData data,
            Player little, boolean hasOwn, Capability harshCapability) {
        SupplyPolicy.Source fallback = hasOwn ? SupplyPolicy.Source.OWN : SupplyPolicy.Source.NONE;
        if (engine == null) return fallback;
        try {
            SupplyPolicy.Source s = engine.supplySource(data, little, hasOwn, harshCapability);
            return s == null ? fallback : s;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * The little asked for a drink, food or a change (AI CARE tag, or a written-line reply).
     * Injects a one-off task that does the real action on the next care cycles. Must be called
     * on the main thread (both callers are). Returns false for a repeat within 20 seconds.
     */
    public boolean requestCare(NannyData data, Player little, CareRequest.Kind kind) {
        if (data == null || little == null || kind == null) return false;
        long now = System.currentTimeMillis();
        // During a delayed change (punishment) a request for a change is "not yet", never a promise.
        if (kind == CareRequest.Kind.CHANGE && ChangeDelayWiring.notYetLine(plugin, data, little) != null) return false;
        recentCareRequests.values().removeIf(t -> now - t > CARE_REQUEST_KEEP_MS);
        String key = data.getNannyUUID() + ":" + little.getUniqueId() + ":" + kind;
        Long last = recentCareRequests.get(key);
        if (last != null && now - last < CARE_REQUEST_REPEAT_MS) return false;
        com.storynook.nanny.tasks.NannyTask delegate;
        switch (kind) {
            case DRINK: delegate = hydrateTask; break;
            case FOOD: delegate = feedTask; break;
            case CHANGE: delegate = changeTask; break;
            default: delegate = null;
        }
        if (delegate == null) return false;
        recentCareRequests.put(key, now);
        arbiter.injectReactive(data.getNannyUUID(),
                new com.storynook.nanny.tasks.RequestedCareTask(data.getNannyUUID(), little.getUniqueId(), kind, delegate),
                CARE_REQUEST_TTL);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_care_request", little.getName(),
                    "kind", kind.name());
        }
        return true;
    }

    public ItemStack conjureLaxative() { return spawnLaxative(); }

    /**
     * Gives the laxative with the real effect (FeedingAction.applyFeed) and writes the dose into her
     * record of it (see {@link LaxRecord}); every dose she gives goes through here.
     */
    public void giveLaxative(NannyData data, Player little, ItemStack lax, LaxRecord.Why why) {
        // The one gate every dose of hers passes: not away from home, not past her own cap.
        if (LaxWiring.doseBlocker(plugin, data, little) != null) return;
        boolean was = LaxWiring.wasRunning(plugin, little);
        FeedingAction.applyFeed(little, lax);
        LaxWiring.afterDose(plugin, data, little, why, was);
    }

    public ItemStack conjureFood() { return new ItemStack(Material.BREAD, 1); }

    /** Plain default diaper (not harsh). */
    public ItemStack conjureDiaper() { return com.storynook.items.underwear.Diaper(); }

    /**
     * A generated diaper. When {@code harsh}: binding (curse of binding) or cursed (a
     * player-crafted style cursed diaper bonded to a random other online player), chosen by
     * Nanny.Provided_Supplies.Harsh_Diaper. Cursed needs Binding_Diapers and another player
     * online; otherwise it falls back to binding.
     */
    public ItemStack conjureDiaper(boolean harsh, Player wearer) {
        return conjureDiaper(harsh, wearer, null);
    }

    /**
     * As above; the cursed diaper's "crafter" is picked at random from this Nanny's own
     * circle (her owner and her littles) who are online and not the wearer. With no
     * {@code data}, or nobody in the circle online, a harsh diaper is binding.
     */
    public ItemStack conjureDiaper(boolean harsh, Player wearer, NannyData data) {
        return conjureDiaper(harsh, wearer, data, -1);
    }

    /**
     * As above; a plain (not harsh) diaper is of the type she wants to put the little back in
     * ({@code wantedType} 1 pull-up, 2 diaper, 3 thick), else a plain diaper. A harsh one is thick (3),
     * never less protective than anything she could have chosen.
     */
    public ItemStack conjureDiaper(boolean harsh, Player wearer, NannyData data, int wantedType) {
        // A real, registered diaper item (plain: Diaper, harsh: Thick Diaper). The old
        // spawnDefaultDiaper() item (CMD 626006) is not a registered design, so a change
        // with it left the little counted as wearing nothing and she re-equipped for ever.
        int plainType = SelfChangeRule.providedType(wantedType);
        ItemStack diaper = harsh ? com.storynook.items.underwear.ThickDiaper()
                : plainType == 3 ? com.storynook.items.underwear.ThickDiaper()
                : plainType == 1 ? com.storynook.items.underwear.Pullup()
                : com.storynook.items.underwear.Diaper();
        if (diaper == null || !harsh) return diaper;
        ItemMeta meta = diaper.getItemMeta();
        if (meta == null) return diaper;

        Player crafter = null;
        boolean bindingFlag = Boolean.TRUE.equals(plugin.getGlobalConfig().get("Binding_Diapers"));
        if (bindingFlag) {
            java.util.List<Player> others = new java.util.ArrayList<>();
            java.util.Set<UUID> circle = new java.util.LinkedHashSet<>();
            if (data != null) {
                if (data.getOwnerUUID() != null) circle.add(data.getOwnerUUID());
                if (data.getLittles() != null) circle.addAll(data.getLittles());
            }
            for (UUID id : circle) {
                if (wearer != null && id.equals(wearer.getUniqueId())) continue;
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline()) others.add(p);
            }
            if (!others.isEmpty()) crafter = others.get(ThreadLocalRandom.current().nextInt(others.size()));
        }
        SupplyPolicy.HarshDiaper kind = SupplyPolicy.harshDiaper(
                plugin.getProvidedSuppliesHarshDiaper(), crafter != null,
                ThreadLocalRandom.current().nextBoolean());
        if (kind == SupplyPolicy.HarshDiaper.CURSED && crafter != null) {
            // Same markers as a diaper crafted in Event_Listeners/BindingDiaper.
            org.bukkit.persistence.PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(new org.bukkit.NamespacedKey(plugin, "crafted_by"),
                    org.bukkit.persistence.PersistentDataType.STRING, crafter.getName());
            pdc.set(new org.bukkit.NamespacedKey(plugin, "crafted_by_uuid"),
                    org.bukkit.persistence.PersistentDataType.STRING, crafter.getUniqueId().toString());
            pdc.set(new org.bukkit.NamespacedKey(plugin, "cursed"),
                    org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            meta.setLore(java.util.Collections.singletonList(
                    ChatColor.DARK_RED + "Cursed: Binding Enchantment"));
        } else {
            meta.addEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE, 1, true);
        }
        diaper.setItemMeta(meta);
        return diaper;
    }

    /** "cursed" for a conjured cursed diaper, otherwise "binding". Null-safe. */
    public String harshDiaperKind(ItemStack diaper) {
        if (diaper != null && diaper.getItemMeta() != null
                && diaper.getItemMeta().getPersistentDataContainer().has(
                        new org.bukkit.NamespacedKey(plugin, "cursed"),
                        org.bukkit.persistence.PersistentDataType.BYTE)) {
            return "cursed";
        }
        return "binding";
    }

    private ItemStack spawnLaxative() {
        // Matches ItemManager.Laxative — bread + laxative_effect PDC tag, which
        // FeedingAction.applyFeed reads to trigger the bowel-spike effect.
        ItemStack lax = new ItemStack(Material.BREAD, 1);
        ItemMeta meta = lax.getItemMeta();
        if (meta == null) return null;
        meta.getPersistentDataContainer().set(
                new org.bukkit.NamespacedKey(plugin, "laxative_effect"),
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        meta.setDisplayName(ChatColor.DARK_PURPLE + "Laxative");
        lax.setItemMeta(meta);
        return lax;
    }

    /**
     * Shared discipline-line broadcast — single bucket so consecutive Phase 5b
     * actions don't all blurt. Tries the action-specific category first
     * (force_fed_lax / bound_in_diaper / leashed_ward / hypnotized_ward); if
     * that category has no lines for the Nanny's tier, MIN_LINE_GAP_MS isn't
     * tripped and the generic discipline call fills in.
     */
    private void speakDiscipline(Player little, String specificCategory) {
        if (little == null) return;
        NannyChatEngine ce = manager.getChatEngine();
        if (ce == null) return;
        if (specificCategory != null) {
            ce.speakIfNearby(little, specificCategory, "discipline:" + specificCategory,
                    30_000L, NannyChatEngine.PRI_DISCIPLINE);
        }
        ce.speakIfNearby(little, "discipline", "discipline:generic", 30_000L,
                NannyChatEngine.PRI_DISCIPLINE);
    }

    /**
     * Mood-keyed line spoken after a successful care action. Shared 30s throttle per category.
     *
     * <p>Public so extracted *Task classes can call it after a successful act().
     * Task 24 (Phase F) reviews whether this can be re-privatised.
     */
    public void speakPostAction(Player little, String category) {
        if (little == null || category == null) return;
        NannyChatEngine ce = manager.getChatEngine();
        if (ce != null) {
            ce.speakIfNearby(little, category, "care:" + category, 30_000L,
                    NannyChatEngine.PRI_CARE);
        }
    }

    // ---------------------------------------------------------------
    // D4: Reactive scans (mob warnings, low HP, night, lava)
    // ---------------------------------------------------------------

    /** Per-mob throttle so the same hostile doesn't re-trigger within 5 minutes. */
    private final java.util.Map<java.util.UUID, Long> mobWarningThrottle = new java.util.HashMap<>();
    /** Per-vein lava throttle keyed by world,x,y,z. */
    private final java.util.Map<String, Long> lavaWarningThrottle = new java.util.HashMap<>();

    private void tryReactiveScans(NannyEntity entity, NannyData data, Player little) {
        if (!isWithinActionRange(entity, little)) return; // Nanny isn't here to react

        // ward_low_health: HP below 6 (3 hearts)
        if (little.getHealth() < 6.0) {
            NannyChatEngine ce = manager.getChatEngine();
            if (ce != null) {
                ce.speakIfNearby(little, "ward_low_health",
                        "reactive:low_hp", 60_000L,
                        NannyChatEngine.PRI_ACCIDENT);
            }
        }

        // night_warning: outdoors AND world time = night. 1-hour throttle = at most once per game-day-ish.
        org.bukkit.World world = little.getWorld();
        if (world != null) {
            long t = world.getTime();
            boolean isNight = t >= 13000 && t < 23000;
            boolean isOutdoors = little.getLocation().getBlock().getLightFromSky() > 8;
            if (isNight && isOutdoors) {
                NannyChatEngine ce = manager.getChatEngine();
                if (ce != null) {
                    ce.speakIfNearby(little, "night_warning",
                            "reactive:night", 60L * 60L * 1000L,
                            NannyChatEngine.PRI_LIFECYCLE);
                }
            }
        }

        // change_refused_idle: remind the little every 5 minutes while the Nanny is
        // refusing to change them (awaiting the unlock condition to be met).
        if (Boolean.TRUE.equals(data.getInChangeRefusal().get(little.getUniqueId()))) {
            NannyChatEngine ce = manager.getChatEngine();
            if (ce != null) ce.speakIfNearby(little, "change_refused_idle",
                    "change:refused:idle", 300_000L, NannyChatEngine.PRI_DISCOVERY);
        }

        // lava_warning: any LAVA block within 4-block cube around little
        org.bukkit.block.Block lava = findNearbyLava(little.getLocation(), 4);
        if (lava != null) {
            String veinKey = lava.getWorld().getName() + "," + lava.getX() + ","
                    + lava.getY() + "," + lava.getZ();
            long now = System.currentTimeMillis();
            Long lastSeen = lavaWarningThrottle.get(veinKey);
            if (lastSeen == null || (now - lastSeen) > 5L * 60L * 1000L) {
                lavaWarningThrottle.put(veinKey, now);
                NannyChatEngine ce = manager.getChatEngine();
                if (ce != null) {
                    ce.speakIfNearby(little, "lava_warning",
                            "reactive:lava", 30_000L,
                            NannyChatEngine.PRI_MOB);
                }
            }
        }

        // mob_warning: SWEET/CARING tiers only (STRICT/WARDEN's empty list no-ops).
        // Creeper override: 12-block radius regardless of little-busy state.
        // Standard hostiles: 8-block radius AND (little inventory open OR low light).
        NannyData.MoodTier tier = data.getMoodTier();
        boolean tierWarns = (tier == NannyData.MoodTier.SWEET
                || tier == NannyData.MoodTier.CARING
                || tier == NannyData.MoodTier.CUSTOM);
        if (!tierWarns) return;

        org.bukkit.entity.Entity nearest = null;
        double bestDistSq = Double.MAX_VALUE;
        boolean creeper = false;
        for (org.bukkit.entity.Entity e : little.getNearbyEntities(12, 8, 12)) {
            if (!isHostile(e)) continue;
            double d = e.getLocation().distanceSquared(little.getLocation());
            boolean isCreeper = e instanceof org.bukkit.entity.Creeper;
            // Creepers always count within 12 blocks; others only count within 8
            if (!isCreeper && d > 64.0) continue;
            if (d < bestDistSq) {
                bestDistSq = d;
                nearest = e;
                creeper = isCreeper;
            }
        }
        if (nearest == null) return;

        // Per-mob throttle
        long now = System.currentTimeMillis();
        Long mobLast = mobWarningThrottle.get(nearest.getUniqueId());
        if (mobLast != null && (now - mobLast) < 5L * 60L * 1000L) return;

        if (!creeper) {
            // Non-creeper requires the little to be busy (not paying attention)
            boolean inventoryOpen = false;
            NannyReactiveListener rl = manager.getReactiveListener();
            if (rl != null) inventoryOpen = rl.isInventoryOpen(little.getUniqueId());
            boolean lowLight = little.getLocation().getBlock().getLightLevel() < 8;
            if (!inventoryOpen && !lowLight) return;
        }

        mobWarningThrottle.put(nearest.getUniqueId(), now);
        String category = creeper ? "mob_warning_creeper" : "mob_warning";
        NannyChatEngine ce = manager.getChatEngine();
        if (ce != null) {
            ce.speakIfNearby(little, category,
                    "reactive:mob", 60_000L,
                    NannyChatEngine.PRI_MOB);
        }
    }

    private boolean isHostile(org.bukkit.entity.Entity e) {
        return e instanceof org.bukkit.entity.Monster
                || e instanceof org.bukkit.entity.Slime
                || e instanceof org.bukkit.entity.Phantom
                || e instanceof org.bukkit.entity.Hoglin;
    }

    // ---------------------------------------------------------------
    // D5: Ore spotting (only when Nanny is in follow mode following the owner)
    // ---------------------------------------------------------------

    /** "world,x,y,z" → epoch millis when this vein was last announced. */
    private final java.util.LinkedHashMap<String, Long> oreSpottedCache =
            new java.util.LinkedHashMap<String, Long>(16, 0.75f, true) {
                private static final long serialVersionUID = 1L;
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Long> eldest) {
                    return size() > 500;
                }
            };

    private static final long ORE_VEIN_TTL_MS = 30L * 60L * 1000L;

    /** No longer called: replaced by mining/MineHelp.spotOre. Kept until the next clean-up. */
    @SuppressWarnings("unused")
    private void tryOreSpotting(NannyEntity entity, NannyData data, Player little) {
        if (!data.isFollowMode()) return;
        // Spec: only narrate when Nanny is following THE spotter (the owner in practice)
        if (!little.getUniqueId().equals(data.getOwnerUUID())) return;

        org.bukkit.Location loc = little.getLocation();
        if (loc == null || loc.getWorld() == null) return;
        org.bukkit.World w = loc.getWorld();
        int cx = loc.getBlockX(), cy = loc.getBlockY(), cz = loc.getBlockZ();

        org.bukkit.block.Block found = null;
        String category = null;
        long now = System.currentTimeMillis();

        outer:
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    org.bukkit.block.Block b = w.getBlockAt(cx + dx, cy + dy, cz + dz);
                    String cat = oreCategory(b.getType());
                    if (cat == null) continue;

                    String veinKey = w.getName() + "," + b.getX() + ","
                            + b.getY() + "," + b.getZ();
                    Long lastSeen = oreSpottedCache.get(veinKey);
                    if (lastSeen != null && (now - lastSeen) < ORE_VEIN_TTL_MS) continue;

                    // Gold gets a 50% suppression — too common otherwise
                    if (cat.equals("ore_spotted_gold") && random.nextBoolean()) {
                        oreSpottedCache.put(veinKey, now);
                        continue;
                    }

                    found = b;
                    category = cat;
                    oreSpottedCache.put(veinKey, now);
                    break outer;
                }
            }
        }

        if (found == null || category == null) return;

        NannyChatEngine ce = manager.getChatEngine();
        if (ce != null) {
            ce.speakIfNearby(little, category,
                    "discovery:" + category, 30_000L,
                    NannyChatEngine.PRI_DISCOVERY);
        }
    }

    private final java.util.Random random = new java.util.Random();

    private String oreCategory(Material m) {
        switch (m) {
            case DIAMOND_ORE:
            case DEEPSLATE_DIAMOND_ORE:
                return "ore_spotted_diamond";
            case EMERALD_ORE:
            case DEEPSLATE_EMERALD_ORE:
                return "ore_spotted_emerald";
            case ANCIENT_DEBRIS:
                return "ore_spotted_ancient_debris";
            case GOLD_ORE:
            case DEEPSLATE_GOLD_ORE:
            case NETHER_GOLD_ORE:
                return "ore_spotted_gold";
            default:
                return null;
        }
    }

    private org.bukkit.block.Block findNearbyLava(org.bukkit.Location origin, int radius) {
        org.bukkit.World w = origin.getWorld();
        if (w == null) return null;
        int cx = origin.getBlockX(), cy = origin.getBlockY(), cz = origin.getBlockZ();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    org.bukkit.block.Block b = w.getBlockAt(cx + dx, cy + dy, cz + dz);
                    if (b.getType() == org.bukkit.Material.LAVA) return b;
                }
            }
        }
        return null;
    }

    /**
    /**
     * Finds the nearest fillable water source in a {@code radius}-block box around
     * {@code origin}. Accepts WATER_CAULDRON blocks and source-level WATER blocks.
     * Skips toilet cauldrons — identified by an IRON_TRAPDOOR placed directly above
     * the cauldron block (see Toilet.java for placement).
     *
     * <p>Public so {@link com.storynook.nanny.tasks.RefillBottleTask} can call it
     * during evaluate(). Task 24 (Phase F) reviews whether this can be re-privatised.
     */
    public org.bukkit.block.Block findWaterRefillSource(Location origin, int radius) {
        World w = origin.getWorld();
        if (w == null) return null;
        int cx = origin.getBlockX(), cy = origin.getBlockY(), cz = origin.getBlockZ();
        // Restrict vertical scan to [-1, +1] — water at her feet or just above/below.
        // Scanning deeper used to find cave pools and send her on long underground
        // expeditions she couldn't get back from.
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    org.bukkit.block.Block b = w.getBlockAt(cx + dx, cy + dy, cz + dz);
                    Material type = b.getType();
                    if (type == Material.WATER_CAULDRON) {
                        if (isToiletCauldron(b)) continue;
                        return b;
                    }
                    if (type == Material.WATER) {
                        // Accept any water block — source OR flowing — players might
                        // bring her near a stream/river/sea where source-level blocks
                        // are mixed with flowing edges. We just need water nearby.
                        return b;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Punishment-mode overdose, triggered by a misbehavior signal (punch /
     * naughty chat) from a little who is currently serving a diaper-punishment
     * sentence. Pushes one water bottle and one laxative per call, each gated
     * by their own cooldown so rapid-fire signals don't cascade into dozens of
     * doses. No-op when the little isn't in punishment, the Nanny isn't in
     * range, or the cooldown is active. Returns true if anything fired.
     */
    /**
     * Mood-scaled punishment overdose. Reads
     * {@code Nanny_Punishment_Mood_<Tier>_Overdose_Multiplier} (default 1.0) and
     * fans out that many doses.
     *
     * <p>Cooldown strategy: both water and laxative cooldowns are checked ONCE
     * at the top of this method (external-spam defense). If a type is still on
     * cooldown it is skipped for ALL doses in this call. If not on cooldown,
     * doseOnce fires that type N times without re-checking the cooldown inside
     * the loop — that is what makes multiplier=2.0 deliver 2 doses instead of 1.
     * The cooldown stamp is written by doseOnce on each fire; the final stamp is
     * what matters for the next external call.
     */
    public void triggerPunishmentOverdose(NannyData data, Player little) {
        try {
            if (little == null || data == null) return;
            PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
            if (stats == null || !stats.isDiaperPunishment()) return;
            NannyEntity entity = manager.getActiveNannies().get(data.getNannyUUID());
            if (entity == null || !entity.isSpawned()) return;
            if (!isWithinActionRange(entity, little)) return;

            NannyData.MoodTier tier = data.getMoodTier() == null ? NannyData.MoodTier.STRICT : data.getMoodTier();
            double multiplier = MoodLookup.readDouble(plugin.getGlobalConfig(), tier,
                    "Overdose_Multiplier", 1.0);
            int doses = NannyAwarenessHelper.roundOverdoseDoses(multiplier, OVERDOSE_RNG);

            NannyChatEngine ce = manager.getChatEngine();
            if (doses == 0) {
                if (ce != null) ce.speakIfNearby(little, "punishment_sympathy",
                        "punish:sympathy", 60_000L, NannyChatEngine.PRI_CARE);
                return;
            }
            if (doses >= 2 && ce != null) {
                ce.speakIfNearby(little, "punishment_gloat", "punish:gloat",
                        60_000L, NannyChatEngine.PRI_DISCIPLINE);
            }

            // Check each cooldown ONCE here — external-spam defense. A type that is
            // still on cooldown is simply skipped for every iteration; a type that is
            // clear runs doses times inside doseOnce (no re-check there).
            long now = System.currentTimeMillis();
            boolean waterReady = isWaterOffCooldown(little, now);
            boolean laxReady   = isLaxOffCooldown(little, now);

            for (int i = 0; i < doses; i++) {
                doseOnce(entity, data, little, waterReady, laxReady);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[overdose] " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private boolean isWaterOffCooldown(Player little, long now) {
        Long last = lastOverdoseWater.get(little.getUniqueId());
        return last == null || now - last >= OVERDOSE_WATER_COOLDOWN_MS;
    }

    private boolean isLaxOffCooldown(Player little, long now) {
        Long last = lastOverdoseLax.get(little.getUniqueId());
        return last == null || now - last >= OVERDOSE_LAX_COOLDOWN_MS;
    }

    /**
     * Applies one water + laxative dose in punishment-overdose mode.
     * Cooldown eligibility is decided by the caller ({@link #triggerPunishmentOverdose})
     * once before the fan-out loop — doseOnce does NOT re-check the cooldown maps so
     * that multiplier=N actually delivers N doses instead of silently capping at 1.
     * The cooldown stamp is still written here on every successful fire so that the
     * next external trigger sees the correct last-fired time.
     */
    private void doseOnce(NannyEntity entity, NannyData data, Player little,
                          boolean waterReady, boolean laxReady) {
        long now = System.currentTimeMillis();

        if (waterReady) {
            int bottles = inventoryManager.countAvailable(data, NannyInventoryManager::isWaterBottle);
            int melons  = inventoryManager.countAvailable(data, NannyInventoryManager::isMelonSlice);
            if (bottles > 0 || melons > 0) {
                // Punishment overdose ignores the threshold gate — call act() directly
                // rather than re-routing through the arbiter.
                hydrateTask.act(entity, data, little);
                lastOverdoseWater.put(little.getUniqueId(), now);
            }
        }

        if (laxReady) {
            if (NannyPolicy.allows(data, Capability.FORCE_FEED_LAXATIVE)) {
                doForceFeedLaxative(entity, data, little);
                lastOverdoseLax.put(little.getUniqueId(), now);
            }
        }
    }

    /**
     * Scan for the nearest Pail_ ArmorStand within radius. Returns its location or null.
     *
     * <p>Public so {@link com.storynook.nanny.tasks.DepositSoiledTask} can call it
     * during evaluate(). Task 24 (Phase F) reviews whether this can be re-privatised.
     */
    public Location findNearestPail(Location origin, double radius) {
        if (origin == null || origin.getWorld() == null) return null;
        org.bukkit.entity.ArmorStand nearest = null;
        double nearestSq = Double.MAX_VALUE;
        for (org.bukkit.entity.Entity e : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
            if (!(e instanceof org.bukkit.entity.ArmorStand)) continue;
            org.bukkit.entity.ArmorStand stand = (org.bukkit.entity.ArmorStand) e;
            String name = stand.getCustomName();
            if (name == null || !name.startsWith("Pail_")) continue;
            double d = stand.getLocation().distanceSquared(origin);
            if (d < nearestSq) { nearestSq = d; nearest = stand; }
        }
        return nearest == null ? null : nearest.getLocation();
    }

    /**
     * The nearest washer of either kind: a current one (barrier + display, found through the washer
     * registry) or an old furnace washer that has not been converted yet. {@code acceptNew} /
     * {@code acceptOld} filter the two kinds. Returns the washer's block Location (the barrier cell or
     * the furnace), or null. Use {@link #washerAt} to tell which kind it is.
     */
    public Location findNearestWasherAny(Location origin, double radius,
            java.util.function.Predicate<com.storynook.furniture.washer.Washer> acceptNew,
            java.util.function.Predicate<org.bukkit.block.Furnace> acceptOld) {
        if (origin == null || origin.getWorld() == null) return null;
        Location old = findNearestWasher(origin, radius, acceptOld);
        Location made = null;
        com.storynook.furniture.washer.WasherRegistry reg = plugin.getWasherRegistry();
        if (reg != null) {
            com.storynook.furniture.washer.Washer w = reg.findNearest(origin.getWorld().getName(),
                    origin.getX(), origin.getY(), origin.getZ(), radius, acceptNew);
            if (w != null) made = new Location(origin.getWorld(), w.x(), w.y(), w.z());
        }
        if (old == null) return made;
        if (made == null) return old;
        return made.distanceSquared(origin) <= old.distanceSquared(origin) ? made : old;
    }

    /** The current-style washer at this block, or null (an old furnace washer, or no washer). */
    public com.storynook.furniture.washer.Washer washerAt(Location at) {
        com.storynook.furniture.washer.WasherRegistry reg = plugin.getWasherRegistry();
        if (reg == null || at == null || at.getWorld() == null) return null;
        return reg.findByBlock(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
    }

    /**
     * Finds the nearest OLD "washer" — a Furnace block carrying PDC
     * CustomModelData == 626014 (see {@link com.storynook.Event_Listeners.washer})
     * — within {@code radius} blocks of {@code origin} for which {@code accept}
     * returns true. Scans loaded-chunk tile entities (washers are blocks, not
     * entities, so there is no entity scan like the diaper pail). Returns the
     * furnace block's Location, or null if none match.
     */
    public Location findNearestWasher(Location origin, double radius,
            java.util.function.Predicate<org.bukkit.block.Furnace> accept) {
        if (origin == null || origin.getWorld() == null) return null;
        org.bukkit.World world = origin.getWorld();
        org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(plugin, "CustomModelData");
        int chunkR = (int) Math.ceil(radius / 16.0);
        int baseCX = origin.getBlockX() >> 4;
        int baseCZ = origin.getBlockZ() >> 4;
        double bestSq = radius * radius;
        Location best = null;
        for (int dcx = -chunkR; dcx <= chunkR; dcx++) {
            for (int dcz = -chunkR; dcz <= chunkR; dcz++) {
                int cx = baseCX + dcx, cz = baseCZ + dcz;
                if (!world.isChunkLoaded(cx, cz)) continue;
                for (org.bukkit.block.BlockState bs : world.getChunkAt(cx, cz).getTileEntities()) {
                    if (!(bs instanceof org.bukkit.block.Furnace)) continue;
                    org.bukkit.block.Furnace furnace = (org.bukkit.block.Furnace) bs;
                    Integer cmd = furnace.getPersistentDataContainer()
                            .get(key, org.bukkit.persistence.PersistentDataType.INTEGER);
                    if (cmd == null || cmd != 626014) continue;
                    double d = bs.getLocation().distanceSquared(origin);
                    if (d > bestSq) continue;
                    if (!accept.test(furnace)) continue;
                    bestSq = d;
                    best = bs.getLocation();
                }
            }
        }
        return best;
    }

    /**
     * Finds a walkable block adjacent to a water source. Walkable = the candidate
     * block is air or passable, the block above it is air or passable, and the
     * block below it is solid (so she has somewhere to stand). Returns null when
     * no neighbor satisfies — the source is fully submerged / surrounded by water.
     *
     * <p>Public so {@link com.storynook.nanny.tasks.RefillBottleTask} can call it
     * during evaluate(). Task 24 (Phase F) reviews whether this can be re-privatised.
     */
    public org.bukkit.block.Block findAdjacentStandable(org.bukkit.block.Block water) {
        org.bukkit.block.BlockFace[] horizontals = {
                org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
                org.bukkit.block.BlockFace.EAST,  org.bukkit.block.BlockFace.WEST
        };
        for (org.bukkit.block.BlockFace face : horizontals) {
            org.bukkit.block.Block candidate = water.getRelative(face);
            org.bukkit.block.Block above = candidate.getRelative(org.bukkit.block.BlockFace.UP);
            org.bukkit.block.Block below = candidate.getRelative(org.bukkit.block.BlockFace.DOWN);
            if (!candidate.isPassable()) continue;        // need to stand IN this block
            if (!above.isPassable()) continue;             // and need head clearance
            if (below.getType() == Material.AIR) continue; // need something to stand ON
            if (below.getType() == Material.WATER) continue;
            return candidate;
        }
        return null;
    }

    /**
     * Public so {@link com.storynook.nanny.tasks.RefillBottleTask}'s water-scan
     * filter can call it. Task 24 (Phase F) reviews whether this can be re-privatised.
     */
    public boolean isToiletCauldron(org.bukkit.block.Block b) {
        Material type = b.getType();
        if (type != Material.CAULDRON && type != Material.WATER_CAULDRON) return false;
        return b.getRelative(org.bukkit.block.BlockFace.UP).getType() == Material.IRON_TRAPDOOR;
    }

    /**
     * Mood-keyed local broadcast warning the little and owner that the Nanny ran out
     * of something. Public so extracted *Task classes can call it when their act()
     * bails for lack of supplies. Task 24 (Phase F) reviews whether this can be
     * re-privatised.
     */
    private static final long OUT_OF_SUPPLY_BACKOFF_MS = 30_000L;

    public void warnLowSupplies(NannyData data, Player little, String missing) {
        // Stand the routine task down for a while so it does not hog her attention.
        data.markOutOf(missing, System.currentTimeMillis() + OUT_OF_SUPPLY_BACKOFF_MS);
        // Floating "out of ..." icon above the Nanny's head (opt-out via config).
        if (plugin.getConfig().getBoolean("Nanny.Need_Icon", true)) {
            NannyEntity iconEntity = manager.getActiveNannies().get(data.getNannyUUID());
            if (iconEntity != null) {
                needIcon.show(iconEntity, missing);
            }
        }

        // Mood-keyed local broadcast (throttled per-(nanny, missing, little) inside speakIfNearby)
        NannyChatEngine ce = manager.getChatEngine();
        if (ce != null && little != null) {
            String category = "low_supplies";
            if (missing != null) {
                String specific = "low_supplies_" + missing;
                if (ce.hasCategory(specific)) category = specific;
            }
            ce.speakIfNearby(little, category,
                    "low_supplies:" + missing,
                    LOW_SUPPLY_COOLDOWN_MS,
                    NannyChatEngine.PRI_LIFECYCLE);
        }

        // Quiet out-of-range ping for the owner — uses a separate (nanny, missing) cooldown
        String key = data.getNannyUUID() + ":" + missing;
        long now = System.currentTimeMillis();
        Long last = lastLowSupplyWarn.get(key);
        if (last != null && now - last < LOW_SUPPLY_COOLDOWN_MS) return;
        lastLowSupplyWarn.put(key, now);

        Player owner = Bukkit.getPlayer(data.getOwnerUUID());
        if (owner != null && owner.isOnline() && (little == null || !owner.equals(little))) {
            owner.sendMessage(ChatColor.YELLOW + "[" + data.getName() + "] running low on " + missing + ".");
        }
        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) {
            log.log(NannyEventLog.NannyEventType.LOW_SUPPLIES,
                    little != null ? little.getUniqueId() : null,
                    "missing=" + missing);
        }
    }


    /**
     * Returns true if the Nanny is within 3 blocks of the little (close enough
     * to act without moving). Returns true when Citizens2 is absent.
     *
     * <p>Kept for reaction-side-effect handlers (triggerPunishmentOverdose,
     * tryReactiveScans helpers) that need a "is the Nanny here?" check without
     * going through the arbiter. Task-driven range checks should use
     * {@link NannyTaskArbiter#withinActionRange(UUID, NannyEntity)} instead.
     */
    private boolean isWithinActionRange(NannyEntity entity, Player little) {
        if (!plugin.citizensEnabled) return true;
        Location here = entity.getLocation();
        if (here == null) return true;
        if (!here.getWorld().equals(little.getWorld())) return false;
        return here.distanceSquared(little.getLocation()) <= 9.0;
    }

    private void checkHomeEnforcement(NannyEntity entity, NannyData data) {
        // In bed for the night: following and home-keeping wait until she is up again
        // (they kept getting her out of bed every couple of seconds).
        if (entity != null && entity.isLyingDown()) return;
        if (data.isAwayFollowing()) return;
        if (data.getHomeWorld() == null || data.getHomeWorld().isEmpty()) return;
        Location here = entity.getLocation();
        if (here == null) return;
        World homeWorld = Bukkit.getWorld(data.getHomeWorld());
        if (homeWorld == null) return;
        Location home = new Location(homeWorld, data.getHomeX(), data.getHomeY(), data.getHomeZ());

        if (!here.getWorld().equals(homeWorld)) {
            entity.teleportTo(home);
            return;
        }
        double r = data.getHomeReach();
        if (here.distanceSquared(home) > r * r) {
            NannyNavigator navigator = manager.getNavigator(data.getNannyUUID());
            if (navigator != null) {
                navigator.navigateTo(home);
            } else {
                entity.teleportTo(home);
            }
            NannyEventLog log = manager.getEventLog(data.getNannyUUID());
            if (log != null) log.log(NannyEventLog.NannyEventType.RETURNED_HOME, null, "home_enforcement");
        }
    }

    private void checkFollowBoundary(NannyEntity entity, NannyData data) {
        // In bed for the night: following and home-keeping wait until she is up again
        // (they kept getting her out of bed every couple of seconds).
        if (entity != null && entity.isLyingDown()) return;
        if (!data.isFollowMode()) {
            data.clearTailing();
            return;
        }
        Player owner = Bukkit.getPlayer(data.getOwnerUUID());
        if (owner == null || !owner.isOnline()) return;

        boolean hasHome = data.getHomeWorld() != null && !data.getHomeWorld().isEmpty()
                && Bukkit.getWorld(data.getHomeWorld()) != null;
        World homeWorld = hasHome ? Bukkit.getWorld(data.getHomeWorld()) : null;
        boolean ownerInHomeWorld = hasHome && owner.getWorld() != null
                && owner.getWorld().equals(homeWorld);
        double dist = 0.0;
        if (ownerInHomeWorld) {
            Location home = new Location(homeWorld, data.getHomeX(), data.getHomeY(), data.getHomeZ());
            dist = owner.getLocation().distance(home);
        }

        boolean wasKnown = data.isTailingKnown();
        boolean was = data.isTailing();
        boolean now = FollowPolicy.shouldTail(true, hasHome, ownerInHomeWorld, dist,
                data.getHomeReach(), wasKnown && was);
        if (wasKnown && was == now) return;

        data.setTailing(now);

        NannyNavigator navigator = manager.getNavigator(data.getNannyUUID());
        boolean idle = arbiter.isIdle(data.getNannyUUID());
        if (now) {
            // The little has left the home area — come along.
            if (navigator != null && idle) navigator.setFollowTarget(owner);
            if (wasKnown) {
                NannyChatEngine ce = manager.getChatEngine();
                if (ce != null) {
                    ce.speakIfNearby(owner, "follow_leaving_home",
                            "lifecycle_follow_leaving", 60_000L,
                            NannyChatEngine.PRI_LIFECYCLE);
                }
            }
        } else {
            // The little is back inside the home area — stop tailing.
            if (navigator != null && idle) navigator.cancelNavigation();
            if (wasKnown) {
                NannyChatEngine ce = manager.getChatEngine();
                if (ce != null) {
                    ce.speakIfNearby(owner, "follow_back_home",
                            "lifecycle_follow_back", 60_000L,
                            NannyChatEngine.PRI_LIFECYCLE);
                }
            }
        }

        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_follow_state", owner.getName(),
                    "state", now ? "tail" : "home", "dist", String.valueOf((int) dist));
        }
    }

    /**
     * Follow watchdog: re-issues entity-follow when Citizens has dropped the
     * target (owner sat still for a while, unreachable path, a task-driven
     * {@code navigateTo} that finished) and she is therefore standing still.
     *
     * <p>No-ops while a task is active for this Nanny (the arbiter owns the
     * navigator then), while she is carrying a little, across world changes
     * (handled by {@code NannyManager}'s world-change listener), when she is
     * already close to the owner, or when she is already navigating.
     */
    private void ensureFollowing(NannyEntity entity, NannyData data) {
        // In bed for the night: following and home-keeping wait until she is up again
        // (they kept getting her out of bed every couple of seconds).
        if (entity != null && entity.isLyingDown()) return;
        try {
            if (data == null || !data.isFollowMode()) return;
            if (!data.isTailing()) return;
            Player owner = Bukkit.getPlayer(data.getOwnerUUID());
            if (owner == null || !owner.isOnline()) return;
            if (entity == null || entity.getLocation() == null) return;
            // A task owns the navigator while it runs — never fight it.
            if (!arbiter.isIdle(data.getNannyUUID())) return;
            // Carrying: she must not be yanked around while a little rides her.
            com.storynook.furniture.carry.CarryManager carryManager = plugin.getCarryManager();
            if (carryManager != null && carryManager.isCarrying(data.getNannyUUID())) return;

            Location here = entity.getLocation();
            if (here.getWorld() == null || owner.getWorld() == null) return;
            // Cross-world follow is handled by NannyManager's world-change listener.
            if (!here.getWorld().equals(owner.getWorld())) return;

            double distance = here.distance(owner.getLocation());
            if (distance <= 5.0) return;

            NannyNavigator navigator = manager.getNavigator(data.getNannyUUID());
            if (navigator == null) return;
            // Already on her way — leave her alone.
            if (navigator.isNavigating()) return;

            boolean teleported = distance > 40.0;
            if (teleported) {
                entity.teleportTo(owner.getLocation());
            }
            navigator.setFollowTarget(owner);
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_follow_rearm", owner.getName(),
                        "dist", String.valueOf((int) distance),
                        "teleported", String.valueOf(teleported));
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[follow-watchdog] " + e.getClass().getSimpleName()
                    + ": " + e.getMessage());
        }
    }

    private void checkSeekArrival(NannyEntity entity, NannyData data, Player little) {
        NannyNavigator navigator = manager.getNavigator(data.getNannyUUID());
        if (navigator == null) return;
        if (!little.getUniqueId().equals(navigator.getSeekingLittleUUID())) return;

        Location here = entity.getLocation();
        if (here == null) return;

        if (here.getWorld().equals(little.getWorld())
                && here.distanceSquared(little.getLocation()) < 9.0) {
            NannyChatEngine ce = manager.getChatEngine();
            if (ce != null) {
                ce.speakIfNearby(little, "found_ward",
                        "lifecycle_found_ward", 60_000L,
                        NannyChatEngine.PRI_LIFECYCLE);
            }
            navigator.clearSeekingLittle();
            NannyEventLog log = manager.getEventLog(data.getNannyUUID());
            if (log != null) log.log(NannyEventLog.NannyEventType.FOUND_WARD, little.getUniqueId(), "seek_arrival");
        } else if (!navigator.isNavigating()) {
            // Don't cross-world teleport from the tick — PlayerChangedWorldEvent handles that.
            if (!here.getWorld().equals(little.getWorld())) return;
            navigator.seekTo(little);
        }
    }

    // ---------------------------------------------------------------
    // Refusal gate: change eligibility honoring per-little refusal state
    // ---------------------------------------------------------------

    /**
     * Change-eligibility check that honors the refusal-mode gate.
     * When in refusal mode, only re-engages when the configured unlock
     * condition is met (any100 / both100); otherwise stays refused.
     *
     * <p>Called by {@link com.storynook.nanny.tasks.ChangeTask#evaluate} so the
     * arbiter sees the same gating as the rest of the care pipeline.
     */
    public boolean shouldChangeLittle(NannyData data, PlayerStats stats, Player little) {
        boolean needs = stats.getDiaperWetness() >= data.getChangeThreshold()
                     || stats.getDiaperFullness() >= data.getChangeThreshold();
        if (!needs) return false;

        Boolean refusing = data.getInChangeRefusal().get(little.getUniqueId());
        if (refusing == null || !refusing) return true;

        String unlockMode = unlockModeForMood(data);
        if (NannyAwarenessHelper.isRefusalUnlocked(stats.getDiaperWetness(),
                                                   stats.getDiaperFullness(),
                                                   unlockMode)) {
            data.getInChangeRefusal().put(little.getUniqueId(), false);
            data.markDirty();
            NannyChatEngine ce = manager.getChatEngine();
            if (ce != null) ce.speakIfNearby(little, "change_refused_exiting",
                    "change:refused:exit", 60_000L, NannyChatEngine.PRI_CARE);
            return true;
        }
        return false;
    }

    private String unlockModeForMood(NannyData data) {
        NannyData.MoodTier t = data.getMoodTier();
        if (t == null || t == NannyData.MoodTier.CUSTOM) t = NannyData.MoodTier.STRICT;
        String key = "Nanny_Interrupted_Change_" + t.name().charAt(0)
                + t.name().substring(1).toLowerCase() + "_Unlock";
        Object v = plugin.getGlobalConfig().get(key);
        return (v instanceof String) ? (String) v : "any100";
    }
}
