package com.storynook;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.ScoreboardManager;

import com.storynook.AccidentsANDWanrings.HandleAccident;
import com.storynook.AccidentsANDWanrings.Warnings;
import com.storynook.Event_Listeners.*;
import com.storynook.Integrations.VentureChatHook;
import com.storynook.PlayerStatsManagement.*;
import com.storynook.items.*;
import com.storynook.items.Nanny;
import com.storynook.menus.*;
import com.storynook.nanny.NannyManager;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.BehaviorScoreboard;
import com.storynook.nanny.BehaviorSignals;
import com.storynook.nanny.DisciplineDispatcher;
import com.storynook.Integrations.NannyVentureChatHook;
import com.storynook.Commands.NannyCommand;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;

public class Plugin extends JavaPlugin implements com.storynook.Integrations.IIntegrationsBusHost
{
  public HashMap<UUID, PlayerStats> playerStatsMap = new HashMap<>();
  private final Map<UUID, ArmorStand> armorStandTracker = new HashMap<>();
  public HashMap<UUID, Integer> rightclickCount = new HashMap<>();
  HashMap<UUID, Boolean> wasJumping = new HashMap<>();
  HashMap<UUID, Boolean> wasSprinting = new HashMap<>();
  public HashMap<UUID, Boolean> firstimeran = new HashMap<>();
  private com.storynook.effects.PlayerEffects effects;

  public com.storynook.effects.PlayerEffects getPlayerEffects() {
    return effects;
  }
  public static Map<String, Map<String, Boolean>> soundConfig = new HashMap<>();
  private Map<String, Object> globalConfig;
  private Map<String, Object> integrationsConfig;
  private Map<String, String> jobsActionMap = new HashMap<>();
  private Map<String, String> beautyQuestsTriggerMap = new HashMap<>();
  public Map<String, Object> getIntegrationsConfig() { return integrationsConfig; }
  public Map<String, String> getJobsActionMap() { return jobsActionMap; }
  public Map<String, String> getBeautyQuestsTriggerMap() { return beautyQuestsTriggerMap; }
  private com.storynook.Integrations.IntegrationsBus integrationsBus;
  public com.storynook.Integrations.IntegrationsBus getIntegrationsBus() { return integrationsBus; }
  private List<String> hypnoWords;
  private List<String> nannyHypnoWords;
  private com.storynook.nanny.WordPhrases nannyWordPhrases = com.storynook.nanny.WordPhrases.empty();
  private FileConfiguration messagesConfig;
  public boolean VentureChat;
  public boolean PlaceholderAPI = false;
  public boolean citizensEnabled;
  private NannyManager nannyManager;
  /** The private Nanny chat room. Always present; it only works when VentureChat and its channel are there. */
  private final com.storynook.nanny.NannyRoom nannyRoom = new com.storynook.nanny.NannyRoom(this);
  public com.storynook.nanny.NannyRoom getNannyRoom() { return nannyRoom; }
  private NannyCommand nannyCommand;
  private com.storynook.furniture.CribRegistry cribRegistry;
  private com.storynook.furniture.legacy.LegacyFurnitureConverter legacyConverter;
  public com.storynook.furniture.CribRegistry getCribRegistry() { return cribRegistry; }

  private com.storynook.hypermess.HypermessManager hypermessManager;

  private com.storynook.hypermess.BulgePreview bulgePreview;
  private com.storynook.hypermess.SagDriver sagDriver;
  public com.storynook.hypermess.BulgePreview getBulgePreview() {
    return bulgePreview;
  }
  public com.storynook.hypermess.HypermessManager getHypermessManager() {
    return hypermessManager;
  }

  private com.storynook.furniture.highchair.HighchairRegistry highchairRegistry;
  public com.storynook.furniture.highchair.HighchairRegistry getHighchairRegistry() { return highchairRegistry; }

  private com.storynook.furniture.highchair.HighchairListener highchairListener;
  public com.storynook.furniture.highchair.HighchairListener getHighchairListener() { return highchairListener; }

  private com.storynook.furniture.changingtable.ChangingTableRegistry changingTableRegistry;
  public com.storynook.furniture.changingtable.ChangingTableRegistry getChangingTableRegistry() { return changingTableRegistry; }

  private com.storynook.furniture.toilet.ToiletRegistry toiletRegistry;
  public com.storynook.furniture.toilet.ToiletRegistry getToiletRegistry() { return toiletRegistry; }

  private com.storynook.nanny.pantsstash.PantsStashService pantsStashService;
  public com.storynook.nanny.pantsstash.PantsStashService getPantsStashService() {
      return pantsStashService;
  }

  private com.storynook.furniture.changingtable.ChangingTableListener changingTableListener;
  public com.storynook.furniture.changingtable.ChangingTableListener getChangingTableListener() { return changingTableListener; }

  private com.storynook.furniture.washer.WasherManager washerManager;
  public com.storynook.furniture.washer.WasherManager getWasherManager() { return washerManager; }
  public com.storynook.furniture.washer.WasherRegistry getWasherRegistry() {
    return washerManager == null ? null : washerManager.registry();
  }

  private com.storynook.furniture.changingtable.ChangingTablePdcKeys changingTablePdcKeys;
  public com.storynook.furniture.changingtable.ChangingTablePdcKeys getChangingTablePdcKeys() { return changingTablePdcKeys; }

  private com.storynook.furniture.changingtable.ChangingTableInventoryManager changingTableInventoryManager;
  public com.storynook.furniture.changingtable.ChangingTableInventoryManager getChangingTableInventoryManager() {
      return changingTableInventoryManager;
  }

  private com.storynook.furniture.CribPdcKeys cribPdcKeys;
  private com.storynook.furniture.KnockbackTracker knockbackTracker;
  private com.storynook.furniture.carry.CarryManager carryManager;
  public com.storynook.furniture.carry.CarryManager getCarryManager() { return carryManager; }
  public com.storynook.furniture.CribPdcKeys getCribPdcKeysForDebug() { return cribPdcKeys; }
  private com.storynook.nanny.crypto.CryptoService cryptoService;
  private com.storynook.nanny.membership.OAuthHelper oauthHelper;
  private com.storynook.nanny.DiaperPunishment diaperPunishment;
  public com.storynook.nanny.DiaperPunishment getDiaperPunishment() { return diaperPunishment; }

  public com.storynook.nanny.crypto.CryptoService getCryptoService() { return cryptoService; }
  public com.storynook.nanny.membership.OAuthHelper getOAuthHelper() { return oauthHelper; }
  private volatile com.storynook.PlayerStatsManagement.RashModel.Settings rashSettings =
      com.storynook.PlayerStatsManagement.RashModel.Settings.defaults();

  /** Tuning for the rash meter, rebuilt whenever the config is (re)loaded. Never null. */
  public com.storynook.PlayerStatsManagement.RashModel.Settings getRashSettings() {
    return rashSettings;
  }

  public Map<String, Object> getGlobalConfig() {
    return globalConfig;
  }

  // Nanny.Provided_Supplies (reloaded with the rest of the global config).
  public boolean isProvidedSuppliesEnabled() {
    return !Boolean.FALSE.equals(globalConfig.get("Nanny_Provided_Supplies_Enabled"));
  }

  @SuppressWarnings("unchecked")
  public java.util.Set<String> getProvidedSuppliesMoods() {
    Object v = globalConfig.get("Nanny_Provided_Supplies_Moods");
    return v instanceof java.util.Set ? (java.util.Set<String>) v : java.util.Set.of("STRICT", "WARDEN");
  }

  public int getProvidedSuppliesHarshBelowScore() {
    Object v = globalConfig.get("Nanny_Provided_Supplies_Harsh_Below_Score");
    return v instanceof Number ? ((Number) v).intValue() : -10;
  }

  public String getProvidedSuppliesHarshDiaper() {
    Object v = globalConfig.get("Nanny_Provided_Supplies_Harsh_Diaper");
    return v instanceof String ? (String) v : "random";
  }

  // AI chat usage (Nanny.Chat.AI.Usage). The values are re-read by every loadGlobalConfig();
  // the store is created once in onEnable and survives /nanny reload.
  private com.storynook.nanny.AiUsageStore aiUsageStore;
  private volatile boolean aiUsageEnabled = false;
  private volatile com.storynook.nanny.AiUsageBook.Settings aiUsageSettings =
      com.storynook.nanny.AiUsageBook.Settings.defaults();
  private volatile int aiUsageMaxMessageLength = 300;
  private volatile org.bukkit.configuration.ConfigurationSection aiUsageSection;

  /** The AI usage store, or null when the Nanny system is not running. */
  public com.storynook.nanny.AiUsageStore getAiUsageStore() {
      return aiUsageStore;
  }

  public NannyManager getNannyManager() {
    return nannyManager;
  }
  public NannyCommand getNannyCommand() {
    return nannyCommand;
  }
  private TutorialBook tutorialbook;


  public Map<UUID, ArmorStand> getArmorStandTracker() {
      return armorStandTracker;
  }

  // Session-only state for the warning-driven toilet relief system.
  // Cleared on server restart; survives re-logs during a session by design.
  private final Map<UUID, Long> lastBladderWarningMillis = new ConcurrentHashMap<>();
  private final Map<UUID, Long> lastBowelWarningMillis = new ConcurrentHashMap<>();
  private final Set<UUID> playersOnToilet = ConcurrentHashMap.newKeySet();

  // /nannyhere cooldown -- session-only, same lifetime as the warning maps above.
  public final Map<UUID, Long> lastNannyHereMillis = new ConcurrentHashMap<>();

  public long getLastBladderWarningMillis(UUID id) { return lastBladderWarningMillis.getOrDefault(id, 0L); }
  public long getLastBowelWarningMillis(UUID id)   { return lastBowelWarningMillis.getOrDefault(id, 0L); }
  public void stampBladderWarning(UUID id) { lastBladderWarningMillis.put(id, System.currentTimeMillis()); }
  public void stampBowelWarning(UUID id)   { lastBowelWarningMillis.put(id, System.currentTimeMillis()); }

  public boolean isOnToilet(UUID id) { return playersOnToilet.contains(id); }
  public void markOnToilet(UUID id)  { playersOnToilet.add(id); }
  public void clearOnToilet(UUID id) { playersOnToilet.remove(id); }

  /** Session-only per-little consecutive-accident streak for potty-help escort. */
  private final java.util.Map<java.util.UUID, Integer> pottyAccidentStreak = new ConcurrentHashMap<>();
  public int getPottyAccidentStreak(java.util.UUID id) { return pottyAccidentStreak.getOrDefault(id, 0); }
  public void incrementPottyAccidentStreak(java.util.UUID id) { pottyAccidentStreak.merge(id, 1, Integer::sum); }
  public void resetPottyAccidentStreak(java.util.UUID id) { pottyAccidentStreak.remove(id); }

  /**
   * Session-only per-little "mercy break in progress" set with TTL. Used by:
   * - Toilet.needsToiletRelief: skips the isBlocked gate while a mercy carry is in flight.
   * - DiaperPunishment.ensurePunishmentGearEquipped: skips re-equipping during the window.
   * Cleared by the carry's restore step.
   */
  private final java.util.Map<java.util.UUID, Long> mercyBreakActive = new ConcurrentHashMap<>();
  public boolean isMercyBreakActive(java.util.UUID id) {
      Long until = mercyBreakActive.get(id);
      if (until == null) return false;
      if (until <= System.currentTimeMillis()) { mercyBreakActive.remove(id); return false; }
      return true;
  }
  public void markMercyBreak(java.util.UUID id, long ttlMillis) {
      mercyBreakActive.put(id, System.currentTimeMillis() + ttlMillis);
  }
  public void clearMercyBreak(java.util.UUID id) { mercyBreakActive.remove(id); }

  /**
   * Session-only per-little last-coin-flip timestamp. Prevents the coin-flip-to-punish
   * decision in PantsStashService.restore from firing back-to-back across rapid carries.
   */
  private final java.util.Map<java.util.UUID, Long> lastCoinFlipMillis = new ConcurrentHashMap<>();
  public boolean isCoinFlipOnCooldown(java.util.UUID id, long cooldownMillis) {
      Long last = lastCoinFlipMillis.get(id);
      return last != null && (System.currentTimeMillis() - last) < cooldownMillis;
  }
  public void recordCoinFlip(java.util.UUID id) { lastCoinFlipMillis.put(id, System.currentTimeMillis()); }

  private final java.util.Map<java.util.UUID, Long> lastUnbindRollMillis = new ConcurrentHashMap<>();
  /** Session-only per-little cooldown for binding-diaper-removal rolls (potty-escort channel). */
  public boolean isUnbindOnCooldown(java.util.UUID id, long cooldownMillis) {
      Long last = lastUnbindRollMillis.get(id);
      return last != null && (System.currentTimeMillis() - last) < cooldownMillis;
  }
  public void recordUnbindRoll(java.util.UUID id) { lastUnbindRollMillis.put(id, System.currentTimeMillis()); }

  private com.storynook.BackpackManager backpackManager;
  public com.storynook.BackpackManager getBackpackManager() { return backpackManager; }

  public FileConfiguration getMessagesConfig() {
      return messagesConfig;
  }

  private CommandHandler commandHandler = new CommandHandler(this);
  private HandleAccident handleAccident = new HandleAccident(this);
  private PlaySounds playsounds = new PlaySounds(this);
  private Warnings warnings = new Warnings(this);
  private ScoreboardManager manager;

