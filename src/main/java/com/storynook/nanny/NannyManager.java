package com.storynook.nanny;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.Plugin;

import net.citizensnpcs.api.CitizensAPI;

/**
 * Central orchestrator for the Nanny NPC system.
 *
 * <p>Handles the full Nanny lifecycle: loading data on startup,
 * spawning/despawning NPCs on player join/quit, handling Nanny Egg use,
 * and protecting NPCs from damage/mob targeting.
 *
 * <p>Register this class as a Bukkit listener in {@code Plugin.onEnable}.
 * Call {@link #init()} after the Citizens2 presence check.
 */
public class NannyManager implements Listener {

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    private final Plugin plugin;

    /** nannyUUID → NannyData */
    private final Map<UUID, NannyData> allNannies;

    /** nannyUUID → NannyEntity */
    private final Map<UUID, NannyEntity> activeNannies;

    /** littleUUID → List of nannyUUIDs whose little list (or owner) includes that player */
    private final Map<UUID, List<UUID>> littleToNannies;

    /**
     * Stores the spawn location chosen when a player uses an unnamed Nanny Egg.
     * Keyed by player UUID; cleared once the name is entered (see PlayerEventListener).
     */
    private final Map<UUID, Location> pendingNannyCreations;

    /** Per-Nanny event log instances. Lazily populated. */
    private final Map<UUID, NannyEventLog> eventLogs = new HashMap<>();

    private NannyCareEngine careEngine;
    private org.bukkit.scheduler.BukkitTask saveTask;
    private NannyInventoryManager inventoryManager;

    /** nannyUUID → NannyNavigator for each currently spawned Nanny. */
    private final Map<UUID, NannyNavigator> navigators = new HashMap<>();

    private NannyChatEngine chatEngine;
    private NannyReactiveListener reactiveListener;
    private MembershipProvider membershipProvider;

    /** What the Nannies know about their home areas (chests, furnaces, beds, ...). */
    private final com.storynook.nanny.home.HomeScanner homeScanner;
    /** Chest lids she has opened; closed again on shutdown and reload. */
    private final com.storynook.nanny.home.ChestLids chestLids;

    /** Furnace work: jobs, work bag and the planner inputs (one for the server). */
    private final com.storynook.nanny.house.HouseWork houseWork;

    /** What each lever and button in the Nannies' homes does (one for the server). */
    private final com.storynook.nanny.home.SwitchWatcher switchWatcher;

    /** Orders to put a little in a trap, and the traps she holds closed (one for the server). */
    private final com.storynook.nanny.house.TrapService trapService;
    /** Helps while mining: vein queue, torches, danger call-outs, bag chat (one for the server). */
    private final com.storynook.nanny.mining.MineHelp mineHelp;
    private final com.storynook.nanny.farm.FarmService farmService;
    /** The farms she is learning to build from plans (one for the server). */
    private final com.storynook.nanny.build.BuildService buildService;

    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Stores references and initialises empty maps.
     * Does NOT load data — call {@link #init()} from {@code Plugin.onEnable}
     * after the Citizens2 check.
     */
    public NannyManager(Plugin plugin) {
        this.plugin = plugin;
        this.allNannies = new HashMap<>();
        this.activeNannies = new HashMap<>();
        this.littleToNannies = new HashMap<>();
        this.pendingNannyCreations = new HashMap<>();
        this.homeScanner = new com.storynook.nanny.home.HomeScanner(plugin.getLogger());
        this.chestLids = new com.storynook.nanny.home.ChestLids(plugin);
        this.homeScanner.setLids(chestLids);
        com.storynook.nanny.home.HomeScanner.shrinkAfterDays =
                Math.max(1, plugin.getConfig().getInt("Nanny.Home_Shrink_After_Days", 7));
        // Teach the scanner what counts as a diaper, a drink or food, so her
        // memory can answer "where did I see food?" — the predicates in
        // NannyInventoryManager stay the single source of truth.
        this.homeScanner.setCategoriser(stack -> {
            if (!NannyInventoryManager.isUsableItem(stack)) return null;
            if (NannyInventoryManager.isCleanDiaper(stack)) {
                return com.storynook.nanny.home.HomeScanner.CAT_DIAPERS;
            }
            if (NannyInventoryManager.isWaterBottle(stack)) {
                return com.storynook.nanny.home.HomeScanner.CAT_WATER;
            }
            if (NannyInventoryManager.isAnyFood(stack)) {
                return com.storynook.nanny.home.HomeScanner.CAT_FOOD;
            }
            return null;
        });
        // A FURNACE carrying this custom model data is a washer, not a furnace.
        final org.bukkit.NamespacedKey washerKey = new NamespacedKey(plugin, "CustomModelData");
        // A current washer is a barrier block registered with the washer registry.
        this.homeScanner.setWasherCheck(block -> {
            if (block.getType() == org.bukkit.Material.BARRIER) {
                com.storynook.furniture.washer.WasherRegistry reg = plugin.getWasherRegistry();
                return reg != null && reg.findByBlock(block.getWorld().getName(),
                        block.getX(), block.getY(), block.getZ()) != null;
            }
            if (!(block.getState() instanceof org.bukkit.block.Furnace f)) return false;
            Integer cmd = f.getPersistentDataContainer().get(washerKey,
                    org.bukkit.persistence.PersistentDataType.INTEGER);
            return cmd != null && cmd == 626014;
        });
        // Water under an iron trapdoor is a toilet, not a water source.
        this.homeScanner.setToiletCheck(block ->
                block.getRelative(org.bukkit.block.BlockFace.UP).getType() == org.bukkit.Material.IRON_TRAPDOOR);
        this.houseWork = new com.storynook.nanny.house.HouseWork(plugin, homeScanner);
        this.switchWatcher = new com.storynook.nanny.home.SwitchWatcher(
                plugin, homeScanner, () -> getAllNannies().values());
        this.trapService = new com.storynook.nanny.house.TrapService(plugin, switchWatcher);
        this.mineHelp = new com.storynook.nanny.mining.MineHelp(plugin, this, houseWork);
        this.farmService = new com.storynook.nanny.farm.FarmService(
                plugin, homeScanner, switchWatcher, () -> getAllNannies().values());
        this.buildService = new com.storynook.nanny.build.BuildService(
                plugin, homeScanner, houseWork, farmService);
        registerHomeListeners();
    }

    // -------------------------------------------------------------------------
    // Initialisation
    // -------------------------------------------------------------------------

    /**
     * Creates the {@code nannies/} data folder if needed, loads all persisted
     * Nanny data files, and builds the little-lookup index.
     */
    public void init() {
        File nanniesDir = new File(plugin.getDataFolder(), "nannies");
        if (!nanniesDir.exists()) {
            nanniesDir.mkdirs();
        }
        loadAllNannies();
        buildLittleIndex();
        this.inventoryManager = new NannyInventoryManager(plugin);
        this.careEngine = new NannyCareEngine(plugin, this, this.inventoryManager);
        for (UUID id : allNannies.keySet()) {
            eventLogs.put(id, NannyEventLog.loadFromData(allNannies.get(id), plugin));
        }
        this.membershipProvider = plugin.buildMembershipProvider();
        this.chatEngine = new NannyChatEngine(plugin, this);
        this.chatEngine.startReminderTask();
        this.chatEngine.startAmbientTask();
        startSaveTask();
    }

    // -------------------------------------------------------------------------
    // Debounced saving
    // -------------------------------------------------------------------------

    /** Every 5 s: snapshot dirty Nannies on the main thread, write the files on an async thread. */
    private void startSaveTask() {
        stopSaveTask();
        saveTask = Bukkit.getScheduler().runTaskTimer(plugin, this::snapshotDirtyAndWriteAsync, 100L, 100L);
    }

    private void stopSaveTask() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
    }