  @Override
  public void onEnable()
  {
    getLogger().info("Plugin started, onEnable");
    DesignRegistry.init();
    PaciRegistry.init();
    getServer().getPluginManager().registerEvents(new com.storynook.debug.OfflineSkins(this), this);
    getServer().getPluginManager().registerEvents(new PlayerSize(this), this);
    packServer = new com.storynook.pack.PackServer(this, "StoryNook1.2.4.zip");
    if (packServer.start()) getServer().getPluginManager().registerEvents(packServer, this);
    try {
        if (getServer().getPluginManager().getPlugin("Citizens") != null) {
            getServer().getPluginManager().registerEvents(new com.storynook.nanny.GateCloser(this), this);
        }
    } catch (Throwable t) {
        getLogger().info("Gate closing for NPCs is not available with this Citizens version.");
    }
    if (getServer().getPluginManager().getPlugin("VentureChat") != null) {
        getLogger().info("VentureChat found; enabling VC integration.");
        VentureChat = true;
        VentureChatHook Venture = new VentureChatHook(this);
        getServer().getPluginManager().registerEvents(Venture, this);
    } else {
        getLogger().info("VentureChat not found; using fallback chat detection.");
        VentureChat = false;
        // getServer().getPluginManager().registerEvents(new VanillaChatHook(this), this);
    }
    org.bukkit.plugin.Plugin papi = getServer().getPluginManager().getPlugin("PlaceholderAPI");
    if (papi != null && papi.isEnabled()) {
        getLogger().info("PlaceholderAPI found; integration enabled.");
        PlaceholderAPI = true;
    } else {
        getLogger().info("PlaceholderAPI not found; integration disabled.");
        PlaceholderAPI = false;
    }
    org.bukkit.plugin.Plugin citizensPlugin = getServer().getPluginManager().getPlugin("Citizens");
    if (citizensPlugin != null && citizensPlugin.isEnabled()) {
        getLogger().info("Citizens2 found; enabling Nanny NPC system.");
        citizensEnabled = true;
    } else if (citizensPlugin != null) {
        getLogger().warning("Citizens2 is installed but failed to enable; Nanny NPC system disabled.");
        citizensEnabled = false;
    } else {
        getLogger().info("Citizens2 not found; Nanny NPC system disabled.");
        citizensEnabled = false;
    }
    //Creates DataFoler if it doesn't exist.
    if (!getDataFolder().exists()) {
      getDataFolder().mkdirs();
    }
    com.storynook.debug.TestEvents.init(getDataFolder(), getConfig().getBoolean("Debug.Test_Events", false));
    if (com.storynook.debug.TestEvents.isEnabled()) {
      getLogger().info("Test event log enabled: " + new File(getDataFolder(), com.storynook.debug.TestEvents.LOG_FILE_NAME).getAbsolutePath());
    }
    File playerDataFolder = new File(getDataFolder(), "players");
    if (!playerDataFolder.exists()) {
      try{
        playerDataFolder.mkdirs();
        getLogger().info("Player data folder created");
      } catch (Exception e) {
        getLogger().warning("FIALED:Player data folder not created");
      }
    }
    File DiaperPailInventoryFolder = new File(getDataFolder(), "DiaperPails");
    if (!DiaperPailInventoryFolder.exists()) {
      try{
        DiaperPailInventoryFolder.mkdirs();
        getLogger().info("DiaperPail Inventory folder created");
      } catch (Exception e) {
        getLogger().warning("FIALED:DiaperPail Inventory folder not created");
      }
    }

    mergeConfigFiles("config.yml");
    mergeConfigFiles("sounds.yml");
    mergeConfigFiles("messages.yml");
    mergeConfigFiles("HyponosisWords.yml");
    mergeConfigFiles("welcomebook.yml");
    mergeConfigFiles("nanny_messages.yml");
    mergeConfigFiles("nanny_rules.yml");
    mergeConfigFiles("nanny_personalities.yml");
    mergeConfigFiles("nanny_behavior_words.yml");
    mergeConfigFiles("integrations.yml");
    mergeConfigFiles("design_availability.yml");
    mergeConfigFiles("StoryNook1.2.4.zip");
    try {
        String configured = getConfig().getString("Crypto.Key_Path", "");
        if (configured == null) configured = "";
        configured = expandEnvVars(configured.trim());
        java.io.File keyFile;
        if (configured.isEmpty()) {
            keyFile = new java.io.File(getDataFolder(), ".crypto.key");
        } else {
            keyFile = new java.io.File(configured);
        }
        cryptoService = com.storynook.nanny.crypto.CryptoService.initialize(keyFile, getLogger());
    } catch (Exception e) {
        getLogger().severe("[Crypto] Failed to initialize key store: " + e.getMessage());
        getLogger().severe("[Crypto] Disabling plugin to prevent data corruption.");
        getServer().getPluginManager().disablePlugin(this);
        return;
    }
    loadGlobalConfig();
    effects = new com.storynook.effects.PlayerEffects(this);
    effects.start();
    loadIntegrationsConfig();
    integrationsBus = new com.storynook.Integrations.IntegrationsBus(this);

    if (getServer().getPluginManager().getPlugin("Jobs") != null) {
        getLogger().info("Jobs Reborn detected; registering JobsRebornHook.");
        getServer().getPluginManager().registerEvents(
                new com.storynook.Integrations.jobs.JobsRebornHook(this), this);
    }
    if (getServer().getPluginManager().getPlugin("AdvancedJobs") != null) {
        getLogger().info("AdvancedJobs detected; registering AdvancedJobsHook.");
        getServer().getPluginManager().registerEvents(
                new com.storynook.Integrations.jobs.AdvancedJobsHook(this), this);
    }
    if (getServer().getPluginManager().getPlugin("BeautyQuests") != null) {
        getLogger().info("BeautyQuests detected; registering BeautyQuestsHook.");
        getServer().getPluginManager().registerEvents(
                new com.storynook.Integrations.beautyquests.BeautyQuestsHook(this), this);
    }

    LoadStats.setPlugin(this);
    LoadSelectedSounds.setPlugin(this);
    SavePlayerStats.setPlugin(this);
    CreateDefaultStats.setPlugin(this);
    UpdateStats();
    startAutosave();
    playerStatsMap = new HashMap<UUID, PlayerStats>();
    
    //Menus
    SettingsMenu SettingsMenu = new SettingsMenu(this);
    Caregivermenu caregivermenu = new Caregivermenu(this);
    HUDMenu hudmenu = new HUDMenu(this);
    IncontinenceMenu incontinencemenu = new IncontinenceMenu(this);
    SoundEffectsMenu soundmenu = new SoundEffectsMenu(this);

    // Nanny system — only wired when Citizens2 is fully loaded.
    if (citizensEnabled) {
        NannyMenu nannymenu = new NannyMenu(this);
        // The usage store must exist before the chat engine is built (NannyManager.init) and
        // after loadGlobalConfig() (it needs the settings). /nanny reload only re-configures it.
        aiUsageStore = new com.storynook.nanny.AiUsageStore(this);
        aiUsageStore.configure(aiUsageEnabled, aiUsageSettings, aiUsageMaxMessageLength);
        aiUsageStore.configureTiers(aiUsageSection);
        aiUsageStore.load();
        aiUsageStore.start();
        nannyManager = new NannyManager(this);
        this.pantsStashService = new com.storynook.nanny.pantsstash.PantsStashService();
        nannyManager.init();
        diaperPunishment = new com.storynook.nanny.DiaperPunishment(this);
        diaperPunishment.start();
        BehaviorScoreboard behaviorScoreboard = new BehaviorScoreboard();
        behaviorScoreboard.setDriftPerMcDay(getConfig().getInt("Nanny.Behavior.Score_Decay_Per_MCDay", 1));
        // Every change of a player's protection type (whatever the entry point) reaches the Nanny's self-change rule.
        com.storynook.nanny.SelfChangeGuard.setHook((stats, from, to) ->
                com.storynook.nanny.SelfChangeWiring.onTypeChanged(this, stats, from, to));
        BehaviorSignals behaviorSignals = new BehaviorSignals(this, behaviorScoreboard, nannyManager);
        getServer().getPluginManager().registerEvents(behaviorSignals, this);
        nannyManager.setBehaviorScoreboard(behaviorScoreboard);
        DisciplineDispatcher disciplineDispatcher = new DisciplineDispatcher(
                this, behaviorScoreboard, nannyManager.getCareEngine());
        nannyManager.setDisciplineDispatcher(disciplineDispatcher);
        getServer().getPluginManager().registerEvents(nannymenu, this);
        getServer().getPluginManager().registerEvents(nannyManager, this);
        NannyChatEngine nannyChatEngine = nannyManager.getChatEngine();
        if (nannyChatEngine != null) {
            getServer().getPluginManager().registerEvents(nannyChatEngine, this);
        }
        if (this.VentureChat) {
            getServer().getPluginManager().registerEvents(new NannyVentureChatHook(this), this);
            // The Nanny chat room: its VentureChat side, and the filter that keeps room lines inside a room.
            nannyRoom.setBridge(new com.storynook.Integrations.NannyVentureChatRoom(this));
            getServer().getPluginManager().registerEvents(
                    new com.storynook.Integrations.NannyVentureChatRoomFilter(this), this);
        }
        nannyRoom.refreshAndLog();
        getServer().getPluginManager().registerEvents(
                new com.storynook.nanny.ArmorLockListener(this), this);
        getServer().getPluginManager().registerEvents(
                new com.storynook.nanny.LockingPantsListener(this), this);
        getServer().getPluginManager().registerEvents(
                new com.storynook.nanny.RoomLockListener(this), this);
        getServer().getPluginManager().registerEvents(new com.storynook.nanny.CheckUpEvents(), this);
        com.storynook.nanny.NannyReactiveListener reactiveListener =
                new com.storynook.nanny.NannyReactiveListener(this);
        getServer().getPluginManager().registerEvents(reactiveListener, this);
        nannyManager.setReactiveListener(reactiveListener);
        nannyCommand = new NannyCommand(this);
    }

    //listeners
    PlayerEventListener playerEventListener = new PlayerEventListener(this);
    Sit sit = new Sit(this);
    Toilet toilet = new Toilet(this);
    PantsCrafting pantsCrafting = new PantsCrafting(this);
    AccidentsRandom accident = new AccidentsRandom(this);
    Changing change = new Changing(this);
    washer washer = new washer(this);
    // LeashControl leashControl = new LeashControl(this);
    ArmorStandProtection armorprotect = new ArmorStandProtection(this);
    FeedingAction feed = new FeedingAction(this);
    DiaperPail pail = new DiaperPail(this);
    TickleAccidents tickle = new TickleAccidents(this);
    CustomFurnitureRemoval customFurnitureRemoval = new CustomFurnitureRemoval();
    cribs crib = new cribs(this);
    Laxative lax = new Laxative(this);
    com.storynook.Event_Listeners.Diuretic diuretic = new com.storynook.Event_Listeners.Diuretic(this);
    BindingDiaper binding = new BindingDiaper(this);
    com.storynook.Event_Listeners.PaciBinding paciBinding =
        new com.storynook.Event_Listeners.PaciBinding(this);
    Hypno hypno = new Hypno(this);
    PlayerInteract playerInteract = new PlayerInteract(this);
    PlayerInteractWithEntity playerInteractWithEntity = new PlayerInteractWithEntity(this);

    //Create all the custom recipes and items related
    ItemManager itemManager = new ItemManager(this);
    underwear underwear = new underwear(this);
    pants pants = new pants(this);
    Nanny nanny = new Nanny(this);

    itemManager.createAllRecipes();
    underwear.createAllRecipes();
    pants.createCleanPantsRecipe();
    pants.WashedPants();
    crib.createCribRecipe();
    // itemManager.createLaxRecipe();
    CribPlacement placement = new CribPlacement(this);
   
    // Backpack system -- must exist before BackpackListener is registered.
    backpackManager = new com.storynook.BackpackManager(this);

    // --- Hypermess subsystem ---
    com.storynook.hypermess.HypermessPdcKeys hypermessPdc =
        new com.storynook.hypermess.HypermessPdcKeys(this);
    this.hypermessManager = new com.storynook.hypermess.HypermessManager(this, hypermessPdc);
    com.storynook.hypermess.HypermessListener hypermessListener =
        new com.storynook.hypermess.HypermessListener(this, hypermessManager);
    // Prototype of the rounded bulge; only "/debug bulge" drives it.
    this.bulgePreview = new com.storynook.hypermess.BulgePreview(this);
    this.bulgePreview.start();
    // The real feature: sags from each player's own numbers, for players who switched it on.
    this.sagDriver = new com.storynook.hypermess.SagDriver(this, bulgePreview);
    this.hypermessManager.setSagDriver(sagDriver);
    this.sagDriver.start();

    // Create an array of all your listener objects
    Object[] listeners = new Object[]{ playerEventListener,
      new com.storynook.Event_Listeners.BackpackListener(this),

      SettingsMenu, 
      caregivermenu, 
      incontinencemenu, 
      hudmenu, 
      feed, 
      soundmenu, 
      armorprotect, 
      pantsCrafting, 
      washer, 
      sit, 
      toilet, 
      accident, 
      lax, 
      diuretic, 
      change, 
      placement, 
      pail, 
      customFurnitureRemoval, 
      tickle, 
      binding,
      paciBinding,
      hypno,
      playerInteract,
      playerInteractWithEntity,
      hypermessListener,
      bulgePreview
    };

    // Loop through and register each listener
    for (Object listener : listeners) {
        if (listener instanceof Listener) {
            getServer().getPluginManager().registerEvents((Listener) listener, this);
        }
    }

    // --- Furniture / crib redesign ---
    this.cribPdcKeys = new com.storynook.furniture.CribPdcKeys(this);
    this.cribRegistry = new com.storynook.furniture.CribRegistry();
    this.knockbackTracker = new com.storynook.furniture.KnockbackTracker();
    this.carryManager = new com.storynook.furniture.carry.CarryManager(this);

    org.bukkit.event.Listener[] furnitureListeners = new org.bukkit.event.Listener[] {
        new com.storynook.furniture.CribListener(this, cribRegistry, cribPdcKeys),
        (legacyConverter = new com.storynook.furniture.legacy.LegacyFurnitureConverter(this, cribRegistry, cribPdcKeys)),
        new com.storynook.furniture.ContainmentEventListener(this, cribRegistry, knockbackTracker),
        carryManager,
        new com.storynook.nanny.tasks.carry.CarryDamageListener(),
        new com.storynook.nanny.LeashFallListener(),
        new com.storynook.nanny.DangerListener(),
        new com.storynook.nanny.tasks.carry.HipSeatListener(),
        new com.storynook.furniture.carry.CarryPickupListener(this, carryManager),
        new com.storynook.furniture.carry.CarryDropListener(this, carryManager, cribRegistry, cribPdcKeys),
    };
    for (org.bukkit.event.Listener l : furnitureListeners) {
        getServer().getPluginManager().registerEvents(l, this);
    }
    // Hip-carry seats left behind by a crash or reload.
    try {
        int swept = com.storynook.nanny.tasks.carry.HipSeat.sweepAllWorlds();
        if (swept > 0) getLogger().info("[carry] removed " + swept + " leftover carry seat(s).");
    } catch (RuntimeException e) {
        getLogger().warning("[carry] seat sweep failed: " + e.getMessage());
    }

    // Start the soft-containment task (every 2 ticks)
    new com.storynook.furniture.CribContainmentTask(this, cribRegistry, knockbackTracker)
        .runTaskTimer(this, 2L, 2L);

    // --- Highchair subsystem ---
    com.storynook.furniture.highchair.HighchairRegistry.init();
    this.highchairRegistry = new com.storynook.furniture.highchair.HighchairRegistry();
    com.storynook.furniture.highchair.HighchairPdcKeys highchairKeys =
        new com.storynook.furniture.highchair.HighchairPdcKeys(this);
    this.highchairListener = new com.storynook.furniture.highchair.HighchairListener(this, highchairRegistry, highchairKeys);
    com.storynook.furniture.highchair.HighchairCraftingListener highchairCrafting =
        new com.storynook.furniture.highchair.HighchairCraftingListener(this);
    getServer().getPluginManager().registerEvents(highchairListener, this);
    getServer().getPluginManager().registerEvents(highchairCrafting, this);
    if (Boolean.TRUE.equals(globalConfig.get("Nursery_Items"))) {
        highchairCrafting.register();
    }

    // Re-register any already-loaded highchair Interactions in spawn chunks.
    for (org.bukkit.World w : org.bukkit.Bukkit.getWorlds()) {
        for (org.bukkit.Chunk ch : w.getLoadedChunks()) {
            for (org.bukkit.entity.Entity e : ch.getEntities()) {
                if (!(e instanceof org.bukkit.entity.Interaction inter)) continue;
                if (!inter.getScoreboardTags().contains(
                        com.storynook.furniture.highchair.HighchairPdcKeys.SCOREBOARD_TAG)) continue;
                com.storynook.furniture.highchair.Highchair h =
                    com.storynook.furniture.highchair.Highchair.fromPdc(inter, highchairKeys);
                if (h != null) highchairListener.adopt(h);
            }
        }
    }

    // --- Changing table subsystem ---
    com.storynook.furniture.changingtable.ChangingTableRegistry.init();
    this.changingTableRegistry = new com.storynook.furniture.changingtable.ChangingTableRegistry();

    // --- Toilet discovery (lazy registry) ---
    // Occupancy oracle: scans online players currently sitting on toilets
    // (Plugin.playersOnToilet) and compares their block-coords to the
    // entry's cauldron coords. Cheap because playersOnToilet is typically
    // tiny (one or two seated players at any moment).
    this.toiletRegistry = new com.storynook.furniture.toilet.ToiletRegistry(entry -> {
        if (entry == null) return false;
        org.bukkit.World w = org.bukkit.Bukkit.getWorld(entry.worldName());
        if (w == null) return false;
        for (java.util.UUID id : playersOnToilet) {
            org.bukkit.entity.Player p = org.bukkit.Bukkit.getPlayer(id);
            if (p == null || !w.equals(p.getWorld())) continue;
            org.bukkit.Location l = p.getLocation();
            if ((int) Math.floor(l.getX()) == entry.x()
                    && (int) Math.floor(l.getY()) == entry.y()
                    && (int) Math.floor(l.getZ()) == entry.z()) {
                return true;
            }
        }
        return false;
    });
    getServer().getPluginManager().registerEvents(
        new com.storynook.furniture.toilet.ToiletDiscoveryListener(this.toiletRegistry), this);

    this.changingTablePdcKeys = new com.storynook.furniture.changingtable.ChangingTablePdcKeys(this);
    this.changingTableListener = new com.storynook.furniture.changingtable.ChangingTableListener(
        this, this.changingTableRegistry, this.changingTablePdcKeys);
    com.storynook.furniture.changingtable.ChangingTableCraftingListener changingTableCrafting =
        new com.storynook.furniture.changingtable.ChangingTableCraftingListener(this);
    getServer().getPluginManager().registerEvents(this.changingTableListener, this);
    this.changingTableListener.startViewerTask(this);
    getServer().getPluginManager().registerEvents(changingTableCrafting, this);
    this.changingTableInventoryManager =
        new com.storynook.furniture.changingtable.ChangingTableInventoryManager(this);
    getServer().getPluginManager().registerEvents(this.changingTableInventoryManager, this);
    if (Boolean.TRUE.equals(globalConfig.get("Nursery_Items"))) {
        com.storynook.furniture.changingtable.ChangingTableRecipes.register(this);
    }

    // Re-register any already-loaded changing-table Interactions in spawn chunks.
    for (org.bukkit.World w : org.bukkit.Bukkit.getWorlds()) {
        for (org.bukkit.Chunk ch : w.getLoadedChunks()) {
            for (org.bukkit.entity.Entity e : ch.getEntities()) {
                if (!(e instanceof org.bukkit.entity.Interaction inter)) continue;
                if (!inter.getScoreboardTags().contains(
                        com.storynook.furniture.changingtable.ChangingTablePdcKeys.SCOREBOARD_TAG)) continue;
                com.storynook.furniture.changingtable.ChangingTable t =
                    com.storynook.furniture.changingtable.ChangingTable.fromPdc(inter, this.changingTablePdcKeys);
                if (t != null) this.changingTableRegistry.register(t);
            }
        }
    }

    // Walk already-loaded chunks so cribs in spawn chunks are registered immediately
    for (org.bukkit.World w : org.bukkit.Bukkit.getWorlds()) {
        for (org.bukkit.Chunk ch : w.getLoadedChunks()) {
            for (org.bukkit.entity.Entity e : ch.getEntities()) {
                if (!(e instanceof org.bukkit.entity.Interaction inter)) continue;
                if (!inter.getScoreboardTags().contains(com.storynook.furniture.CribPdcKeys.SCOREBOARD_TAG)) continue;
                com.storynook.furniture.Crib c = com.storynook.furniture.Crib.fromPdc(inter, cribPdcKeys);
                if (c != null) cribRegistry.register(c);
            }
        }
    }
    // Old (1.2.4) armor-stand cribs in those same chunks become current cribs.
    legacyConverter.scanLoadedChunks();

    // --- Washer subsystem: barrier + display + click box, run by WasherManager (no furnace block) ---
    com.storynook.furniture.washer.WasherPdcKeys washerKeys = new com.storynook.furniture.washer.WasherPdcKeys(this);
    this.washerManager = new com.storynook.furniture.washer.WasherManager(this,
        new com.storynook.furniture.washer.WasherRegistry(),
        new com.storynook.furniture.washer.WasherStore(getDataFolder()));
    com.storynook.furniture.washer.WasherSpawner washerSpawner =
        new com.storynook.furniture.washer.WasherSpawner(washerManager, washerKeys);
    com.storynook.furniture.washer.WasherListener washerListener =
        new com.storynook.furniture.washer.WasherListener(this, washerManager, washerSpawner, washerKeys);
    getServer().getPluginManager().registerEvents(washerManager, this);
    getServer().getPluginManager().registerEvents(washerListener, this);
    for (org.bukkit.World w : org.bukkit.Bukkit.getWorlds()) {
        for (org.bukkit.Chunk ch : w.getLoadedChunks()) {
            washerListener.adopt(java.util.Arrays.asList(ch.getEntities()));
        }
    }
    washerManager.start();
    // Old washers (furnace block + item frame) in loaded chunks and in chunks that load later become current ones.
    com.storynook.furniture.legacy.LegacyWasherConverter washerConverter =
        new com.storynook.furniture.legacy.LegacyWasherConverter(this, washerSpawner, washerListener);
    getServer().getPluginManager().registerEvents(washerConverter, this);
    washerConverter.scanLoadedChunks();

    loadSounds();
    loadMessages();
    loadHypnoWordsConfig();

    //Books for instructions
    tutorialbook = new TutorialBook(this);

    

    //Registers the commands

    String[] singleCommands = {"settings", "pee", "poop", "stats", "nightvision", "nv", "diaperreload", "welcomebook",
            "hypermess", "hyperwet", "intenselax", "nannyhere", "backpack", "pottyhelp"};
    for (String cmd : singleCommands) {
        getCommand(cmd).setExecutor(commandHandler);
    }

    java.util.List<String> dualCommands = new java.util.ArrayList<>(java.util.Arrays.asList(
        "debug", "check", "caregiver", "lockincon", "unlockincon", "minfill", "equiparmor", "change", "hypno",
        "forceaccident"));
    if (citizensEnabled) {
        dualCommands.add("nanny");
    }
    for (String cmd : dualCommands) {
        getCommand(cmd).setExecutor(commandHandler);
        getCommand(cmd).setTabCompleter(commandHandler);
    }

    //Score board setup
    manager = Bukkit.getScoreboardManager();
    UpdateStatsBar();
  }