    private void snapshotDirtyAndWriteAsync() {
        List<NannyData.SaveJob> jobs = null;
        for (NannyData d : allNannies.values()) {
            if (!d.isDirty()) continue;
            try {
                if (jobs == null) jobs = new ArrayList<>();
                jobs.add(d.prepareSave());
            } catch (RuntimeException e) {
                d.markDirty();
                plugin.getLogger().warning("[NannyManager] snapshot failed for " + d.getName() + ": " + e.getMessage());
            }
        }
        if (jobs == null || jobs.isEmpty()) return;
        final List<NannyData.SaveJob> todo = jobs;
        final File folder = plugin.getDataFolder();
        Runnable writer = () -> {
            for (NannyData.SaveJob j : todo) {
                try { j.write(folder); }
                catch (RuntimeException e) { plugin.getLogger().warning("[NannyManager] async save failed: " + e.getMessage()); }
            }
        };
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, writer);
        } catch (RuntimeException e) {
            writer.run(); // scheduler refused (plugin disabling): write now rather than lose the data
        }
    }

    /**
     * Synchronously writes every Nanny that is dirty or whose async write has not finished.
     * Main thread. Used before reload re-reads the files and on plugin disable.
     */
    public int flushPendingSync() {
        int n = 0;
        for (NannyData d : new ArrayList<>(allNannies.values())) {
            if (!d.needsFlush()) continue;
            try {
                d.save(plugin.getDataFolder());
                n++;
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] flush failed for " + d.getName() + ": " + e.getMessage());
            }
        }
        return n;
    }

    private boolean homeListenersRegistered = false;

    /**
     * Registers the listeners that keep her home knowledge current (placed and broken
     * blocks, and what levers and buttons do). Called once from the constructor.
     */
    private void registerHomeListeners() {
        if (homeListenersRegistered) return;
        homeListenersRegistered = true;
        // The home block listener reads
        // the live Nanny list through a supplier so it survives reloads.
        try {
            plugin.getServer().getPluginManager().registerEvents(
                    new com.storynook.nanny.home.HomeBlockListener(homeScanner, () -> getAllNannies().values()),
                    plugin);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[NannyManager] failed to register home block listener: "
                    + e.getMessage());
        }

        // Mining help watches ore being broken so she can dig out the rest of the vein.
        try {
            plugin.getServer().getPluginManager().registerEvents(mineHelp, plugin);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[NannyManager] failed to register mining help: "
                    + e.getMessage());
        }

        // Farms are learned by watching a switch for a few seconds.
        try {
            plugin.getServer().getPluginManager().registerEvents(farmService, plugin);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[NannyManager] failed to register farm service: "
                    + e.getMessage());
        }

        // The switch watcher learns what each lever and button does; it is
        // registered once, like the home block listener.
        try {
            plugin.getServer().getPluginManager().registerEvents(switchWatcher, plugin);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[NannyManager] failed to register switch watcher: "
                    + e.getMessage());
        }
    }

    /** Plugin disable: stop the save task, then flush everything pending synchronously. */
    public void shutdown() {
        chestLids.closeAll();
        stopSaveTask();
        int n = flushPendingSync();
        if (n > 0) plugin.getLogger().info("[NannyManager] shutdown: flushed " + n + " nanny file(s)");
    }

    /**
     * Safe reload for {@code /nanny reload}. Runs on the main thread.
     *
     * <p>Order of operations:
     * <ol>
     *   <li>Save every in-memory {@link NannyData} to disk so nothing changed
     *       since the last save is lost.</li>
     *   <li>Despawn every active Nanny (which stops the old care engine when
     *       the last one goes away) and shut down its floating icons.</li>
     *   <li>Shut down the old chat engine (cancels its repeating tasks and
     *       its AI executor).</li>
     *   <li>{@link #init()} — reloads config-dependent state and all Nanny
     *       data from disk, creating fresh helper objects.</li>
     *   <li>Re-register the new chat engine as a Bukkit listener (the old one
     *       was registered once in {@code Plugin.onEnable}).</li>
     *   <li>Re-run the join logic for every online player so their Nannies
     *       respawn against the fresh data.</li>
     * </ol>
     */
    public void reload() {
        chestLids.closeAll(); // no lid stays open across a reload
        // (a) Persist everything currently in memory first.
        int saved = 0;
        for (NannyData data : allNannies.values()) {
            try {
                data.save(plugin.getDataFolder());
                saved++;
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] reload: failed to save "
                        + data.getName() + ": " + e.getMessage());
            }
        }

        // (b) Despawn every active Nanny. despawnNanny() stops the care engine
        // when the last Nanny goes away; call stop()/shutdownIcons() anyway in
        // case nothing was active or an exception interrupted the loop.
        for (UUID nannyUUID : new ArrayList<>(activeNannies.keySet())) {
            try {
                despawnNanny(nannyUUID);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] reload: failed to despawn "
                        + nannyUUID + ": " + e.getMessage());
            }
        }
        // Despawn above marked locations dirty; write them before init() re-reads the files.
        flushPendingSync();
        if (careEngine != null) {
            try {
                careEngine.stop();
                careEngine.shutdownIcons();
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] reload: failed to stop care engine: "
                        + e.getMessage());
            }
        }

        // (c) Stop the old chat engine's repeating tasks (and its AI executor).
        if (chatEngine != null) {
            try {
                chatEngine.shutdown();
                // The old engine is a registered listener: without this it would keep
                // handling chat next to the new one and every reply would be doubled.
                org.bukkit.event.HandlerList.unregisterAll(chatEngine);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] reload: failed to shut down chat engine: "
                        + e.getMessage());
            }
        }

        // (d) Reload config-dependent state and data from disk. init() creates
        // NEW helper objects (care engine, inventory manager, chat engine, ...).
        init();

        // (e) The new chat engine is a Bukkit listener; Plugin.onEnable only
        // registered the original one, so swap the registration over.
        if (chatEngine != null) {
            try {
                plugin.getServer().getPluginManager().registerEvents(chatEngine, plugin);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] reload: failed to register new chat engine: "
                        + e.getMessage());
            }
        }


        // (f) Re-run the join logic for every online player so their Nannies
        // respawn against the freshly loaded data.
        int respawned = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                reattachingAfterReload = true;
                try { handleJoin(player); } finally { reattachingAfterReload = false; }
                respawned++;
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyManager] reload: failed to re-arm Nannies for "
                        + player.getName() + ": " + e.getMessage());
            }
        }

        plugin.getLogger().info("[NannyManager] reload: saved " + saved
                + " nanny file(s), respawned for " + respawned + " online player(s)");

        com.storynook.debug.TestEvents.event("nanny_reload", "-",
                "saved", String.valueOf(saved),
                "players", String.valueOf(respawned));
    }

    /**
     * Scans all {@code .yml} files in {@code <dataFolder>/nannies/}, parses
     * each filename as a UUID, and loads the corresponding {@link NannyData}.
     */
    private void loadAllNannies() {
        File nanniesDir = new File(plugin.getDataFolder(), "nannies");
        File[] files = nanniesDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            plugin.getLogger().info("[NannyManager] No nanny data files found.");
            return;
        }
        for (File file : files) {
            String fileName = file.getName();
            String uuidStr = fileName.substring(0, fileName.length() - 4); // strip ".yml"
            UUID nannyUUID;
            try {
                nannyUUID = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("[NannyManager] Skipping invalid nanny file: " + fileName);
                continue;
            }
            NannyData data = NannyData.load(nannyUUID, plugin.getDataFolder(), plugin);
            if (data != null) {
                allNannies.put(nannyUUID, data);
                // Backfill: the owner is the Nanny's little by default. Older
                // Nannies created before this rule shipped have littles: [].
                UUID ownerUUID = data.getOwnerUUID();
                if (ownerUUID != null && !data.getLittles().contains(ownerUUID)) {
                    data.getLittles().add(ownerUUID);
                    data.save(plugin.getDataFolder());
                    plugin.getLogger().info("[NannyManager] Backfilled owner "
                            + ownerUUID + " as little of " + data.getName());
                }
            }
        }
        plugin.getLogger().info("[NannyManager] Loaded " + allNannies.size() + " nanny data file(s).");
    }

    /**
     * Clears and rebuilds {@link #littleToNannies} from the current
     * {@link #allNannies} map.
     */
    private void buildLittleIndex() {
        littleToNannies.clear();
        for (NannyData data : allNannies.values()) {
            UUID nannyUUID = data.getNannyUUID();

            // Index owner
            addToIndex(littleToNannies, data.getOwnerUUID(), nannyUUID);

            // Index each little (the owner is usually one of them: never list a Nanny twice)
            for (UUID littleUUID : data.getLittles()) {
                addToIndex(littleToNannies, littleUUID, nannyUUID);
            }
        }
    }

    /** Adds the Nanny to the little's list unless she is already there. */
    static void addToIndex(Map<UUID, List<UUID>> index, UUID little, UUID nanny) {
        List<UUID> list = index.computeIfAbsent(little, k -> new ArrayList<>());
        if (!list.contains(nanny)) list.add(nanny);
    }

    /** The list without repeats, in the same order. */
    static List<UUID> distinct(List<UUID> ids) {
        return new ArrayList<>(new java.util.LinkedHashSet<>(ids));
    }

    // -------------------------------------------------------------------------
    // Event handlers
    // -------------------------------------------------------------------------

    /**
     * On player join:
     * <ol>
     *   <li>If the player is an owner, mark {@code lastOwnerSeen} and clear dormancy.</li>
     *   <li>Spawn any non-dormant Nanny whose owner or little list includes this player.</li>
     *   <li>Notify the player of dormant Nannies where they are a little (not owner)
     *       if the owner has been absent too long.</li>
     * </ol>
     */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        handleJoin(event.getPlayer());
    }

    /**
     * The join-time Nanny work: refresh membership, update owner presence,
     * spawn/re-arm Nannies for this player, send dormancy warnings, and fire
     * the greeting. Extracted from {@link #onPlayerJoin} so {@link #reload()}
     * can re-run the exact same logic for every online player.
     */
    /** True only while reload() is re-attaching online players. Main thread only. */
    private boolean reattachingAfterReload = false;

    private void handleJoin(Player player) {
        if (membershipProvider != null) {
            membershipProvider.refresh(player.getUniqueId());
        }
        UUID playerUUID = player.getUniqueId();

        Object timeoutObj = plugin.getGlobalConfig().getOrDefault("Nanny_Owner_Timeout_Days", 14L);
        long timeoutDays = (timeoutObj instanceof Number) ? ((Number) timeoutObj).longValue() : 14L;

        for (NannyData data : allNannies.values()) {
            boolean isOwner = data.getOwnerUUID().equals(playerUUID);
            boolean isLittle = data.getLittles().contains(playerUUID);

            // Step 1: Update owner presence and clear dormancy
            if (isOwner) {
                data.setLastOwnerSeen(LocalDateTime.now());
                data.setDormant(false);
                data.markDirty();
            }

            // Step 2: Spawn if the player is owner or little and Nanny is not dormant
            if ((isOwner || isLittle) && !data.isDormant()) {
                spawnNanny(data, resolveSpawnLocation(data, player));

                UUID joinNannyUUID = data.getNannyUUID();
                NannyEntity nannyEntity = activeNannies.get(joinNannyUUID);

                // Re-engage follow if the Nanny was set to follow her owner.
                // Spawn alone doesn't set a Citizens entity-follow target, so without
                // this she'd just stand next to wherever she spawned.
                // Defer 10 ticks: Citizens spawn is not fully live the same tick we
                // call NPC.spawn() — calling setTarget too early silently no-ops, so
                // the player has to manually toggle follow off/on to take effect.
                plugin.getLogger().info("[NannyManager] join: " + player.getName()
                        + " followMode=" + data.isFollowMode()
                        + " isOwner=" + isOwner
                        + " nannyEntity=" + (nannyEntity != null));
                if (data.isFollowMode() && isOwner && nannyEntity != null) {
                    org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        NannyEntity ent = activeNannies.get(joinNannyUUID);
                        if (ent == null || !ent.isSpawned()) {
                            plugin.getLogger().info("[NannyManager] deferred follow: nanny not spawned (skipping)");
                            return;
                        }
                        if (!player.isOnline()) {
                            plugin.getLogger().info("[NannyManager] deferred follow: player offline (skipping)");
                            return;
                        }
                        // Teleport close if far away — Citizens follow has range limits and
                        // can fail to pathfind across long distances or world boundaries.
                        Location nannyLoc = ent.getLocation();
                        Location playerLoc = player.getLocation();
                        boolean crossWorld = nannyLoc == null
                                || nannyLoc.getWorld() == null
                                || !nannyLoc.getWorld().equals(playerLoc.getWorld());
                        double distSq = crossWorld
                                ? Double.MAX_VALUE
                                : nannyLoc.distanceSquared(playerLoc);
                        if (crossWorld || distSq > 64.0) {  // 8 blocks away
                            ent.teleportTo(playerLoc);
                            plugin.getLogger().info("[NannyManager] deferred follow: teleported to player ("
                                    + (crossWorld ? "cross-world" : "dist=" + Math.sqrt(distSq)) + ")");
                        }
                        NannyNavigator nav = navigators.get(joinNannyUUID);
                        if (nav != null) {
                            nav.setFollowTarget(player);
                            plugin.getLogger().info("[NannyManager] deferred follow: setFollowTarget("
                                    + player.getName() + ") fired");
                        }
                    }, 10L);
                }

                // Phase 3: seek the joining player if they are far from the Nanny
                if (data.isSeekEnabled() && !data.isFollowMode()
                        && nannyEntity != null && nannyEntity.isSpawned()) {
                    Location nannyLoc = nannyEntity.getLocation();
                    if (nannyLoc != null) {
                        boolean differentWorld = !nannyLoc.getWorld().equals(player.getWorld());
                        double distSq = differentWorld ? Double.MAX_VALUE
                                : nannyLoc.distanceSquared(player.getLocation());
                        if (distSq > 100.0) {
                            if (differentWorld) {
                                nannyEntity.teleportTo(player.getLocation());
                            }
                            NannyNavigator nav = navigators.get(joinNannyUUID);
                            if (nav != null) nav.seekTo(player);
                        }
                    }
                }
            }

            // Step 3: Dormancy warning for littles (not owner)
            if (isLittle && !isOwner) {
                long daysSinceOwner = ChronoUnit.DAYS.between(
                        data.getLastOwnerSeen(), LocalDateTime.now());
                if (daysSinceOwner > timeoutDays) {
                    data.setDormant(true);
                    data.markDirty();
                    player.sendMessage(ChatColor.YELLOW + "[Nanny] " + data.getName()
                            + " is inactive — her owner has been away too long.");
                }
            }
        }

        // Step 4: greeting line — fire once Nanny has settled and player is past the join screen.
        // For AI-tier Nannies: route through fireTriggers as a synthetic "just joined" event so
        // the greeting reflects current behavior context (score, active punishments, etc.) and
        // varies naturally rather than repeating the same canned line.
        final Player joinPlayer = player;
        // No greeting when this is /nanny reload re-attaching players who never left
        // (on the AI tier a greeting is a paid model call).
        final boolean greet = !reattachingAfterReload;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!greet) return;
            if (!joinPlayer.isOnline() || chatEngine == null) return;
            boolean anyAi = false;
            for (NannyData d : allNannies.values()) {
                if (d.getChatTier() == NannyData.ChatTier.AI
                        && d.getOwnerUUID().equals(joinPlayer.getUniqueId())) {
                    anyAi = true;
                    break;
                }
            }
            if (anyAi) {
                chatEngine.fireSynthetic(joinPlayer, "*has just logged back in — give them a brief in-character greeting that reflects the current state of your relationship*");
            } else {
                chatEngine.speakIfNearby(joinPlayer, "greeting",
                        "lifecycle_greeting", 60_000L,
                        NannyChatEngine.PRI_LIFECYCLE);
            }
        }, 20L);
    }

    /**
     * When a player crosses into a new world, follow them across with active Nannies
     * that have follow or seek mode on. One teleport per world change avoids the
     * tick-loop flicker that came from the care engine retrying navigation cross-world.
     */
    @EventHandler
    public void onPlayerChangedWorld(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        UUID playerUUID = player.getUniqueId();
        for (NannyData data : allNannies.values()) {
            if (data.isDormant()) continue;
            boolean isOwner = data.getOwnerUUID().equals(playerUUID);
            boolean isLittle = data.getLittles().contains(playerUUID);
            if (!isOwner && !isLittle) continue;
            if (!data.isFollowMode() && !data.isSeekEnabled()) continue;

            NannyEntity entity = activeNannies.get(data.getNannyUUID());
            if (entity == null || !entity.isSpawned()) continue;
            Location here = entity.getLocation();
            if (here == null || here.getWorld().equals(player.getWorld())) continue;
            entity.teleportTo(player.getLocation());
            // Re-engage entity-follow so Citizens resumes walking with the player
            // after the cross-world teleport (Citizens may drop the target).
            if (data.isFollowMode()) {
                NannyNavigator nav = navigators.get(data.getNannyUUID());
                if (nav != null) nav.setFollowTarget(player);
            }
        }
    }

    /** A little who dies no longer has a "use your diaper" order. */
    @EventHandler
    public void onLittleDied(org.bukkit.event.entity.PlayerDeathEvent event) {
        UseDiaperOrderWiring.onLeft(event.getEntity().getUniqueId(), UseDiaperOrder.ClearReason.DIED);
    }

    /** A little who goes to bed no longer has a "use your diaper" order. */
    @EventHandler
    public void onLittleToBed(org.bukkit.event.player.PlayerBedEnterEvent event) {
        UseDiaperOrderWiring.onLeft(event.getPlayer().getUniqueId(), UseDiaperOrder.ClearReason.ASLEEP);
    }

    /**
     * On player quit: despawn any active Nanny whose owner AND all littles are
     * now fully offline.
     */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID quittingUUID = event.getPlayer().getUniqueId();
        com.storynook.effects.PlayerSlow.forget(event.getPlayer());
        UseDiaperOrderWiring.onLeft(quittingUUID, UseDiaperOrder.ClearReason.LEFT);

        // Collect UUIDs still online after this player leaves
        // (PlayerQuitEvent fires before the player is removed from online list
        //  on some versions, so we explicitly exclude the quitting player)
        List<UUID> stillOnline = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.getUniqueId().equals(quittingUUID)) {
                stillOnline.add(online.getUniqueId());
            }
        }

        // Work on a snapshot of the keys to avoid ConcurrentModificationException
        for (UUID nannyUUID : new ArrayList<>(activeNannies.keySet())) {
            NannyData data = allNannies.get(nannyUUID);
            if (data == null) {
                continue;
            }

            boolean anyRelevantOnline = false;

            // Check owner
            if (stillOnline.contains(data.getOwnerUUID())) {
                anyRelevantOnline = true;
            }

            // Check littles
            if (!anyRelevantOnline) {
                for (UUID littleUUID : data.getLittles()) {
                    if (stillOnline.contains(littleUUID)) {
                        anyRelevantOnline = true;
                        break;
                    }
                }
            }

            if (!anyRelevantOnline) {
                despawnNanny(nannyUUID);
            }
        }
    }

    /**
     * Handles right-clicking with a Nanny Egg item to create a new Nanny.
     */
    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.RIGHT_CLICK_AIR) {
            return;
        }

        ItemStack heldItem = event.getItem();
        if (heldItem == null || !heldItem.hasItemMeta()) {
            return;
        }

        ItemMeta meta = heldItem.getItemMeta();
        NamespacedKey nannyEggKey = new NamespacedKey(plugin, "nanny_egg");
        if (!meta.getPersistentDataContainer().has(nannyEggKey, PersistentDataType.BYTE)) {
            return;
        }

        // It's a Nanny Egg — take control from here
        event.setCancelled(true);
        Player player = event.getPlayer();

        // Check: player already owns a Nanny
        boolean alreadyOwns = allNannies.values().stream()
                .anyMatch(d -> d.getOwnerUUID().equals(player.getUniqueId()));
        if (alreadyOwns) {
            player.sendMessage(ChatColor.RED + "You already have a Nanny.");
            return;
        }

        // Check: server Nanny cap
        Object capObj = plugin.getGlobalConfig().getOrDefault("Nanny_Max_Server_Nannies", 50);
        int cap = (capObj instanceof Number) ? ((Number) capObj).intValue() : 50;
        if (allNannies.size() >= cap) {
            player.sendMessage(ChatColor.RED + "The server's Nanny limit has been reached.");
            return;
        }

        // Determine spawn location (block face if RIGHT_CLICK_BLOCK, else player location)
        Location spawnLocation = (event.getClickedBlock() != null)
                ? event.getClickedBlock().getLocation().add(0.5, 1, 0.5)
                : player.getLocation();

        // Determine Nanny name from item display name. The egg's display name
        // carries a colour code (ChatColor.GOLD + "Nanny Egg"), so compare the
        // stripped name; pass the original (coloured) name to createNanny.
        String displayName = meta.hasDisplayName() ? meta.getDisplayName() : null;
        String plainName = displayName == null ? null : ChatColor.stripColor(displayName).trim();
        if (plainName != null && !plainName.isEmpty() && !plainName.equalsIgnoreCase("Nanny Egg")) {
            // Named egg — create immediately
            createNanny(player, displayName, spawnLocation);
        } else {
            // Unnamed egg — prompt player for a name
            pendingNannyCreations.put(player.getUniqueId(), spawnLocation);
            plugin.setAwaitingInput(player.getUniqueId(), "nannyName");
            player.sendMessage(ChatColor.GOLD + "What would you like to name your Nanny? Type in chat.");
        }
    }

    /**
     * Cancels damage to any of our active Nanny NPCs.
     */
    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (!plugin.citizensEnabled) {
            return;
        }
        if (!CitizensAPI.getNPCRegistry().isNPC(event.getEntity())) {
            return;
        }
        boolean isOurNanny = activeNannies.values().stream()
                .anyMatch(e -> event.getEntity().equals(e.getNpcEntity()));
        if (isOurNanny) {
            event.setCancelled(true);
        }
    }

    /**
     * Right-clicking a Nanny NPC opens the {@code /nanny settings} menu,
     * but only for that Nanny's owner. Non-owners get the default Citizens
     * interaction (which is no-op for our NPCs).
     */
    @EventHandler
    public void onNannyRightClick(net.citizensnpcs.api.event.NPCRightClickEvent event) {
        if (!plugin.citizensEnabled) return;
        Player clicker = event.getClicker();
        if (clicker == null) return;
        net.citizensnpcs.api.npc.NPC clickedNpc = event.getNPC();
        if (clickedNpc == null) return;
        for (NannyEntity entity : activeNannies.values()) {
            if (clickedNpc.equals(entity.getNpc())) {
                NannyData data = entity.getData();
                if (data != null && data.getOwnerUUID().equals(clicker.getUniqueId())) {
                    com.storynook.menus.NannyMenu.open(clicker, plugin);
                } else if (data != null && data.getLittles().contains(clicker.getUniqueId())) {
                    // A little cannot open her settings, but can join or leave her private chat room.
                    com.storynook.menus.NannyMenu.openRoom(clicker, plugin, data);
                }
                return;
            }
        }
    }

    /**
     * Prevents mobs from targeting any of our active Nanny NPCs.
     */
    @EventHandler
    public void onEntityTarget(EntityTargetEvent event) {
        if (!plugin.citizensEnabled) {
            return;
        }
        if (event.getTarget() == null) {
            return;
        }
        if (!CitizensAPI.getNPCRegistry().isNPC(event.getTarget())) {
            return;
        }
        boolean isOurNanny = activeNannies.values().stream()
                .anyMatch(e -> event.getTarget().equals(e.getNpcEntity()));
        if (isOurNanny) {
            event.setCancelled(true);
        }
    }

    // -------------------------------------------------------------------------
    // Spawn / despawn helpers
    // -------------------------------------------------------------------------

    /**
     * Picks the spawn location for a Nanny on player join.
     * Prefers last-known position, then home, then the joining player's location.
     */
    private Location resolveSpawnLocation(NannyData data, Player player) {
        String lastWorldName = data.getLastWorld();
        if (lastWorldName != null && !lastWorldName.isEmpty()) {
            org.bukkit.World w = Bukkit.getWorld(lastWorldName);
            if (w != null) {
                return new Location(w, data.getLastX(), data.getLastY(), data.getLastZ());
            }
        }
        String homeWorldName = data.getHomeWorld();
        if (homeWorldName != null && !homeWorldName.isEmpty()) {
            org.bukkit.World w = Bukkit.getWorld(homeWorldName);
            if (w != null) {
                return new Location(w, data.getHomeX(), data.getHomeY(), data.getHomeZ());
            }
        }
        return player.getLocation();
    }

    /**
     * Spawns a Citizens2 NPC for the given Nanny at the specified location.
     * No-ops if the Nanny is already active or if Citizens2 is unavailable.
     */
    private void spawnNanny(NannyData data, Location location) {
        UUID nannyUUID = data.getNannyUUID();
        if (activeNannies.containsKey(nannyUUID)) {
            return; // already spawned
        }
        if (!plugin.citizensEnabled) {
            return;
        }

        NannyEntity entity = new NannyEntity(data, plugin);
        entity.spawn(location);
        activeNannies.put(nannyUUID, entity);

        // Phase 3: create and start a navigator for this Nanny
        NannyNavigator navigator = new NannyNavigator(plugin, entity, this, data);
        navigators.put(nannyUUID, navigator);
        navigator.start();

        // Ensure an event log instance exists for this Nanny
        eventLogs.computeIfAbsent(nannyUUID, k -> NannyEventLog.loadFromData(data, plugin));

        // Start the care engine on the first active Nanny
        if (activeNannies.size() == 1 && careEngine != null) {
            careEngine.start();
        }

        plugin.getLogger().info("[NannyManager] Spawned Nanny: " + data.getName());
    }

    /**
     * Despawns the Citizens2 NPC for the given Nanny UUID and removes it
     * from the active map.
     */
    private void despawnNanny(UUID nannyUUID) {
        NannyEntity entity = activeNannies.remove(nannyUUID);
        NannyNavigator navigator = navigators.remove(nannyUUID);
        homeScanner.forget(nannyUUID);
        houseWork.forget(nannyUUID);
        switchWatcher.forget(nannyUUID);
        trapService.forget(nannyUUID);
        mineHelp.forget(nannyUUID);
        farmService.forget(nannyUUID);
        buildService.forget(nannyUUID);
        com.storynook.nanny.Protection.forget(nannyUUID);
        UseDiaperOrderWiring.onNannyGone(plugin, nannyUUID);
        if (careEngine != null) careEngine.forgetFarmRun(nannyUUID);
        if (navigator != null) {
            navigator.stop();
        }
        if (entity == null) {
            return;
        }
        // Snapshot last location before despawn so the next spawn can restore it
        NannyData data = allNannies.get(nannyUUID);
        if (data != null) {
            Location here = entity.getLocation();
            if (here != null && here.getWorld() != null) {
                data.setLastWorld(here.getWorld().getName());
                data.setLastX(here.getX());
                data.setLastY(here.getY());
                data.setLastZ(here.getZ());
                data.markDirty();
            }
        }
        entity.despawn();

        // Drop any floating "out of ..." icon for this Nanny.
        if (careEngine != null && careEngine.getNeedIcon() != null) {
            careEngine.getNeedIcon().clear(nannyUUID);
        }
        // Forget her active task, injected tasks and failure cooldowns.
        if (careEngine != null) {
            careEngine.forgetNanny(nannyUUID);
        }

        // Stop the care engine when no Nannies are left active
        if (activeNannies.isEmpty() && careEngine != null) {
            careEngine.stop();
        }

        String name = (data != null) ? data.getName() : nannyUUID.toString();
        plugin.getLogger().info("[NannyManager] Despawned Nanny: " + name);
    }

    // -------------------------------------------------------------------------
    // Public API — called by NannyCommand, NannyMenu, PlayerEventListener
    // -------------------------------------------------------------------------

    /**
     * Creates a brand-new Nanny owned by {@code owner}, saves it, and spawns it.
     * Also consumes one Nanny Egg from the owner's main hand.
     *
     * @param owner         the player who used the egg
     * @param name          the chosen Nanny name
     * @param spawnLocation where to spawn the Nanny
     */
    public void createNanny(Player owner, String name, Location spawnLocation) {
        UUID nannyUUID = UUID.randomUUID();
        NannyData data = new NannyData(nannyUUID, owner.getUniqueId(), name, plugin);

        // Store home location
        if (spawnLocation.getWorld() != null) {
            data.setHomeWorld(spawnLocation.getWorld().getName());
        }
        data.setHomeX(spawnLocation.getX());
        data.setHomeY(spawnLocation.getY());
        data.setHomeZ(spawnLocation.getZ());

        // The owner is the Nanny's little by default — she exists to take care
        // of them. Owners who want to be a pure caregiver can toggle themselves
        // off via the menu Littles tab.
        data.getLittles().add(owner.getUniqueId());

        data.save(plugin.getDataFolder());
        allNannies.put(nannyUUID, data);

        // Update little index for owner
        addToIndex(littleToNannies, owner.getUniqueId(), nannyUUID);

        spawnNanny(data, spawnLocation);
        owner.sendMessage(ChatColor.GOLD + "Your Nanny " + name + " has been summoned!");

        // Consume one egg from main hand
        ItemStack held = owner.getInventory().getItemInMainHand();
        if (held != null && held.getAmount() > 1) {
            held.setAmount(held.getAmount() - 1);
        } else {
            owner.getInventory().setItemInMainHand(null);
        }
    }

    /** True when any of this little's Nannies has a punishment running on them (see DisciplineDispatcher.punishmentRunning). Cheap; in memory. */
    public boolean underPunishment(UUID little) {
        if (little == null || disciplineDispatcher == null) return false;
        Player p = org.bukkit.Bukkit.getPlayer(little);
        if (p == null) return false;
        for (NannyData data : allNannies.values()) {
            if (data.getLittles().contains(little) && disciplineDispatcher.punishmentRunning(data, p)) return true;
        }
        return false;
    }

    /**
     * Returns the {@link NannyData} whose owner UUID matches, or {@code null}.
     */
    public NannyData getNannyForOwner(UUID ownerUUID) {
        for (NannyData data : allNannies.values()) {
            if (data.getOwnerUUID().equals(ownerUUID)) {
                return data;
            }
        }
        return null;
    }

    /**
     * Adds a little to the specified Nanny, updates the index, and saves.
     */
    public void addLittle(UUID nannyUUID, UUID littleUUID) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) {
            return;
        }
        if (!data.getLittles().contains(littleUUID)) {
            data.getLittles().add(littleUUID);
        }
        addToIndex(littleToNannies, littleUUID, nannyUUID);
        data.save(plugin.getDataFolder());
    }

    /**
     * Removes a little from the specified Nanny, updates the index, and saves.
     */
    public void removeLittle(UUID nannyUUID, UUID littleUUID) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) {
            return;
        }
        data.getLittles().remove(littleUUID);
        PermissionWiring.clearHerNos(plugin, data, littleUUID);   // released: her no's end with it
        UseDiaperOrderWiring.onReleased(plugin, data, littleUUID);

        List<UUID> nannyList = littleToNannies.get(littleUUID);
        if (nannyList != null) {
            nannyList.remove(nannyUUID);
        }
        data.save(plugin.getDataFolder());
    }

    /**
     * Despawns the Nanny, removes it from all in-memory maps, deletes its
     * YAML file, and rebuilds the little index.
     */
    public void deleteNanny(UUID nannyUUID) {
        despawnNanny(nannyUUID);
        NannyData data = allNannies.remove(nannyUUID);
        if (data != null) {
            new NannyEntity(data, plugin).destroyNpc(); // the Citizens NPC would otherwise stay registered for ever
            data.markDeleted(); // pending async writes must not recreate the file
            File nannyFile = new File(plugin.getDataFolder(),
                    "nannies/" + nannyUUID.toString() + ".yml");
            synchronized (NannyData.fileLock(nannyUUID)) {
                if (nannyFile.exists()) {
                    nannyFile.delete();
                }
            }
        }
        buildLittleIndex();
    }

    /**
     * Delegates to the active {@link NannyEntity} to enable or disable
     * follow mode for the given little.
     */
    public void setFollowMode(UUID nannyUUID, boolean follow, Player little) {
        NannyData data = allNannies.get(nannyUUID);
        NannyNavigator navigator = navigators.get(nannyUUID);

        if (follow && little != null && data != null && inventoryManager != null) {
            inventoryManager.prepareFollowSupplies(data);
        }

        if (navigator != null) {
            if (follow && little != null) {
                navigator.setFollowTarget(little);
            } else {
                navigator.cancelNavigation();
            }
        } else {
            // Fallback: Citizens2 absent or Nanny not yet spawned
            NannyEntity entity = activeNannies.get(nannyUUID);
            if (entity != null) {
                entity.setFollowMode(follow, little);
            }
        }
    }

    /**
     * Updates the Nanny's display name, saves, and notifies the active entity.
     */
    public void updateNannyName(UUID nannyUUID, String name) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) {
            return;
        }
        data.setName(name);
        data.save(plugin.getDataFolder());
        NannyEntity entity = activeNannies.get(nannyUUID);
        if (entity != null) {
            entity.updateName(name);
        }
    }

    /**
     * Updates the Nanny's skin, saves, and notifies the active entity.
     */
    public void updateNannySkin(UUID nannyUUID, String skinName) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) {
            return;
        }
        data.setSkinUrl(skinName);
        data.save(plugin.getDataFolder());
        NannyEntity entity = activeNannies.get(nannyUUID);
        if (entity != null) {
            entity.updateSkin(skinName);
        }
    }

    /**
     * Updates the Nanny's home location and marks it as explicitly set by
     * the owner. The "explicitly set" flag is consulted by the leash
     * discipline — auto-defaulted spawn coordinates do not count.
     */
    public void setHome(UUID nannyUUID, Location location) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) {
            return;
        }
        if (location.getWorld() != null) {
            data.setHomeWorld(location.getWorld().getName());
        }
        data.setHomeX(location.getX());
        data.setHomeY(location.getY());
        data.setHomeZ(location.getZ());
        data.setHomeSet(true);
        if (homeScanner != null) homeScanner.resetArea(data);
        data.save(plugin.getDataFolder());
    }

    /**
     * Clears the "home set" flag. The stored coordinates are retained (so a
     * future re-set picks up where the player was), but the leash discipline
     * and any home-set-gated feature will refuse to act until the owner
     * calls {@link #setHome} again.
     */
    public void clearHome(UUID nannyUUID) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) {
            return;
        }
        data.setHomeSet(false);
        data.save(plugin.getDataFolder());
    }

    /**
     * Releases an active leash on the given little held by the given Nanny.
     * Logs UNLEASHED_WARD and persists. No-op if the little isn't currently leashed by this Nanny.
     */
    public void releaseLeash(UUID nannyUUID, UUID littleUUID) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null || littleUUID == null) return;
        Long until = data.getLeashedUntil().remove(littleUUID);
        if (until == null) return;
        data.markPunishmentEnded(littleUUID, "LEASH_WARD", System.currentTimeMillis());   // the rest counts from here
        Player little = Bukkit.getPlayer(littleUUID);
        if (little != null && little.isOnline()) {
            little.sendMessage(org.bukkit.ChatColor.GREEN + "["
                    + data.getName() + "] You may roam freely again.");
        }
        NannyEventLog log = getEventLog(nannyUUID);
        if (log != null) log.log(NannyEventLog.NannyEventType.UNLEASHED_WARD, littleUUID, "released");
    }

    /**
     * @return true if any Nanny on the server is currently holding an active
     *         (un-expired) leash on this player.
     */
    public boolean isLittleLeashedAnywhere(UUID littleUUID) {
        if (littleUUID == null) return false;
        for (NannyData d : allNannies.values()) {
            if (d.isLeashed(littleUUID)) return true;
        }
        return false;
    }

    /**
     * Teleports the active Nanny NPC to the given player's location.
     */
    public void summonToPlayer(UUID nannyUUID, Player player) {
        NannyEntity entity = activeNannies.get(nannyUUID);
        if (entity != null) {
            entity.teleportTo(player.getLocation());
            if (chatEngine != null && player != null) {
                // 10-tick delay so the teleport settles and the line broadcasts from her new spot
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) {
                        chatEngine.speakIfNearby(player, "nanny_summoned",
                                "lifecycle:summoned", 30_000L,
                                NannyChatEngine.PRI_LIFECYCLE);
                    }
                }, 10L);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Map accessors
    // -------------------------------------------------------------------------

    /** Returns an unmodifiable view of all loaded Nanny data. */
    public Map<UUID, NannyData> getAllNannies() {
        return Collections.unmodifiableMap(allNannies);
    }

    /** Returns an unmodifiable view of currently active (spawned) Nannies. */
    public Map<UUID, NannyEntity> getActiveNannies() {
        return Collections.unmodifiableMap(activeNannies);
    }

    /** Returns the little-to-nannies lookup map. */
    public Map<UUID, List<UUID>> getLittleToNannies() {
        return littleToNannies;
    }

    /**
     * Returns the pending-creation map so that {@code PlayerEventListener}
     * can complete a Nanny creation after the player types a name.
     */
    public Map<UUID, Location> getPendingNannyCreations() {
        return pendingNannyCreations;
    }

    public NannyCareEngine getCareEngine() {
        return careEngine;
    }

    public NannyInventoryManager getInventoryManager() {
        return inventoryManager;
    }

    public NannyNavigator getNavigator(UUID nannyUUID) {
        return navigators.get(nannyUUID);
    }

    /**
     * Lazily fetches (or loads) the per-Nanny event log. Returns {@code null}
     * if no NannyData exists for the given UUID.
     */
    public NannyEventLog getEventLog(UUID nannyUUID) {
        NannyData data = allNannies.get(nannyUUID);
        if (data == null) return null;
        return eventLogs.computeIfAbsent(nannyUUID, k -> NannyEventLog.loadFromData(data, plugin));
    }

    public NannyChatEngine getChatEngine() {
        return chatEngine;
    }

    /** The furnace work service shared by every Nanny. */
    public com.storynook.nanny.house.HouseWork getHouseWork() {
        return houseWork;
    }

    /** The home knowledge scanner shared by every Nanny. */
    public com.storynook.nanny.home.HomeScanner getHomeScanner() {
        return homeScanner;
    }

    /** The switch watcher shared by every Nanny. */
    public com.storynook.nanny.home.SwitchWatcher getSwitchWatcher() {
        return switchWatcher;
    }

    /** The trap orders and holds shared by every Nanny. */
    public com.storynook.nanny.house.TrapService getTrapService() {
        return trapService;
    }

    /** Farms she knows and keeps, shared by every Nanny. */
    public com.storynook.nanny.farm.FarmService getFarmService() {
        return farmService;
    }

    /** The farms she is learning to build from plans, shared by every Nanny. */
    public com.storynook.nanny.build.BuildService getBuildService() {
        return buildService;
    }

    /** Mining help shared by every Nanny. */
    public com.storynook.nanny.mining.MineHelp getMineHelp() {
        return mineHelp;
    }

    public NannyReactiveListener getReactiveListener() {
        return reactiveListener;
    }

    public void setReactiveListener(NannyReactiveListener listener) {
        this.reactiveListener = listener;
    }

    private BehaviorScoreboard behaviorScoreboard;
    public BehaviorScoreboard getBehaviorScoreboard() { return behaviorScoreboard; }
    public void setBehaviorScoreboard(BehaviorScoreboard sb) { this.behaviorScoreboard = sb; }

    private DisciplineDispatcher disciplineDispatcher;
    public DisciplineDispatcher getDisciplineDispatcher() { return disciplineDispatcher; }
    public void setDisciplineDispatcher(DisciplineDispatcher d) { this.disciplineDispatcher = d; }

    public MembershipProvider getMembershipProvider() {
        return membershipProvider;
    }

    public void setMembershipProvider(com.storynook.nanny.MembershipProvider mp) {
        this.membershipProvider = mp;
    }

    /** Returns the owning plugin instance (used by NannyCareEngine for registry access). */
    public Plugin getPlugin() {
        return plugin;
    }
}