  private String expandEnvVars(String value) {
      if (value == null) return null;
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$\\{([^}]+)\\}").matcher(value);
      StringBuffer sb = new StringBuffer();
      while (m.find()) {
          String env = System.getenv(m.group(1));
          m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(env == null ? "" : env));
      }
      m.appendTail(sb);
      return sb.toString();
  }

  /**
   * Reads a config string. If stored as plaintext, encrypts it in-place and saves config.yml.
   * Returns the plaintext value. Returns "" for null/empty.
   */
  public String readEncryptedConfigString(String path) {
      String raw = getConfig().getString(path, "");
      if (raw == null || raw.isEmpty()) return "";
      if (cryptoService != null && cryptoService.isEncrypted(raw)) {
          return cryptoService.decrypt(raw);
      }
      if (cryptoService != null && !raw.isEmpty()) {
          String enc = cryptoService.encrypt(raw);
          getConfig().set(path, enc);
          saveConfig();
      }
      return raw;
  }

  /**
   * Builds the ordered list of AI providers to try for a reply.
   *
   * <p>When {@code Nanny.Chat.AI.Order} names providers, only that list is
   * used. Otherwise the legacy {@code Endpoint} + {@code Backup_Endpoint}
   * settings are used (main first, then the backup when it has an address).
   * A provider with no Model of its own uses {@code Nanny.Chat.AI.Model}.
   */
  public java.util.List<com.storynook.nanny.AiProviderChain.Provider> buildAiProviders() {
      java.util.List<com.storynook.nanny.AiProviderChain.Provider> out = new java.util.ArrayList<>();
      String mainModel = getConfig().getString("Nanny.Chat.AI.Model", "gpt-4o-mini");
      java.util.Set<String> seen = new java.util.HashSet<>();
      for (String raw : getConfig().getStringList("Nanny.Chat.AI.Order")) {
          if (raw == null) continue;
          String name = raw.trim();
          if (name.isEmpty() || !seen.add(name)) continue;
          String path = "Nanny.Chat.AI.Providers." + name;
          org.bukkit.configuration.ConfigurationSection sec = getConfig().getConfigurationSection(path);
          if (sec == null) {
              getLogger().warning("[Nanny AI] Order names provider '" + name + "' but " + path
                      + " is missing; it is not used.");
              continue;
          }
          String endpoint = sec.getString("Endpoint", "").trim();
          if (endpoint.isEmpty()) {
              getLogger().warning("[Nanny AI] Order names provider '" + name + "' but its Endpoint is empty; it is not used.");
              continue;
          }
          String model = sec.getString("Model", "").trim();
          if (model.isEmpty()) model = mainModel;
          out.add(new com.storynook.nanny.AiProviderChain.Provider(name, endpoint, model,
                  readEncryptedConfigString(path + ".API_Key"),
                  sec.getDouble("Price_In_Per_Million", -1.0),
                  sec.getDouble("Price_Out_Per_Million", -1.0)));
      }
      if (!out.isEmpty()) return out;
      // Legacy: the single main address, plus the backup when one is configured.
      String mainEndpoint = getConfig().getString("Nanny.Chat.AI.Endpoint", "").trim();
      if (!mainEndpoint.isEmpty()) {
          out.add(new com.storynook.nanny.AiProviderChain.Provider("main", mainEndpoint, mainModel,
                  readEncryptedConfigString("Nanny.Chat.AI.API_Key"), -1.0, -1.0));
      }
      String backupEndpoint = getConfig().getString("Nanny.Chat.AI.Backup_Endpoint", "").trim();
      if (!backupEndpoint.isEmpty()) {
          String backupModel = getConfig().getString("Nanny.Chat.AI.Backup_Model", "").trim();
          if (backupModel.isEmpty()) backupModel = mainModel;
          out.add(new com.storynook.nanny.AiProviderChain.Provider("backup", backupEndpoint, backupModel,
                  readEncryptedConfigString("Nanny.Chat.AI.Backup_API_Key"), -1.0, -1.0));
      }
      return out;
  }

  public com.storynook.nanny.MembershipProvider buildMembershipProvider() {
      if (!getConfig().getBoolean("Nanny.Membership.enabled", false)) {
          return new com.storynook.nanny.AlwaysLockedProvider();
      }

      com.storynook.nanny.membership.CompositeMembershipProvider composite =
              new com.storynook.nanny.membership.CompositeMembershipProvider();

      if (getConfig().getBoolean("Nanny.Membership.Permission.enabled", false)) {
          String node = getConfig().getString("Nanny.Membership.Permission.node",
                  "accidentprone.nanny.ai_unlocked");
          composite.add(new com.storynook.nanny.membership.PermissionMembershipProvider(node));
      }

      String redirectUri = getConfig().getString("Nanny.Membership.Redirect_URI",
              "https://accident-prone.io/oauth-redirect");

      if (oauthHelper == null) {
          oauthHelper = new com.storynook.nanny.membership.OAuthHelper();
      }

      if (getConfig().getBoolean("Nanny.Membership.Patreon.enabled", false)) {
          String cid = getConfig().getString("Nanny.Membership.Patreon.Client_ID", "");
          String csec = readEncryptedConfigString("Nanny.Membership.Patreon.Client_Secret");
          java.util.List<String> tiers = getConfig().getStringList("Nanny.Membership.Patreon.Tier_Required");
          String campaignId = getConfig().getString("Nanny.Membership.Patreon.Campaign_ID", "");
          composite.add(new com.storynook.nanny.membership.PatreonMembershipProvider(
                  this, oauthHelper, cid, csec, redirectUri, tiers, campaignId));
      }
      if (getConfig().getBoolean("Nanny.Membership.Subscribestar.enabled", false)) {
          String cid = getConfig().getString("Nanny.Membership.Subscribestar.Client_ID", "");
          String csec = readEncryptedConfigString("Nanny.Membership.Subscribestar.Client_Secret");
          java.util.List<String> tiers = getConfig().getStringList("Nanny.Membership.Subscribestar.Tier_Required");
          composite.add(new com.storynook.nanny.membership.SubscribestarMembershipProvider(
                  this, oauthHelper, cid, csec, redirectUri, tiers));
      }

      if (composite.isEmpty()) return new com.storynook.nanny.AlwaysLockedProvider();
      return composite;
  }

  private com.storynook.pack.PackServer packServer;

  public void mergeConfigFiles(String fileName) {
    File dataFile = new File(getDataFolder(), fileName);

    // Binary archives (.zip etc.) are not mergeable as YAML. Always overwrite
    // with the JAR's bundled copy so the data folder tracks the latest build,
    // and so a previous bug that wrote empty YAML over the .zip can self-heal.
    boolean isBinary = fileName.toLowerCase().endsWith(".zip");

    try {
        if (!dataFile.exists() || isBinary) {
            // Create or overwrite from JAR resources (binary-safe).
            InputStream resourceStream = this.getClass().getClassLoader()
                    .getResourceAsStream(fileName);

            if (resourceStream == null) {
                getLogger().severe("Could not find " + fileName + " in resources!");
                return;
            }

            try (OutputStream fileOutputStream = new FileOutputStream(dataFile)) {
                byte[] buffer = new byte[1024];
                int bytesRead;
                while ((bytesRead = resourceStream.read(buffer)) != -1) {
                    fileOutputStream.write(buffer, 0, bytesRead);
                }
                if (isBinary) {
                    getLogger().info("Refreshed " + fileName + " from JAR");
                } else {
                    getLogger().info("Created " + fileName);
                }
            } finally {
                if (resourceStream != null) {
                    resourceStream.close();
                }
            }
        } else {
            // If file exists, merge new values, overwriting existing ones
            YamlConfiguration existingConfig = YamlConfiguration.loadConfiguration(dataFile);

            InputStream resourceStream = this.getClass().getClassLoader()
                    .getResourceAsStream(fileName);

            if (resourceStream == null) {
                getLogger().severe("Could not find " + fileName + " in resources!");
                return;
            }

            try {
                // Read the resource stream into a temporary file
                File tempFile = new File(getDataFolder(), "temp_" + fileName);
                try (OutputStream tempOutputStream = new FileOutputStream(tempFile)) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = resourceStream.read(buffer)) != -1) {
                        tempOutputStream.write(buffer, 0, bytesRead);
                    }
                }

                YamlConfiguration newConfig = YamlConfiguration.loadConfiguration(tempFile);

                // Merge new configuration into existing one
                // This will overwrite existing entries with the new values
                for (String key : newConfig.getKeys(true)) {
                    if (!existingConfig.contains(key)) {
                        existingConfig.set(key, newConfig.get(key));
                    }
                }

                // New lines of an update for situations the server already has (each offered once).
                if (fileName.equals("nanny_messages.yml")) {
                    int addedLines = ConfigListMerge.apply(existingConfig, newConfig,
                            new File(getDataFolder(), "nanny_messages.offered.txt"));
                    if (addedLines > 0) getLogger().info("Added " + addedLines + " new lines to " + fileName);
                }

                // Save merged configuration back to file
                existingConfig.save(dataFile);
                getLogger().info("Updated " + fileName);

                // Clean up temporary file
                tempFile.delete();
            } finally {
                resourceStream.close();
            }
        }
    } catch (IOException e) {
        getLogger().severe("Error handling " + fileName + ": " + e.getLocalizedMessage());
        e.printStackTrace();
    }
  }

  @Override
  public void onDisable()
  {
    if (packServer != null) packServer.stop();
    try { com.storynook.nanny.tasks.carry.HipSeat.removeAll(); } catch (RuntimeException e) { /* shutting down */ }
    if (effects != null) {
        effects.shutdown();
    }
    if (this.changingTableListener != null) {
        this.changingTableListener.stopViewerTask();
        this.changingTableListener.releaseAllOnDisable();
    }
    if (washerManager != null) washerManager.shutdown();
    if (backpackManager != null) backpackManager.flushAll();
    if (hypermessManager != null) {
        hypermessManager.shutdown();
    }
    if (sagDriver != null) sagDriver.shutdown();
    if (bulgePreview != null) bulgePreview.shutdown();
    if (nannyManager != null && nannyManager.getCareEngine() != null) {
        nannyManager.getCareEngine().shutdownIcons();
    }
    // Open every trap a Nanny is holding closed, so nobody is left shut in.
    if (nannyManager != null && nannyManager.getTrapService() != null) {
        try {
            nannyManager.getTrapService().releaseAll();
        } catch (RuntimeException e) {
            getLogger().warning("Could not open the Nanny traps: " + e.getMessage());
        }
    }
    // Stop the chat engine and its AI queue first and give replies already on the wire
    // up to 2 s to finish, so their token usage is in the book before it is saved below.
    if (nannyManager != null && nannyManager.getChatEngine() != null) {
        try {
            nannyManager.getChatEngine().shutdownAndWait(2000L);
        } catch (RuntimeException e) {
            getLogger().warning("Chat engine shutdown failed: " + e.getMessage());
        }
    }
    // Stops the save task and writes the usage file once if anything changed.
    if (aiUsageStore != null) {
        aiUsageStore.shutdown();
    }
    // Write every Nanny with unsaved changes (debounced saves) before the server stops.
    if (nannyManager != null) {
        nannyManager.shutdown();
    }
    saveAllPlayerStats();
  }

  private void loadMessages() {
        File messagesFile = new File(getDataFolder(), "messages.yml");
        
        // If the file doesn't exist, save the default one
        if (!messagesFile.exists()) {
            saveResource("messages.yml", false);
        }
        
        this.messagesConfig = YamlConfiguration.loadConfiguration(messagesFile);
    }

    /**
     * Reads a single-line message from {@code messages.yml} (not a list).
     * Returns the translated fallback if the key is missing or empty.
     */
    public String getMessageOrDefault(String key, String fallback) {
        String s = messagesConfig.getString(key, null);
        String src = (s == null || s.isEmpty()) ? fallback : s;
        return net.md_5.bungee.api.ChatColor.translateAlternateColorCodes('&', src);
    }

    public String getRandomMessage(String category) {
        Random random = new Random();
        
        List<String> messages = messagesConfig.getStringList(category);
        
        if (messages == null || messages.isEmpty()) {
            return null;
        }
        
        int randomIndex = random.nextInt(messages.size());
        return messages.get(randomIndex);
    }
    public String getRandomMessage(String category, String... placeholders) {
        Random random = new Random();
        List<String> messages = messagesConfig.getStringList(category);
        
        if (messages == null || messages.isEmpty()) {
            return null;
        }
        
        int randomIndex = random.nextInt(messages.size());
        String message = messages.get(randomIndex);
        
        // Replace placeholders
        for (int i = 0; i < placeholders.length && i < 20; i += 2) { // Limit to 10 replacements
            if (i + 1 < placeholders.length) {
                String placeholder = placeholders[i];
                String replacement = placeholders[i + 1];
                
                // Ensure we're not dealing with null values
                if (placeholder != null && replacement != null && message != null) {
                    message = message.replace(placeholder, replacement);
                }
            }
        }
        
        return message;
    }

  public void loadSounds() {
    try {
        File soundsFile = new File(getDataFolder(), "sounds.yml");

        // Create default file if it doesn't exist
        if (!soundsFile.exists()) {
            saveResource("sounds. yml", false);
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(soundsFile);

        // Load each category and its sounds into the hashmap
        for (String category : config.getKeys(false)) {
            Map<String, Boolean> categoryMap = new HashMap<>();

            List<String> sounds = config.getStringList(category);
            if (!sounds.isEmpty()) {
                for (String sound : sounds) {
                    categoryMap.put(sound, true);
                    getLogger().info("Loaded sound: " + sound + " under category: " + category);
                }
            } else {
                getLogger().warning("No sounds found in category: " + category);
            }

            // Put the category map into the main map
            soundConfig.put(category, categoryMap);
        }

        if (soundConfig.isEmpty()) {
            getLogger().severe("No sounds loaded. Please check your sounds.yml file.");
        } else {
            getLogger().info("Successfully loaded " + soundConfig.size() + " categories of sounds.");
            for (Map.Entry<String, Map<String, Boolean>> entry : soundConfig.entrySet()) {
                String category = entry.getKey();
                int soundCount = entry.getValue().size();
                getLogger().info("Category: " + category + ", Sounds loaded: " + soundCount);
            }
        }

    } catch (Exception e) {
        getLogger().severe("Error loading sounds.yml: " + e.getMessage());
        e.printStackTrace();
    }
  }
  public void loadGlobalConfig() {
    try {
        File configFile = new File(getDataFolder(), "config.yml");

        // Create default file if it doesn't exist
        if (!configFile.exists()) {
            saveResource("config.yml", false);
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);

        // Initialize the globalConfig HashMap if it hasn't been initialized yet
        if (globalConfig == null) {
            globalConfig = new HashMap<>();
        }

        // Load the Accidents boolean
        boolean accidentsEnabled = config.getBoolean("Accidents", false);
        globalConfig.put("Accidents", accidentsEnabled);

        // Load the Diapers boolean
        boolean diapersEnabled = config.getBoolean("Diapers", false);
        globalConfig.put("Diapers", diapersEnabled);

        boolean nurseryItemsEnabled = config.getBoolean("Nursery_Items", true);
        globalConfig.put("Nursery_Items", nurseryItemsEnabled);

        // Load the Messing boolean
        boolean messingEnabled = config.getBoolean("Settings_Menu.Messing", false);
        globalConfig.put("Messing", messingEnabled);

        // Load the Caregiver boolean
        boolean CaregiverEnabled = config.getBoolean("Settings_Menu.Caregivers", false);
        globalConfig.put("Caregivers", CaregiverEnabled);

        // Load the Crib New System kill-switch (default true = new system enabled)
        boolean cribNewSystemEnabled = config.getBoolean("Settings_Menu.Crib_New_System", true);
        globalConfig.put("Crib_New_System", cribNewSystemEnabled);

        // Turn furniture from the old plugin version (1.2.4) into the current kind as chunks load.
        globalConfig.put("Convert_Old_Furniture", config.getBoolean("Furniture.Convert_Old_Furniture", true));

        // Load the ShowUndies boolean
        boolean showUndiesEnabled = config.getBoolean("Settings_Menu.Show_Undies", false);
        globalConfig.put("Show_Undies", showUndiesEnabled);

        // Load the Incontinence boolean
        boolean IncontinenceEnabled = config.getBoolean("Settings_Menu.Incontinence", false);
        globalConfig.put("Incontinence", IncontinenceEnabled);

        // Load the Hardcore boolean
        boolean HardcoreEnabled = config.getBoolean("Settings_Menu.Hardcore", false);
        globalConfig.put("Hardcore", HardcoreEnabled);

        boolean membershipEnabled = config.getBoolean("Settings_Menu.Membership", false);
        globalConfig.put("Membership", membershipEnabled);

        // Load the Lock Optin on Hardcore boolean
        boolean LockOptinHardcoreEnabled = config.getBoolean("Lock_Optin_with_Hardcore", false);
        globalConfig.put("Lock_Optin_with_Hardcore", LockOptinHardcoreEnabled);

        // Load the MinFill boolean
        boolean MinFillEnabled = config.getBoolean("Settings_Menu.MinFilltoggle", false);
        globalConfig.put("MinFilltoggle", MinFillEnabled);

        // Server-default warning threshold (root key, not gated by Settings_Menu)
        globalConfig.put("MinFill", config.getInt("MinFill", 30));

        // Toilet relief tuning -- see Toilet.canRelieveOnToilet
        globalConfig.put("Toilet_Warning_Window_Max_Seconds", config.getDouble("Toilet.Warning_Window_Max_Seconds", 60.0));
        globalConfig.put("Toilet_Warning_Window_Min_Seconds", config.getDouble("Toilet.Warning_Window_Min_Seconds", 5.0));

        // Warning probability scaling -- see Warnings.handleWarning
        globalConfig.put("Warnings_Probability_Max", config.getDouble("Warnings.Probability_Max", 1.0));
        globalConfig.put("Warnings_Probability_Min", config.getDouble("Warnings.Probability_Min", 0.001));

        // Rash system
        globalConfig.put("Rash_Mode", config.getString("Rash.mode", "poison"));
        globalConfig.put("Rash_Threshold", config.getDouble("Rash.threshold", 250.0));
        globalConfig.put("Rash_Amount", config.getDouble("Rash.amount", 1.0));
        globalConfig.put("Rash_Slowness", config.getBoolean("Rash.rash_slowness", true));
        rashSettings = new com.storynook.PlayerStatsManagement.RashModel.Settings(
            Math.max(0.1, config.getDouble("Rash.Wet_Full_Minutes", 20.0)) * 60.0,
            Math.max(0.1, config.getDouble("Rash.Mess_Full_Minutes", 10.0)) * 60.0,
            Math.max(0.1, config.getDouble("Rash.Recover_Minutes", 5.0)) * 60.0,
            config.getDouble("Rash.Irritated_At", 50.0),
            config.getDouble("Rash.Rash_At", 100.0),
            config.getDouble("Rash.Bad_At", 200.0),
            config.getBoolean("Rash.Wet_Only_Can_Go_Bad", false));

        // Load URLs
        String DiscordURL = config.getString("Links.Discord_Link", null);
        globalConfig.put("Discord_Link", DiscordURL);

        String PatreonURL = config.getString("Links.Patreon_Link", null);
        globalConfig.put("Patreon_Link", PatreonURL);

        String SubscribestarURL = config.getString("Links.Subscribestar_Link", null);
        globalConfig.put("Subscribestar_Link", SubscribestarURL);

        // Load the Binding_Diapers boolean
        boolean bindingDiapers = config.getBoolean("Secret_Menu.Binding_Diapers", false);
        globalConfig.put("Binding_Diapers", bindingDiapers);

        // Load the Hypnosis boolean
        boolean Hypnosis = config.getBoolean("Secret_Menu.Hypnosis", false);
        globalConfig.put("Hypno", Hypnosis);

        long hypnoDurationDays = config.getLong("Secret_Menu.Hypno_Duration_Days", 3L);
        globalConfig.put("Hypno_Duration_Days", hypnoDurationDays);

        int hypnoMaxTriggers = config.getInt("Secret_Menu.Hypno_Max_Triggers", 0);
        globalConfig.put("Hypno_Max_Triggers", hypnoMaxTriggers);
        // How many words one Nanny may keep active on one little (0 = no limit of her own).
        globalConfig.put("Hypno_Nanny_Max_Active", config.getInt("Secret_Menu.Hypno_Nanny_Max_Active", 2));

        // Hypermess: catastrophic-fullness lockdown.
        // - Hypermess_Threshold (int, default 0 = off): fullness value that
        //   triggers the stuck state. Shipped default is 1000 in config.yml.
        // - Hypermess_Change_Multiplier (double, default 3.0): how much
        //   longer a change takes while stuck.
        // - Hypermess (bool, derived): truthy mirror of the threshold for
        //   welcomebook `requires:` (which only accepts Boolean values).
        int hypermessThreshold = config.getInt("Secret_Menu.Hypermess_Threshold", 0);
        globalConfig.put("Hypermess_Threshold", hypermessThreshold);

        double hypermessMultiplier = config.getDouble("Secret_Menu.Hypermess_Change_Multiplier", 3.0);
        globalConfig.put("Hypermess_Change_Multiplier", hypermessMultiplier);

        globalConfig.put("Hypermess", hypermessThreshold > 0);

        // Load the Nanny block
        boolean nannyEnabled = config.getBoolean("Nanny.enabled", false);
        globalConfig.put("Nanny", nannyEnabled);
        globalConfig.put("Nanny_Owner_Timeout_Days", config.getLong("Nanny.Owner_Timeout_Days", 14L));
        globalConfig.put("Nanny_Max_Server_Nannies", config.getInt("Nanny.Max_Server_Nannies", 50));
        globalConfig.put("Nanny_Trap_Hold_Seconds", config.getInt("Nanny.Trap.Hold_Seconds", 60));
        globalConfig.put("Nanny_Default_Home_Radius", config.getInt("Nanny.Default_Home_Radius", 50));
        globalConfig.put("Nanny_Default_Mood", config.getString("Nanny.Default_Mood", "CARING"));
        globalConfig.put("Nanny_Default_Chest_Mode", config.getString("Nanny.Default_Chest_Mode", "INVENTORY_ONLY"));
        globalConfig.put("Nanny_Default_Crafting_Mode", config.getString("Nanny.Default_Crafting_Mode", "BASIC"));
        globalConfig.put("Nanny_Default_Change_Threshold", config.getInt("Nanny.Default_Change_Threshold", 70));
        globalConfig.put("Nanny_Default_Feed_Threshold", config.getInt("Nanny.Default_Feed_Threshold", 14));
        globalConfig.put("Nanny_Default_Bedtime", config.getBoolean("Nanny.Default_Bedtime", true));
        globalConfig.put("Nanny_Default_Naps", config.getBoolean("Nanny.Default_Naps", true));
        globalConfig.put("Nanny_Underwear_Allowed_Enabled", config.getBoolean("Nanny.Underwear_Allowed.Enabled", true));
        globalConfig.put("Nanny_Underwear_Allowed_Min_Score_Sweet", config.getInt("Nanny.Underwear_Allowed.Min_Score.Sweet", 0));
        globalConfig.put("Nanny_Underwear_Allowed_Min_Score_Caring", config.getInt("Nanny.Underwear_Allowed.Min_Score.Caring", 0));
        globalConfig.put("Nanny_Underwear_Allowed_Min_Score_Strict", config.getInt("Nanny.Underwear_Allowed.Min_Score.Strict", 10));
        globalConfig.put("Nanny_Underwear_Allowed_Min_Score_Warden", config.getInt("Nanny.Underwear_Allowed.Min_Score.Warden", 25));
        globalConfig.put("Nanny_Default_Hydration_Threshold", config.getInt("Nanny.Default_Hydration_Threshold", 30));
        globalConfig.put("Nanny_Default_Accident_Encouragement", config.getBoolean("Nanny.Default_Accident_Encouragement", false));
        globalConfig.put("Nanny_Default_Potty_Encouragement", config.getBoolean("Nanny.Default_Potty_Encouragement", true));
        globalConfig.put("Nanny_Chat_enabled", config.getBoolean("Nanny.Chat.enabled", true));
        globalConfig.put("Nanny_Chat_Default_Tier", config.getString("Nanny.Chat.Default_Tier", "BASIC"));
        globalConfig.put("Nanny_Chat_Default_Respond_To", config.getString("Nanny.Chat.Default_Respond_To", "OWNER"));
        globalConfig.put("Nanny_Chat_Local_Radius", config.getInt("Nanny.Chat.Local_Radius", 30));
        globalConfig.put("Nanny_Chat_AI_Provider", config.getString("Nanny.Chat.AI.Provider", "OPENAI"));
        globalConfig.put("Nanny_Chat_AI_API_Key", readEncryptedConfigString("Nanny.Chat.AI.API_Key"));
        globalConfig.put("Nanny_Chat_AI_Model", config.getString("Nanny.Chat.AI.Model", "gpt-4o-mini"));
        globalConfig.put("Nanny_Chat_AI_Required_Membership_Tier", config.getString("Nanny.Chat.AI.Required_Membership_Tier", ""));
        globalConfig.put("Nanny_Chat_AI_Cooldown_Seconds", config.getInt("Nanny.Chat.AI.Chat_Cooldown_Seconds", 30));
        globalConfig.put("Nanny_Chat_Held_Message_Max_Wait_Seconds", config.getInt("Nanny.Chat.AI.Held_Message_Max_Wait_Seconds", 20));
        globalConfig.put("Nanny_Chat_Max_Messages_Per_Speaker_Per_Minute", config.getInt("Nanny.Chat.AI.Max_Messages_Per_Speaker_Per_Minute", 12));
        globalConfig.put("Nanny_Chat_AI_Context_Event_Count", config.getInt("Nanny.Chat.AI.Context_Event_Count", 25));
        globalConfig.put("Nanny_Chat_AI_Context_Chat_Count", config.getInt("Nanny.Chat.AI.Context_Chat_Count", 10));
        globalConfig.put("Nanny_Chat_AI_Voice_Sample_Count", config.getInt("Nanny.Chat.AI.Voice_Sample_Count", 6));
        globalConfig.put("Nanny_Chat_AI_Prompt_Budget_Tokens", config.getInt("Nanny.Chat.AI.Prompt_Budget_Tokens", 1200));
        globalConfig.put("Nanny_Chat_AI_Max_Tokens", config.getInt("Nanny.Chat.AI.Max_Tokens", 4000));
        globalConfig.put("Nanny_Chat_AI_Reasoning_Effort", config.getString("Nanny.Chat.AI.Reasoning_Effort", ""));
        globalConfig.put("Nanny_Chat_AI_Trigger_Rewrite", config.getBoolean("Nanny.Chat.AI.Trigger_Rewrite", true));
        globalConfig.put("Nanny_Chat_AI_Trigger_Rewrite_Judge", config.getBoolean("Nanny.Chat.AI.Trigger_Rewrite_Judge", true));
        globalConfig.put("Nanny_Chat_AI_Trigger_Rewrite_Timeout_Ms", config.getInt("Nanny.Chat.AI.Trigger_Rewrite_Timeout_Ms", 3000));
        globalConfig.put("Nanny_Chat_AI_Max_Concurrent", config.getInt("Nanny.Chat.AI.Max_Concurrent", 2));
        globalConfig.put("Nanny_Chat_AI_Max_Queued", config.getInt("Nanny.Chat.AI.Max_Queued", 40));
        globalConfig.put("Nanny_Chat_AI_Max_Wait_Seconds", config.getInt("Nanny.Chat.AI.Max_Wait_Seconds", 12));
        globalConfig.put("Nanny_Chat_AI_Request_Timeout_Seconds", config.getInt("Nanny.Chat.AI.Request_Timeout_Seconds", 20));
        globalConfig.put("Nanny_Chat_AI_Backup_Endpoint", config.getString("Nanny.Chat.AI.Backup_Endpoint", ""));
        globalConfig.put("Nanny_Chat_AI_Backup_Model", config.getString("Nanny.Chat.AI.Backup_Model", ""));
        globalConfig.put("Nanny_Chat_AI_Backup_API_Key", readEncryptedConfigString("Nanny.Chat.AI.Backup_API_Key"));
        globalConfig.put("Nanny_Chat_AI_Backup_After_Seconds", config.getInt("Nanny.Chat.AI.Backup_After_Seconds", 6));
        globalConfig.put("Nanny_Chat_AI_Backup_Hold_Seconds", config.getInt("Nanny.Chat.AI.Backup_Hold_Seconds", 60));
        globalConfig.put("Nanny_Permissions_Wait_After_No_Seconds", Math.max(0, config.getInt("Nanny.Permissions.Wait_After_No_Seconds", 120)));
        globalConfig.put("Nanny_Permissions_Yes_Lasts_Seconds", Math.max(0, config.getInt("Nanny.Permissions.Yes_Lasts_Seconds", 300)));
        globalConfig.put("Nanny_Permissions_Hold_It_Seconds", config.getInt("Nanny.Permissions.Hold_It_Seconds", 120));
        globalConfig.put("Nanny_Permissions_Strict_Yes_Percent_Good", config.getInt("Nanny.Permissions.Strict_Yes_Percent_Good", 70));
        globalConfig.put("Nanny_Permissions_Strict_Yes_Percent_Worst", config.getInt("Nanny.Permissions.Strict_Yes_Percent_Worst", 30));
        globalConfig.put("Nanny_Permissions_Warden_Yes_Percent_Good", config.getInt("Nanny.Permissions.Warden_Yes_Percent_Good", 50));
        globalConfig.put("Nanny_Permissions_Warden_Yes_Percent_Worst", config.getInt("Nanny.Permissions.Warden_Yes_Percent_Worst", 10));
        globalConfig.put("Nanny_Permissions_Caring_Hold_Percent_Worst", config.getInt("Nanny.Permissions.Caring_Hold_Percent_Worst", 30));
        globalConfig.put("Nanny_Permissions_Diaper_Share_Percent", config.getInt("Nanny.Permissions.Diaper_Share_Percent", 50));
        globalConfig.put("Nanny_Permissions_Diaper_Share_Percent_Accident_Encouragement", config.getInt("Nanny.Permissions.Diaper_Share_Percent_Accident_Encouragement", 75));
        globalConfig.put("Nanny_Permissions_Potty_Encouragement_Yes_Bonus", config.getInt("Nanny.Permissions.Potty_Encouragement_Yes_Bonus", 20));
        globalConfig.put("Nanny_Permissions_After_Hold_Yes_Bonus", config.getInt("Nanny.Permissions.After_Hold_Yes_Bonus", 25));
        globalConfig.put("Nanny_Permissions_Disobey_Score", config.getInt("Nanny.Permissions.Disobey_Score", -8));
        globalConfig.put("Nanny_Provided_Supplies_Enabled", config.getBoolean("Nanny.Provided_Supplies.Enabled", true));
        {
            java.util.Set<String> psMoods = new java.util.HashSet<>();
            java.util.List<String> psRaw = config.contains("Nanny.Provided_Supplies.Moods")
                    ? config.getStringList("Nanny.Provided_Supplies.Moods")
                    : java.util.List.of("STRICT", "WARDEN");
            for (String m : psRaw) {
                if (m != null && !m.isBlank()) psMoods.add(m.trim().toUpperCase(java.util.Locale.ROOT));
            }
            globalConfig.put("Nanny_Provided_Supplies_Moods", psMoods);
        }
        globalConfig.put("Nanny_Provided_Supplies_Harsh_Below_Score", config.getInt("Nanny.Provided_Supplies.Harsh_Below_Score", -10));
        globalConfig.put("Nanny_Provided_Supplies_Harsh_Diaper", config.getString("Nanny.Provided_Supplies.Harsh_Diaper", "random"));
        globalConfig.put("Nanny_Chat_Min_Words", config.getInt("Nanny.Chat.Min_Words", 3));
        globalConfig.put("Nanny_Chat_Ambient_Chance", config.getInt("Nanny.Chat.Ambient_Chance", 1));
        globalConfig.put("Debug_Nanny_Chat", config.getBoolean("Debug.Nanny_Chat", false));
        globalConfig.put("Debug_Record_AI_Requests", config.getBoolean("Debug.Record_AI_Requests", false));
        globalConfig.put("Nanny_Chat_VC_Channel_Name", config.getString("Nanny.Chat.VC_Channel_Name", "Local"));
        globalConfig.put("Nanny_Chat_VC_Name_Color", config.getString("Nanny.Chat.VC_Name_Color", "&d"));
        globalConfig.put("Nanny_Chat_Room_VC_Channel_Name", config.getString("Nanny.Chat.Room.VC_Channel_Name", "Nanny"));
        globalConfig.put("Nanny_Chat_Room_Radius", config.getInt("Nanny.Chat.Room.Radius", 0));
        globalConfig.put("Nanny_Chat_AI_Endpoint", config.getString("Nanny.Chat.AI.Endpoint", ""));
        globalConfig.put("Nanny_Chat_AI_System_Prompt", config.getString("Nanny.Chat.AI.System_Prompt", ""));
        globalConfig.put("Nanny_Chat_Reply_Gate_Enabled", config.getBoolean("Nanny.Chat.Reply_Gate.Enabled", true));
        globalConfig.put("Nanny_Chat_Reply_Gate_Ambient_Chance", config.getDouble("Nanny.Chat.Reply_Gate.Ambient_Chance", 0.25));
        globalConfig.put("Nanny_Chat_Reply_Gate_Visitor_Chance", config.getDouble("Nanny.Chat.Reply_Gate.Visitor_Chance", 0.10));
        globalConfig.put("Nanny_Chat_Reply_Gate_Global_Chance", config.getDouble("Nanny.Chat.Reply_Gate.Global_Chance", 0.0));
        globalConfig.put("Nanny_Chat_Reply_Gate_Busy_Messages", config.getInt("Nanny.Chat.Reply_Gate.Busy_Messages", 6));
        globalConfig.put("Nanny_Chat_Reply_Gate_Busy_Window_Seconds", config.getInt("Nanny.Chat.Reply_Gate.Busy_Window_Seconds", 30));
        globalConfig.put("Nanny_Chat_Reply_Gate_Follow_Up_Seconds", config.getInt("Nanny.Chat.Reply_Gate.Follow_Up_Seconds", 45));
        globalConfig.put("Nanny_Chat_Reply_Gate_Max_Replies_Per_Minute", config.getInt("Nanny.Chat.Reply_Gate.Max_Replies_Per_Minute", 6));
        globalConfig.put("Nanny_Chat_Reply_Gate_Solo_Reply", config.getBoolean("Nanny.Chat.Reply_Gate.Solo_Reply", true));
        // AI chat usage: who pays for AI replies. Off by default.
        org.bukkit.configuration.ConfigurationSection usageSection = config.getConfigurationSection("Nanny.Chat.AI.Usage");
        aiUsageEnabled = usageSection != null && usageSection.getBoolean("Enabled", false);
        aiUsageSettings = com.storynook.nanny.AiUsageStore.settingsFrom(usageSection);
        aiUsageMaxMessageLength = usageSection == null ? 300 : usageSection.getInt("Max_Message_Length", 300);
        globalConfig.put("Nanny_Chat_AI_Usage_enabled", aiUsageEnabled);
        aiUsageSection = usageSection;
        if (aiUsageStore != null) {
            aiUsageStore.configure(aiUsageEnabled, aiUsageSettings, aiUsageMaxMessageLength);
            aiUsageStore.configureTiers(usageSection);
        }
        globalConfig.put("Nanny_Behavior_enabled", config.getBoolean("Nanny.Behavior.enabled", true));
        globalConfig.put("Nanny_Behavior_Score_Decay_Per_MCDay", config.getInt("Nanny.Behavior.Score_Decay_Per_MCDay", 1));
        globalConfig.put("Nanny_Behavior_Score_Threshold_Warn", config.getInt("Nanny.Behavior.Score_Threshold_Warn", -20));
        globalConfig.put("Nanny_Behavior_Score_Threshold_Moderate", config.getInt("Nanny.Behavior.Score_Threshold_Moderate", -40));
        globalConfig.put("Nanny_Behavior_Score_Threshold_Serious", config.getInt("Nanny.Behavior.Score_Threshold_Serious", -65));
        globalConfig.put("Nanny_Behavior_Score_Threshold_Severe", config.getInt("Nanny.Behavior.Score_Threshold_Severe", -90));
        globalConfig.put("Nanny_Behavior_Score_Threshold_Locking_Pants", config.getInt("Nanny.Behavior.Score_Threshold_Locking_Pants", -80));
        globalConfig.put("Nanny_Behavior_Locking_Pants_Release_Score", config.getInt("Nanny.Behavior.Locking_Pants_Release_Score", -60));
        globalConfig.put("Nanny_Behavior_Locking_Pants_Min_Minutes", config.getInt("Nanny.Behavior.Locking_Pants_Min_Minutes", 10));
        globalConfig.put("Nanny_Behavior_Score_Floor", config.getInt("Nanny.Behavior.Score_Floor", -100));
        globalConfig.put("Nanny_Behavior_Discipline_Cooldown_Minutes", config.getInt("Nanny.Behavior.Discipline_Cooldown_Minutes", 5));
        globalConfig.put("Nanny_Behavior_Discipline_Cooldown_Minutes_Moderate", config.getInt("Nanny.Behavior.Discipline_Cooldown_Minutes_Moderate", 3));
        globalConfig.put("Nanny_Behavior_Discipline_Cooldown_Minutes_Serious", config.getInt("Nanny.Behavior.Discipline_Cooldown_Minutes_Serious", 2));
        globalConfig.put("Nanny_Behavior_Discipline_Cooldown_Minutes_Severe", config.getInt("Nanny.Behavior.Discipline_Cooldown_Minutes_Severe", 1));
        globalConfig.put("Nanny_Behavior_Discipline_Repeat_Rest_Minutes", config.getInt("Nanny.Behavior.Discipline_Repeat_Rest_Minutes", 10));
        globalConfig.put("Nanny_Behavior_Discipline_Max_Per_Kind", config.getInt("Nanny.Behavior.Discipline_Max_Per_Kind", 1));
        globalConfig.put("Nanny_Behavior_Laxative_Redose_Gap_Minutes", config.getInt("Nanny.Behavior.Laxative_Redose_Gap_Minutes", 4));
        globalConfig.put("Nanny_Behavior_Laxative_Nanny_Max_Minutes", config.getInt("Nanny.Behavior.Laxative_Nanny_Max_Minutes", com.storynook.PlayerStatsManagement.LaxMath.DEFAULT_NANNY_MAX_MINUTES));
        // The most laxative time that can be stacked on a player, from every source.
        globalConfig.put("Laxative_Rapid_Mess_Window_Minutes", config.getInt("Laxative.Rapid_Mess_Window_Minutes", 10));
        globalConfig.put("Laxative_Rapid_Mess_Multiplier_Second", config.getDouble("Laxative.Rapid_Mess_Multiplier_Second", 2.0));
        globalConfig.put("Laxative_Rapid_Mess_Multiplier_Third", config.getDouble("Laxative.Rapid_Mess_Multiplier_Third", 3.0));
        globalConfig.put("Laxative_Punishment_Mess_Multiplier", config.getDouble("Laxative.Punishment_Mess_Multiplier", 2.0));
        com.storynook.PlayerStatsManagement.LaxMath.setCapMinutes(config.getInt("Laxative.Max_Minutes", com.storynook.PlayerStatsManagement.LaxMath.DEFAULT_MAX_MINUTES));
        // Diuretic (see Event_Listeners/Diuretic and PlayerStatsManagement/DiureticMath) and the faster drain while an effect works (DrainMath).
        globalConfig.put("Diuretic_Enabled", config.getBoolean("Diuretic.Enabled", true));
        globalConfig.put("Diuretic_Bladder_Fill_Multiplier", config.getDouble("Diuretic.Bladder_Fill_Multiplier", com.storynook.PlayerStatsManagement.DiureticMath.DEFAULT_BLADDER_MULTIPLIER));
        globalConfig.put("Diuretic_Thirst_Drain_Multiplier", config.getDouble("Diuretic.Thirst_Drain_Multiplier", com.storynook.PlayerStatsManagement.DrainMath.DEFAULT_THIRST_MULTIPLIER));
        globalConfig.put("Laxative_Hunger_Drain_Multiplier", config.getDouble("Laxative.Hunger_Drain_Multiplier", com.storynook.PlayerStatsManagement.DrainMath.DEFAULT_HUNGER_MULTIPLIER));
        globalConfig.put("Nanny_Behavior_Diuretic_Redose_Gap_Minutes", config.getInt("Nanny.Behavior.Diuretic_Redose_Gap_Minutes", 4));
        globalConfig.put("Nanny_Behavior_Diuretic_Nanny_Max_Minutes", config.getInt("Nanny.Behavior.Diuretic_Nanny_Max_Minutes", com.storynook.PlayerStatsManagement.DiureticMath.DEFAULT_NANNY_MAX_MINUTES));
        com.storynook.PlayerStatsManagement.DiureticMath.setCapMinutes(config.getInt("Diuretic.Max_Minutes", com.storynook.PlayerStatsManagement.DiureticMath.DEFAULT_MAX_MINUTES));
        globalConfig.put("Nanny_Behavior_Change_Delay_Minutes_Mild", config.getInt("Nanny.Behavior.Change_Delay_Minutes_Mild", 3));
        globalConfig.put("Nanny_Behavior_Change_Delay_Minutes_Worst", config.getInt("Nanny.Behavior.Change_Delay_Minutes_Worst", 8));
        globalConfig.put("Nanny_Behavior_Change_Delay_Duration_Minutes", config.getInt("Nanny.Behavior.Change_Delay_Duration_Minutes", 20));
        globalConfig.put("Nanny_Behavior_Change_Delay_Allow_Rash", config.getBoolean("Nanny.Behavior.Change_Delay_Allow_Rash", false));
        globalConfig.put("Nanny_Behavior_Diaper_Checks_Enabled", config.getBoolean("Nanny.Behavior.Diaper_Checks_Enabled", true));
        globalConfig.put("Nanny_Behavior_Diaper_Check_Minutes_Sweet", config.getInt("Nanny.Behavior.Diaper_Check_Minutes_Sweet", 6));
        globalConfig.put("Nanny_Behavior_Diaper_Check_Minutes_Caring", config.getInt("Nanny.Behavior.Diaper_Check_Minutes_Caring", 5));
        globalConfig.put("Nanny_Behavior_Diaper_Check_Minutes_Strict", config.getInt("Nanny.Behavior.Diaper_Check_Minutes_Strict", 4));
        globalConfig.put("Nanny_Behavior_Diaper_Check_Minutes_Warden", config.getInt("Nanny.Behavior.Diaper_Check_Minutes_Warden", 3));
        globalConfig.put("Nanny_Behavior_Diaper_Check_Min_Gap_Seconds", config.getInt("Nanny.Behavior.Diaper_Check_Min_Gap_Seconds", 90));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Grace_Minutes", config.getInt("Nanny.Behavior.Diaper_Order_Grace_Minutes", 3));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Repeat_Minutes", config.getInt("Nanny.Behavior.Diaper_Order_Repeat_Minutes", 5));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Max_Scolds", config.getInt("Nanny.Behavior.Diaper_Order_Max_Scolds", 2));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Max_Age_Minutes", config.getInt("Nanny.Behavior.Diaper_Order_Max_Age_Minutes", 15));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Score", config.getInt("Nanny.Behavior.Diaper_Order_Score", -3));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Burst_Max_Doses", config.getInt("Nanny.Behavior.Diaper_Order_Burst_Max_Doses", 3));
        globalConfig.put("Nanny_Behavior_Diaper_Order_Laxative", config.getBoolean("Nanny.Behavior.Diaper_Order_Laxative", true));
        globalConfig.put("Nanny_Behavior_Check_Up_Seconds", config.getInt("Nanny.Behavior.Check_Up_Seconds", 45));
        globalConfig.put("Nanny_Behavior_Check_Up_Escape_Score", config.getInt("Nanny.Behavior.Check_Up_Escape_Score", -3));
        globalConfig.put("Nanny_Behavior_Crib_Nap_Seconds", config.getInt("Nanny.Behavior.Crib_Nap_Seconds", 180));
        globalConfig.put("Nanny_Behavior_Self_Change_Escalate_Minutes", config.getInt("Nanny.Behavior.Self_Change_Escalate_Minutes", 10));
        globalConfig.put("Nanny_Behavior_Self_Change_Lock_Minutes", config.getInt("Nanny.Behavior.Self_Change_Lock_Minutes", 30));
        globalConfig.put("Nanny_Behavior_Diaper_Punishment_Min_Days", config.getInt("Nanny.Behavior.Diaper_Punishment_Min_Days", 1));
        globalConfig.put("Nanny_Behavior_Diaper_Punishment_Max_Days", config.getInt("Nanny.Behavior.Diaper_Punishment_Max_Days", 30));
        globalConfig.put("Nanny_Behavior_Diaper_Punishment_Violations_Before_Escalation", config.getInt("Nanny.Behavior.Diaper_Punishment_Violations_Before_Escalation", 3));
        globalConfig.put("Nanny_Behavior_Praise_Grace_Seconds", config.getInt("Nanny.Behavior.Praise_Grace_Seconds", 300));
        globalConfig.put("Nanny_Behavior_Sycophancy_Score_Threshold", config.getInt("Nanny.Behavior.Sycophancy_Score_Threshold", 0));
        globalConfig.put("Nanny_Behavior_Sycophancy_Streak_Threshold", config.getInt("Nanny.Behavior.Sycophancy_Streak_Threshold", 20));
        globalConfig.put("Nanny_Behavior_Sycophancy_Dampen_Pct", config.getInt("Nanny.Behavior.Sycophancy_Dampen_Pct", 50));
        globalConfig.put("Nanny_Behavior_Good_Behavior_Day_Off_Threshold", config.getInt("Nanny.Behavior.Good_Behavior_Day_Off_Threshold", 20));
        globalConfig.put("Nanny_Behavior_AI_Score_Max_Step", config.getInt("Nanny.Behavior.AI_Score_Max_Step", 2));
        globalConfig.put("Nanny_Behavior_AI_Score_Max_Rude_Step", config.getInt("Nanny.Behavior.AI_Score_Max_Rude_Step", 6));

        // Leash discipline: how long the leash holds before auto-release.
        globalConfig.put("Nanny_Leash_Duration_Minutes", config.getInt("Nanny.Leash.Duration_Minutes", 10));
        // Leash length: how far (blocks) the little may be from her before the tug starts.
        globalConfig.put("Nanny_Leash_Length_Blocks", config.getInt("Nanny.Leash.Length_Blocks", 6));

        // Carry-to-furniture
        globalConfig.put("Nanny_Carry_enabled",
                config.getBoolean("Nanny.Carry.enabled", true));
        globalConfig.put("Nanny_Carry_Hip_Carry",
                config.getBoolean("Nanny.Carry.Hip_Carry", true));
        globalConfig.put("Nanny_Carry_Re_grab_limit",
                config.getInt("Nanny.Carry.Re_grab_limit", 3));
        globalConfig.put("Nanny_Carry_Re_grab_cooldown_seconds",
                config.getInt("Nanny.Carry.Re_grab_cooldown_seconds", 300));
        globalConfig.put("Nanny_Carry_Stuck_timeout_seconds",
                config.getInt("Nanny.Carry.Stuck_timeout_seconds", 10));
        globalConfig.put("Nanny_Carry_Max_carry_seconds",
                config.getInt("Nanny.Carry.Max_carry_seconds", 60));
        globalConfig.put("Nanny_Carry_Recheck_target_ticks",
                config.getInt("Nanny.Carry.Recheck_target_ticks", 20));
        globalConfig.put("Nanny_Potty_Help_After_Accidents",
                config.getInt("Nanny.Potty_Help.After_Accidents", 3));
        globalConfig.put("Nanny_Potty_Toilet_Scan_Radius",
                config.getInt("Nanny.Potty_Help.Toilet_Scan_Radius", 12));

        // Pants-management + mercy break (see 2026-05-19-nanny-pants-management spec)
        globalConfig.put("Nanny_Punishment_Mercy_Score_Delta",
                config.getInt("Nanny.Punishment.Mercy_Score_Delta", 10));
        globalConfig.put("Nanny_Punishment_Mercy_Streak_Threshold",
                config.getInt("Nanny.Punishment.Mercy_Streak_Threshold", 3));
        globalConfig.put("Nanny_Punishment_Coin_Flip_Score_Floor",
                config.getInt("Nanny.Punishment.Coin_Flip_Score_Floor", -40));
        globalConfig.put("Nanny_Punishment_Coin_Flip_Chance",
                config.getInt("Nanny.Punishment.Coin_Flip_Chance", 33));
        globalConfig.put("Nanny_Punishment_Coin_Flip_Cooldown_Seconds",
                config.getInt("Nanny.Punishment.Coin_Flip_Cooldown_Seconds", 1800));
        globalConfig.put("Nanny_Carry_Toilet_Sit_Duration_Ticks",
                config.getInt("Nanny.Carry.Toilet_Sit_Duration_Ticks", 40));

        // Toilet awareness
        globalConfig.put("Nanny_Toilet_Awareness_enabled",
                config.getBoolean("Nanny.Toilet_Awareness.enabled", true));

        // Interrupted change
        globalConfig.put("Nanny_Interrupted_Change_Comment_Start_At",
                config.getInt("Nanny.Interrupted_Change.Comment_Start_At", 3));
        globalConfig.put("Nanny_Interrupted_Change_Sweet_Threshold",
                config.getInt("Nanny.Interrupted_Change.Sweet_Threshold", 999));
        globalConfig.put("Nanny_Interrupted_Change_Caring_Threshold",
                config.getInt("Nanny.Interrupted_Change.Caring_Threshold", 999));
        globalConfig.put("Nanny_Interrupted_Change_Strict_Threshold",
                config.getInt("Nanny.Interrupted_Change.Strict_Threshold", 5));
        globalConfig.put("Nanny_Interrupted_Change_Warden_Threshold",
                config.getInt("Nanny.Interrupted_Change.Warden_Threshold", 3));
        globalConfig.put("Nanny_Interrupted_Change_Strict_Unlock",
                config.getString("Nanny.Interrupted_Change.Strict_Unlock", "any100"));
        globalConfig.put("Nanny_Interrupted_Change_Warden_Unlock",
                config.getString("Nanny.Interrupted_Change.Warden_Unlock", "both100"));

        // Punishment mood scaling
        globalConfig.put("Nanny_Punishment_Mood_Sweet_Overdose_Multiplier",
                config.getDouble("Nanny.Punishment_Mood.Sweet_Overdose_Multiplier", 0.0));
        globalConfig.put("Nanny_Punishment_Mood_Caring_Overdose_Multiplier",
                config.getDouble("Nanny.Punishment_Mood.Caring_Overdose_Multiplier", 1.0));
        globalConfig.put("Nanny_Punishment_Mood_Strict_Overdose_Multiplier",
                config.getDouble("Nanny.Punishment_Mood.Strict_Overdose_Multiplier", 1.0));
        globalConfig.put("Nanny_Punishment_Mood_Warden_Overdose_Multiplier",
                config.getDouble("Nanny.Punishment_Mood.Warden_Overdose_Multiplier", 2.0));
        globalConfig.put("Nanny_Punishment_Mood_Sweet_Escalation_Strikes",
                config.getInt("Nanny.Punishment_Mood.Sweet_Escalation_Strikes", 5));
        globalConfig.put("Nanny_Punishment_Mood_Caring_Escalation_Strikes",
                config.getInt("Nanny.Punishment_Mood.Caring_Escalation_Strikes", 4));
        globalConfig.put("Nanny_Punishment_Mood_Strict_Escalation_Strikes",
                config.getInt("Nanny.Punishment_Mood.Strict_Escalation_Strikes", 3));
        globalConfig.put("Nanny_Punishment_Mood_Warden_Escalation_Strikes",
                config.getInt("Nanny.Punishment_Mood.Warden_Escalation_Strikes", 2));
        globalConfig.put("Nanny_Punishment_Mood_Sweet_Auto_Forgive_Score",
                config.getInt("Nanny.Punishment_Mood.Sweet_Auto_Forgive_Score", 20));
        globalConfig.put("Nanny_Punishment_Mood_Caring_Auto_Forgive_Score",
                config.getInt("Nanny.Punishment_Mood.Caring_Auto_Forgive_Score", 50));
        globalConfig.put("Nanny_Punishment_Mood_Strict_Auto_Forgive_Score",
                config.getInt("Nanny.Punishment_Mood.Strict_Auto_Forgive_Score", 999));
        globalConfig.put("Nanny_Punishment_Mood_Warden_Auto_Forgive_Score",
                config.getInt("Nanny.Punishment_Mood.Warden_Auto_Forgive_Score", 999));

        // Threats
        globalConfig.put("Nanny_Threats_AI_Threats_Bypass_Cooldown",
                config.getBoolean("Nanny.Threats.AI_Threats_Bypass_Cooldown", true));
        globalConfig.put("Nanny_Threats_AI_Threats_Push_Score",
                config.getBoolean("Nanny.Threats.AI_Threats_Push_Score", true));
        globalConfig.put("Nanny_Threats_Basic_Threat_Detection",
                config.getBoolean("Nanny.Threats.Basic_Threat_Detection", true));
        globalConfig.put("Nanny_Threats_Basic_Arm_Duration_Seconds",
                config.getInt("Nanny.Threats.Basic_Arm_Duration_Seconds", 60));

        // --- Perks block ---
        globalConfig.put("HyperMess_Multiplier",
                config.getDouble("Perks.HyperMess_Multiplier", 3.0));
        globalConfig.put("HyperWet_Multiplier",
                config.getDouble("Perks.HyperWet_Multiplier", 3.0));
        globalConfig.put("Laxative_Intense_Duration_Multiplier",
                config.getDouble("Perks.Laxative_Intense_Duration_Multiplier", 2.0));
        globalConfig.put("Laxative_Intense_Rate_Multiplier",
                config.getDouble("Perks.Laxative_Intense_Rate_Multiplier", 2.0));
        globalConfig.put("Pail_Bonus_Multiplier",
                config.getDouble("Perks.Pail_Bonus_Multiplier", 2.0));
        globalConfig.put("NannyHere_Cooldown_Seconds",
                config.getLong("Perks.NannyHere_Cooldown_Seconds", 60L));
        globalConfig.put("Backpack_Max_Rows",
                config.getInt("Perks.Backpack.Max_Rows", 6));
        globalConfig.put("Design_Gating_Enabled",
                config.getBoolean("Perks.Design_Gating.Enabled", true));

        getLogger().info("Successfully loaded global config.");

    } catch (Exception e) {
        getLogger().severe("Error loading config.yml: " + e.getMessage());
        e.printStackTrace();
    }
  }
  public void loadIntegrationsConfig() {
    try {
        File configFile = new File(getDataFolder(), "integrations.yml");
        if (!configFile.exists()) {
            saveResource("integrations.yml", false);
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(configFile);

        if (integrationsConfig == null) integrationsConfig = new HashMap<>();
        integrationsConfig.put("Integrations_enabled", cfg.getBoolean("enabled", false));

        integrationsConfig.put("Caregiver_Min_Wetness", cfg.getInt("Events.Caregiver.Min_Wetness", 30));
        integrationsConfig.put("Caregiver_Min_Fullness", cfg.getInt("Events.Caregiver.Min_Fullness", 30));
        integrationsConfig.put("Caregiver_Feed_Below", cfg.getInt("Events.Caregiver.Feed_Below", 70));
        integrationsConfig.put("Cooldown_Change_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Change_Seconds", 60));
        integrationsConfig.put("Cooldown_Feed_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Feed_Seconds", 120));
        integrationsConfig.put("Cooldown_Equip_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Equip_Seconds", 300));
        integrationsConfig.put("Cooldown_Carry_Pickup_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Carry_Pickup_Seconds", 10));
        integrationsConfig.put("Cooldown_Carry_Drop_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Carry_Drop_Seconds", 10));
        integrationsConfig.put("Cooldown_Highchair_Place_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Highchair_Place_Seconds", 10));
        integrationsConfig.put("Cooldown_Change_On_Table_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Change_On_Table_Seconds", 60));
        integrationsConfig.put("Cooldown_Stock_Changing_Table_Seconds", cfg.getInt("Events.Caregiver.Cooldown_Stock_Changing_Table_Seconds", 1));

        integrationsConfig.put("Cooldown_Pail_Fill_Seconds", cfg.getInt("Events.Crafter.Cooldown_Pail_Fill_Seconds", 30));
        integrationsConfig.put("Cooldown_Wash_Pants_Seconds", cfg.getInt("Events.Crafter.Cooldown_Wash_Pants_Seconds", 15));

        integrationsConfig.put("Cooldown_Toilet_Relief_Seconds", cfg.getInt("Events.Little.Cooldown_Toilet_Relief_Seconds", 90));
        integrationsConfig.put("Cooldown_Accident_Handled_Seconds", cfg.getInt("Events.Little.Cooldown_Accident_Handled_Seconds", 180));
        integrationsConfig.put("Cooldown_Hydrate_Threshold_Seconds", cfg.getInt("Events.Little.Cooldown_Hydrate_Threshold_Seconds", 600));
        integrationsConfig.put("Hydrate_Threshold", cfg.getInt("Events.Little.Hydrate_Threshold", 80));

        integrationsConfig.put("Jobs_enabled", cfg.getBoolean("Jobs.enabled", false));
        integrationsConfig.put("BeautyQuests_enabled", cfg.getBoolean("BeautyQuests.enabled", false));

        jobsActionMap.clear();
        org.bukkit.configuration.ConfigurationSection ja = cfg.getConfigurationSection("Jobs.Action_Map");
        if (ja != null) {
            for (String key : ja.getKeys(false)) {
                jobsActionMap.put(key, ja.getString(key, ""));
            }
        }

        beautyQuestsTriggerMap.clear();
        org.bukkit.configuration.ConfigurationSection bq = cfg.getConfigurationSection("BeautyQuests.Quest_Trigger_Map");
        if (bq != null) {
            for (String key : bq.getKeys(false)) {
                beautyQuestsTriggerMap.put(key, bq.getString(key, ""));
            }
        }

        getLogger().info("Successfully loaded integrations config.");
    } catch (Exception e) {
        getLogger().severe("Error loading integrations.yml: " + e.getMessage());
        e.printStackTrace();
    }
  }
  public void loadHypnoWordsConfig() {
    try {
        File configFile = new File(getDataFolder(), "HyponosisWords.yml");

        // Create default file if it doesn't exist
        if (!configFile.exists()) {
            saveResource("HyponosisWords.yml", false);
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
        hypnoWords = new ArrayList<>();

        if (config.isList("words")) {
            List<String> words = config.getStringList("words");
            hypnoWords.addAll(words);
        } else {
            // If no "words" list, load all root-level strings as words
            for (String key : config.getKeys(false)) {
                Object value = config.get(key);
                if (value instanceof String) {
                    hypnoWords.add((String) value);
                }
            }
        }

        // The Nanny's own list: from the file, or the list bundled in the jar when the file has none (old servers).
        List<String> bundled = new ArrayList<>();
        com.storynook.nanny.WordPhrases bundledPhrases = com.storynook.nanny.WordPhrases.empty();
        try (java.io.InputStream in = getResource("HyponosisWords.yml")) {
            if (in != null) {
                YamlConfiguration bundledYaml = YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
                bundled = bundledYaml.getStringList(com.storynook.nanny.NannyWordList.KEY);
                bundledPhrases = phrasesFrom(bundledYaml);
            }
        } catch (java.io.IOException ignored) {
            // an unreadable jar entry leaves the list empty; the Nanny then uses the fallback word
        }
        nannyHypnoWords = com.storynook.nanny.NannyWordList.resolve(
                config.getStringList(com.storynook.nanny.NannyWordList.KEY), bundled);
        nannyWordPhrases = com.storynook.nanny.WordPhrases.resolve(phrasesFrom(config), bundledPhrases);

        getLogger().info("Successfully loaded " + hypnoWords.size() + " hyponosis words ("
                + nannyHypnoWords.size() + " for Nannies).");

    } catch (Exception e) {
        getLogger().severe("Error loading HyponosisWords.yml:  " + e.getMessage());
        e.printStackTrace();
    }
  }
  private static com.storynook.nanny.WordPhrases phrasesFrom(org.bukkit.configuration.file.FileConfiguration yaml) {
    org.bukkit.configuration.ConfigurationSection s = yaml.getConfigurationSection(com.storynook.nanny.WordPhrases.KEY);
    java.util.Map<String, List<String>> m = new java.util.LinkedHashMap<>();
    if (s != null) for (String k : s.getKeys(false)) m.put(k, s.getStringList(k));
    return com.storynook.nanny.WordPhrases.of(m);
  }

  /** The approved phrasings of the Nanny's trigger words (the file's, or the bundled ones when it has none). */
  public com.storynook.nanny.WordPhrases getNannyWordPhrases() {
    return nannyWordPhrases;
  }

  public String getRandomHypnoWord() {
    if (hypnoWords == null || hypnoWords.isEmpty()) {
        return null;
    }
    Random random = new Random();
    return hypnoWords.get(random.nextInt(hypnoWords.size()));
  }
  /** A word a Nanny may cast (never one of the players' list); null when there is none. */
  public String getRandomNannyHypnoWord() {
    if (nannyHypnoWords == null || nannyHypnoWords.isEmpty()) return null;
    return nannyHypnoWords.get(new Random().nextInt(nannyHypnoWords.size()));
  }
  public List<String> getHypnoWords() {
    return hypnoWords != null ? new ArrayList<>(hypnoWords) : new ArrayList<>();
  }

  public void loadPlayerStats(Player player) {
    getLogger().warning("Player Joined " + player.getName());
    UUID playerUUID = player.getUniqueId();
    PlayerStats stats = new PlayerStats(playerUUID, this);
    File playerFile = getPlayerFile(playerUUID);
    
    if (playerFile.exists()) {
        getLogger().info("Loading stats for player " + player.getName());
        FileConfiguration config = YamlConfiguration.loadConfiguration(playerFile);
        LoadStats.loadPlayerStatsFromConfig(stats, config);
        DesignGate.revalidate(this, stats, player);
    } else {
        getLogger().info("No stats file found for player " + player.getName() + ". Creating default stats.");
        CreateDefaultStats.createDefaultPlayerStats(stats, player);
        tutorialbook.giveWelcomeBook(player);
    }
    
    playerStatsMap.put(playerUUID, stats);
    
    if (stats.getOptin() && stats.getUI() > 0) {
        ScoreBoard.createSidebar(player);
    }
}

public Boolean parseBooleanValue(Object value, Boolean defaultValue) {
    if (value instanceof Boolean) {
        return (Boolean) value;
    } else if (value instanceof String) {
        String strVal = (String) value;
        if (strVal.equalsIgnoreCase("true")) {
            return true;
        } else if (strVal.equalsIgnoreCase("false")) {
            return false;
        } else {
            return Boolean.parseBoolean(strVal);
        }
    } else {
        try {
            int intValue = Integer.parseInt(value.toString());
            return intValue > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}

  public File getPlayerFile(UUID playerUUID) {
    return new File(getDataFolder(), "players" + File.separator + playerUUID.toString() + ".yml");
  }
  public PlayerStats getPlayerStats(UUID playerUUID) {
    return playerStatsMap.get(playerUUID);
  }
  private void saveAllPlayerStats() {
        for (UUID playerUUID : playerStatsMap.keySet()) {
            Player player = Bukkit.getPlayer(playerUUID);
            if (player != null) {
                SavePlayerStats.savePlayerStats(player);
            }
        }
  }

  private final com.storynook.PlayerStatsManagement.AutosaveQueue autosaveQueue = new com.storynook.PlayerStatsManagement.AutosaveQueue();
  private BukkitTask autosaveTimer;

  /** (Re)starts the periodic autosave from Autosave_Minutes; a round already running finishes. */
  public void startAutosave() {
    if (autosaveTimer != null) { autosaveTimer.cancel(); autosaveTimer = null; }
    long minutes = getConfig().getLong("Autosave_Minutes", 5L);
    if (minutes <= 0) return;
    long period = minutes * 60L * 20L;
    autosaveTimer = Bukkit.getScheduler().runTaskTimer(this, () -> {
      if (autosaveQueue.isRunning()) return;
      List<UUID> ids = new ArrayList<>();
      for (Player p : Bukkit.getOnlinePlayers()) ids.add(p.getUniqueId());
      if (!autosaveQueue.start(ids)) return;
      // One player per tick so a big server does not hitch.
      Bukkit.getScheduler().runTaskTimer(this, task -> {
        UUID id = autosaveQueue.next();
        if (id == null) { task.cancel(); return; }
        Player p = Bukkit.getPlayer(id);
        if (p == null) return; // went offline: the quit already saved them
        try {
          SavePlayerStats.savePlayerStats(p);
        } catch (RuntimeException e) {
          getLogger().warning("Autosave failed for " + p.getName() + ": " + e);
        }
      }, 1L, 1L);
    }, period, period);
  }

  private void UpdateStats() {
    Bukkit.getScheduler().runTaskTimer(this, () -> {
      UpdateStats updateStats = new UpdateStats(this, commandHandler);
      updateStats.Update();
      // Hypermess gating runs on the same 40-tick cadence so the visual
      // appears within ~2s of crossing the threshold.
      if (hypermessManager != null) {
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
          com.storynook.PlayerStatsManagement.PlayerStats stats = getPlayerStats(p.getUniqueId());
          if (stats != null) hypermessManager.tick(p, stats);
        }
      }
    }, 0L, 20L * 2);  // Run every 2 second (40 ticks)
  }

  private String buildStatusBar(int value, char fullChar, char emptyChar, boolean isWater){
    StringBuilder statusBar = new StringBuilder();
    int fullCount;
    if (value > 100) {
      value = 100;
    }
    if (isWater) {
      fullCount = (int) Math.ceil(value / 10.0);
    }
    else{
      fullCount = value/10;
    }
    int emptyCount = 10 - fullCount;
    if (isWater) {
      for (int i = 0; i < emptyCount; i++) {
        statusBar.append(emptyChar);
      }
      for (int i = 0; i < fullCount; i++) {
        statusBar.append(fullChar);
      }
    }
    else{
      for (int i = 0; i < fullCount; i++) {
        statusBar.append(fullChar);
      }
      for (int i = 0; i < emptyCount; i++) {
          statusBar.append(emptyChar);
      }
    }
      return statusBar.toString();
  }

  public void UpdateStatsBar() {
    char hydrationFull = '\uE043';
    char hydrationEmpty = '\uE044';
    char bladderFull = '\uE042';
    char bladderEmpty = '\uE045';
    char bowelsFull = '\uE048';
    char bowelsEmpty = '\uE049';

    Bukkit.getScheduler().runTaskTimer(this, () -> {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerStats stats = getPlayerStats(player.getUniqueId());
            if (stats != null && stats.getOptin() && stats.getUI() == 1) {
                if (player.getScoreboard().getObjective("stats") == null) ScoreBoard.createSidebar(player);
                ScoreBoard.updateSidebar(this, player, stats, UpdateStats.bladderfill.getOrDefault(player.getUniqueId(), 0.0), UpdateStats.bowelfill.getOrDefault(player.getUniqueId(), 0.0));
                if(player.getRemainingAir() == player.getMaximumAir()){
                  String hydrationBar = buildStatusBar((int)stats.getHydration(), hydrationFull, hydrationEmpty, true);
                  player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent("\uF82B\uF82A\uF825"+hydrationBar));
                }
            }
            else if(stats != null && stats.getOptin() && stats.getUI() == 2){
              if(player.getRemainingAir() == player.getMaximumAir()){
                String hydrationBar = buildStatusBar((int)stats.getHydration(), hydrationFull, hydrationEmpty, true);
                String bladderBar = buildStatusBar((int)stats.getBladder(), bladderFull, bladderEmpty, false);
                String underwearImage = ScoreBoard.getUnderwearStatus((int)stats.getDiaperWetness(), (int)stats.getDiaperFullness(), (int)stats.getUnderwearType(), stats.getUnderwearDesign(), 0);
                if (stats.getMessing()){
                  String bowelBar = buildStatusBar((int)stats.getBowels(), bowelsFull, bowelsEmpty, false);
                  String withBowels = "\uF82B\uF82A\uF825\uF829\uF828" + hydrationBar + "\uF82A\uF80C\uF829" + bladderBar + "\uF80B\uF809" + bowelBar + (stats.getshowunderwear() ? underwearImage : "");
                  player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(withBowels));
                }
                else{
                  String basicBar = "\uF82B\uF82A\uF825\uF829\uF828" + hydrationBar + "\uF82A\uF80C\uF829" + bladderBar + (stats.getshowunderwear() ? underwearImage : "");
                  player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(basicBar));
                }
              }
            }
            else if (player.getScoreboard().getObjective("stats") != null) {player.setScoreboard(Bukkit.getScoreboardManager().getNewScoreboard());}
        }
    }, 0L, 20L);  // Update every second (20 ticks)
  }

  /**
   * The words a check shows for a diaper ("Wet", "Soaked", "Leaking", "Dirty", "Full", "Blowout", both
   * joined by "And", or "Clean"). Shared by the /check command, the sneak right-click and the Nanny's check.
   */
  public static String diaperStateText(int wetness, int fullness) {
    String wetState = "";
    String fullnessState = "";
    if (wetness >= 100) {
        wetState = ChatColor.YELLOW + "Leaking";
    } else if (wetness > 50) {
        wetState = ChatColor.YELLOW + "Soaked";
    } else if (wetness > 1) {
        wetState = ChatColor.YELLOW + "Wet";
    }
    if (fullness >= 100) {
        fullnessState = ChatColor.GREEN + "Blowout";
    } else if (fullness > 50) {
        fullnessState = ChatColor.GREEN + "Full";
    } else if (fullness > 1) {
        fullnessState = ChatColor.GREEN + "Dirty";
    }
    if (wetState.isEmpty() && fullnessState.isEmpty()) return "Clean";
    return wetState.isEmpty() ? fullnessState :
           fullnessState.isEmpty() ? wetState :
           wetState + ChatColor.WHITE + " And " + fullnessState;
  }

  /**
   * A Nanny checked this little: the same title the checked player gets when a caregiver does it
   * ("<name> Just checked you."). The checker's own title is not shown: she is not a player.
   */
  public void noteCheckedByNanny(String nannyName, Player target) {
    if (target == null) return;
    String name = ChatColor.stripColor(nannyName == null ? "Nanny" : nannyName);
    target.sendTitle(ChatColor.GOLD + name, ChatColor.AQUA +" Just checked you.", 10, 20, 10);
  }

  public void CheckLittles(Player player, PlayerStats stats, Player target){
    if (stats != null) {
        // Check for target player argument and optional validation
        String image = "";
        String state = "";
        
        if (stats != null) {
            image = ScoreBoard.getUnderwearStatus((int)stats.getDiaperWetness(), (int)stats.getDiaperFullness(), (int)stats.getUnderwearType(), stats.getUnderwearDesign(), 2);
            state = diaperStateText((int)stats.getDiaperWetness(), (int)stats.getDiaperFullness());
            player.sendTitle(image, state, 10, 20, 10);
            if (player != target) {
              target.sendTitle(ChatColor.GOLD + player.getName(), ChatColor.AQUA +" Just checked you.", 10, 20, 10);
            }
            Bukkit.getScheduler().runTaskLater(this, () -> rightclickCount.put(player.getUniqueId(), 0), 80L);
            // rightclickCount.put(player.getUniqueId(), 0);
        } 
    }
  }

  /** Tells the effects service to re-check one player (setting or diaper changed). */
  public void manageParticleEffects(Player player) {
    if (effects != null && player != null) {
      effects.recheck(player);
    }
  }
  private ConcurrentHashMap<UUID, String> playerInputAwaiting = new ConcurrentHashMap<>();

  public boolean isAwaitingInput(UUID uuid) {
      return playerInputAwaiting.containsKey(uuid);
  }

  public String getAwaitingInputType(UUID uuid) {
      return playerInputAwaiting.get(uuid);
  }

  public void setAwaitingInput(UUID uuid, String type) {
      playerInputAwaiting.put(uuid, type);
  }

  public void clearAwaitingInput(UUID uuid) {
      playerInputAwaiting.remove(uuid);
  }
}
