package com.storynook.nanny;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Drives Nanny chat reactions.
 *
 * <p>Listens for {@link AsyncPlayerChatEvent} (skipped when VentureChat is
 * present — {@code NannyVentureChatHook} delegates back here via
 * {@link #fireTriggers(Player, String)}).
 *
 * <p>For each active Nanny within {@code Nanny_Chat_Local_Radius} of the
 * speaker:
 * <ol>
 *   <li>Log WARD_CHAT.</li>
 *   <li>If {@code chatEnabled} is on and {@code chatRespondTo} permits the
 *       speaker, evaluate triggers (name mention / keyword / ambient roll).</li>
 *   <li>Throttle per-Nanny; skip messages with too few words.</li>
 *   <li>BASIC tier: pick a mood-keyed line from {@code nanny_messages.yml},
 *       broadcast it within local radius, log NANNY_CHAT.</li>
 *   <li>AI tier: gated on {@link MembershipProvider#isUnlocked(UUID)}.
 *       AlwaysLockedProvider always returns false, so AI never fires in
 *       Phase 4. On any failure → silent fallback to BASIC.</li>
 * </ol>
 */
public class NannyChatEngine implements Listener {

    /** Priority constants for {@link #speakIfNearby}. Higher wins on same-tick collision. */
    public static final int PRI_DISCIPLINE = 5;
    public static final int PRI_MOB        = 4;
    public static final int PRI_ACCIDENT   = 4;
    public static final int PRI_CARE       = 3;
    public static final int PRI_LIFECYCLE  = 2;
    public static final int PRI_DISCOVERY  = 1;
    public static final int PRI_IDLE       = 0;

    /** Floor between any two broadcasts from the same Nanny — keeps her from blurting two lines back-to-back. */
    private static final long MIN_LINE_GAP_MS = 3000L;

    /** Ambient idle timer bounds — each cycle picks a random delay in this range, resets on any broadcast. */
    private static final long AMBIENT_MIN_MS = 4L * 60L * 1000L;
    private static final long AMBIENT_MAX_MS = 6L * 60L * 1000L;

    /** Chat keyword stem → message category. LinkedHashMap so first match wins. */
    private static final java.util.Map<String, String> KEYWORD_MAP;
    static {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        m.put("wet", "keyword_wet");
        m.put("messy", "keyword_messy");
        m.put("hungry", "keyword_hungry");
        m.put("thirsty", "keyword_thirsty");
        m.put("sleepy", "keyword_sleep");
        m.put("sleep", "keyword_sleep");
        m.put("tired", "keyword_tired");
        m.put("cute", "keyword_cute");
        m.put("scared", "keyword_scared");
        m.put("lost", "keyword_lost");
        m.put("bored", "keyword_bored");
        m.put("stuck", "keyword_stuck");
        m.put("mommy", "keyword_mommy");
        m.put("mama", "keyword_mommy");
        m.put("bath", "keyword_bath");
        m.put("play", "keyword_play");
        m.put("story", "keyword_story");
        m.put("cuddle", "keyword_cuddle");
        m.put("hurt", "keyword_hurt");
        m.put("help", "keyword_help");
        m.put("nanny", "keyword_nanny");
        KEYWORD_MAP = java.util.Collections.unmodifiableMap(m);
    }

    /** Categories whose lines feed the AI voice-exemplar block — prefix match. */
    private static final String[] VOICE_SAMPLE_PREFIXES = {"idle_", "keyword_"};
    /** Categories whose lines feed the AI voice-exemplar block — exact match. */
    private static final java.util.Set<String> VOICE_SAMPLE_EXACT =
            java.util.Set.of("greeting");

    private final Plugin plugin;
    private final NannyManager manager;

    /** category → tier → response list */
    private Map<String, Map<String, List<String>>> messages = new HashMap<>();

    /** Flattened fragment key → prose. Built from always_on: + capabilities: in nanny_personalities.yml. */
    private Map<String, String> personalities = new HashMap<>();

    /** The Nanny rule list from nanny_rules.yml. Never null. */
    private volatile NannyRules rules = NannyRules.empty();

    /** nannyUUID → epoch millis of last response, for per-Nanny floor + ambient timer reset. */
    private final Map<UUID, Long> lastResponse = new HashMap<>();

    /** nannyUUID → epoch millis of last user-chat-initiated reply. Used only by
     *  {@link #fireTriggers} so that background lines (ambient, reminders,
     *  post-action commentary) don't consume the AI cost throttle. */
    private final Map<UUID, Long> lastChatReply = new HashMap<>();

    /** "{nannyUUID}:{throttleKey}:{littleUUID}" → epoch millis of last fire, per-trigger throttle. */
    private final Map<String, Long> triggerThrottle = new HashMap<>();

    /** nannyUUID → epoch millis when the next ambient line is allowed to fire. */
    private final Map<UUID, Long> nextAmbientFireAt = new HashMap<>();

    /**
     * Rolling AI chat history per (nanny, little) pair. Each entry is a 2-tuple of
     * {role, content} where role is "user" (little turn) or "assistant" (nanny turn).
     * Bounded to {@code Nanny_Chat_AI_Context_Chat_Count * 2} entries (one round
     * trip = one user + one assistant turn).
     *
     * <p>In-memory only. Lost on restart by design — conversation context is
     * ephemeral, and persisting would mean encrypting potentially sensitive
     * roleplay across sessions.
     */
    private final AiChatHistory aiHistory = new AiChatHistory();

    private final Random random = new Random();
    private final LinePicker linePicker = new LinePicker();
    /** "nannyUUID:speakerUUID" -> when she last recited her rules to that speaker. Main thread only. */
    private final Map<String, Long> lastRulesRecital = new HashMap<>();
    /** "nannyUUID:speakerUUID" -> follow-up replies given in a row. Main thread only. */
    private final Map<String, Integer> followUpRuns = new HashMap<>();
    private static final int MAX_FOLLOW_UPS_IN_A_ROW = 2;
    /** Reply-gate bookkeeping (heard messages, her replies). Built in the constructor. */
    private final ReplyGateTracker gateTracker;
    /** Bounded, prioritised queue for real AI requests (USER before EVENT). */
    private final AiRequestQueue aiQueue;
    /** Messages from her owner or a little that arrived while she could not answer yet. */
    private final PendingChat pendingChat = new PendingChat();
    /** Nanny -> AI requests of hers that have not come back yet (main thread only). */
    private final Map<UUID, Integer> aiInFlight = new HashMap<>();
    /** Nanny -> when her newest AI request started; an old one never blocks her for ever. */
    private final Map<UUID, Long> aiInFlightSince = new HashMap<>();
    private static final long AI_IN_FLIGHT_MAX_MS = 45_000L;
    /** Nanny -> the scheduled "answer the held message" task and when it is due (main thread only). */
    private final Map<UUID, org.bukkit.scheduler.BukkitTask> drainTasks = new HashMap<>();
    private final Map<UUID, Long> drainDue = new HashMap<>();
    /** Words that count as openly rude, from nanny_behavior_words.yml (naughty_phrases + rude_phrases). */
    private volatile List<String> rudePhrases = List.of();
    /** Cursing she may never say, from nanny_behavior_words.yml (forbidden_output_words). */
    private volatile LanguageGuard languageGuard = new LanguageGuard(LanguageGuard.DEFAULT_WORDS);
    /** How many AI requests were built, and the sum of their estimated prompt tokens (for /nanny aistats). */
    private final java.util.concurrent.atomic.AtomicLong promptCount = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong promptTokenSum = new java.util.concurrent.atomic.AtomicLong();
    /** Chooses which AI provider a request goes to. Built in the constructor (needs the plugin's settings). */
    /** Replaced by {@link #reload()} so a changed AI address or model applies without a restart. */
    private volatile AiProviderChain aiChain;
    private final long backupAfterMs;
    /** Name of the provider that answered the previous request, so a switch is logged once. */
    private final java.util.concurrent.atomic.AtomicReference<String> lastAnswerer = new java.util.concurrent.atomic.AtomicReference<>("");
    /** Dedicated single-thread executor for the warm-up ping only, so a
     *  180 s warm-up can never block real requests. */
    private final ExecutorService warmupExecutor = Executors.newSingleThreadExecutor();
    private org.bukkit.scheduler.BukkitTask reminderTask;
    private org.bukkit.scheduler.BukkitTask ambientTask;

    public NannyChatEngine(Plugin plugin, NannyManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.gateTracker = new ReplyGateTracker();
        // AI providers to try, in order (empty endpoint = no provider). Read here, not in field initialisers.
        this.backupAfterMs = Math.max(1, configInt("Nanny_Chat_AI_Backup_After_Seconds", 6)) * 1000L;
        this.aiChain = buildAiChain(configInt("Nanny_Chat_AI_Backup_Hold_Seconds", 60));
        // Built here, not in a field initialiser: the settings need the plugin reference.
        this.aiQueue = new AiRequestQueue(
                configInt("Nanny_Chat_AI_Max_Concurrent", 2),
                configInt("Nanny_Chat_AI_Max_Queued", 40),
                Math.max(1, configInt("Nanny_Chat_AI_Max_Wait_Seconds", 12)) * 1000L);
        loadMessages();
        loadRules();
        loadPersonalities();
        loadRudeWords();
        warmupAiModel();
    }

    /**
     * The ordered provider list from the plugin's settings. A mocked or null
     * plugin (tests) yields an empty chain rather than a crash.
     */
    private AiProviderChain buildAiChain(int holdSeconds) {
        try {
            if (plugin == null) return new AiProviderChain(Collections.emptyList(), holdSeconds);
            return new AiProviderChain(plugin.buildAiProviders(), holdSeconds);
        } catch (RuntimeException e) {
            return new AiProviderChain(Collections.emptyList(), holdSeconds);
        }
    }

    /**
     * Fire-and-forget HTTP ping that loads the AI model into VRAM so the first
     * real player chat doesn't pay the cold-load cost (large local models can
     * take 20-60s to load — well past the normal 30s read timeout).
     */
    private void warmupAiModel() {
        // Warm the first provider in the list: that is the one normally used.
        if (aiChain == null || aiChain.isEmpty()) return;
        final AiProviderChain.Provider first = aiChain.get(0);
        final String endpoint = first.endpoint;
        final String model = first.model;
        if (endpoint.isEmpty() || model.isEmpty()) return;
        warmupExecutor.submit(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(endpoint);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                String apiKey = first.apiKey;
                if (apiKey != null && !apiKey.isEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer " + apiKey);
                }
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(180_000);  // generous — only this one call
                String body = "{\"model\":\"" + model
                        + "\",\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}],\"max_tokens\":1}";
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                int code = conn.getResponseCode();
                plugin.getLogger().info("[NannyChat] AI model warmup ping (" + model + "): HTTP " + code);
            } catch (Throwable t) {
                plugin.getLogger().info("[NannyChat] AI model warmup failed (will lazy-load on first chat): "
                        + t.getClass().getSimpleName() + ": " + t.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    // -------------------------------------------------------------------
    // Message bank loading
    // -------------------------------------------------------------------

    public void reload() {
        loadMessages();
        loadRules();
        loadPersonalities();
        loadRudeWords();
        // The AI address, model and provider list are read once when the chain is built,
        // so build it again here: otherwise a reload leaves the old (or empty) address in use.
        this.aiChain = buildAiChain(configInt("Nanny_Chat_AI_Backup_Hold_Seconds", 60));
        warmupAiModel();
    }

    /** The loaded Nanny rules (never null). */
    public NannyRules getRules() {
        return rules;
    }

    /** Loads nanny_rules.yml from the data folder, or the bundled copy if it is missing. */
    private void loadRules() {
        try {
            File file = new File(plugin.getDataFolder(), "nanny_rules.yml");
            YamlConfiguration yaml;
            if (file.exists()) {
                yaml = YamlConfiguration.loadConfiguration(file);
            } else {
                InputStream in = plugin.getClass().getClassLoader().getResourceAsStream("nanny_rules.yml");
                if (in == null) {
                    rules = NannyRules.empty();
                    return;
                }
                try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    yaml = YamlConfiguration.loadConfiguration(reader);
                }
            }
            rules = NannyRules.load(yaml);
        } catch (Throwable t) {
            plugin.getLogger().warning("[Nanny] could not load nanny_rules.yml: " + t.getMessage());
            rules = NannyRules.empty();
        }
    }

    /**
     * Loads the little's rude words from nanny_behavior_words.yml (the data folder copy, else the
     * bundled one). They are only used to RECOGNISE rude words in a little's message so a bigger
     * score cost is allowed; she never says them.
     */
    private void loadRudeWords() {
        try {
            File file = new File(plugin.getDataFolder(), "nanny_behavior_words.yml");
            YamlConfiguration yaml = null;
            if (file.exists()) {
                yaml = YamlConfiguration.loadConfiguration(file);
            } else {
                InputStream in = plugin.getClass().getClassLoader().getResourceAsStream("nanny_behavior_words.yml");
                if (in != null) {
                    try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                        yaml = YamlConfiguration.loadConfiguration(reader);
                    }
                }
            }
            if (yaml == null) { rudePhrases = List.of(); languageGuard = new LanguageGuard(LanguageGuard.DEFAULT_WORDS); return; }
            List<String> all = new ArrayList<>(yaml.getStringList("naughty_phrases"));
            all.addAll(yaml.getStringList("rude_phrases"));
            all.removeIf(w -> w == null || w.isBlank());
            rudePhrases = all;
            // The words she may never say. An older data-folder copy without the list uses the bundled one.
            List<String> foul = yaml.getStringList("forbidden_output_words");
            if (foul.isEmpty()) {
                InputStream bundled = plugin.getClass().getClassLoader().getResourceAsStream("nanny_behavior_words.yml");
                if (bundled != null) {
                    try (InputStreamReader reader = new InputStreamReader(bundled, StandardCharsets.UTF_8)) {
                        foul = YamlConfiguration.loadConfiguration(reader).getStringList("forbidden_output_words");
                    }
                }
            }
            languageGuard = new LanguageGuard(foul.isEmpty() ? LanguageGuard.DEFAULT_WORDS : foul);
        } catch (Throwable t) {
            rudePhrases = List.of();
        }
    }

    /** The mood a Nanny's rules are judged in (CUSTOM counts as CARING inside NannyRules). */
    private static String ruleMood(NannyData data) {
        return data.getMoodTier() == null ? "CARING" : data.getMoodTier().name();
    }

    /** The active rules for this Nanny, in file order. */
    public List<NannyRules.Rule> rulesFor(NannyData data) {
        return rules.forNanny(ruleMood(data), data.isPottyEncouragement(), data.isAccidentEncouragement());
    }

    /** Public wrapper so /nanny rules can show the same wording as the AI prompt. */
    public String describeScore(int score) {
        return scoreGloss(score);
    }

    /** The Nanny states her rules to one speaker (no AI request, no score change). */
    private void recitRules(Player speaker, NannyData data) {
        String prefix = ChatColor.LIGHT_PURPLE + "[" + data.getName() + "] " + ChatColor.WHITE;
        String mood = ruleMood(data);
        List<NannyRules.Rule> list = rulesFor(data);
        String name = speaker.getName();
        if (list.isEmpty()) {
            speaker.sendMessage(prefix + "I don't have any special rules for you, " + name + ".");
            return;
        }
        speaker.sendMessage(prefix + "These are my rules, " + name + ":");
        int n = 1;
        for (NannyRules.Rule r : list) {
            speaker.sendMessage(prefix + n + ". " + NannyRules.sayLine(r, mood));
            n++;
        }
    }

    private void loadMessages() {
        Map<String, Map<String, List<String>>> next = new HashMap<>();
        File file = new File(plugin.getDataFolder(), "nanny_messages.yml");
        if (!file.exists()) {
            messages = next;
            return;
        }
        FileConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String category : yaml.getKeys(false)) {
            Object catObj = yaml.get(category);
            if (!(catObj instanceof ConfigurationSection)) continue;
            ConfigurationSection sec = (ConfigurationSection) catObj;
            Map<String, List<String>> tierMap = new HashMap<>();
            for (String tier : sec.getKeys(false)) {
                List<String> lines = sec.getStringList(tier);
                if (lines != null && !lines.isEmpty()) {
                    tierMap.put(tier.toUpperCase(), lines);
                }
            }
            next.put(category, tierMap);
        }
        messages = next;
    }

    private void loadPersonalities() {
        File file = new File(plugin.getDataFolder(), "nanny_personalities.yml");
        if (!file.exists()) {
            personalities = new HashMap<>();
            return;
        }
        org.bukkit.configuration.file.FileConfiguration yaml =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        personalities = loadPersonalitiesFromConfig(yaml);
        if (personalities.isEmpty()) {
            plugin.getLogger().warning(
                    "[Nanny AI] nanny_personalities.yml empty — AI ability list disabled");
        }
    }

    // -------------------------------------------------------------------
    // Chat trigger entry points
    // -------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        if (plugin.VentureChat) return; // dedup — NannyVentureChatHook handles it
        Player speaker = event.getPlayer();
        String message = event.getMessage();
        Bukkit.getScheduler().runTask(plugin, () -> fireTriggers(speaker, message));
    }

    public void fireTriggers(Player speaker, String message) {
        fireTriggers(speaker, message, false);
    }

    /**
     * @param globalChannel true when the message was sent in a server-wide chat channel
     *                      (for example VentureChat's Global, or a network/Discord relay)
     *                      rather than said nearby. The reply gate keeps her quiet on those
     *                      unless she is addressed.
     */
    public void fireTriggers(Player speaker, String message, boolean globalChannel) {
        fireTriggers(speaker, message, globalChannel, null);
    }

    /** True only while {@link #fireRoomTriggers} runs: the message was said in her private Nanny chat room. Main thread only. */
    private boolean roomCall = false;

    /** A reply she owes to a channel without a distance: where it was said and when. */
    private static final class GlobalReply {
        final String channel;
        final long at;
        GlobalReply(String channel, long at) { this.channel = channel; this.at = at; }
    }
    private static final long GLOBAL_REPLY_TTL_MS = 60_000L;
    /** "nannyUUID:speakerUUID" -> the non-distance channel she is answering that speaker in. Main thread only. */
    private final Map<String, GlobalReply> globalReplies = new HashMap<>();

    /**
     * A line said in the private Nanny chat room. Only the Nanny whose room it is can hear it (the
     * speaker's room Nanny); she answers into the room.
     */
    public void fireRoomTriggers(Player speaker, String message) {
        if (speaker == null || message == null) return;
        NannyRoom room = plugin.getNannyRoom();
        if (room == null || !room.isAvailable()) return;
        UUID nannyId = room.roomNannyOf(speaker.getUniqueId());
        if (nannyId == null) return;
        UUID prevOnly = eventOnlyNanny;
        boolean prevRoom = roomCall;
        eventOnlyNanny = nannyId;
        roomCall = true;
        try {
            fireTriggers(speaker, message, false, null);
        } finally {
            eventOnlyNanny = prevOnly;
            roomCall = prevRoom;
        }
    }

    /**
     * @param channelName the chat channel it was said in (null when unknown or plain chat); used to answer
     *                    in the same channel when she is allowed to talk in Global
     */
    public void fireTriggers(Player speaker, String message, boolean globalChannel, String channelName) {
        if (speaker == null || message == null) { chatDebug(() -> "[NannyChat] bail: speaker/message null"); return; }
        if (!plugin.citizensEnabled) { chatDebug(() -> "[NannyChat] bail: citizens disabled"); return; }
        // Diagnostic: confirms the chat reached the engine. Comment out once stable.
        chatDebug(() -> "[NannyChat] fireTriggers " + speaker.getName()
                + ": '" + truncate(message, 60) + "' activeNannies="
                + manager.getActiveNannies().size());

        int radius = configInt("Nanny_Chat_Local_Radius", 30);
        int minWords = configInt("Nanny_Chat_Min_Words", 3);
        int throttleSec = configInt("Nanny_Chat_AI_Cooldown_Seconds", 30);
        int ambientPct = configInt("Nanny_Chat_Ambient_Chance", 1);

        Location loc = speaker.getLocation();
        if (loc == null || loc.getWorld() == null) { chatDebug(() -> "[NannyChat] bail: speaker location/world null"); return; }
        chatDebug(() -> "[NannyChat] speaker at " + loc.getWorld().getName() + " " + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ() + " — iterating " + manager.getActiveNannies().size() + " nanny entries");

        boolean houseHandled = false;
        boolean trapHandled = false;
        boolean bagHandled = false;
        boolean oreHandled = false;
        boolean farmHandled = false;
        boolean buildHandled = false;
        boolean diaperOrderHandled = false;
        boolean checkAskHandled = false;
        for (Map.Entry<UUID, NannyEntity> entry : manager.getActiveNannies().entrySet()) {
            UUID nannyUUID = entry.getKey();
            NannyEntity nanny = entry.getValue();
            if (eventOnlyNanny != null && !eventOnlyNanny.equals(nannyUUID)) continue; // set by speakIfNearby: one event, one Nanny
            NannyData data = nanny.getData();
            chatDebug(() -> "[NannyChat] loop iter: nannyUUID=" + nannyUUID + " name=" + (data != null ? data.getName() : "<null data>"));

            try {
                Location here = nanny.getLocation();
                chatDebug(() -> "[NannyChat]   here=" + (here == null ? "null" : here.getWorld().getName() + " " + here.getBlockX() + "," + here.getBlockY() + "," + here.getBlockZ()));
                if (here == null) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": not spawned"); continue; }
                if (roomCall) {
                    // Her room is private and is not limited by the nearby-chat radius (Nanny.Chat.Room.Radius).
                    if (!plugin.getNannyRoom().nannyHears(nanny, speaker)) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": too far from the room"); continue; }
                } else {
                if (!here.getWorld().equals(loc.getWorld())) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": different world"); continue; }
                double distSq = here.distanceSquared(loc);
                chatDebug(() -> "[NannyChat]   distSq=" + distSq + " radiusSq=" + (radius * radius));
                if (distSq > radius * radius) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": out of range (" + Math.sqrt(distSq) + " > " + radius + ")"); continue; }
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("[NannyChat] EXCEPTION in location check for " + (data != null ? data.getName() : "?") + ": " + t.getClass().getSimpleName() + ": " + t.getMessage());
                continue;
            }

            NannyEventLog log = manager.getEventLog(nannyUUID);
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.WARD_CHAT, speaker.getUniqueId(),
                        truncate(message, 80));
            }

            if (!data.isChatEnabled()) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": chat disabled"); continue; }
            // Owner settings "Talks in Local" / "Talks in Global" (the room is always open to her).
            final boolean reachesRoom = !roomCall && !data.isTalksInLocal() && isSyntheticPrompt(message)
                    && plugin.getNannyRoom().canReach(data, speaker);
            if (!NannyRoomPolicy.mayTakePart(roomCall, globalChannel, data.isTalksInLocal(),
                    data.isTalksInGlobal(), reachesRoom)) {
                chatDebug(() -> "[NannyChat] skip " + data.getName() + ": talks in local=" + data.isTalksInLocal()
                        + " global=" + data.isTalksInGlobal());
                continue;
            }
            if (!isAllowedSpeaker(speaker, data)) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": speaker not in chatRespondTo=" + data.getChatRespondTo()); continue; }
            // Reply gate bookkeeping: count every real chat message she hears (AI tier only;
            // the plugin's own "*event:" prompts are not chat). fireTriggers runs on the main thread.
            final boolean gateApplies = data.getChatTier() == NannyData.ChatTier.AI && !isSyntheticPrompt(message);
            if (gateApplies) {
                gateTracker.noteHeard(data.getNannyUUID(), speaker.getUniqueId(),
                        System.currentTimeMillis(), replyGateSettings());
            }
            // Asked about the rules: she recites them (no AI request, no score change).
            // Only a real player message: her own prompts ("*event: ...", greetings) never ask for the list.
            if (!isSyntheticPrompt(message) && NannyRules.asksAboutRules(message)
                    && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR) {
                // Its own short cooldown per speaker; it must not use up her reply cooldown,
                // or one player asking for the rules would keep her quiet for everyone else.
                long recitedAt = System.currentTimeMillis();
                String recitalKey = nannyUUID + ":" + speaker.getUniqueId();
                Long lastRecital = lastRulesRecital.get(recitalKey);
                if (lastRecital == null || recitedAt - lastRecital >= 30_000L) {
                    lastRulesRecital.put(recitalKey, recitedAt);
                    plugin.getLogger().info("[NannyChat] rules recited to " + speaker.getName() + " by " + data.getName()
                            + ", asked: '" + truncate(message, 60) + "'");
                    if (lastRulesRecital.size() > 2000) lastRulesRecital.clear();
                    recitRules(speaker, data);
                }
                continue;
            }
            // Furnace work ("I need 1,000 smooth stone", "stop the furnace work", ...):
            // only the first Nanny that hears it answers, and no AI reply follows.
            try {
                com.storynook.nanny.house.HouseWork houseWork = manager.getHouseWork();
                if (houseWork != null
                        && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    com.storynook.nanny.house.HouseRequestParser.Request houseReq =
                            com.storynook.nanny.house.HouseRequestParser.parse(message, houseWork.book());
                    if (houseReq != null) {
                        if (!houseHandled) {
                            houseHandled = true;
                            String houseReply = houseWork.handleRequest(data, speaker, houseReq);
                            long houseNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, houseNow);
                            lastResponse.put(nannyUUID, houseNow);
                            broadcast(nanny, data, houseReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_house_request", speaker.getName(),
                                        "kind", houseReq.kind().name(),
                                        "output", String.valueOf(houseReq.output()),
                                        "count", String.valueOf(houseReq.count()));
                            }
                        }
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] furnace work request failed: " + e);
            }
            // Trap orders ("put Alex in the trap", "let Alex out"): the first Nanny that
            // hears it answers, in code, and no AI reply follows.
            try {
                com.storynook.nanny.house.TrapService trapService = manager.getTrapService();
                if (trapService != null
                        && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    TrapRequestParser.Request trapReq = TrapRequestParser.parse(message);
                    // A held little's own plea ("let me out", "i'm stuck") goes to the Nanny
                    // holding them; "let me out" from anyone not shut in is ordinary talk.
                    if (trapReq != null && !trapService.shouldHandle(data, speaker, trapReq)) {
                        trapReq = null;
                    }
                    if (trapReq != null) {
                        if (!trapHandled) {
                            trapHandled = true;
                            String trapReply = trapService.handleRequest(data, speaker, trapReq);
                            long trapNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, trapNow);
                            lastResponse.put(nannyUUID, trapNow);
                            broadcast(nanny, data, trapReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_trap_request", speaker.getName(),
                                        "kind", trapReq.kind().name(),
                                        "name", String.valueOf(trapReq.name()));
                            }
                        }
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] trap request failed: " + e);
            }
            // What she carries: "what are you carrying", "give me the coal", "carry this".
            // Plain code, no AI; only when she carries something (or the ask is "carry this").
            try {
                com.storynook.nanny.mining.MineHelp mineHelp = manager.getMineHelp();
                com.storynook.nanny.house.HouseWork bagWork = manager.getHouseWork();
                if (mineHelp != null && bagWork != null
                        && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    // What she can hand over: her work bag, and the plain things in her own inventory.
                    java.util.Set<String> holding = new java.util.LinkedHashSet<>(bagWork.bagCounts(data).keySet());
                    for (org.bukkit.inventory.ItemStack own : data.getPersonalInventory()) {
                        if (com.storynook.nanny.mining.MineHelp.mayHandOver(own)) holding.add(own.getType().name());
                    }
                    com.storynook.nanny.mining.BagRequestParser.Request bagReq =
                            com.storynook.nanny.mining.BagRequestParser.parse(message, holding);
                    if (bagReq != null && (!bagWork.bagEmpty(data)
                            || bagReq.kind() == com.storynook.nanny.mining.BagRequestParser.Kind.TAKE
                            || (bagReq.kind() == com.storynook.nanny.mining.BagRequestParser.Kind.GIVE
                                    && bagReq.item() != null))) {
                        if (!bagHandled) {
                            bagHandled = true;
                            String bagReply = mineHelp.handleBagRequest(data, speaker, bagReq);
                            long bagNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, bagNow);
                            lastResponse.put(nannyUUID, bagNow);
                            broadcast(nanny, data, bagReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_bag_request", speaker.getName(),
                                        "kind", bagReq.kind().name(),
                                        "item", String.valueOf(bagReq.item()));
                            }
                        }
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] bag request failed: " + e);
            }
            // Which ores she points out: "I'm only looking for diamonds", "I'm not after coal",
            // "what ores are you looking for". Plain code, no AI. Only the owner or one of her littles.
            try {
                if (data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    com.storynook.nanny.mining.OrePreference.Request oreReq =
                            com.storynook.nanny.mining.OrePreference.parse(message);
                    if (oreReq != null && !oreHandled) {
                        String oreReply = com.storynook.nanny.mining.OrePreference.apply(data.getOreMuted(), oreReq);
                        if (oreReply != null) {
                            oreHandled = true;
                            if (oreReq.kind() != com.storynook.nanny.mining.OrePreference.Kind.LIST) data.markDirty();
                            long oreNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, oreNow);
                            lastResponse.put(nannyUUID, oreNow);
                            broadcast(nanny, data, oreReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_ore_request", speaker.getName(),
                                        "kind", oreReq.kind().name(),
                                        "muted", String.join("+", data.getOreMuted()));
                            }
                            continue;
                        }
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] ore request failed: " + e);
            }
            // Diaper check: "check me", "check my diaper", "am I wet". Plain code, no AI: the first Nanny
            // who hears it notes it and walks over to check (DiaperCheckTask), and her line for what she
            // finds is the answer. Talk about the potty or an accident only makes the next check come sooner.
            try {
                NannyCareEngine checkEngine = manager.getCareEngine();
                DiaperCheckWiring checks = checkEngine == null ? null : checkEngine.getDiaperChecks();
                if (checks != null && checks.enabled(data) && !isSyntheticPrompt(message)
                        && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR) {
                    if (DiaperCheckAsk.asksForCheck(message)) {
                        if (!checkAskHandled) {
                            checkAskHandled = true;
                            checks.noteAsked(data, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_check_request", speaker.getName());
                            }
                        }
                        continue;
                    }
                    if (DiaperCheckAsk.pottyTalk(message)) checks.notePottyTalk(data, speaker);
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] diaper check request failed: " + e);
            }
            // Diapers to order: "make 10 diapers", "stop making diapers", "how many diapers are
            // left to make". Plain code, no AI. Only the owner or one of her littles.
            try {
                if (data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    DiaperOrderParser.Request diaperReq = DiaperOrderParser.parse(message);
                    if (diaperReq != null) {
                        if (!diaperOrderHandled) {
                            diaperOrderHandled = true;
                            String diaperReply;
                            NannyCareEngine diaperEngine = manager.getCareEngine();
                            NannyInventoryManager diaperInv =
                                    diaperEngine == null ? null : diaperEngine.getInventoryManager();
                            switch (diaperReq.kind()) {
                                case STOP -> {
                                    int left = data.getDiaperOrder() + data.getThickDiaperOrder();
                                    data.setDiaperOrder(0);
                                    data.setThickDiaperOrder(0);
                                    data.markDirty();
                                    diaperReply = left > 0 ? "All right, no more diapers for now."
                                            : "I'm not making any diapers.";
                                }
                                case STATUS -> diaperReply = data.getDiaperOrder() + data.getThickDiaperOrder() > 0
                                        ? (data.getDiaperOrder() + data.getThickDiaperOrder()) + " still to make"
                                            + (data.getThickDiaperOrder() > 0 ? " (" + data.getThickDiaperOrder() + " thick)." : ".")
                                        : "I'm not making any diapers.";
                                default -> {
                                    boolean thick = diaperReq.thick();
                                    if (thick) data.setThickDiaperOrder(Math.min(64, data.getThickDiaperOrder() + diaperReq.count()));
                                    else data.setDiaperOrder(Math.min(64, data.getDiaperOrder() + diaperReq.count()));
                                    data.markDirty();
                                    // What is short for the kind she will make next (ordinary ones come first).
                                    String shortage = diaperInv == null ? null
                                            : diaperInv.diaperShortage(data, data.getDiaperOrder() <= 0);
                                    diaperReply = "All right, " + diaperReq.count() + (thick ? " thick" : "")
                                            + (diaperReq.count() == 1 ? " diaper." : " diapers.")
                                            + (shortage == null || shortage.startsWith("I have") ? "" : " " + shortage);
                                }
                            }
                            long diaperNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, diaperNow);
                            lastResponse.put(nannyUUID, diaperNow);
                            broadcast(nanny, data, diaperReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_diaper_request", speaker.getName(),
                                        "kind", diaperReq.kind().name(),
                                        "count", String.valueOf(diaperReq.count()),
                                        "thick", String.valueOf(diaperReq.thick()));
                            }
                        }
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] diaper order failed: " + e);
            }
            // Building: "build a sugar cane farm here", "what farms can you build", "what do
            // you still need for the farm", "stop building". Checked before the farm hook
            // because these messages contain the word "farm" too. Plain code, no AI.
            try {
                com.storynook.nanny.build.BuildService buildService = manager.getBuildService();
                if (buildService != null && com.storynook.nanny.build.BuildService.ENABLED
                        && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    com.storynook.nanny.build.BuildRequestParser.Request buildReq =
                            com.storynook.nanny.build.BuildRequestParser.parse(message,
                                    com.storynook.nanny.build.BlueprintLibrary.phrases());
                    if (buildReq != null) {
                        if (!buildHandled) {
                            buildHandled = true;
                            String buildReply = buildService.handleRequest(data, speaker, buildReq);
                            long buildNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, buildNow);
                            lastResponse.put(nannyUUID, buildNow);
                            broadcast(nanny, data, buildReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_build_request", speaker.getName(),
                                        "kind", buildReq.kind().name(),
                                        "plan", String.valueOf(buildReq.blueprintId()));
                            }
                        }
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] build request failed: " + e);
            }
            // Farms: "run the wheat farm", "keep the farm going", "stop the farm", "what farms
            // do you know". Plain code, no AI.
            try {
                com.storynook.nanny.farm.FarmService farmService = manager.getFarmService();
                if (farmService != null
                        && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                        && !isSyntheticPrompt(message)) {
                    com.storynook.nanny.farm.FarmRequestParser.Request farmReq =
                            com.storynook.nanny.farm.FarmRequestParser.parse(message,
                                    farmService.knownProduce(data));
                    if (farmReq != null) {
                        if (!farmHandled) {
                            farmHandled = true;
                            String farmReply = farmService.handleRequest(data, speaker, farmReq);
                            long farmNow = System.currentTimeMillis();
                            lastChatReply.put(nannyUUID, farmNow);
                            lastResponse.put(nannyUUID, farmNow);
                            broadcast(nanny, data, farmReply, speaker);
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_farm_request", speaker.getName(),
                                        "kind", farmReq.kind().name(),
                                        "produce", String.valueOf(farmReq.produce()));
                            }
                        }
                        continue;
                    }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[NannyChat] farm request failed: " + e);
            }
            // Written-line tiers (no AI): a request for a drink, food or a change is answered
            // with a canned line and, when she agrees, the real action.
            if (data.getChatTier() != NannyData.ChatTier.AI
                    && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR) {
                CareRequest.Kind asked = CareRequest.detect(message);
                if (asked != null) {
                    NannyCareEngine careEngine = manager.getCareEngine();
                    BehaviorScoreboard careSb = manager.getBehaviorScoreboard();
                    int careScore = careSb == null ? 0 : careSb.getScore(data, speaker.getUniqueId());
                    String careMood = data.getMoodTier() == null ? null : data.getMoodTier().name();
                    long careNow = System.currentTimeMillis();
                    Long careLast = lastChatReply.get(nannyUUID);
                    String notYet = asked == CareRequest.Kind.CHANGE ? ChangeDelayWiring.notYetLine(plugin, data, speaker) : null;
                    if (notYet != null && (careLast == null || careNow - careLast >= 3000L)) {
                        lastChatReply.put(nannyUUID, careNow);
                        lastResponse.put(nannyUUID, careNow);
                        broadcast(nanny, data, notYet, speaker);
                    } else if (careLast == null || careNow - careLast >= 3000L) {
                        boolean grant = CareRequest.grantsWithoutAi(careMood, careScore);
                        boolean ok = true;
                        if (grant) ok = careEngine != null && careEngine.requestCare(data, speaker, asked);
                        if (ok) {
                            String careLine = pickBasicLine(grant ? "care_request_yes" : "care_request_no", data);
                            if (careLine != null) {
                                lastChatReply.put(nannyUUID, careNow);
                                lastResponse.put(nannyUUID, careNow);
                                broadcast(nanny, data, applyPlaceholders(careLine, speaker, data), speaker);
                            }
                        }
                    }
                    continue;
                }
            }
            // Written tiers: a little who asks about their tummy or the laxative gets an answer from her record (decided in code).
            if (data.getChatTier() != NannyData.ChatTier.AI && !isSyntheticPrompt(message)
                    && data.relationshipOf(speaker.getUniqueId()) == SpeakerRelationship.LITTLE && LaxTalk.asks(message)) {
                String laxCat = LaxWiring.writtenCategory(plugin, data, speaker, true, null, false);
                String laxLine = laxCat == null ? null : pickBasicLine(laxCat, data);
                if (laxLine != null) {
                    long laxNow = System.currentTimeMillis();
                    lastChatReply.put(nannyUUID, laxNow);
                    lastResponse.put(nannyUUID, laxNow);
                    broadcast(nanny, data, applyPlaceholders(laxLine, speaker, data), speaker);
                    continue;
                }
            }
            if (countWords(message) < minWords) { chatDebug(() -> "[NannyChat] skip " + data.getName() + ": only " + countWords(message) + " words (need " + minWords + ")"); continue; }

            long now = System.currentTimeMillis();
            // Cost-control throttle for user-initiated chat. Distinct from
            // lastResponse (which is poked by ambient/reminder background lines)
            // so that Nanny saying something autonomously doesn't block her
            // from replying to the user for 30 seconds afterwards.
            Long last = lastChatReply.get(nannyUUID);
            // A real message from her owner or a little is never silently dropped because she is
            // busy: it is held and answered as soon as she is free (see holdForSlot). Her own
            // automatic reactions give way to such a message and are simply skipped.
            final boolean holdable = gateApplies && !isSyntheticPrompt(message)
                    && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR;
            final long holdMs = heldMessageMaxWaitMs();
            if (isSyntheticPrompt(message) && pendingChat.hasPending(nannyUUID, now, holdMs)) {
                chatDebug(() -> "[NannyChat] skip " + data.getName() + ": automatic reaction gives way to a waiting message");
                continue;
            }
            final boolean slotBusy = (last != null && (now - last) < throttleSec * 1000L)
                    || isAiBusy(nannyUUID, now);
            if (slotBusy && !holdable) {
                chatDebug(() -> "[NannyChat] skip " + data.getName() + ": throttle or request in flight");
                continue;
            }

            // BASIC tier: gate on Nanny name / keyword match — canned lines would feel
            // repetitive if every message triggered. AI tier bypasses the gate so the
            // model can reply conversationally to anything; the 30s throttle prevents
            // spam. On AI failure, respond() falls back to pickBasicLine(category, ...)
            // which returns null for the "general" sentinel — i.e. silent fallback.
            String category = pickCategory(message, data, ambientPct);
            boolean isAiTier = data.getChatTier() == NannyData.ChatTier.AI;
            // A potty request is always answered (decided in code), whatever words the keyword table knows.
            if (!isAiTier && category == null && !isSyntheticPrompt(message)
                    && data.relationshipOf(speaker.getUniqueId()) == SpeakerRelationship.LITTLE
                    && PermissionLedger.askedAbout(message) == PermissionLedger.Subject.POTTY) {
                category = "general";
            }
            if (!isAiTier && category == null) continue;
            if (category == null) category = "general";

            // "I'm tired": she treats it as a request for bed. With no crib she can use, she says so
            // (and that is her answer); otherwise the usual reply follows.
            if ("keyword_tired".equals(category) && !slotBusy
                    && data.relationshipOf(speaker.getUniqueId()) != SpeakerRelationship.VISITOR
                    && answerTiredWithNoCrib(speaker, data, nanny)) {
                continue;
            }

            // Reply gate: decide in code, before any AI request is queued. AI tier only;
            // the written-line tier above is untouched. Mechanical behaviour-word scoring
            // lives in BehaviorSignals (its own chat listener) and is not affected. A
            // skipped message is still added to the AI history so she knows what was said.
            if (gateApplies) {
                ReplyGate.Settings gs = replyGateSettings();
                ReplyGate.Input gateIn = buildGateInput(speaker, message, data, nanny, gs, now, globalChannel);
                ReplyGate.Decision gd = roomCall ? ReplyGate.decideRoom(gateIn, gs) : ReplyGate.decide(gateIn, gs);
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("reply_gate", speaker.getName(),
                            "nanny", data.getName(), "reply", String.valueOf(gd.reply),
                            "reason", gd.reason.name());
                }
                String runKey = data.getNannyUUID() + ":" + speaker.getUniqueId();
                if (gd.reply && gd.reason == ReplyGate.Reason.FOLLOW_UP) {
                    followUpRuns.merge(runKey, 1, Integer::sum);
                } else if (gd.reply || gd.reason != ReplyGate.Reason.OVER_BUDGET) {
                    // any other answer, or a message she let pass, ends the run
                    followUpRuns.remove(runKey);
                }
                if (!gd.reply) {
                    chatDebug(() -> "[NannyChat] skip " + data.getName() + ": reply gate (" + gd.reason + ")");
                    recordAiTurn(data, speaker, "user", cleanPlayerText(message));
                    continue;
                }
            }

            if (channelName != null && NannyRoomPolicy.repliesToChannel(roomCall, globalChannel, data.isTalksInGlobal())) {
                // Her answer goes back to the channel it was said in.
                if (globalReplies.size() > 500) globalReplies.clear();
                globalReplies.put(nannyUUID + ":" + speaker.getUniqueId(), new GlobalReply(channelName, now));
            }

            if (holdable) {
                // The hard cap per speaker per minute stays: it is what protects against spam.
                if (!pendingChat.allowMessage(nannyUUID, speaker.getUniqueId(), now,
                        configInt("Nanny_Chat_Max_Messages_Per_Speaker_Per_Minute", 12))) {
                    chatDebug(() -> "[NannyChat] skip " + data.getName() + ": per-speaker message cap");
                    recordAiTurn(data, speaker, "user", cleanPlayerText(message));
                    continue;
                }
                if (slotBusy) {
                    holdForSlot(speaker, data, category, message, now, throttleSec);
                    continue;
                }
            }

            // Update both maps:
            // - lastChatReply guards future user-chat triggers (cost throttle)
            // - lastResponse lets background tasks (ambient idle) push their
            //   timer forward so they don't fire on top of the chat reply
            lastChatReply.put(nannyUUID, now);
            lastResponse.put(nannyUUID, now);
            respond(speaker, data, nanny, category, message);
        }
    }

    // -------------------------------------------------------------------
    // Held messages: nothing a little says to her is lost because she is busy
    // -------------------------------------------------------------------

    /** How long a held message may wait before it is dropped (config, default 20 s). */
    private long heldMessageMaxWaitMs() {
        return Math.max(1, configInt("Nanny_Chat_Held_Message_Max_Wait_Seconds", 20)) * 1000L;
    }

    /** True while one of her AI requests has not come back (a stuck one stops counting after a while). */
    private boolean isAiBusy(UUID nannyId, long now) {
        Integer n = aiInFlight.get(nannyId);
        if (n == null || n <= 0) return false;
        Long since = aiInFlightSince.get(nannyId);
        return since != null && now - since < AI_IN_FLIGHT_MAX_MS;
    }

    private void noteAiStarted(UUID nannyId) {
        aiInFlight.merge(nannyId, 1, Integer::sum);
        aiInFlightSince.put(nannyId, System.currentTimeMillis());
    }

    private void noteAiDone(UUID nannyId) {
        int left = aiInFlight.merge(nannyId, -1, Integer::sum);
        if (left <= 0) { aiInFlight.remove(nannyId); aiInFlightSince.remove(nannyId); }
        if (pendingChat.hasPending(nannyId, System.currentTimeMillis(), heldMessageMaxWaitMs())) {
            scheduleDrain(nannyId, 1L);
        }
    }

    /** Keeps the message and answers it as soon as her cooldown and her running request are over. */
    private void holdForSlot(Player speaker, NannyData data, String category, String message,
                             long now, int throttleSec) {
        UUID nannyId = data.getNannyUUID();
        pendingChat.hold(nannyId, speaker.getUniqueId(), category, message, now);
        Long last = lastChatReply.get(nannyId);
        long wait = last == null ? 0L : Math.max(0L, throttleSec * 1000L - (now - last));
        scheduleDrain(nannyId, isAiBusy(nannyId, now) ? 20L : wait / 50L + 1L);
        chatDebug(() -> "[NannyChat] held a message for " + data.getName() + " from " + speaker.getName());
    }

    /** Schedules (or brings forward) the check that answers a held message. Main thread. */
    private void scheduleDrain(UUID nannyId, long delayTicks) {
        long ticks = Math.max(1L, delayTicks);
        long due = System.currentTimeMillis() + ticks * 50L;
        Long existing = drainDue.get(nannyId);
        if (existing != null && existing <= due) return;
        org.bukkit.scheduler.BukkitTask old = drainTasks.remove(nannyId);
        if (old != null) old.cancel();
        drainDue.put(nannyId, due);
        drainTasks.put(nannyId, Bukkit.getScheduler().runTaskLater(plugin, () -> {
            drainTasks.remove(nannyId);
            drainDue.remove(nannyId);
            drainPending(nannyId);
        }, ticks));
    }

    /** Answers the oldest waiting speaker (all their held messages as one turn) when she is free. */
    private void drainPending(UUID nannyId) {
        long now = System.currentTimeMillis();
        long holdMs = heldMessageMaxWaitMs();
        if (!pendingChat.hasPending(nannyId, now, holdMs)) return;
        NannyEntity nanny = manager.getActiveNannies().get(nannyId);
        NannyData data = nanny == null ? null : nanny.getData();
        if (data == null) { pendingChat.forget(nannyId); return; }
        int throttleSec = configInt("Nanny_Chat_AI_Cooldown_Seconds", 30);
        Long last = lastChatReply.get(nannyId);
        long wait = last == null ? 0L : throttleSec * 1000L - (now - last);
        if (wait > 0L || isAiBusy(nannyId, now)) {
            scheduleDrain(nannyId, wait > 0L ? wait / 50L + 1L : 10L);
            return;
        }
        PendingChat.Batch batch = pendingChat.take(nannyId, now, holdMs);
        if (batch == null) return;
        Player speaker = Bukkit.getPlayer(batch.speaker);
        if (speaker != null && speaker.isOnline() && data.isChatEnabled()) {
            lastChatReply.put(nannyId, now);
            lastResponse.put(nannyId, now);
            plugin.getLogger().info("[NannyChat] answering " + batch.count + " held message(s) from " + speaker.getName());
            respond(speaker, data, nanny, batch.category == null ? "general" : batch.category, batch.text);
        }
        if (pendingChat.hasPending(nannyId, now, holdMs)) scheduleDrain(nannyId, 10L);
    }

    // -------------------------------------------------------------------
    // Trigger evaluation
    // -------------------------------------------------------------------

    /** Cuts a player's message to Usage.Max_Message_Length when usage tracking is on (0 or less = no cut). */
    private String capUserMessage(String message) {
        if (message == null || isSyntheticPrompt(message)) return message;
        AiUsageStore store = plugin.getAiUsageStore();
        if (store == null || !store.isEnabled()) return message;
        int max = store.getMaxMessageLength();
        if (max <= 0 || message.length() <= max) return message;
        return message.substring(0, max);
    }

    /**
     * True only while the plugin itself is feeding one of its own prompts through
     * {@link #fireSynthetic}. It is decided by WHO made the call, never by how the text
     * starts: a player typing "*event: ..." is an ordinary chat message (reply gate,
     * length cap and normal charging all apply). Main thread only.
     */
    private boolean syntheticCall = false;

    private boolean isSyntheticPrompt(String message) {
        return syntheticCall && message != null && message.startsWith("*");
    }

    /** The plugin's own prompts (events, log-in greeting, being punched) enter here. */
    public void fireSynthetic(Player subject, String prompt) {
        boolean prev = syntheticCall;
        syntheticCall = true;
        try {
            fireTriggers(subject, prompt, false);
        } finally {
            syntheticCall = prev;
        }
    }

    private static final java.util.regex.Pattern FAKE_SYSTEM_PREFIX =
            java.util.regex.Pattern.compile("^\\s*\\*+\\s*(?=(event:|has just|just punched))", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Player text as it may be shown to the model: capped, no tags, not dressed up as a plugin prompt. */
    private String cleanPlayerText(String raw) {
        String s = PermissionLedger.stripTagsFromPlayerText(capUserMessage(raw));
        return s == null ? null : FAKE_SYSTEM_PREFIX.matcher(s).replaceFirst("");
    }

    /** Reads the reply-gate numbers from the global config each time, so a reload takes effect. */
    private ReplyGate.Settings replyGateSettings() {
        ReplyGate.Settings d = ReplyGate.Settings.defaults();
        return new ReplyGate.Settings(
                configBool("Nanny_Chat_Reply_Gate_Enabled", d.enabled),
                configDouble("Nanny_Chat_Reply_Gate_Ambient_Chance", d.ambientChance),
                configDouble("Nanny_Chat_Reply_Gate_Visitor_Chance", d.visitorChance),
                configDouble("Nanny_Chat_Reply_Gate_Global_Chance", d.globalChance),
                configInt("Nanny_Chat_Reply_Gate_Busy_Messages", d.busyMessages),
                configInt("Nanny_Chat_Reply_Gate_Busy_Window_Seconds", d.busyWindowSeconds),
                configInt("Nanny_Chat_Reply_Gate_Follow_Up_Seconds", d.followUpSeconds),
                configInt("Nanny_Chat_Reply_Gate_Max_Replies_Per_Minute", d.maxRepliesPerMinute),
                configBool("Nanny_Chat_Reply_Gate_Solo_Reply", d.soloReply));
    }

    private ReplyGate.Input buildGateInput(Player speaker, String message, NannyData data,
                                           NannyEntity nanny, ReplyGate.Settings gs, long now, boolean globalChannel) {
        UUID nannyId = data.getNannyUUID();
        UUID speakerId = speaker.getUniqueId();
        SpeakerRelationship rel = data.relationshipOf(speakerId);
        boolean ownerOrLittle = rel != SpeakerRelationship.VISITOR;
        // globalChannel comes from the chat bridge (VentureChat tells us the channel). Plain
        // server chat has no channels, so there it is always false.
        long lastReplyAt = gateTracker.lastReplyTo(nannyId, speakerId);
        long msSince = lastReplyAt < 0 ? Long.MAX_VALUE : now - lastReplyAt;
        // A follow-up is for the next thing someone says after she answers them, not a licence
        // to answer everything from then on: after two in a row it goes back to chance.
        Integer run = followUpRuns.get(nannyId + ":" + speakerId);
        if (run != null && run >= MAX_FOLLOW_UPS_IN_A_ROW) msSince = Long.MAX_VALUE;
        return new ReplyGate.Input(message, data.getName(), ownerOrLittle, globalChannel,
                gateTracker.heardInWindow(nannyId, now, gs.busyWindowSeconds * 1000L),
                msSince,
                lastReplyAt >= 0 && gateTracker.someoneElseSpokeSince(nannyId, speakerId, lastReplyAt),
                gateTracker.repliesInLastMinute(nannyId, now),
                countPeopleNearby(data, nanny),
                random.nextDouble());
    }

    /** Owner plus littles currently online, in her world and within the chat radius of her. */
    private int countPeopleNearby(NannyData data, NannyEntity nanny) {
        Location here = nanny.getLocation();
        if (here == null || here.getWorld() == null) return 0;
        double r = configInt("Nanny_Chat_Local_Radius", 30);
        java.util.Set<UUID> ids = new java.util.HashSet<>();
        if (data.getOwnerUUID() != null) ids.add(data.getOwnerUUID());
        if (data.getLittles() != null) ids.addAll(data.getLittles());
        int n = 0;
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            Location pl = p.getLocation();
            if (pl == null || !here.getWorld().equals(pl.getWorld())) continue;
            if (here.distanceSquared(pl) <= r * r) n++;
        }
        return n;
    }

    /**
     * Per-Nanny bookkeeping for {@link ReplyGate}: when messages were heard, who said
     * them, and when she replied. Entries older than the longest window are dropped on
     * every write and each queue is size-capped. All methods are synchronized because
     * fireTriggers runs on the main thread but replies are noted from the AI callback.
     */
    static final class ReplyGateTracker {
        private static final int MAX_ENTRIES = 200;
        private static final long MINUTE_MS = 60_000L;
        private final Map<UUID, Deque<long[]>> heardAt = new HashMap<>();
        private final Map<UUID, Deque<UUID>> heardBy = new HashMap<>();
        private final Map<UUID, Deque<Long>> replies = new HashMap<>();
        private final Map<UUID, Map<UUID, Long>> lastReplyTo = new HashMap<>();

        private static long keepMs(ReplyGate.Settings s) {
            return Math.max(MINUTE_MS, Math.max(s.busyWindowSeconds, s.followUpSeconds) * 1000L);
        }

        synchronized void noteHeard(UUID nanny, UUID speaker, long now, ReplyGate.Settings s) {
            Deque<long[]> times = heardAt.computeIfAbsent(nanny, k -> new ArrayDeque<>());
            Deque<UUID> who = heardBy.computeIfAbsent(nanny, k -> new ArrayDeque<>());
            times.addLast(new long[]{now});
            who.addLast(speaker);
            long cutoff = now - keepMs(s);
            while (!times.isEmpty() && (times.peekFirst()[0] < cutoff || times.size() > MAX_ENTRIES)) {
                times.removeFirst();
                who.removeFirst();
            }
        }

        synchronized void noteReply(UUID nanny, UUID speaker, long now, ReplyGate.Settings s) {
            Deque<Long> rs = replies.computeIfAbsent(nanny, k -> new ArrayDeque<>());
            rs.addLast(now);
            long cutoff = now - keepMs(s);
            while (!rs.isEmpty() && (rs.peekFirst() < cutoff || rs.size() > MAX_ENTRIES)) rs.removeFirst();
            Map<UUID, Long> per = lastReplyTo.computeIfAbsent(nanny, k -> new HashMap<>());
            per.put(speaker, now);
            per.values().removeIf(t -> t < cutoff);
        }

        synchronized int heardInWindow(UUID nanny, long now, long windowMs) {
            Deque<long[]> times = heardAt.get(nanny);
            if (times == null) return 0;
            int n = 0;
            for (long[] t : times) if (t[0] >= now - windowMs) n++;
            return n;
        }

        synchronized int repliesInLastMinute(UUID nanny, long now) {
            Deque<Long> rs = replies.get(nanny);
            if (rs == null) return 0;
            int n = 0;
            for (Long t : rs) if (t >= now - MINUTE_MS) n++;
            return n;
        }

        /** Epoch millis of her last reply to this speaker, or -1 if none is remembered. */
        synchronized long lastReplyTo(UUID nanny, UUID speaker) {
            Map<UUID, Long> per = lastReplyTo.get(nanny);
            Long t = per == null ? null : per.get(speaker);
            return t == null ? -1L : t;
        }

        /** True when somebody other than {@code speaker} was heard after {@code since}. */
        synchronized boolean someoneElseSpokeSince(UUID nanny, UUID speaker, long since) {
            Deque<long[]> times = heardAt.get(nanny);
            Deque<UUID> who = heardBy.get(nanny);
            if (times == null || who == null) return false;
            java.util.Iterator<long[]> ti = times.iterator();
            java.util.Iterator<UUID> wi = who.iterator();
            while (ti.hasNext() && wi.hasNext()) {
                long t = ti.next()[0];
                UUID w = wi.next();
                if (t > since && !w.equals(speaker)) return true;
            }
            return false;
        }

        /** Drops everything remembered for one Nanny (for use when she is removed). */
        synchronized void forget(UUID nanny) {
            heardAt.remove(nanny);
            heardBy.remove(nanny);
            replies.remove(nanny);
            lastReplyTo.remove(nanny);
        }
    }

    private boolean isAllowedSpeaker(Player speaker, NannyData data) {
        UUID id = speaker.getUniqueId();
        switch (data.getChatRespondTo()) {
            case OWNER:
                return id.equals(data.getOwnerUUID());
            case LISTED:
                return id.equals(data.getOwnerUUID())
                        || (data.getChatListedPlayers() != null
                            && data.getChatListedPlayers().contains(id))
                        || data.getLittles().contains(id);
            case ANYONE:
            default:
                return true;
        }
    }

    /** True when the little asked for bed and she had no crib to use, and has said so. */
    private boolean answerTiredWithNoCrib(Player speaker, NannyData data, NannyEntity nanny) {
        NannyCareEngine careEngine = manager.getCareEngine();
        com.storynook.nanny.tasks.carry.CribDestination cribs = careEngine == null ? null : careEngine.getCribDestination();
        if (cribs == null) return false;
        if (cribs.askForBed(data, speaker) != com.storynook.nanny.tasks.carry.CribDestination.AskResult.NO_CRIB) {
            return false;
        }
        String line = pickBasicLine("no_crib_for_bed", data);
        if (line == null) return false;
        long now = System.currentTimeMillis();
        lastChatReply.put(data.getNannyUUID(), now);
        lastResponse.put(data.getNannyUUID(), now);
        broadcast(nanny, data, applyPlaceholders(line, speaker, data), speaker);
        return true;
    }

    private int countWords(String message) {
        if (message == null) return 0;
        String trimmed = message.trim();
        if (trimmed.isEmpty()) return 0;
        return trimmed.split("\\s+").length;
    }

    private String pickCategory(String message, NannyData data, int ambientPct) {
        String lower = message.toLowerCase();
        String name = data.getName() == null ? "" : data.getName().toLowerCase();
        if (!name.isEmpty() && lower.contains(name)) {
            return "greeting";
        }
        for (java.util.Map.Entry<String, String> e : KEYWORD_MAP.entrySet()) {
            if (lower.contains(e.getKey())) {
                if (messages.containsKey(e.getValue())) return e.getValue();
            }
        }
        // Idle ambient is now timer-driven (D3) — chat path no longer rolls for it
        return null;
    }

    // -------------------------------------------------------------------
    // Response dispatch (BASIC + AI)
    // -------------------------------------------------------------------

    private void respond(Player speaker, NannyData data, NannyEntity nanny,
                         String category, String rawUserMessage) {
        // A little asks for the potty: the answer is decided in code (PottyAnswer) for every tier.
        // The AI tier is told the decision for this turn; the written tier says its line for it.
        if (!isSyntheticPrompt(rawUserMessage) && data.relationshipOf(speaker.getUniqueId()) == SpeakerRelationship.LITTLE
                && PermissionLedger.askedAbout(cleanPlayerText(rawUserMessage)) == PermissionLedger.Subject.POTTY) {
            PottyAnswer.Answer decided = PermissionWiring.answerPotty(plugin, data, speaker);
            UseDiaperOrderWiring.onPottyAnswer(plugin, data, speaker, decided, cleanPlayerText(rawUserMessage));
            // Told to hold it or to use the diaper: a reason to look at the diaper soon.
            if (decided != null && decided.isDenial() && manager.getCareEngine() != null
                    && manager.getCareEngine().getDiaperChecks() != null) {
                manager.getCareEngine().getDiaperChecks().noteRefusedPotty(data, speaker);
            }
            if (decided != null && data.getChatTier() != NannyData.ChatTier.AI) {
                String line = pickBasicLine(decided.category, data);
                if (line != null) {
                    broadcast(nanny, data, withLax(data, speaker, applyPlaceholders(line, speaker, data), null, true, false), speaker);
                    return;
                }
            }
        }
        respondInner(speaker, data, nanny, category, rawUserMessage);
    }

    private void respondInner(Player speaker, NannyData data, NannyEntity nanny,
                         String category, String rawUserMessage) {
        // With AI usage tracking on, a player's message is cut to Max_Message_Length
        // before it goes anywhere (history, model). Automatic prompts are never cut.
        // Bracket/angle tags typed by a player are removed so the model never sees one to copy.
        final String userMessage = isSyntheticPrompt(rawUserMessage) ? rawUserMessage : cleanPlayerText(rawUserMessage);
        plugin.getLogger().info("[NannyChat] respond " + data.getName() + " tier=" + data.getChatTier() + " category=" + category);
        if (data.getChatTier() == NannyData.ChatTier.AI) {
            MembershipProvider provider = manager.getMembershipProvider();
            boolean unlocked = provider != null && provider.isUnlocked(data.getOwnerUUID());
            plugin.getLogger().info("[NannyChat] AI check: providerClass=" + (provider != null ? provider.getClass().getSimpleName() : "null") + " unlocked=" + unlocked + " endpoint=" + (aiChain.isEmpty() ? "EMPTY" : "set") + " owner=" + data.getOwnerUUID());
            if (unlocked && !aiChain.isEmpty()) {
                final AiCallback aiCallback = aiText -> {
                    plugin.getLogger().info("[NannyChat] AI response received: "
                            + (aiText == null ? "<null>" : aiText.isEmpty() ? "<empty>" : "'" + truncate(aiText, 60) + "'"));
                    // <SKIP> sentinel — the model decides not to reply. Per system
                    // prompt, model returns only "<SKIP>" (case-insensitive, optional
                    // whitespace) when the message doesn't warrant a response.
                    // Parse tags FIRST so SCORE/PUNISH/REWARD always apply, even when the
                    // visible reply is <SKIP>. The AI can score a message without engaging in chat.
                    ParseResult parsed = parseTagsForTest(aiText);
                    String cleanedText = parsed.cleanedText;
                    // The trigger word this reply was asked to carry (see TriggerSwap), taken once.
                    final String dueWord = takeAskedWord(data, speaker);
                    boolean stateTagAccepted = false;   // a punishment / reward / care / permission tag that code carried out
                    boolean replacedByGuard = false;    // a guard swapped the reply for its own line
                    DisciplineDispatcher dispatcher = manager.getDisciplineDispatcher();
                    BehaviorScoreboard sb = manager.getBehaviorScoreboard();
                    // Relationship gate for AI-emitted tags. The system prompt
                    // already tells the model "do not apply discipline or behavior
                    // tags to OWNER/VISITOR" — this is the enforcement: even if the
                    // model disobeys, only a LITTLE's record can be moved by AI
                    // SCORE / PUNISH / REWARD tags. Mirrors the BehaviorSignals gate.
                    SpeakerRelationship aiTagRel = data.relationshipOf(speaker.getUniqueId());
                    boolean tagsAllowed = aiTagRel == SpeakerRelationship.LITTLE;
                    // A punishment tag counts only on a line that code itself finds misbehaviour (see PunishGate).
                    final boolean punishPlayerLine = !isSyntheticPrompt(userMessage);
                    final boolean punishRude = punishPlayerLine && AiScoreJudge.isRude(userMessage, rudePhrases);
                    final Integer punishScore = punishPlayerLine && tagsAllowed
                            ? PunishGate.lowest(judgedAiScores(parsed, userMessage, data, speaker)) : null;
                    // A drink or food request is decided in code (see CareAnswer); a CARE tag only agrees or is ignored.
                    final CareAnswer.Answer careDecision = tagsAllowed && punishPlayerLine
                            ? takeCareDecision(data, speaker, userMessage) : null;
                    for (ParsedTag tag : parsed.tags) {
                        if (!tagsAllowed) {
                            plugin.getLogger().info("[Discipline] AI " + tag.type
                                    + " tag suppressed — speaker " + speaker.getName()
                                    + " is " + aiTagRel + ", not LITTLE.");
                            continue;
                        }
                        if ("SCORE".equals(tag.type)) {
                            if (sb == null) continue;
                            try {
                                int rawDelta = Math.max(-15, Math.min(15, Integer.parseInt(tag.action)));
                                // Fairness is decided here in code, not by trusting the model's number:
                                // one judgment is a small step (a bigger one only for open rudeness),
                                // needs, questions and answers never cost points, and her remarks on
                                // her own reactions never do either. See AiScoreJudge.
                                boolean synthetic = isSyntheticPrompt(userMessage);
                                String evCat = synthetic ? AiScoreJudge.eventCategory(userMessage) : null;
                                boolean realChat = !synthetic;
                                PlayerStats spStats = plugin.getPlayerStats(speaker.getUniqueId());
                                boolean punished = spStats != null && spStats.isDiaperPunishment();
                                boolean statedNeed = realChat && PermissionLedger.askedAbout(userMessage) != null;
                                boolean answerToHer = realChat && lastAssistantAsked(data, speaker);
                                boolean rude = realChat && AiScoreJudge.isRude(userMessage, rudePhrases);
                                boolean plea = realChat && AiScoreJudge.isPlea(userMessage);
                                int delta = AiScoreJudge.judge(rawDelta,
                                        configInt("Nanny_Behavior_AI_Score_Max_Step", AiScoreJudge.DEFAULT_MAX_STEP),
                                        configInt("Nanny_Behavior_AI_Score_Max_Rude_Step", 6),
                                        evCat, punished, statedNeed, answerToHer, rude, plea);
                                if (delta != rawDelta) {
                                    plugin.getLogger().info("[Discipline] AI score tag " + rawDelta + " limited to " + delta
                                            + " (need=" + statedNeed + " answer=" + answerToHer + " plea=" + plea + " rude=" + rude
                                            + " event=" + evCat + ")");
                                }
                                if (delta == 0 && rawDelta != 0) continue;
                                int before = sb.getScore(data, speaker.getUniqueId());
                                sb.record(data, speaker.getUniqueId(), "ai_judgment", delta, realChat ? userMessage : null);
                                int after = sb.getScore(data, speaker.getUniqueId());
                                plugin.getLogger().info("[Discipline] AI score tag " + delta
                                        + " on " + speaker.getName() + ": " + before + " -> " + after);
                            } catch (NumberFormatException nfe) {
                                plugin.getLogger().info("[Discipline] bad SCORE tag: " + tag.action);
                            }
                        } else if ("PUNISH".equals(tag.type) || "REWARD".equals(tag.type)) {
                            if ("PUNISH".equals(tag.type)) {
                                PunishGate.Verdict pv = PunishGate.decide(punishPlayerLine, punishRude, punishScore);
                                if (!pv.allowed()) {
                                    plugin.getLogger().info("[Discipline] AI PUNISH:" + tag.action + " dropped for "
                                            + speaker.getName() + ": " + pv.why());
                                    continue;
                                }
                            }
                            if (dispatcher != null) {
                                Integer dur = tag.duration;
                                dispatcher.enactFromTag(data, speaker, tag.action, dur);
                                stateTagAccepted = true;
                            }
                        } else if ("PERMIT".equals(tag.type)) {
                            PermissionWiring.onModelPermit(plugin, data, speaker, tag.action, userMessage);
                            stateTagAccepted = true;
                        } else if ("CARE".equals(tag.type)) {
                            // Same (main) thread as the PERMIT/PUNISH handling: the AI callback is
                            // delivered through Bukkit.getScheduler().runTask.
                            CareRequest.Kind careKind = CareRequest.fromTag(tag.action);
                            NannyCareEngine careEngine = manager.getCareEngine();
                            if (careKind == CareRequest.Kind.CHANGE
                                    && ChangeDelayWiring.notYetLine(plugin, data, speaker) != null) {
                                // Delayed change: no promise reaches the little; she says "not yet" with the time left.
                                cleanedText = ChangeDelayWiring.notYetLine(plugin, data, speaker);
                                replacedByGuard = true;
                                plugin.getLogger().info("[Discipline] change request answered 'not yet' (delayed change) for " + speaker.getName());
                            } else if ((careKind == CareRequest.Kind.DRINK || careKind == CareRequest.Kind.FOOD) && careDecision != null) {
                                // Decided in code: a tag that agrees changes nothing, one that contradicts is ignored.
                                if (!careDecision.startsTask()) {
                                    plugin.getLogger().info("[Discipline] CARE:" + tag.action + " ignored for " + speaker.getName()
                                            + ": code decided " + CareAnswer.label(careDecision));
                                }
                            } else if (careKind != null && careEngine != null) {
                                if (careEngine.requestCare(data, speaker, careKind)) stateTagAccepted = true;
                            }
                        }
                    }
                    // The code starts the task for a drink or food it decided to give, with or without the model's tag.
                    boolean careStartedByCode = false;
                    if (careDecision != null && careDecision.startsTask() && manager.getCareEngine() != null) {
                        CareRequest.Kind asked = CareRequest.detect(userMessage);
                        if (asked != null) {
                            manager.getCareEngine().requestCare(data, speaker, asked);   // false = already queued a moment ago
                            careStartedByCode = true;
                            stateTagAccepted = true;
                        }
                    }

                    // She said yes to the potty in words but the model left out its PERMIT tag: record
                    // the yes anyway, or she would scold the little later for "not asking".
                    boolean permitTagged = false;
                    for (ParsedTag tag : parsed.tags) if ("PERMIT".equals(tag.type)) permitTagged = true;
                    PermissionLedger.Subject askedSubject = permitTagged || isSyntheticPrompt(userMessage)
                            ? null : PermissionLedger.askedAbout(userMessage);
                    // (Only for changing themselves: the potty answer is decided in code and the ledger
                    // already holds it, so a spoken yes never writes one.)
                    if (askedSubject != null
                            && askedSubject == PermissionLedger.Subject.CHANGE_SELF
                            && PermissionLedger.replyPlainlyAllows(cleanedText)) {
                        plugin.getLogger().info("[Permission] " + data.getName()
                                + " said yes without a tag; recording it.");
                        PermissionWiring.onModelPermit(plugin, data, speaker,
                                askedSubject.name().toLowerCase(java.util.Locale.ROOT) + ":yes", userMessage);
                    }

                    // An empty promise ("I'll get started on those potions") to a task she has no code
                    // for is swapped for an honest line. A CARE tag means the thing really happens.
                    boolean careTagged = careStartedByCode;
                    for (ParsedTag tag : parsed.tags) {
                        if (!"CARE".equals(tag.type)) continue;
                        CareRequest.Kind tk = CareRequest.fromTag(tag.action);
                        boolean ignored = careDecision != null && !careDecision.startsTask()
                                && (tk == CareRequest.Kind.DRINK || tk == CareRequest.Kind.FOOD);
                        if (!ignored) careTagged = true;
                    }
                    if (!careTagged && !isSyntheticPrompt(userMessage)
                            && TaskPromiseGuard.shouldReplace(userMessage, cleanedText)) {
                        plugin.getLogger().info("[NannyChat] empty promise replaced: '" + truncate(cleanedText, 60) + "'");
                        if (com.storynook.debug.TestEvents.isEnabled()) {
                            com.storynook.debug.TestEvents.event("nanny_promise_blocked", speaker.getName(),
                                    "nanny", data.getName());
                        }
                        cleanedText = TaskPromiseGuard.honestLine(random);
                        replacedByGuard = true;
                    }

                    // An accident is involuntary: she never tells the little to tell her BEFORE one.
                    // Such a reply is swapped for a written line in her mood's voice.
                    if (cleanedText != null && AccidentAskGuard.shouldReplace(
                            isSyntheticPrompt(userMessage) ? AiScoreJudge.eventCategory(userMessage) : null,
                            userMessage, cleanedText)) {
                        plugin.getLogger().info("[NannyChat] ask-before-accident demand replaced: '" + truncate(cleanedText, 60) + "'");
                        if (com.storynook.debug.TestEvents.isEnabled()) {
                            com.storynook.debug.TestEvents.event("nanny_accident_ask_blocked", speaker.getName(),
                                    "nanny", data.getName());
                        }
                        String noBlame = pickBasicLine(AccidentAskGuard.lineCategory(PermissionWiring.expectsDiaperUse(plugin, data, speaker.getUniqueId(), true)), data);
                        cleanedText = noBlame != null ? noBlame : "Accidents happen, {little}. It is nobody's fault.";
                        replacedByGuard = true;
                    }

                    // She does not quote the rulebook: right after a reply that said "rule(s)", and in her own
                    // event reactions, the stock "you know the rules" clause is cut (the reply stays).
                    if (cleanedText != null && !cleanedText.isEmpty()) {
                        String ruleKey = data.getNannyUUID() + ":" + speaker.getUniqueId();
                        boolean askedRules = !isSyntheticPrompt(userMessage) && NannyRules.asksAboutRules(userMessage);
                        boolean guardOn = !askedRules
                                && (isSyntheticPrompt(userMessage) || Boolean.TRUE.equals(ruleTalkLast.get(ruleKey)));
                        // The numbered list is only ever given when asked for (the scripted recital), never by the model.
                        String noList = askedRules ? cleanedText : RuleTalkGuard.stripRuleList(cleanedText);
                        if (!noList.equals(cleanedText)) {
                            plugin.getLogger().info("[NannyChat] numbered rule list cut from a reply: '" + truncate(cleanedText, 60) + "'");
                            cleanedText = noList;
                        }
                        String trimmedRules = RuleTalkGuard.strip(cleanedText, guardOn);
                        if (!trimmedRules.equals(cleanedText)) {
                            plugin.getLogger().info("[NannyChat] rule boilerplate cut: '" + truncate(cleanedText, 60) + "'");
                            cleanedText = trimmedRules;
                        }
                        ruleTalkLast.put(ruleKey, !askedRules && RuleTalkGuard.mentionsRule(cleanedText));
                    }

                    // No cursing in any mood: a listed word swaps the whole reply for a written line.
                    if (cleanedText != null && languageGuard.violates(cleanedText)) {
                        plugin.getLogger().info("[NannyChat] foul language replaced: '" + truncate(cleanedText, 60) + "'");
                        if (com.storynook.debug.TestEvents.isEnabled()) {
                            com.storynook.debug.TestEvents.event("nanny_language_blocked", speaker.getName(),
                                    "nanny", data.getName());
                        }
                        String kind = pickBasicLine("language_redirect", data);
                        cleanedText = kind != null ? kind : "Let's keep our words kind, {little}.";
                        replacedByGuard = true;
                    }

                    // A due trigger word does not depend on the model's obedience: an event reaction without it is
                    // swapped for a written line of the same category and mood that holds it (see TriggerSwap).
                    String swapCategory = isSyntheticPrompt(userMessage) ? AiScoreJudge.eventCategory(userMessage) : null;
                    boolean triggerSwapped = false;
                    if (TriggerSwap.decide(dueWord, cleanedText, swapCategory, stateTagAccepted, replacedByGuard)
                            == TriggerSwap.Decision.SWAP) {
                        String woven = pickBasicLine(swapCategory, data, dueWord);
                        if (woven != null) {
                            plugin.getLogger().info("[NannyChat] trigger word \"" + dueWord + "\" missing from the reply; "
                                    + swapCategory + " line that holds it said instead of: '" + truncate(cleanedText, 60) + "'");
                            if (com.storynook.debug.TestEvents.isEnabled()) {
                                com.storynook.debug.TestEvents.event("nanny_trigger_weave_swapped",
                                        com.storynook.debug.TestNames.of(speaker), "word", dueWord, "category", swapCategory);
                            }
                            cleanedText = woven;
                            triggerSwapped = true;
                        }
                    }

                    // After applying tags, check for SKIP semantics — either explicit "<SKIP>"
                    // or an entirely tag-only reply with no visible prose left.
                    final java.util.function.Consumer<String> finishReply = spokenText -> {
                        String trimmed = spokenText == null ? "" : spokenText.trim();
                        if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("<SKIP>")) {
                            plugin.getLogger().info("[NannyChat] SKIP'd (tags applied: " + parsed.tags.size() + ")");
                            return;
                        }

                        String resolved;
                        if (spokenText != null && !spokenText.isEmpty()) {
                            resolved = applyPlaceholders(spokenText, speaker, data);
                        } else {
                            String fallback = pickBasicLine(category, data);
                            resolved = fallback == null ? null : applyPlaceholders(fallback, speaker, data);
                        }
                        if (resolved == null) return;
                        broadcast(nanny, data, resolved, speaker);
                        gateTracker.noteReply(data.getNannyUUID(), speaker.getUniqueId(),
                                System.currentTimeMillis(), replyGateSettings());
                        recordAiTurn(data, speaker, "user", userMessage);
                        recordAiTurn(data, speaker, "assistant", resolved);
                    };

                    // A due word that no written line could carry (a reply to the little's chat line, or an event
                    // with no such line): one tiny second call edits the word into the reply (see TriggerRewrite).
                    if (!triggerSwapped && configBool("Nanny_Chat_AI_Trigger_Rewrite", true)
                            && TriggerSwap.rewriteWanted(dueWord, cleanedText, swapCategory, replacedByGuard, careDecision != null)) {
                        requestTriggerRewrite(data, speaker, userMessage, dueWord, cleanedText, finishReply);
                        return;
                    }
                    finishReply.accept(cleanedText);
                };

                // AI usage tracking (only when Nanny.Chat.AI.Usage.Enabled). Runs on the main thread.
                AiUsageBook.Payer usagePayer = null;
                String usagePayerLabel = null;
                final AiUsageStore usageStore = plugin.getAiUsageStore();
                if (usageStore != null && usageStore.isEnabled()) {
                    final java.time.LocalDate usageToday = java.time.LocalDate.now();
                    final AiUsageBook usageBook = usageStore.book();
                    final UUID usageOwner = data.getOwnerUUID();
                    // Automatic reactions ("*event:" etc.) are nobody's message: the owner pays.
                    final UUID usageSpeaker = isSyntheticPrompt(userMessage) ? null : speaker.getUniqueId();
                    if (usageSpeaker != null && usageBook.grantStarter(usageSpeaker, usageToday)) usageStore.saveSoon();
                    if (usageOwner != null && usageBook.grantStarter(usageOwner, usageToday)) usageStore.saveSoon();
                    usagePayer = usageBook.choosePayer(usageSpeaker, usageStore.tierOf(usageSpeaker),
                            usageOwner, usageStore.tierOf(usageOwner), usageToday);
                    if (usagePayer == null) {
                        // Nobody can pay: no request is queued; same written-line fallback as a refused request.
                        if (usageOwner != null && (usageSpeaker == null || usageSpeaker.equals(usageOwner))) {
                            Player ownerOnline = Bukkit.getPlayer(usageOwner);
                            if (ownerOnline != null && usageBook.markToldEmpty(usageOwner, usageToday)) {
                                usageStore.markDirty();
                                ownerOnline.sendMessage(ChatColor.GRAY + data.getName()
                                        + "'s AI chat allowance is used up until "
                                        + AiUsageStore.formatResetDate(AiUsageBook.resetDate(usageToday))
                                        + ". She'll keep talking with her own lines. See /nanny usage.");
                            }
                        }
                        plugin.getLogger().info("[NannyChat] AI usage: nobody can pay, using written lines");
                        Bukkit.getScheduler().runTask(plugin, () -> aiCallback.onResult(null));
                        return;
                    }
                    if (com.storynook.debug.TestEvents.isEnabled()) {
                        org.bukkit.OfflinePlayer payerPlayer = Bukkit.getOfflinePlayer(usagePayer.id);
                        usagePayerLabel = payerPlayer.getName() != null ? payerPlayer.getName() : usagePayer.id.toString();
                    }
                }
                final UUID flightId = data.getNannyUUID();
                noteAiStarted(flightId);
                requestAiResponse(data, speaker, userMessage, usagePayer, usagePayerLabel, aiText -> {
                    try {
                        aiCallback.onResult(aiText);
                    } finally {
                        noteAiDone(flightId);
                    }
                });
                return;
            }
        }
        String line = pickBasicLine(category, data, speaker);
        if (line != null) {
            broadcast(nanny, data, basicExtras(data, speaker, applyPlaceholders(line, speaker, data), category, false,
                    !isSyntheticPrompt(rawUserMessage) && LaxTalk.asks(userMessage)), speaker);
        }
    }

    /**
     * Written tiers: her line for this category to this little. When one of the little's words is due and the
     * category may carry it, she prefers a line of the category and mood that already holds the word as an
     * ordinary word (see {@link WeaveLines}); with none she says a normal line and the word stays due.
     */
    private String pickBasicLine(String category, NannyData data, Player little) {
        try {
            if (little != null && data != null && WeaveLines.eligible(category)
                    && data.getChatTier() != NannyData.ChatTier.AI
                    && data.relationshipOf(little.getUniqueId()) == SpeakerRelationship.LITTLE) {
                String word = dueWeaveWord(data, little);
                if (word != null) {
                    String woven = pickBasicLine(category, data, word);
                    if (woven != null) return woven;
                }
            }
        } catch (RuntimeException e) {
            // fall through to a normal line
        }
        return pickBasicLine(category, data);
    }

    /** One line of her mood for this category that holds {@code word}; null when none does. */
    private String pickBasicLine(String category, NannyData data, String word) {
        Map<String, List<String>> byTier = messages.get(category);
        if (byTier == null || byTier.isEmpty()) return null;
        String tierKey = data.getMoodTier() != null ? data.getMoodTier().name() : "CARING";
        if (tierKey.equals("CUSTOM")) tierKey = "CARING";
        List<String> lines = byTier.get(tierKey);
        if (lines == null || lines.isEmpty()) { tierKey = "CARING"; lines = byTier.get("CARING"); }
        if (lines == null || lines.isEmpty()) return null;
        return linePicker.pickWith(data.getNannyUUID() + ":" + category + ":" + tierKey, lines, word, random);
    }

    private String pickBasicLine(String category, NannyData data) {
        Map<String, List<String>> byTier = messages.get(category);
        if (byTier == null || byTier.isEmpty()) return null;
        String tierKey = data.getMoodTier() != null
                ? data.getMoodTier().name() : "CARING";
        if (tierKey.equals("CUSTOM")) tierKey = "CARING";
        List<String> lines = byTier.get(tierKey);
        if (lines == null || lines.isEmpty()) lines = byTier.get("CARING");
        if (lines == null || lines.isEmpty()) return null;
        // Not one of the last few lines she used for this situation (see LinePicker).
        return linePicker.pick(data.getNannyUUID() + ":" + category + ":" + tierKey, lines, random);
    }

    /**
     * True when the loaded message bank has at least one line for the given
     * category (any mood tier). Reuses the same lookup as
     * {@link #pickBasicLine(String, NannyData)} — no extra file loading.
     */
    public boolean hasCategory(String category) {
        Map<String, List<String>> byTier = messages.get(category);
        if (byTier == null || byTier.isEmpty()) return false;
        for (List<String> lines : byTier.values()) {
            if (lines != null && !lines.isEmpty()) return true;
        }
        return false;
    }

    /**
     * Substitutes {@code {little}}, {@code {you}}, {@code {nanny}}, {@code {biome}},
     * and {@code {time}} placeholders in a YAML line. Lines without placeholders
     * pass through unchanged.
     */
    private String applyPlaceholders(String line, Player little, NannyData data) {
        if (line == null) return null;
        // About half the lines that say "Nanny" use her own name instead (see SelfName).
        if (data != null && data.getName() != null) {
            line = SelfName.vary(line, ChatColor.stripColor(data.getName()),
                    java.util.concurrent.ThreadLocalRandom.current());
        }
        if (line.indexOf('{') < 0) return line;
        String littleName = (little != null && little.getDisplayName() != null)
                ? little.getDisplayName() : "little one";
        String nannyName = (data != null && data.getName() != null)
                ? data.getName() : "Nanny";
        line = line.replace("{little}", littleName);
        line = line.replace("{you}", "you");
        if (line.contains("{pet}")) {
            line = line.replace("{pet}", PetNames.pickVaried(PetNames.parse(petNamesOf(data, little)),
                    java.util.concurrent.ThreadLocalRandom.current(), "little one"));
        }
        line = line.replace("{nanny}", nannyName);
        if (line.contains("{biome}") && little != null && little.getLocation() != null) {
            org.bukkit.block.Biome b = little.getLocation().getBlock().getBiome();
            line = line.replace("{biome}", b.name().toLowerCase().replace('_', ' '));
        }
        if (line.contains("{time}") && little != null && little.getWorld() != null) {
            long t = little.getWorld().getTime();
            String tw;
            if (t < 6000) tw = "morning";
            else if (t < 12000) tw = "afternoon";
            else if (t < 13000) tw = "dusk";
            else tw = "night";
            line = line.replace("{time}", tw);
        }
        return line;
    }

    /**
     * Per-Nanny category-resolved variant. For each nearby Nanny that passes
     * the radius / speaker-permission / throttle gates, {@code categoryResolver}
     * is called with that Nanny's {@link NannyData} to produce the category key
     * to speak. Used when different Nannies may speak from different YAML
     * categories for the same event (e.g. encouragement-flag-driven tone flips).
     *
     * The single-String overload below delegates here with a constant resolver.
     */
    public void speakIfNearby(Player little,
                              Function<NannyData, String> categoryResolver,
                              String throttleKey, long throttleMs, int priority) {
        if (little == null || categoryResolver == null) return;
        if (!plugin.citizensEnabled) return;
        Location loc = little.getLocation();
        if (loc == null || loc.getWorld() == null) return;

        int radius = configInt("Nanny_Chat_Local_Radius", 30);
        double r2 = (double) radius * radius;
        long now = System.currentTimeMillis();

        for (Map.Entry<UUID, NannyEntity> entry : manager.getActiveNannies().entrySet()) {
            UUID nannyUUID = entry.getKey();
            NannyEntity nanny = entry.getValue();
            NannyData data = nanny.getData();
            if (!data.isChatEnabled()) continue;

            Location here = nanny.getLocation();
            if (here == null) continue;
            if (!here.getWorld().equals(loc.getWorld())) continue;
            if (here.distanceSquared(loc) > r2) continue;

            if (!isAllowedSpeaker(little, data)) continue;
            if (!isRelatedToNanny(little.getUniqueId(), data.getOwnerUUID(), data.getLittles())) continue;

            // Per-Nanny min-gap: don't fire two lines back-to-back regardless of category
            Long lastAny = lastResponse.get(nannyUUID);
            if (lastAny != null && (now - lastAny) < MIN_LINE_GAP_MS) continue;

            // Per-(nanny, throttleKey, little) throttle
            String tk = nannyUUID + ":" + throttleKey + ":" + little.getUniqueId();
            Long last = triggerThrottle.get(tk);
            if (last != null && (now - last) < throttleMs) continue;

            String category = categoryResolver.apply(data);
            if (category == null) continue;

            triggerThrottle.put(tk, now);
            lastResponse.put(nannyUUID, now);

            // AI tier: route through fireTriggers as a synthetic event so the
            // reaction is in-character and reflects current behavior context.
            if (data.getChatTier() == NannyData.ChatTier.AI) {
                fireEventReaction(little, nannyUUID, category);
                continue;
            }

            String line = pickBasicLine(category, data, little);
            if (line == null) continue;
            line = basicExtras(data, little, applyPlaceholders(line, little, data), category, false, false);
            broadcastAimed(nanny, data, line, little);
        }
    }

    /**
     * Single entry point for all event-driven Nanny speech. Existing call sites
     * use this single-category overload; encouragement-flag-driven sites use
     * the {@link #speakIfNearby(Player, Function, String, long, int) Function
     * overload} above. Both share the same gating + throttle logic.
     */
    public void speakIfNearby(Player little, String category,
                              String throttleKey, long throttleMs, int priority) {
        speakIfNearby(little, category, throttleKey, throttleMs, priority, false);
    }

    /**
     * Variant of {@link #speakIfNearby(Player, String, String, long, int)} that
     * optionally bypasses the per-Nanny MIN_LINE_GAP_MS floor. Use for lines
     * that are tied to a discrete player action and should fire every time the
     * action occurs (e.g. change-interrupt comments when the little runs away
     * repeatedly). The per-(nanny, throttleKey, little) throttle still applies,
     * so callers must vary the throttle key per unique event if they want
     * back-to-back firings.
     */
    public void speakIfNearby(Player little, String category, String throttleKey,
                              long throttleMs, int priority, boolean bypassMinGap) {
        if (little == null || category == null) return;
        if (!plugin.citizensEnabled) return;
        Location loc = little.getLocation();
        if (loc == null || loc.getWorld() == null) return;

        int radius = configInt("Nanny_Chat_Local_Radius", 30);
        double r2 = (double) radius * radius;
        long now = System.currentTimeMillis();

        for (Map.Entry<UUID, NannyEntity> entry : manager.getActiveNannies().entrySet()) {
            UUID nannyUUID = entry.getKey();
            NannyEntity nanny = entry.getValue();
            NannyData data = nanny.getData();
            if (!data.isChatEnabled()) continue;

            Location here = nanny.getLocation();
            if (here == null) continue;
            if (!here.getWorld().equals(loc.getWorld())) continue;
            if (here.distanceSquared(loc) > r2) continue;

            if (!isAllowedSpeaker(little, data)) continue;
            if (!isRelatedToNanny(little.getUniqueId(), data.getOwnerUUID(), data.getLittles())) continue;

            // Per-Nanny min-gap: don't fire two lines back-to-back regardless of category.
            // Can be bypassed for discrete player actions that should always earn a comment.
            if (!bypassMinGap) {
                Long lastAny = lastResponse.get(nannyUUID);
                if (lastAny != null && (now - lastAny) < MIN_LINE_GAP_MS) continue;
            }

            // Per-(nanny, throttleKey, little) throttle
            String tk = nannyUUID + ":" + throttleKey + ":" + little.getUniqueId();
            Long last = triggerThrottle.get(tk);
            if (last != null && (now - last) < throttleMs) continue;

            triggerThrottle.put(tk, now);
            lastResponse.put(nannyUUID, now);

            // AI tier: route through fireTriggers as a synthetic event so the
            // reaction is in-character and reflects current behavior context.
            if (data.getChatTier() == NannyData.ChatTier.AI) {
                fireEventReaction(little, nannyUUID, category);
                continue;
            }

            String line = pickBasicLine(category, data, little);
            if (line == null) continue;
            line = basicExtras(data, little, applyPlaceholders(line, little, data), category, false, false);
            broadcastAimed(nanny, data, line, little);
        }
    }

    /** One written line of a category in her mood's voice, placeholders filled in; null when there is none. */
    public String writtenLine(String category, Player little, NannyData data) {
        String line = pickBasicLine(category, data, little);
        return line == null ? null : applyPlaceholders(line, little, data);
    }

    /** Nanny:little -> whether her last AI reply to them used the word "rule(s)" (see RuleTalkGuard). */
    private final Map<String, Boolean> ruleTalkLast = new java.util.concurrent.ConcurrentHashMap<>();

    /** She says a written line of this category (nanny_messages.yml) in her mood's voice. Silent when the mood has none. */
    public void speakCategory(NannyEntity nanny, NannyData data, Player little, String category) {
        String line = pickBasicLine(category, data, little);
        if (line == null) return;
        broadcastAimed(nanny, data, applyPlaceholders(line, little, data), little);
    }

    /**
     * Her line after a diaper check, in her mood's voice, aimed at the little that was checked (so the
     * chat room and Local rules apply like for any of her lines). Written lines for every tier; the AI
     * tier may phrase it herself when {@code aiMayPhrase} (there was something to clean up), which
     * keeps a clean check from costing a model call. Silent when chat is off or the mood has no line.
     */
    public void speakCheckResult(NannyEntity nanny, NannyData data, Player little, String category, boolean aiMayPhrase) {
        if (nanny == null || data == null || little == null || category == null) return;
        if (!data.isChatEnabled() || !isAllowedSpeaker(little, data)) return;
        long now = System.currentTimeMillis();
        String tk = data.getNannyUUID() + ":diaper_check:" + little.getUniqueId();
        Long last = triggerThrottle.get(tk);
        if (last != null && (now - last) < 20_000L) return;
        triggerThrottle.put(tk, now);
        lastResponse.put(data.getNannyUUID(), now);
        if (aiMayPhrase && data.getChatTier() == NannyData.ChatTier.AI) {
            fireEventReaction(little, data.getNannyUUID(), category);
            return;
        }
        String line = pickBasicLine(category, data, little);
        if (line == null) return;
        broadcastAimed(nanny, data, basicExtras(data, little, applyPlaceholders(line, little, data), category, false, false), little);
    }

    /** Nanny:little -> the facts for her next "ignored my order" line (taken once by eventFacts). */
    private final Map<String, String> orderFacts = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Her one line after a diaper check found that the little held it against her "use your diaper" (see
     * {@link UseDiaperOrder}). It replaces the normal check line. AI tier: the model words it from the facts
     * given here; written tiers: a line of the {@code diaper_order_ignored} category.
     */
    public void speakOrderIgnored(NannyEntity nanny, NannyData data, Player little, String facts) {
        speakOrder(UseDiaperOrderWiring.CATEGORY, nanny, data, little, facts);
    }

    /** The one line when she scolds a held order and gives a laxative as well (replaces the scolding line). */
    public void speakOrderDosed(NannyEntity nanny, NannyData data, Player little, String facts) {
        speakOrderDosed(nanny, data, little, facts, UseDiaperOrderWiring.CATEGORY_DOSED);
    }

    /** As above, with the category of the dose: {@code diaper_order_dosed} (laxative) or {@code diaper_order_dosed_help} (diuretic). */
    public void speakOrderDosed(NannyEntity nanny, NannyData data, Player little, String facts, String category) {
        speakOrder(category, nanny, data, little, facts);
    }

    private void speakOrder(String category, NannyEntity nanny, NannyData data, Player little, String facts) {
        if (nanny == null || data == null || little == null) return;
        if (!data.isChatEnabled() || !isAllowedSpeaker(little, data)) return;
        lastResponse.put(data.getNannyUUID(), System.currentTimeMillis());
        if (data.getChatTier() == NannyData.ChatTier.AI) {
            orderFacts.put(data.getNannyUUID() + ":" + little.getUniqueId(), facts == null ? "" : facts);
            fireEventReaction(little, data.getNannyUUID(), category);
            return;
        }
        String line = pickBasicLine(category, data, little);
        if (line == null) return;
        broadcastAimed(nanny, data, basicExtras(data, little, applyPlaceholders(line, little, data),
                category, false, false), little);
    }

    /** What the hints need to know about this little right now. */
    record HintContext(boolean laxativeWorking, boolean orderStands, boolean expectsDiaper) {
        static final HintContext DEFAULT = new HintContext(false, false, true);
    }

    private HintContext hintContext(NannyData data, Player little) {
        if (data == null || little == null) return HintContext.DEFAULT;
        boolean lax = false;
        try {
            LaxTalk.State s = LaxWiring.state(plugin, data, little);
            lax = s == LaxTalk.State.PENDING || s == LaxTalk.State.WORKING;
        } catch (RuntimeException e) {
            // a hint is an extra
        }
        UUID id = little.getUniqueId();
        boolean order = UseDiaperOrderWiring.standing(data, id) || UseDiaperOrderWiring.obeyedRecently(data, id);
        return new HintContext(lax, order, PermissionWiring.expectsDiaperUse(plugin, data, id, true));
    }

    /**
     * The angles an approving accident reaction may take. While a laxative she gave works the "they did not
     * even try to stop it" angle is out (it is her own doing); while a "use your diaper" order stands (or was
     * just obeyed) she acknowledges that they did as told.
     */
    static String[] accidentAngles(boolean laxativeWorking, boolean orderStands) {
        if (orderStands) {
            return new String[]{
                "Tell them they did exactly as you told them, and that you are pleased they listened.",
                "Say you are glad they did as you said.",
                "Say that is what you told them to do, and leave it at that.",
                "Remark on how full or heavy it is getting.",
                "Tell them to carry on with what they were doing.",
            };
        }
        java.util.List<String> a = new java.util.ArrayList<>(java.util.List.of(
            "Remark on how full or heavy it is getting.",
            "Tell them to carry on with what they were doing.",
            "Remind them it stays on, however they feel about it.",
            "Say you heard or noticed it, and leave it at that.",
            "Tell them that is exactly what you expect of them now.",
            "Mention how often it has been today, without giving a number you do not know."));
        if (!laxativeWorking) a.add("Note, drily, that they did not even try to stop it.");
        return a.toArray(new String[0]);
    }

    /** Public adapter — lets other subsystems (BehaviorSignals punch path) have the Nanny say something. */
    public void speak(NannyEntity nanny, NannyData data, String line) {
        broadcast(nanny, data, line);
    }

    private void broadcast(NannyEntity nanny, NannyData data, String line) {
        broadcast(nanny, data, line, null);
    }

    /**
     * Sends a Nanny line. Routing depends on whether VentureChat is loaded:
     * <ul>
     *   <li><b>With VC</b> → posts to every player listening to the channel named
     *       by {@code Nanny_Chat_VC_Channel_Name} within VC's configured channel
     *       distance, plus the {@code primary} speaker directly. See
     *       {@link com.storynook.Integrations.NannyVentureChatBroadcaster}.</li>
     *   <li><b>Without VC</b>, or when VC declines (channel missing / not
     *       distance-bounded / API exception) → falls back to a tight recipient
     *       set: owner + every little within {@code Nanny_Chat_Local_Radius}, plus
     *       the {@code primary} speaker. See {@link #directBroadcast}.</li>
     * </ul>
     * In both modes, {@code primary} is always delivered to (if online), so a
     * non-little speaker the Nanny is replying to never misses the response.
     * Logging of {@code NANNY_CHAT} and the ambient-timer reset happen here once
     * regardless of routing path.
     */
    /** Say one plain line aloud (no AI, no placeholders) as this Nanny, to the given player. */
    public void sayPlain(NannyData data, Player to, String line) {
        try {
            if (data == null || to == null || line == null) return;
            NannyEntity entity = manager.getActiveNannies().get(data.getNannyUUID());
            if (entity == null) return;
            broadcast(entity, data, line, to);
        } catch (RuntimeException e) {
            // A failed line is not worth breaking the work for.
        }
    }

    /** When each Nanny last said anything aloud. */
    private final Map<UUID, Long> lastSpoke = new java.util.concurrent.ConcurrentHashMap<>();

    /** Milliseconds since this Nanny last said anything aloud (a very large number when never). */
    public long quietForMs(UUID nannyId) {
        Long at = nannyId == null ? null : lastSpoke.get(nannyId);
        return at == null ? Long.MAX_VALUE : System.currentTimeMillis() - at;
    }

    private void broadcast(NannyEntity nanny, NannyData data, String line, Player primary) {
        broadcast(nanny, data, line, primary, primary);
    }

    /** A line aimed at one little (an event, a reminder) without that little being the "primary" who always receives it. */
    private void broadcastAimed(NannyEntity nanny, NannyData data, String line, Player aimed) {
        broadcast(nanny, data, line, null, aimed);
    }

    /**
     * @param primary always receives the line (the speaker she is answering), or null
     * @param aimed   the little the line is meant for, or null; decides whether it goes into her private room
     */
    private void broadcast(NannyEntity nanny, NannyData data, String line, Player primary, Player aimed) {
        if (line == null || line.isEmpty()) return;
        Location here = nanny.getLocation();
        if (here == null || here.getWorld() == null) return;

        // Where does this line go: her private room, the channel she is answering in, nearby chat, or nowhere?
        NannyRoomPolicy.Route route = NannyRoomPolicy.Route.LOCAL;
        String globalKey = null;
        Player who = primary != null ? primary : aimed;
        GlobalReply pending = null;
        if (data != null && who != null && data.isTalksInGlobal()) {
            globalKey = data.getNannyUUID() + ":" + who.getUniqueId();
            pending = globalReplies.get(globalKey);
            if (pending != null && System.currentTimeMillis() - pending.at > GLOBAL_REPLY_TTL_MS) {
                globalReplies.remove(globalKey);
                pending = null;
            }
        }
        if (data != null && !(data.isTalksInLocal() && pending == null && (aimed == null || !plugin.VentureChat))) {
            try {
                route = plugin.getNannyRoom().routeFor(data, aimed, pending != null);
            } catch (RuntimeException ex) {
                route = data.isTalksInLocal() ? NannyRoomPolicy.Route.LOCAL : NannyRoomPolicy.Route.SILENT;
            }
        }

        java.util.Set<UUID> heardBy = null;
        if (route == NannyRoomPolicy.Route.ROOM) {
            try {
                heardBy = plugin.getNannyRoom().sendToRoom(data, line, aimed);
            } catch (Throwable t) {
                plugin.getLogger().warning("[NannyChat] room send failed (" + t.getClass().getSimpleName()
                        + ": " + t.getMessage() + ")");
            }
        } else if (route == NannyRoomPolicy.Route.GLOBAL_CHANNEL && pending != null) {
            try {
                heardBy = plugin.getNannyRoom().sendToChannel(pending.channel, data, line, primary);
            } catch (Throwable t) {
                plugin.getLogger().warning("[NannyChat] channel send failed (" + t.getClass().getSimpleName()
                        + ": " + t.getMessage() + ")");
            }
            if (heardBy != null) globalReplies.remove(globalKey);
        }
        // A line with no target (a generic "she says something") while Local is off: into her room, for the
        // littles of hers who listen to it and whose room is hers, instead of silence.
        if (route == NannyRoomPolicy.Route.SILENT && data != null && aimed == null && primary == null
                && !data.isTalksInLocal()) {
            try {
                if (plugin.getNannyRoom().isAvailable()) {
                    java.util.Set<UUID> sent = plugin.getNannyRoom().sendToRoom(data, line, null);
                    if (sent != null && !sent.isEmpty()) { route = NannyRoomPolicy.Route.ROOM; heardBy = sent; }
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("[NannyChat] room send failed (" + t.getClass().getSimpleName() + ")");
            }
        }
        // A failed room or channel send falls back to nearby chat only when she talks there.
        if (route == NannyRoomPolicy.Route.SILENT
                || (heardBy == null && route != NannyRoomPolicy.Route.LOCAL && data != null && !data.isTalksInLocal())) {
            if (data != null && data.getNannyUUID() != null) {
                nextAmbientFireAt.put(data.getNannyUUID(), System.currentTimeMillis() + randomAmbientDelay());
            }
            return;
        }
        if (data != null && data.getNannyUUID() != null) lastSpoke.put(data.getNannyUUID(), System.currentTimeMillis());

        // Who actually received the line: only they can have a hypnosis trigger word fire.
        if (heardBy == null && plugin.VentureChat) {
            try {
                heardBy = new com.storynook.Integrations.NannyVentureChatBroadcaster(plugin)
                        .broadcast(nanny, data, line, primary, here);
            } catch (Throwable t) {
                plugin.getLogger().warning("[NannyChat] VentureChat broadcast failed ("
                        + t.getClass().getSimpleName() + ": " + t.getMessage()
                        + ") — falling back to direct send.");
            }
        }
        if (heardBy == null) {
            String formatted = ChatColor.LIGHT_PURPLE + "[" + data.getName() + "] "
                    + ChatColor.WHITE + line;
            heardBy = directBroadcast(data, formatted, primary, here);
        }

        // Run the same chat-event pipelines a real player line would. Hypno
        // triggers normally fire from Hypno.onPlayerChat (no-VC) or
        // VentureChatHook.onVentureChat (with VC); neither sees a Nanny line
        // because we don't fire a chat event. Call directly here so a Nanny
        // saying a player's trigger word still cues their hypno reaction.
        try {
            com.storynook.Event_Listeners.Hypno.fireTriggers(line, heardBy, null);
            noteTriggerWordsSaid(data, line);
        } catch (Throwable t) {
            plugin.getLogger().warning("[NannyChat] Hypno.fireTriggers failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }

        NannyEventLog log = manager.getEventLog(data.getNannyUUID());
        if (log != null) {
            log.log(NannyEventLog.NannyEventType.NANNY_CHAT, null, truncate(line, 80));
        }
        nextAmbientFireAt.put(data.getNannyUUID(),
                System.currentTimeMillis() + randomAmbientDelay());
    }

    /**
     * Today's recipient-set routing — owner + littles in range, plus the primary
     * speaker. Used directly when VentureChat is absent, and as the fallback
     * when {@link com.storynook.Integrations.NannyVentureChatBroadcaster} declines to deliver (channel missing,
     * not distance-bounded, API exception).
     */
    private java.util.Set<UUID> directBroadcast(NannyData data, String formatted, Player primary, Location here) {
        int radius = configInt("Nanny_Chat_Local_Radius", 30);
        double r2 = (double) radius * radius;

        java.util.Set<UUID> delivered = new java.util.HashSet<>();
        java.util.Set<UUID> recipients = new java.util.HashSet<>();
        if (data.getOwnerUUID() != null) recipients.add(data.getOwnerUUID());
        if (data.getLittles() != null) recipients.addAll(data.getLittles());
        if (primary != null) recipients.add(primary.getUniqueId());

        for (UUID rid : recipients) {
            Player rp = Bukkit.getPlayer(rid);
            if (rp == null || !rp.isOnline()) continue;
            if (rp != primary && (rp.getWorld() != here.getWorld()
                    || rp.getLocation().distanceSquared(here) > r2)) continue;
            rp.sendMessage(formatted);
            delivered.add(rid);
        }
        return delivered;
    }

    /**
     * VentureChat audience routing — delivers the line to every player
     * listening to the configured local channel within VC's configured channel
     * distance, plus the {@code primary} speaker directly.
     *
     * <p>Implementation lives in
     * {@link com.storynook.Integrations.NannyVentureChatBroadcaster} so that
     * this listener class never references a VentureChat type in a field or
     * method signature — Bukkit reflects over every declared method of a
     * listener at registration time, which would break registration on
     * servers without VentureChat installed.
     */

    private long randomAmbientDelay() {
        return AMBIENT_MIN_MS
                + (long) (random.nextDouble() * (AMBIENT_MAX_MS - AMBIENT_MIN_MS));
    }

    // -------------------------------------------------------------------
    // AI HTTP call — OpenAI chat-completions shape
    //
    // Compatible with: OpenAI, Ollama (/v1/chat/completions), LM Studio,
    // OpenRouter, vLLM, any provider that speaks the OpenAI chat API.
    //
    // Request:
    //   POST <endpoint>
    //   Authorization: Bearer <key>          (when API_Key is set)
    //   Content-Type: application/json
    //   {"model": "...", "messages": [...], "temperature": 0.8, "max_tokens": 200}
    //
    // The "messages" array is system prompt + per-(nanny, little) rolling
    // history + current user turn. Response: choices[0].message.content.
    // -------------------------------------------------------------------

    private interface AiCallback { void onResult(String text); }

    private void requestAiResponse(NannyData data, Player little,
                                   String userMessage, AiUsageBook.Payer payer, String payerLabel,
                                   AiCallback callback) {
        final String model = configString("Nanny_Chat_AI_Model", "gpt-4o-mini");
        // What she needs to know for THIS message is chosen in code; only that goes to the model.
        final int historyCap = Math.max(1, configInt("Nanny_Chat_AI_Context_Chat_Count", 10)) * 2;
        final PromptAssembler.Result built = PromptAssembler.assemble(collectFacts(data, little, userMessage),
                configInt("Nanny_Chat_AI_Prompt_Budget_Tokens", 1200), historyCap,
                Math.max(0, configInt("Nanny_Chat_AI_Voice_Sample_Count", 6)));
        final String body = buildOpenAiRequestBody(model, built, userMessage);
        promptCount.incrementAndGet();
        promptTokenSum.addAndGet(built.totalTokens());
        plugin.getLogger().info("[NannyChat] AI request -> " + aiChain.describe(System.currentTimeMillis())
                + " model=" + model + " prompt~" + built.totalTokens() + "t [" + built.codes() + "]"
                + " for: '" + truncate(userMessage, 60) + "'");
        // Synthetic prompts for automatic reactions start with "*event:" or
        // "*has just" — those are EVENT priority; everything else is a message
        // a player typed and gets USER priority.
        final AiRequestQueue.Priority priority =
                isSyntheticPrompt(userMessage)
                        ? AiRequestQueue.Priority.EVENT
                        : AiRequestQueue.Priority.USER;

        boolean accepted = aiQueue.submit(priority, () -> {
            // An automatic reaction not yet sent gives way to a real message that is waiting.
            if (priority == AiRequestQueue.Priority.EVENT
                    && pendingChat.hasPending(data.getNannyUUID(), System.currentTimeMillis(), heldMessageMaxWaitMs())) {
                plugin.getLogger().info("[NannyChat] event reaction skipped: a message from her little is waiting");
                Bukkit.getScheduler().runTask(plugin, () -> callback.onResult("<SKIP>"));
                return;
            }
            String result = null;
            final long recordStartMs = System.currentTimeMillis();
            try {
                // LLMs are slower than typical HTTP — especially Ollama on
                // modest hardware. Request_Timeout_Seconds is a reasonable
                // ceiling before we give up and fall back to BASIC.
                final int fullTimeoutMs = configInt("Nanny_Chat_AI_Request_Timeout_Seconds", 20) * 1000;
                // Providers are tried top to bottom. Each one gets Backup_After_Seconds
                // (never more than the full timeout); the last one gets the full timeout.
                final long startMs = System.currentTimeMillis();
                final List<Integer> order = aiChain.attemptOrder(startMs);
                final int attempts = order.size();
                AiHttpReply reply = null;
                String usedEndpoint = "";
                AiProviderChain.Provider usedProvider = null;
                int position = 0;
                for (Integer idx : order) {
                    final int index = idx;
                    final int timeoutMs = AiProviderChain.timeoutFor(position, attempts, backupAfterMs, fullTimeoutMs,
                            System.currentTimeMillis() - startMs);
                    if (timeoutMs <= 0) break;  // the chain has taken too long — give up rather than stall the reply
                    position++;
                    final AiProviderChain.Provider provider = aiChain.get(index);
                    usedEndpoint = provider.endpoint;
                    usedProvider = provider;
                    // The body is built for the configured model; swap the name when this
                    // provider asks for a different one.
                    String providerBody = body;
                    if (!provider.model.isEmpty() && !provider.model.equals(model)) {
                        JsonObject o = JsonParser.parseString(body).getAsJsonObject();
                        o.addProperty("model", provider.model);
                        providerBody = o.toString();
                    }
                    try {
                        reply = postAiRequest(provider.endpoint, provider.apiKey, providerBody, timeoutMs);
                    } catch (IOException | RuntimeException e) {
                        if (position >= attempts) {
                            // last provider: normal failure handling below
                            aiChain.reportFailure(index, System.currentTimeMillis());
                            throw e;
                        }
                        plugin.getLogger().warning("[Nanny AI] " + provider.name + " failed: "
                                + e.getClass().getSimpleName() + ": " + e.getMessage());
                        reply = null;
                    }
                    if (reply != null && reply.ok()) {
                        aiChain.reportSuccess(index);
                        break;
                    }
                    if (position >= attempts) {
                        // Last provider: its reply (or lack of one) is logged below, as before.
                        aiChain.reportFailure(index, System.currentTimeMillis());
                        break;
                    }
                    if (reply != null) {
                        plugin.getLogger().warning("[Nanny AI] HTTP " + reply.code + " from "
                                + provider.endpoint + ": " + truncate(reply.body, 200));
                    }
                    aiChain.reportFailure(index, System.currentTimeMillis());
                    reply = null;
                }
                final String usedEp = usedEndpoint;
                final AiProviderChain.Provider answered = usedProvider;
                final int code = reply == null ? 0 : reply.code;
                final String responseBody = reply == null ? null : reply.body;
                final long latencyMs = reply == null ? 0L : reply.latencyMs;

                if (code >= 200 && code < 300) {
                    if (answered != null && !lastAnswerer.getAndSet(answered.name).equals(answered.name)) {
                        plugin.getLogger().info("[Nanny AI] now answered by " + answered.name);
                    }
                    if (com.storynook.debug.TestEvents.isEnabled()) {
                        com.storynook.debug.TestEvents.event("nanny_ai_provider",
                        little == null ? "-" : little.getName(),
                        "provider", answered == null ? "-" : answered.name,
                        "attempt", String.valueOf(position));
                    }
                    result = extractAssistantContent(responseBody);
                    if (result == null || result.isEmpty()) {
                        // Thinking models (e.g. qwen3.5:9b) silently emit empty
                        // content when max_tokens cuts off mid-reasoning. Surface
                        // it so the admin can bump Max_Tokens or pick a different
                        // model instead of debugging "GPU spins but no chat".
                        plugin.getLogger().warning("[Nanny AI] empty content from "
                                + usedEp + " — if using a reasoning/thinking "
                                + "model (qwen3, deepseek-r1, etc.) bump "
                                + "Nanny.Chat.AI.Max_Tokens, otherwise pick a "
                                + "non-thinking model (llama3.1:8b, dolphin-llama3).");
                    }
                    long[] usage = extractTokenUsage(responseBody);
                    aiQueue.recordUsage(usage[0], usage[1], latencyMs);
                    if (payer != null) chargeUsage(payer, payerLabel, data, usage, result, body.length(),
                            answered == null ? -1.0 : answered.priceIn,
                            answered == null ? -1.0 : answered.priceOut);
                } else if (reply == null) {
                    plugin.getLogger().warning("[Nanny AI] no AI provider answered in time; using a written line.");
                } else {
                    plugin.getLogger().warning("[Nanny AI] HTTP " + code + " from "
                            + usedEp + ": " + truncate(responseBody, 200));
                }
            } catch (IOException e) {
                plugin.getLogger().warning("[Nanny AI] " + e.getClass().getSimpleName()
                        + ": " + e.getMessage());
                result = null;
            } catch (RuntimeException e) {
                // JsonParseException + friends. Log and fall back.
                plugin.getLogger().warning("[Nanny AI] parse failed: " + e.getMessage());
                result = null;
            }
            recordAiRequest(data, userMessage, model, body, result, System.currentTimeMillis() - recordStartMs);
            final String finalResult = result;
            Bukkit.getScheduler().runTask(plugin, () -> callback.onResult(finalResult));
        }, () -> {
            // Expired while waiting — same path as "AI returned no result":
            // deliver null on the main thread so the existing fallback runs.
            Bukkit.getScheduler().runTask(plugin, () -> callback.onResult(null));
        });
        if (!accepted) {
            // Refused (queue full / shut down) — same path as "AI returned no
            // result": deliver null on the main thread so the fallback runs.
            Bukkit.getScheduler().runTask(plugin, () -> callback.onResult(null));
        }
    }

    /**
     * AI tier: the reply lacks the due trigger word and no written line can carry it, so ONE small extra call asks
     * the model to edit the word into that single line (see {@link TriggerRewrite}). Runs through the same queue,
     * with the same priority as the reply, so it never blocks the main thread; the wait is capped by
     * Nanny.Chat.AI.Trigger_Rewrite_Timeout_Ms (queue wait included). {@code done} gets the line to speak, on the main
     * thread, exactly once: the edited line when it passes {@link TriggerRewrite#check}, otherwise the original.
     */
    private void requestTriggerRewrite(NannyData data, Player little, String userMessage, String word, String original,
                                       java.util.function.Consumer<String> done) {
        final String model = configString("Nanny_Chat_AI_Model", "gpt-4o-mini");
        final int capMs = Math.max(500, configInt("Nanny_Chat_AI_Trigger_Rewrite_Timeout_Ms", 3000));
        final Object effort = plugin.getGlobalConfig().get("Nanny_Chat_AI_Reasoning_Effort");
        final String body = withReasoningEffort(TriggerRewrite.requestBody(model, word, original, plugin.getNannyWordPhrases()),
                effort == null ? "" : effort.toString());
        final String who = com.storynook.debug.TestNames.of(little);
        final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean(false);
        final boolean judgeOn = configBool("Nanny_Chat_AI_Trigger_Rewrite_Judge", true);
        final String[] judged = {""};   // "", yes, no, error or timeout: what the judge call said (set on the queue worker before finish runs)
        final java.util.function.BiConsumer<String, String> finish = (line, outcome) -> {   // main thread only
            if (!finished.compareAndSet(false, true)) return;
            final String j = judged[0].isEmpty() ? "" : " (judge: " + judged[0] + ")";
            plugin.getLogger().info("[NannyChat] trigger word \"" + word + "\" rewrite: " + outcome + j);
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_trigger_weave_rewrite", who, "word", word, "outcome", outcome,
                        "judge", judged[0].isEmpty() ? "none" : judged[0]);
            }
            done.accept(line);
        };
        final AiRequestQueue.Priority priority = isSyntheticPrompt(userMessage)
                ? AiRequestQueue.Priority.EVENT : AiRequestQueue.Priority.USER;
        final long submittedMs = System.currentTimeMillis();
        boolean accepted;
        try {
            accepted = aiQueue.submit(priority, () -> {
                if (finished.get()) return;   // the cap already passed: the original was spoken
                String edited = null;
                String outcome;
                final long t0 = System.currentTimeMillis();
                try {
                    final int leftMs = capMs - (int) (t0 - submittedMs);
                    final List<Integer> order = aiChain.attemptOrder(t0);
                    if (priority == AiRequestQueue.Priority.EVENT
                            && pendingChat.hasPending(data.getNannyUUID(), t0, heldMessageMaxWaitMs())) {
                        outcome = "error:chat_waiting";
                    } else if (order.isEmpty() || leftMs < 200) {
                        outcome = leftMs < 200 ? "timeout" : "error:no_provider";
                    } else {
                        final AiProviderChain.Provider provider = aiChain.get(order.get(0));
                        String providerBody = body;
                        if (!provider.model.isEmpty() && !provider.model.equals(model)) {
                            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
                            o.addProperty("model", provider.model);
                            providerBody = o.toString();
                        }
                        AiHttpReply reply = postAiRequest(provider.endpoint, provider.apiKey, providerBody, leftMs);
                        if (reply.ok()) {
                            long[] usage = extractTokenUsage(reply.body);
                            aiQueue.recordUsage(usage[0], usage[1], reply.latencyMs);
                            String raw = extractAssistantContent(reply.body);
                            recordAiRequest(data, userMessage, model, providerBody, raw, reply.latencyMs, "weave_rewrite");
                            edited = TriggerRewrite.clean(raw);
                            TriggerRewrite.Verdict v = TriggerRewrite.check(word, original, edited, languageGuard::violates, plugin.getNannyWordPhrases());
                            outcome = v.outcome();
                            if (!v.accepted()) {
                                edited = null;
                            } else if (judgeOn) {
                                // The judge gets what is left of the one cap shared with the rewrite call above.
                                final int judgeLeftMs = capMs - (int) (System.currentTimeMillis() - submittedMs);
                                if (judgeLeftMs < 200) {
                                    judged[0] = "timeout";
                                } else {
                                    try {
                                        String judgeBody = withReasoningEffort(RewriteJudge.requestBody(model, original, edited),
                                                effort == null ? "" : effort.toString());
                                        if (!provider.model.isEmpty() && !provider.model.equals(model)) {
                                            JsonObject o = JsonParser.parseString(judgeBody).getAsJsonObject();
                                            o.addProperty("model", provider.model);
                                            judgeBody = o.toString();
                                        }
                                        AiHttpReply jr = postAiRequest(provider.endpoint, provider.apiKey, judgeBody, judgeLeftMs);
                                        if (jr.ok()) {
                                            long[] ju = extractTokenUsage(jr.body);
                                            aiQueue.recordUsage(ju[0], ju[1], jr.latencyMs);
                                            String jraw = extractAssistantContent(jr.body);
                                            recordAiRequest(data, userMessage, model, judgeBody, jraw, jr.latencyMs, "weave_rewrite_judge");
                                            judged[0] = RewriteJudge.approves(jraw) ? "yes" : "no";
                                        } else {
                                            judged[0] = "error";
                                        }
                                    } catch (java.net.SocketTimeoutException e) {
                                        judged[0] = "timeout";
                                    } catch (IOException | RuntimeException e) {
                                        judged[0] = "error";
                                    }
                                }
                                if (!judged[0].equals("yes")) {
                                    edited = null;
                                    outcome = "rejected:" + (judged[0].equals("no") ? "judge" : "judge_" + judged[0]);
                                }
                            }
                        } else {
                            outcome = "error:http_" + reply.code;
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    outcome = e instanceof java.net.SocketTimeoutException ? "timeout" : "error:" + e.getClass().getSimpleName();
                }
                final String spoken = edited == null ? original : edited;
                final String why = outcome;
                Bukkit.getScheduler().runTask(plugin, () -> finish.accept(spoken, why));
            }, () -> Bukkit.getScheduler().runTask(plugin, () -> finish.accept(original, "timeout")));
        } catch (RuntimeException e) {
            accepted = false;
        }
        if (!accepted) {
            finish.accept(original, "error:queue_full");
            return;
        }
        final long ticks = Math.max(1L, (capMs + 49L) / 50L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> finish.accept(original, "timeout"), ticks);
    }

    /** Lazily made; only used when config Debug.Record_AI_Requests is true. */
    private volatile com.storynook.debug.AiRequestRecorder aiRecorder;

    /**
     * Opt-in recording of one AI request and its reply (config Debug.Record_AI_Requests, off by default).
     * Runs on the queue worker; never throws.
     */
    private void recordAiRequest(NannyData data, String userMessage, String model, String body, String reply, long ms) {
        recordAiRequest(data, userMessage, model, body, reply, ms, null);
    }

    /** As above; a non-null {@code categoryOverride} (such as "weave_rewrite") is recorded instead of the reply's category. */
    private void recordAiRequest(NannyData data, String userMessage, String model, String body, String reply, long ms,
                                 String categoryOverride) {
        try {
            if (!configBool("Debug_Record_AI_Requests", false)) return;
            com.storynook.debug.AiRequestRecorder rec = aiRecorder;
            if (rec == null) {
                synchronized (this) {
                    if (aiRecorder == null) {
                        aiRecorder = new com.storynook.debug.AiRequestRecorder(plugin.getDataFolder(), true,
                                com.storynook.debug.AiRequestRecorder.DEFAULT_MAX_BYTES, m -> plugin.getLogger().warning(m));
                    }
                    rec = aiRecorder;
                }
            }
            if (!rec.isEnabled()) return;
            String category = categoryOverride != null ? categoryOverride
                    : isSyntheticPrompt(userMessage) ? AiScoreJudge.eventCategory(userMessage) : "chat";
            NannyData.MoodTier mood = data == null ? null : data.getMoodTier();
            rec.record(com.storynook.debug.AiRequestRecorder.line(System.currentTimeMillis(),
                    data == null ? null : data.getName(), mood == null ? null : mood.name(), category, model, ms,
                    JsonParser.parseString(body), reply));
        } catch (RuntimeException e) {
            // recording is an extra; never fail a reply over it
        }
    }

    /** Status code, body and round-trip time of one AI HTTP call. */
    private static final class AiHttpReply {
        final int code;
        final String body;
        final long latencyMs;
        AiHttpReply(int code, String body, long latencyMs) {
            this.code = code;
            this.body = body;
            this.latencyMs = latencyMs;
        }
        boolean ok() { return code >= 200 && code < 300; }
    }

    /** One blocking POST to an OpenAI-compatible endpoint. Runs on a queue worker. */
    private AiHttpReply postAiRequest(String endpoint, String apiKey, String body, int timeoutMs) throws IOException {
        HttpURLConnection conn = null;
        try {
            long startMs = System.currentTimeMillis();
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(Math.min(5000, timeoutMs));
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            if (apiKey != null && !apiKey.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            }
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String responseBody = readAll(is);
            return new AiHttpReply(code, responseBody, System.currentTimeMillis() - startMs);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Bills a finished reply to its payer. Runs on a queue worker: only the
     * (synchronized) book, an atomic flag and the thread-safe test log are touched.
     * With no token counts from the endpoint, tokens are estimated as characters / 4.
     * A reply with neither tokens nor text (failed or empty) charges nothing.
     * A provider price of 0 or more overrides the configured price for this reply.
     */
    private void chargeUsage(AiUsageBook.Payer payer, String payerLabel, NannyData data,
                             long[] usage, String reply, int promptChars,
                             double priceInOverride, double priceOutOverride) {
        AiUsageStore store = plugin.getAiUsageStore();
        if (store == null) return;
        long promptTokens = usage[0];
        long completionTokens = usage[1];
        if (promptTokens <= 0 && completionTokens <= 0) {
            if (reply == null || reply.isEmpty()) return;
            promptTokens = promptChars / 4;
            completionTokens = reply.length() / 4;
        }
        long micros = store.book().charge(payer, promptTokens, completionTokens, java.time.LocalDate.now(),
                priceInOverride, priceOutOverride);
        store.markDirty();
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("ai_charge", payerLabel != null ? payerLabel : payer.id.toString(),
                    "nanny", data.getName(), "micros", String.valueOf(micros),
                    "guest", String.valueOf(payer.guestCharge));
        }
    }

    /**
     * Pulls {@code usage.prompt_tokens} / {@code usage.completion_tokens} out
     * of an OpenAI chat-completions response, the same way
     * {@link #extractAssistantContent} walks the reply text. Missing values
     * count as 0. Returns {@code {promptTokens, completionTokens}}.
     */
    private long[] extractTokenUsage(String responseBody) {
        long prompt = 0;
        long completion = 0;
        if (responseBody == null || responseBody.isEmpty()) return new long[]{prompt, completion};
        try {
            JsonElement root = JsonParser.parseString(responseBody);
            if (root.isJsonObject()) {
                JsonElement usage = root.getAsJsonObject().get("usage");
                if (usage != null && usage.isJsonObject()) {
                    JsonObject u = usage.getAsJsonObject();
                    JsonElement p = u.get("prompt_tokens");
                    JsonElement c = u.get("completion_tokens");
                    if (p != null && p.isJsonPrimitive()) prompt = p.getAsLong();
                    if (c != null && c.isJsonPrimitive()) completion = c.getAsLong();
                }
            }
        } catch (RuntimeException e) {
            // Malformed usage block — count as 0, never fail the request.
        }
        return new long[]{prompt, completion};
    }

    private String buildOpenAiRequestBody(String model, PromptAssembler.Result built, String userMessage) {
        String body = openAiRequestBody(model, configInt("Nanny_Chat_AI_Max_Tokens", 4000), built, userMessage);
        Object effort = plugin.getGlobalConfig().get("Nanny_Chat_AI_Reasoning_Effort");
        return withReasoningEffort(body, effort == null ? "" : effort.toString());
    }

    /** Adds "reasoning_effort" to a request body when one is configured (empty: the body is left as it is). */
    static String withReasoningEffort(String body, String effort) {
        if (effort == null || effort.isBlank()) return body;
        JsonObject o = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
        o.addProperty("reasoning_effort", effort.trim());
        return o.toString();
    }

    /** The exact request body the plugin sends (static so tests can write the same body for a prepared prompt). */
    static String openAiRequestBody(String model, int maxTokens, PromptAssembler.Result built, String userMessage) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", 0.5);
        body.addProperty("max_tokens", maxTokens);

        JsonArray messages = new JsonArray();
        messages.add(makeMessage("system", built.system));
        // The recent turns the assembler kept (newest ones, cut short), oldest first.
        for (String[] turn : built.history) messages.add(makeMessage(turn[0], turn[1]));
        messages.add(makeMessage("user", userMessage));
        body.add("messages", messages);
        return body.toString();
    }

    private static JsonObject makeMessage(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content == null ? "" : content);
        return m;
    }

    /**
     * Reads everything the system prompt may need for this request into one plain object. Nothing is
     * decided about what to SAY here: {@link PromptPlan} picks the parts that matter for this message and
     * {@link PromptAssembler} writes the prompt within the token budget (Nanny.Chat.AI.Prompt_Budget_Tokens).
     */
    private PromptFacts collectFacts(NannyData data, Player little, String userMessage) {
        PromptFacts f = new PromptFacts();
        f.nannyName = (data == null || data.getName() == null) ? "Nanny" : data.getName();
        NannyData.MoodTier mood = (data == null || data.getMoodTier() == null)
                ? NannyData.MoodTier.CARING : data.getMoodTier();
        // For CUSTOM, the voice tier comes from customTone, not from "CUSTOM" itself.
        NannyData.MoodTier voiceTier = (mood == NannyData.MoodTier.CUSTOM) ? data.getCustomTone() : mood;
        f.mood = mood;
        f.moodLabel = voiceTier.name().toLowerCase();
        f.accidentEncouragement = data != null && data.isAccidentEncouragement();
        f.relationship = (data == null || little == null)
                ? SpeakerRelationship.VISITOR : data.relationshipOf(little.getUniqueId());
        f.speakerName = (little == null || little.getDisplayName() == null) ? "someone" : little.getDisplayName();
        f.replyGateOn = replyGateSettings().enabled;
        f.message = userMessage == null ? "" : userMessage;
        f.synthetic = isSyntheticPrompt(userMessage);
        f.eventCategory = f.synthetic ? AiScoreJudge.eventCategory(userMessage) : null;
        f.rudeMessage = !f.synthetic && AiScoreJudge.isRude(userMessage, rudePhrases);
        boolean littleSpeaker = f.relationship == SpeakerRelationship.LITTLE;
        // One rule says whether she wants and expects diaper use now (her setting, their points, her mood, a standing order).
        if (littleSpeaker && little != null) f.accidentEncouragement = PermissionWiring.expectsDiaperUse(plugin, data, little.getUniqueId(), true);

        if (littleSpeaker) {
            f.petNameLine = PetNames.promptLine(PetNames.parse(petNamesOf(data, little)));
            for (NannyRules.Rule r : rulesFor(data)) f.rules.add(new String[]{r.id, r.text});
        }
        // Her voice (random draw, as before) and what she can do (nanny_personalities.yml).
        f.voicePool = new ArrayList<>();
        for (String line : sampleVoiceLines(messages, voiceTier.name(),
                Math.max(0, configInt("Nanny_Chat_AI_Voice_Sample_Count", 6)), random)) {
            f.voicePool.add(applyPlaceholders(line, little, data));
        }
        f.fragments = resolveFragmentList(data, mood, little);
        f.canDoText = TaskPromiseGuard.promptSection(com.storynook.nanny.build.BuildService.ENABLED);
        String inv = summarizeInventory(data);
        f.supplies = inv == null ? "" : inv;
        String override = configString("Nanny_Chat_AI_System_Prompt", "");
        f.adminOverride = override == null ? "" : override;

        // Past turns with this little (the assembler keeps the newest that fit).
        if (data != null && little != null) {
            f.history.addAll(aiHistory.turns(historyKey(data, little)));
        }

        if (data != null && data.getChatTier() == NannyData.ChatTier.AI) {
            // Record and discipline tools.
            f.scoreStep = Math.max(1, configInt("Nanny_Behavior_AI_Score_Max_Step", AiScoreJudge.DEFAULT_MAX_STEP));
            f.rudeStep = Math.max(f.scoreStep, configInt("Nanny_Behavior_AI_Score_Max_Rude_Step", 6));
            f.warnThreshold = configInt("Nanny_Behavior_Score_Threshold_Warn", -20);
            BehaviorScoreboard board = manager.getBehaviorScoreboard();
            if (board != null && little != null) {
                f.score = board.getScore(data, little.getUniqueId());
                f.streak = board.getStreak(data, little.getUniqueId());
            }
            collectDiscipline(f, data, little);
            if (little != null) {
                f.scoreReasons = data.getScoreReasons().recent(little.getUniqueId(), System.currentTimeMillis());
                f.approvesDiaperUse = f.accidentEncouragement;
            }
            // Decisions code already made for this turn.
            f.pottyDecision = PermissionWiring.takeDecisionLine(data, little).trim();
            f.changeDelay = ChangeDelayWiring.promptLine(plugin, data, little).trim();
            if (littleSpeaker) f.weaveText = triggerWeaveBlock(data, little).trim();
            if (littleSpeaker && !f.synthetic && little != null) f.careDecision = careDecisionLine(data, little, userMessage).trim();
            if (littleSpeaker && little != null) LaxWiring.fill(f, plugin, data, little);
            if (little != null) {
                f.permitLines = new ArrayList<>(data.getPermissionLedger()
                        .describeFor(little.getUniqueId(), System.currentTimeMillis()));
            }
        }

        if (little != null) {
            if (little.getWorld() != null) {
                long t = little.getWorld().getTime();
                f.timeOfDay = (t < 6000) ? "morning" : (t < 12000) ? "afternoon" : (t < 13000) ? "dusk" : "night";
                f.raining = little.getWorld().hasStorm();
                double r = configInt("Nanny_Chat_Local_Radius", 30);
                for (Player p : little.getWorld().getPlayers()) {
                    if (f.nearby.size() >= 3) break;
                    if (p.getUniqueId().equals(little.getUniqueId())) continue;
                    if (p.getLocation().distanceSquared(little.getLocation()) <= r * r) f.nearby.add(p.getName());
                }
            }
            PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
            if (stats != null) {
                f.diaperSoiled = stats.getDiaperWetness() > 50 || stats.getDiaperFullness() > 50;
                f.changeIntent = changeIntent(data, little, stats);
                f.hungry = little.getFoodLevel() < 10;
                f.thirsty = stats.getHydration() < 30;
            }
            // What she did for them lately (the log is capped at 100; Context_Event_Count is the most she may be shown).
            try {
                NannyEventLog log = data == null ? null : manager.getEventLog(data.getNannyUUID());
                if (log != null) {
                    int most = Math.min(5, Math.max(0, configInt("Nanny_Chat_AI_Context_Event_Count", 25)));
                    f.recentEvents = EventDigest.recent(log.getEventLog(), little.getUniqueId().toString(), most,
                            java.time.LocalDateTime.now());
                }
            } catch (RuntimeException e) {
                f.recentEvents = new ArrayList<>();
            }
        }
        return f;
    }

    /** The discipline she may use here (allowed for her mood and switched on), and the punishments really in force. */
    private void collectDiscipline(PromptFacts f, NannyData data, Player little) {
        for (Capability cap : Capability.values()) {
            if (!NannyPolicy.allows(data, cap)) continue;
            if (!isFeatureGloballyEnabled(cap)) continue;
            if (cap == Capability.BASIC_CARE || cap == Capability.POTTY_REMINDERS
                    || cap == Capability.CRIB_PLACEMENT || cap == Capability.BLOCK_CAREGIVERS
                    || cap == Capability.ARMOR_LOCK || cap == Capability.ROOM_LOCKDOWN
                    || cap == Capability.EVIL_CRAFTING) continue;  // care primitives, not discipline tools
            // A trap she has never seen used is not a tool: listing it made her threaten a time out
            // in a trap that does not exist.
            if (cap == Capability.TRAP_USE) {
                com.storynook.nanny.house.TrapService traps = manager.getTrapService();
                if (traps == null || little == null || !traps.canOrderHold(data, little)) continue;
            }
            f.toolCaps.add(cap.name());
        }
        if (little == null) return;
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats != null && stats.getHypnoTriggers() != null) {
            f.hypnoTriggers = resolveHypnoTriggers(stats.getHypnoTriggers());
        }
        // Only what is really still in effect (a stale entry used to make her say "you are restrained").
        if (manager.getDisciplineDispatcher() != null) manager.getDisciplineDispatcher().pruneStalePersistent(data, little);
        for (String a : data.getActivePersistentPunishments().getOrDefault(little.getUniqueId(), java.util.List.of())) {
            if ("BINDING_LEGGINGS".equals(a) || "LOCKING_PANTS".equals(a)) continue;   // said below, from what is really on (LockReport)
            f.punishments.add(punishmentLine(a, stats, little));
        }
        // The locks that are really on, each under its own name (never "leggings" for a lock that is not pants).
        boolean punishLine = false;
        for (String p : f.punishments) if (p.startsWith("DIAPER_PUNISHMENT")) punishLine = true;
        for (LockReport.Lock l : LockReport.locks(SelfChangeWiring.lockInputs(plugin, little, data, false))) {
            if (l.kind() == LockReport.Kind.DIAPER_PUNISHMENT && punishLine) continue;
            f.punishments.add(l.forNanny());
        }
    }

    private static String punishmentLine(String kind, PlayerStats st, Player little) {
        if ("DIAPER_PUNISHMENT".equals(kind) && st != null && st.isDiaperPunishment()) {
            long daysLeft = Math.max(0, (st.getDiaperPunishmentExpiresAtTick() - little.getWorld().getFullTime()) / 24000L);
            return kind + ": " + (st.isDiaperPunishmentEscalated()
                    ? "ESCALATED, they now wear cursed indestructible PANTS (the binding diaper was forfeit after they tried to sneak a toilet break). "
                    : "they wear a binding-cursed thick diaper they cannot remove; " + st.getDiaperPunishmentRemainingViolations()
                      + " toilet-violation strikes remain before cursed pants. ")
                    + daysLeft + " Minecraft day(s) remain.";
        }
        if ("BINDING_LEGGINGS".equals(kind)) return kind + ": their diaper is locked (your saved order). They cannot change out of it, with or without pants over it, but may use a toilet unless they wear your locking pants.";
        if ("LOCKING_PANTS".equals(kind)) return kind + ": locking pants are locked on over their diaper. They can neither change nor use a toilet; the diaper lock stays when the pants come off.";
        if ("LEASH_WARD".equals(kind)) return kind + ": leashed to your hand.";
        return kind;
    }

    /**
     * Counts items in the Nanny's personal inventory grouped by category so
     * the AI knows what she actually has on hand. Without this the model
     * hallucinates ("I crafted one for you"). Returns a multi-line bullet
     * string starting with "\n- " for each non-zero category, or empty
     * string if everything is zero.
     */
    private String summarizeInventory(NannyData data) {
        if (data == null) return "";
        org.bukkit.inventory.ItemStack[] inv = data.getPersonalInventory();
        if (inv == null) return "";

        int cleanDiapers = 0, soiledDiapers = 0, food = 0, waterBottles = 0,
            emptyBottles = 0, laxatives = 0, hypnoClocks = 0, cursedDiapers = 0,
            coal = 0;
        for (org.bukkit.inventory.ItemStack stack : inv) {
            if (stack == null || stack.getType() == org.bukkit.Material.AIR) continue;
            int amt = stack.getAmount();
            if (NannyInventoryManager.isCleanDiaper(stack)) {
                // Could be a cursed (binding) diaper — flag separately
                if (stack.getItemMeta() != null
                        && stack.getItemMeta().hasEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE)) {
                    cursedDiapers += amt;
                } else {
                    cleanDiapers += amt;
                }
            } else if (isSoiledDiaperIcon(stack)) {
                soiledDiapers += amt;
            } else if (isHypnoClock(stack)) {
                hypnoClocks += amt;
            } else if (isLaxative(stack)) {
                laxatives += amt;
            } else if (NannyInventoryManager.isWaterBottle(stack)) {
                waterBottles += amt;
            } else if (NannyInventoryManager.isEmptyGlassBottle(stack)) {
                emptyBottles += amt;
            } else if (NannyInventoryManager.isAnyFood(stack)) {
                food += amt;
            } else if (stack.getType() == org.bukkit.Material.COAL
                    || stack.getType() == org.bukkit.Material.CHARCOAL) {
                coal += amt;
            }
        }

        StringBuilder s = new StringBuilder();
        if (cleanDiapers > 0)   s.append("\n- ").append(cleanDiapers).append(" clean diaper").append(cleanDiapers == 1 ? "" : "s");
        if (cursedDiapers > 0)  s.append("\n- ").append(cursedDiapers).append(" binding-cursed diaper").append(cursedDiapers == 1 ? "" : "s");
        if (soiledDiapers > 0)  s.append("\n- ").append(soiledDiapers).append(" soiled diaper").append(soiledDiapers == 1 ? "" : "s").append(" (heading to the pail)");
        if (food > 0)           s.append("\n- ").append(food).append(" food item").append(food == 1 ? "" : "s");
        if (waterBottles > 0)   s.append("\n- ").append(waterBottles).append(" water bottle").append(waterBottles == 1 ? "" : "s");
        if (emptyBottles > 0)   s.append("\n- ").append(emptyBottles).append(" empty glass bottle").append(emptyBottles == 1 ? "" : "s");
        if (laxatives > 0)      s.append("\n- ").append(laxatives).append(" laxative").append(laxatives == 1 ? "" : "s");
        if (hypnoClocks > 0)    s.append("\n- ").append(hypnoClocks).append(" hypnosis clock").append(hypnoClocks == 1 ? "" : "s");
        if (coal > 0)           s.append("\n- ").append(coal).append(" coal");
        if (s.length() == 0)    s.append("\n- (empty — you cannot hand anything over until you craft or restock)");
        return s.toString();
    }

    private String scoreGloss(int score) {
        if (score >= 60)  return "darling — your favorite little";
        if (score >= 30)  return "behaving well";
        if (score >= -30) return "neutral, ordinary";
        if (score >= -60) return "trending naughty, time to consider correction";
        if (score >= -85) return "steady misbehavior, leaning toward punishment-worthy";
        return "deeply naughty, the maximum tools are appropriate";
    }

    /** Per little: no trigger word worked into her lines before this time. */
    private final Map<UUID, Long> noWeaveUntil = new java.util.concurrent.ConcurrentHashMap<>();

    /** When she slips a little's trigger word into what she says (see {@link TriggerWeave}). */
    private final TriggerWeave triggerWeave = new TriggerWeave();

    /** How many words one Nanny may keep active on one little (Secret_Menu.Hypno_Nanny_Max_Active). */
    private int nannyMaxActiveWords() {
        return configInt("Hypno_Nanny_Max_Active", HypnoWords.DEFAULT_MAX_ACTIVE);
    }

    /** The trigger words on this little that are hers to use: the ones she cast (or with no caster recorded), at most the cap. */
    private List<String> herTriggerWords(NannyData data, Player little) {
        if (data == null || little == null) return new ArrayList<>();
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null || stats.getHypnoPermission() == 0 || stats.getHypnoTriggers() == null) return new ArrayList<>();
        return HypnoWords.herWords(new ArrayList<>(stats.getHypnoTriggers()), String.valueOf(data.getNannyUUID()),
                java.time.LocalDateTime.now(), nannyMaxActiveWords());
    }

    /** What the weave policy needs to know about this little right now. */
    private TriggerWeave.Context weaveContext(NannyData data, Player little) {
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        return new TriggerWeave.Context(data.getMoodTier(), DisciplineDispatcher.bandOf(plugin, data, little.getUniqueId()),
                st != null && st.isDiaperPunishment(), little.isSleeping(), st == null ? 0 : st.getHypnoPermission());
    }

    /**
     * The word she should work into the next thing she says to this little, or null (the choice is
     * {@link TriggerWeave}'s: cadence, never twice in a row, not asleep, opt-in, at most two words).
     * Used by every chat tier.
     */
    private String dueWeaveWord(NannyData data, Player little) {
        try {
            if (data == null || little == null) return null;
            if (!NannyPolicy.allows(data, Capability.HYPNOSIS_USE)
                    || !isFeatureGloballyEnabled(Capability.HYPNOSIS_USE)) return null;
            Long quiet = noWeaveUntil.get(little.getUniqueId());
            if (quiet != null && System.currentTimeMillis() < quiet) return null;
            String word = triggerWeave.due(data.getNannyUUID(), little.getUniqueId(),
                    herTriggerWords(data, little), System.currentTimeMillis(), weaveContext(data, little));
            if (word != null && com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_trigger_weave_asked",
                        com.storynook.debug.TestNames.of(little), "word", word);
            }
            return word;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** AI tier: the instruction to use the due word once, as an ordinary word, in THIS reply. Empty the rest of the time. */
    private String triggerWeaveBlock(NannyData data, Player little) {
        String word = dueWeaveWord(data, little);
        if (word == null) return "";
        weaveAsked.put(data.getNannyUUID() + ":" + little.getUniqueId(), new AskedWord(word, System.currentTimeMillis()));
        return weaveInstruction(word);
    }

    /** The score of each SCORE tag of a reply after AiScoreJudge's limits (the same judgment the tag loop applies). */
    private List<Integer> judgedAiScores(ParseResult parsed, String userMessage, NannyData data, Player speaker) {
        List<Integer> out = new ArrayList<>();
        PlayerStats spStats = plugin.getPlayerStats(speaker.getUniqueId());
        boolean punished = spStats != null && spStats.isDiaperPunishment();
        boolean statedNeed = PermissionLedger.askedAbout(userMessage) != null;
        boolean answerToHer = lastAssistantAsked(data, speaker);
        boolean rude = AiScoreJudge.isRude(userMessage, rudePhrases);
        boolean plea = AiScoreJudge.isPlea(userMessage);
        for (ParsedTag tag : parsed.tags) {
            if (!"SCORE".equals(tag.type)) continue;
            try {
                int raw = Math.max(-15, Math.min(15, Integer.parseInt(tag.action)));
                out.add(AiScoreJudge.judge(raw, configInt("Nanny_Behavior_AI_Score_Max_Step", AiScoreJudge.DEFAULT_MAX_STEP),
                        configInt("Nanny_Behavior_AI_Score_Max_Rude_Step", 6), null, punished, statedNeed, answerToHer, rude, plea));
            } catch (NumberFormatException nfe) {
                // a bad tag counts for nothing
            }
        }
        return out;
    }

    /** The word she was asked to use in the reply being waited for, and when. */
    private record AskedWord(String word, long at) {}

    /** Nanny:little -> the word asked for in the prompt of the reply still on its way (taken by that reply). */
    private final Map<String, AskedWord> weaveAsked = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long WEAVE_ASKED_KEEP_MS = 3 * 60_000L;

    /** The word asked for in this little's pending reply, once; null when none (or it is stale). */
    private String takeAskedWord(NannyData data, Player little) {
        if (data == null || little == null) return null;
        AskedWord a = weaveAsked.remove(data.getNannyUUID() + ":" + little.getUniqueId());
        return a == null || System.currentTimeMillis() - a.at() > WEAVE_ASKED_KEEP_MS ? null : a.word();
    }

    // ---- a drink or food request is decided in code (CareAnswer) ----

    private record CareDecided(CareRequest.Kind kind, CareAnswer.Answer answer, long at) {}

    /** Nanny:little -> the decision made for the request in the prompt of the reply still on its way. */
    private final Map<String, CareDecided> careDecided = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CARE_DECIDED_KEEP_MS = 5 * 60_000L;

    /** The code's answer to a request for a drink or food; null for anything else. Reads the game, decides in {@link CareAnswer}. */
    private CareAnswer.Answer decideCare(NannyData data, Player little, String message) {
        try {
            CareRequest.Kind kind = CareRequest.detect(message);
            if (kind != CareRequest.Kind.DRINK && kind != CareRequest.Kind.FOOD) return null;
            if (data == null || little == null) return null;
            BehaviorScoreboard board = manager.getBehaviorScoreboard();
            int score = board == null ? 0 : board.getScore(data, little.getUniqueId());
            PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
            boolean drink = kind == CareRequest.Kind.DRINK;
            boolean needy = drink ? stats != null && stats.getHydration() < 30 : little.getFoodLevel() < 10;
            boolean canGive = !data.isOutOf(drink ? "water" : "food");
            boolean busy = false;
            NannyCareEngine ce = manager.getCareEngine();
            if (ce != null && ce.getArbiter() != null) {
                NannyTaskArbiter.ActiveTaskRef active = ce.getArbiter().getActiveTask(data.getNannyUUID());
                busy = active != null && active.priority() >= 95 && !active.task().id().startsWith("requested_");
            }
            return CareAnswer.decide(new CareAnswer.Inputs(kind, data.getMoodTier(), score,
                    AiScoreJudge.isRude(message, rudePhrases), canGive, busy, needy));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** AI tier: decide a drink or food request now, remember the decision for the reply, and return the prompt sentence ("" when none). */
    private String careDecisionLine(NannyData data, Player little, String message) {
        CareAnswer.Answer a = decideCare(data, little, message);
        if (a == null) return "";
        CareRequest.Kind kind = CareRequest.detect(message);
        careDecided.put(data.getNannyUUID() + ":" + little.getUniqueId(), new CareDecided(kind, a, System.currentTimeMillis()));
        plugin.getLogger().info("[NannyChat] care request " + kind + " from " + little.getName() + " decided in code: " + CareAnswer.label(a));
        return CareAnswer.promptLine(kind, a);
    }

    /** The decision made for this request (from its prompt), or a fresh one when the prompt did not make it. */
    private CareAnswer.Answer takeCareDecision(NannyData data, Player little, String message) {
        CareRequest.Kind kind = CareRequest.detect(message);
        if (kind != CareRequest.Kind.DRINK && kind != CareRequest.Kind.FOOD) return null;
        CareDecided d = careDecided.remove(data.getNannyUUID() + ":" + little.getUniqueId());
        if (d != null && d.kind() == kind && System.currentTimeMillis() - d.at() <= CARE_DECIDED_KEEP_MS) return d.answer();
        return decideCare(data, little, message);
    }

    /** The instruction text for a due trigger word. */
    static String weaveInstruction(String word) {
        return "Use the word \"" + word + "\" once, as an ordinary word in the middle of a sentence, no quotes. "
             + "Never mention words, triggers or hypnosis.";
    }

    /**
     * One of her lines went out: if it held one of a little's words (a whole word, any case), that counts as a
     * use and starts the next rest. The line itself already reached Hypno.fireTriggers in broadcast(); nothing
     * is fired here, so a word is never fired twice.
     */
    private void noteTriggerWordsSaid(NannyData data, String line) {
        if (data == null || line == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!triggerWeave.knows(data.getNannyUUID(), p.getUniqueId())) continue;
            for (String word : herTriggerWords(data, p)) {
                if (!TriggerWeave.said(line, word)) continue;
                TriggerWeave.Context c = weaveContext(data, p);
                triggerWeave.used(data.getNannyUUID(), p.getUniqueId(), System.currentTimeMillis(),
                        TriggerWeave.boost(c.tier(), c.band()));
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_trigger_weave_said",
                            com.storynook.debug.TestNames.of(p), "word", word);
                }
                break;
            }
        }
    }

    // ---- written tiers: her laxative in lines she says without AI (a due trigger word is carried by pickBasicLine) ----

    /** Appends a line about her laxative when her mood and the cues allow it (written tiers; the AI tier has the "lax" section). */
    private String withLax(NannyData data, Player little, String text, String eventCategory, boolean potty, boolean asked) {
        try {
            if (data == null || little == null || data.getChatTier() == NannyData.ChatTier.AI
                    || data.relationshipOf(little.getUniqueId()) != SpeakerRelationship.LITTLE) return text;
            String cat = LaxWiring.writtenCategory(plugin, data, little, asked, eventCategory, potty);
            if (cat == null) return text;
            String extra = pickBasicLine(cat, data);
            return extra == null ? text : text + " " + applyPlaceholders(extra, little, data);
        } catch (RuntimeException e) {
            return text;
        }
    }

    private String basicExtras(NannyData data, Player little, String text, String category, boolean potty, boolean asked) {
        return withLax(data, little, text, category, potty, asked);
    }

    private boolean isSoiledDiaperIcon(org.bukkit.inventory.ItemStack stack) {
        if (stack == null || stack.getType() != org.bukkit.Material.LEATHER_LEGGINGS) return false;
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return false;
        int cmd = meta.getCustomModelData();
        return cmd == 626004 || cmd == 626005 || cmd == 626011
                || cmd == 626015 || cmd == 626016 || cmd == 626017 || cmd == 626018;
    }

    private boolean isHypnoClock(org.bukkit.inventory.ItemStack stack) {
        if (stack == null || stack.getType() != org.bukkit.Material.CLOCK) return false;
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta == null) return false;
        return meta.getPersistentDataContainer().has(
                new org.bukkit.NamespacedKey(plugin, "hypnosis"),
                org.bukkit.persistence.PersistentDataType.BYTE);
    }

    private boolean isLaxative(org.bukkit.inventory.ItemStack stack) {
        if (stack == null || stack.getType() != org.bukkit.Material.BREAD) return false;
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta == null) return false;
        return meta.getPersistentDataContainer().has(
                new org.bukkit.NamespacedKey(plugin, "laxative_effect"),
                org.bukkit.persistence.PersistentDataType.BYTE);
    }

    /**
     * Resolves the ordered list of fragment prose strings to include in the
     * AI system prompt for {@code data}. Steps:
     * <ol>
     *   <li>Add the always-on fragment keys.</li>
     *   <li>Iterate Capability values; include if NannyPolicy allows (fixed
     *       moods) or customSettings has it true (CUSTOM).</li>
     *   <li>Intersect with globally-enabled feature flags so the AI never
     *       advertises tools the plugin cannot fire.</li>
     *   <li>Substitute {hypno_triggers} + standard placeholders in each prose.</li>
     * </ol>
     */
    private java.util.List<String> resolveFragmentList(
            NannyData data, NannyData.MoodTier mood, Player little) {
        java.util.List<String> result = new java.util.ArrayList<>();
        if (personalities.isEmpty()) return result;

        // Always-on
        String[] alwaysOnKeys = {"BASIC_CARE", "WATER_REFILL", "ORE_SPOTTING"};
        java.util.Set<String> alreadyAdded = new java.util.HashSet<>();
        for (String key : alwaysOnKeys) {
            String prose = personalities.get(key);
            if (prose != null) {
                result.add(interpolateFragment(prose, little, data));
                alreadyAdded.add(key);
            }
        }

        // Gated capabilities
        for (Capability cap : Capability.values()) {
            if (alreadyAdded.contains(cap.name())) continue;
            boolean granted;
            if (mood == NannyData.MoodTier.CUSTOM) {
                granted = Boolean.TRUE.equals(data.getCustomSettings().get(cap.name()));
            } else {
                granted = NannyPolicy.allows(data, cap);
            }
            if (!granted) continue;
            if (!isFeatureGloballyEnabled(cap)) continue;
            String prose = personalities.get(cap.name());
            if (prose != null) result.add(interpolateFragment(prose, little, data));
        }
        return result;
    }

    /**
     * Cross-feature gate: returns false when the global feature flag
     * controlling a capability is off, so the AI never advertises tools the
     * plugin would refuse to fire. BASIC_CARE / POTTY_REMINDERS /
     * CRIB_PLACEMENT / ARMOR_LOCK / BLOCK_CAREGIVERS / LEASH_WARD /
     * ROOM_LOCKDOWN have no specific gating beyond the existing Nanny system
     * being on (they're caregiving primitives), so they always pass here.
     */
    private boolean isFeatureGloballyEnabled(Capability cap) {
        java.util.Map<String, Object> gc = plugin.getGlobalConfig();
        switch (cap) {
            case HYPNOSIS_USE:
                return Boolean.TRUE.equals(gc.get("Hypno"));
            case FORCE_FEED_LAXATIVE:
                return Boolean.TRUE.equals(gc.get("Messing"))
                    && Boolean.TRUE.equals(gc.get("Diapers"));
            case FORCE_FEED_DIURETIC:
                return !Boolean.FALSE.equals(gc.get("Diuretic_Enabled"))
                    && Boolean.TRUE.equals(gc.get("Accidents"))
                    && Boolean.TRUE.equals(gc.get("Diapers"));
            case BINDING_LEGGINGS:
            case LOCKING_PANTS:
            case EVIL_CRAFTING:
                return Boolean.TRUE.equals(gc.get("Messing"))
                    && Boolean.TRUE.equals(gc.get("Diapers"))
                    && Boolean.TRUE.equals(gc.get("Binding_Diapers"));
            default:
                return true;
        }
    }

    /** Applies {hypno_triggers} + standard placeholders to a fragment. */
    private String interpolateFragment(String prose, Player little, NannyData data) {
        if (prose == null) return "";
        if (prose.contains("{hypno_triggers}")) {
            java.util.List<com.storynook.PlayerStatsManagement.HypnoTrigger> triggers = null;
            if (little != null) {
                com.storynook.PlayerStatsManagement.PlayerStats stats =
                        plugin.getPlayerStats(little.getUniqueId());
                if (stats != null) triggers = stats.getHypnoTriggers();
            }
            prose = prose.replace("{hypno_triggers}", resolveHypnoTriggers(triggers));
        }
        return applyPlaceholders(prose, little, data);
    }

    /**
     * Records one turn of an AI conversation. Bounded ring buffer per
     * (nanny, little) pair; oldest entries fall off when the cap is reached.
     */
    /** True when her latest reply to this little (just before their newest message) ended in a question. */
    private boolean lastAssistantAsked(NannyData data, Player little) {
        return aiHistory.lastAssistantAsked(historyKey(data, little));
    }

    private void recordAiTurn(NannyData data, Player little, String role, String content) {
        if (data == null || little == null || role == null || content == null) return;
        aiHistory.record(historyKey(data, little), role, content,
                AiChatHistory.maxEntries(configInt("Nanny_Chat_AI_Context_Chat_Count", 10)));
    }

    private String historyKey(NannyData data, Player little) {
        return data.getNannyUUID() + ":" + little.getUniqueId();
    }

    /**
     * Walks an OpenAI chat-completions response and extracts
     * {@code choices[0].message.content}. Returns null on any structural
     * mismatch — the caller falls back to BASIC.
     */
    private String extractAssistantContent(String responseBody) {
        if (responseBody == null || responseBody.isEmpty()) return null;
        JsonElement root = JsonParser.parseString(responseBody);
        if (!root.isJsonObject()) return null;
        JsonElement choices = root.getAsJsonObject().get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().isEmpty()) return null;
        JsonElement first = choices.getAsJsonArray().get(0);
        if (first == null || !first.isJsonObject()) return null;
        JsonElement message = first.getAsJsonObject().get("message");
        if (message == null || !message.isJsonObject()) return null;
        JsonElement content = message.getAsJsonObject().get("content");
        if (content == null || !content.isJsonPrimitive()) return null;
        String text = content.getAsString();
        return text == null ? null : text.trim();
    }

    private String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
            char[] buf = new char[1024];
            int n;
            while ((n = reader.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------
    // Utilities
    // -------------------------------------------------------------------

    private int configInt(String key, int def) {
        Object o = plugin.getGlobalConfig().get(key);
        if (o instanceof Number) return ((Number) o).intValue();
        return def;
    }

    private double configDouble(String key, double def) {
        Object o = plugin.getGlobalConfig().get(key);
        if (o instanceof Number) return ((Number) o).doubleValue();
        return def;
    }

    /** When non-null, fireTriggers only considers this Nanny (set by speakIfNearby around an event reaction). Main thread only. */
    private UUID eventOnlyNanny;

    /** Chat diagnostics, only when config Debug.Nanny_Chat is true; the string is not even built otherwise. */
    private void chatDebug(java.util.function.Supplier<String> msg) {
        Map<String, Object> gc = plugin.getGlobalConfig();
        if (gc != null && Boolean.TRUE.equals(gc.get("Debug_Nanny_Chat"))) {
            plugin.getLogger().info(msg.get());
        }
    }

    /** True when the player is the Nanny's owner or one of her littles (the only people an event reaction is for). */
    static boolean isRelatedToNanny(UUID player, UUID owner, java.util.Collection<UUID> littles) {
        if (player == null) return false;
        if (player.equals(owner)) return true;
        return littles != null && littles.contains(player);
    }

    /**
     * Whether she is about to change this little, told to the model so her words match what she
     * does: no "let me take care of that" when the care rules say she will leave them in it.
     */
    private String changeIntent(NannyData data, Player little, PlayerStats stats) {
        try {
            if (data == null || little == null || stats == null) return "";
            if (stats.getDiaperWetness() <= 0 && stats.getDiaperFullness() <= 0) return "";
            boolean punished = stats.isDiaperPunishment();
            boolean will;
            if (punished) {
                will = stats.getDiaperWetness() >= 100 && stats.getDiaperFullness() >= 100;
            } else {
                NannyCareEngine care = manager.getCareEngine();
                will = care != null && care.shouldChangeLittle(data, stats, little);
            }
            if (plugin.getHypermessManager() != null && plugin.getHypermessManager().isStuck(little)) will = true;
            if (data.isOutOf("diapers")) will = false;
            // Letting a laxative fill the diaper, or leaving a stuck little where they sit.
            if (HyperMessWait.waiting(plugin, data, stats, little)) will = false;
            String voice = "";
            NannyData.MoodTier mood = data.getMoodTier();
            if (mood == NannyData.MoodTier.STRICT || mood == NannyData.MoodTier.WARDEN) {
                voice = " Keep your stern voice: no cooing, no \"sweet baby\", no comforting.";
            }
            if (will) return " You are going to change their diaper shortly." + voice;
            return " You are NOT going to change their diaper now"
                    + (punished ? " (they are being punished and stay in it until it is both soaked and full)" : "")
                    + ". Never say or hint that you will clean them up, change them or take care of it." + voice;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * What she may say about an accident, for the model. An accident is involuntary, so the
     * ask-first potty rule never applies to it; what she may add depends on her mood and on the
     * server's pro-diaper stance. Static and pure so it can be tested.
     *
     * @param asleep true for wetting in sleep (then not even "ask earlier next time")
     */
    static String accidentGuidance(NannyData.MoodTier mood, boolean proDiaper, boolean asleep) {
        StringBuilder g = new StringBuilder();
        g.append("About accidents: wetting or messing without choosing to, above all asleep, is never a broken rule and never costs points; ")
         .append("the ask-first potty rule is only about CHOOSING to use the toilet while awake. ")
         .append("Never tell the little to tell you or ask you BEFORE an accident: nobody can ask for something they cannot control.");
        boolean harsh = mood == NannyData.MoodTier.STRICT || mood == NannyData.MoodTier.WARDEN;
        if (!harsh) {
            g.append(proDiaper
                    ? " Be warm: say it is fine, and that you are glad they wear their diaper."
                    : " Comfort them: it is not their fault.");
        } else if (proDiaper) {
            g.append(" In your stern voice you may say it shows how much they need their diaper and that you are pleased they wear it. Never blame them.");
        } else {
            g.append(" In your stern voice you may say it shows they still need the diaper and its protection");
            g.append(asleep ? "." : ", and, if they were awake, remind them to ask for the potty EARLIER next time.");
            g.append(" Never blame them for it, and never for wetting in their sleep.");
        }
        return g.toString();
    }

    /** A plain-words note for the model on what an event name means, so it does not guess from the name. */
    static String eventHint(String category) {
        return eventHint(category, null);
    }

    static String eventHint(String category, NannyData.MoodTier mood) {
        return eventHint(category, mood, HintContext.DEFAULT);
    }

    static String eventHint(String category, NannyData.MoodTier mood, HintContext ctx) {
        if (ctx == null) ctx = HintContext.DEFAULT;
        if (UseDiaperOrderWiring.CATEGORY.equals(category)) {
            return " (You told them to use their diaper, and you have just checked it yourself: they held it against your word."
                 + " Scold them only for not listening. Never blame them for wetting or messing. One short sentence.)";
        }
        if (UseDiaperOrderWiring.CATEGORY_DOSED_HELP.equals(category)) {
            return " (You told them to use their diaper, they held it against your word, and you have just given them something yourself to help them along."
                 + " Say that and no more, and do not name it unless your facts say you may. Never blame them for wetting or messing. One short sentence.)";
        }
        if (UseDiaperOrderWiring.CATEGORY_DOSED.equals(category)) {
            return " (You told them to use their diaper, they held it against your word, and you have just given them something yourself to help them along."
                 + " Say that and no more. Never blame them for wetting or messing. One short sentence.)";
        }
        if (category != null && category.startsWith("bedwetting_reaction")) {
            boolean enc = category.contains("encourag");
            // What she may say about accidents is in the prompt's accident section (PromptText), not repeated here.
            return " (They wet the bed while asleep, which they could not help."
                 + (enc ? " You approve of them wearing and using their diaper at night." : "") + ")";
        }
        if (category != null && category.startsWith("toilet_success")) {
            return " (They used the toilet, and you allowed it: you took them there or gave permission."
                 + " This is good behaviour: do not scold them; a brief word of approval in your own voice.)";
        }
        if ("locking_pants_on".equals(category)) {
            return " (You just locked pants on over their locked diaper. They cannot take the pants off, change themselves or use a toilet"
                 + " until you free them, and they must use their diaper. This is about clothing only: they are NOT being held in a place"
                 + " and may walk around freely. Do not tell them to stay, to remain here, or that they are contained. One short sentence.)";
        }
        if ("locking_pants_off".equals(category)) {
            return " (You just took the locking pants off them. Their diaper is still locked, so they cannot change out of it, but they may"
                 + " use a toilet again. This is about clothing only; they were never held in a place. One short sentence.)";
        }
        if ("bound_in_diaper".equals(category)) {
            return " (You just locked their diaper on, so they cannot take it off or change themselves."
                 + " This is about the diaper only: they are NOT being held in a place and may walk around freely."
                 + " Do not tell them to stay, to remain here, or that they are contained. One short sentence.)";
        }
        if ("force_fed_diuretic".equals(category)) {
            return " (A punishment you chose: you just gave them something to make them need to pee. One short sentence.)";
        }
        if ("force_fed_lax".equals(category)) {
            return " (A punishment you chose: you just gave them a laxative. One short sentence.)";
        }
        if ("crib_nap_punishment".equals(category)) {
            return " (A punishment you chose: you are sending them to the crib for a nap. One short sentence.)";
        }
        if ("leashed_ward".equals(category)) {
            return " (A punishment you chose: you just put them on your leash. One short sentence.)";
        }
        if ("hypnotized_ward".equals(category)) {
            return " (A punishment you chose: you are hypnotizing them. One short sentence.)";
        }
        if ("change_delay_started".equals(category)) {
            return " (A punishment you chose: they will wait longer for their diaper changes. One short sentence.)";
        }
        if ("changed_ward".equals(category) || "equipped_diaper".equals(category)) {
            return ctx.expectsDiaper()
                 ? " (You just put a clean diaper on them. Never tell them to keep it clean or dry, or to stay dry:"
                 + " it is a diaper and it is there to be used.)"
                 : " (You just put a clean diaper on them. Do not nag them about keeping it clean or dry.)";
        }
        if (category != null && category.startsWith("diaper_check")) {
            // The result is in the category name: she just looked at their diaper, in person.
            String found = switch (category) {
                case "diaper_check_wet_little" -> "a little wet";
                case "diaper_check_wet_lot" -> "very wet, soaked";
                case "diaper_check_messy" -> "messy";
                case "diaper_check_leaking" -> "leaking, full to the limit";
                case "diaper_check_undies_accident" -> "had an accident, and they are only in underwear or a pull-up";
                case "diaper_check_undies_dry" -> "dry, in underwear or a pull-up";
                default -> "clean and dry";
            };
            return " (You just checked their diaper yourself, and found it " + found + ". Say one short sentence about"
                 + " what you found, in your own voice. Do not promise anything you cannot do right now."
                 + " Never scold them for wetting or messing; use a fresh angle, and do not say \"again\" unless you know it is."
                 + ("diaper_check_dry".equals(category) || "diaper_check".equals(category)
                        ? (ctx.expectsDiaper()
                            ? " Never tell them to keep it clean or dry: it is a diaper and it is there to be used."
                            : " Do not nag them about keeping it clean or dry.") : "") + ")";
        }
        if (category == null || !category.startsWith("accident_reaction")) return "";
        if (category.contains("encourag")) {
            // A different angle each time, or she says the same sentence after every accident.
            String[] angles = accidentAngles(ctx.laxativeWorking(), ctx.orderStands());
            String angle = angles[java.util.concurrent.ThreadLocalRandom.current().nextInt(angles.length)];
            return " (They just used their diaper, and you approve of them using it. " + angle
                 + " Use your own words and do NOT repeat a sentence you have said before in this"
                 + " conversation. Do not coo, do not comfort, and do not offer to clean them up.)";
        }
        return " (They just had an accident in their diaper.)";
    }

    /**
     * Facts code adds to a punishment event (what she did, the real reasons, the diaper rule) and to a
     * diaper check while her laxative works. Empty for every other event.
     */
    private String eventFacts(String category, NannyData data, Player little) {
        if (data == null || little == null || category == null) return "";
        try {
            if (UseDiaperOrderWiring.CATEGORY.equals(category) || UseDiaperOrderWiring.CATEGORY_DOSED.equals(category)
                    || UseDiaperOrderWiring.CATEGORY_DOSED_HELP.equals(category)) {
                String of = orderFacts.remove(data.getNannyUUID() + ":" + little.getUniqueId());
                return of == null ? "" : of;
            }
            if (PunishmentFacts.isPunishmentEvent(category)) {
                NannyData.MoodTier mood = data.getMoodTier() == null ? NannyData.MoodTier.CARING : data.getMoodTier();
                boolean admit = LaxTalk.mayMention(mood, LaxTalk.State.PENDING, false);
                return PunishmentFacts.forEvent(category,
                        data.getScoreReasons().recent(little.getUniqueId(), System.currentTimeMillis()),
                        PermissionWiring.expectsDiaperUse(plugin, data, little.getUniqueId(), true), admit);
            }
            if (category.startsWith("diaper_check") && !category.endsWith("_dry") && !category.endsWith("_undies_dry")
                    && LaxWiring.state(plugin, data, little) == LaxTalk.State.WORKING) {
                return PunishmentFacts.laxCheckAngle(true);
            }
        } catch (RuntimeException e) {
            // facts are an extra; never fail the reaction over them
        }
        return "";
    }

    /** The text the model gets for an automatic reaction: the event line, its hint and the facts code adds. */
    static String eventPrompt(String category, NannyData.MoodTier mood, HintContext ctx, String facts) {
        return "*event: " + category + " — react briefly in character*" + eventHint(category, mood, ctx) + (facts == null ? "" : facts);
    }

    /** Runs the AI reaction for one Nanny only, so one event never fans out over every Nanny in range. */
    private void fireEventReaction(Player little, UUID nannyUUID, String category) {
        UUID prev = eventOnlyNanny;
        eventOnlyNanny = nannyUUID;
        try {
            // Not the trigger word straight after a toilet trip she allowed: that reads as a punishment
            // for doing what she wanted.
            if (category != null && category.startsWith("toilet_success") && little != null) {
                noWeaveUntil.put(little.getUniqueId(), System.currentTimeMillis() + 60_000L);
            }
            NannyEntity hinted = manager.getActiveNannies().get(nannyUUID);
            NannyData hintData = hinted == null ? null : hinted.getData();
            fireSynthetic(little, eventPrompt(category, hintData == null ? null : hintData.getMoodTier(),
                    hintContext(hintData, little), eventFacts(category, hintData, little)));
        } finally {
            eventOnlyNanny = prev;
        }
    }

    private boolean configBool(String key, boolean def) {
        Object o = plugin.getGlobalConfig().get(key);
        if (o instanceof Boolean) return (Boolean) o;
        return def;
    }

    private String configString(String key, String def) {
        Object o = plugin.getGlobalConfig().get(key);
        return (o instanceof String) ? (String) o : def;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    /** What this Nanny calls the given player, or "" when nothing was chosen. Never throws. */
    private String petNamesOf(NannyData data, Player p) {
        try {
            if (data == null || p == null) return "";
            return data.getPetNames(p.getUniqueId());
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Reads always_on: and capabilities: sections from a personalities YAML
     * and returns one flat fragment-key → prose map. Static so it can be
     * unit-tested without booting Bukkit.
     */
    static Map<String, String> loadPersonalitiesFromConfig(
            org.bukkit.configuration.file.FileConfiguration yaml) {
        Map<String, String> result = new HashMap<>();
        if (yaml == null) return result;
        for (String section : new String[]{"always_on", "capabilities"}) {
            org.bukkit.configuration.ConfigurationSection sec =
                    yaml.getConfigurationSection(section);
            if (sec == null) continue;
            for (String key : sec.getKeys(false)) {
                String prose = sec.getString(key);
                if (prose != null && !prose.isEmpty()) {
                    result.put(key, prose.trim());
                }
            }
        }
        return result;
    }

    /**
     * Collects every line for {@code tier} from message categories that are
     * voice-bearing (idle_*, keyword_*, greeting), then draws a flat random
     * sample of up to {@code count}. Static + Random-injected so it's
     * deterministically unit-testable.
     */
    static List<String> sampleVoiceLines(
            Map<String, Map<String, List<String>>> messages,
            String tier, int count, Random random) {
        if (count <= 0 || messages == null || tier == null) return new ArrayList<>();
        List<String> pool = new ArrayList<>();
        for (Map.Entry<String, Map<String, List<String>>> entry : messages.entrySet()) {
            String category = entry.getKey();
            if (!matchesVoiceCategory(category)) continue;
            Map<String, List<String>> byTier = entry.getValue();
            if (byTier == null) continue;
            List<String> lines = byTier.get(tier);
            if (lines != null) pool.addAll(lines);
        }
        if (pool.isEmpty()) return new ArrayList<>();
        Collections.shuffle(pool, random);
        return new ArrayList<>(pool.subList(0, Math.min(count, pool.size())));
    }

    private static boolean matchesVoiceCategory(String category) {
        if (VOICE_SAMPLE_EXACT.contains(category)) return true;
        for (String prefix : VOICE_SAMPLE_PREFIXES) {
            if (category.startsWith(prefix)) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------
    // AI tag parsing — ParsedTag, ParseResult, parseTagsForTest
    // -------------------------------------------------------------------

    /** A single structured tag extracted from an AI reply (e.g. {@code <PUNISH:laxative>}, {@code <SCORE:-5>}). */
    public static class ParsedTag {
        public final String type;     // PUNISH, REWARD, or SCORE
        public final String action;   // laxative/leash/binding/hypno/diaper/praise OR signed integer for SCORE
        public final Integer duration; // null unless tag was <PUNISH:diaper:Nd>
        public ParsedTag(String type, String action, Integer duration) {
            this.type = type;
            this.action = action;
            this.duration = duration;
        }
    }

    /** Result of parsing an AI reply: visible text with tags stripped + the ordered tag list. */
    public static class ParseResult {
        public final String cleanedText;
        public final java.util.List<ParsedTag> tags;
        public ParseResult(String cleanedText, java.util.List<ParsedTag> tags) {
            this.cleanedText = cleanedText;
            this.tags = tags;
        }
    }

    /**
     * Regex: {@code <(PUNISH|REWARD|SCORE):(-?\d+|[a-z_]+)(?::(\d+)d)?>}
     * Group 1 = type (PUNISH/REWARD/SCORE), group 2 = action (named action for PUNISH/REWARD,
     * signed integer for SCORE), group 3 = duration digits (only for {@code <PUNISH:diaper:Nd>}).
     */
    private static final java.util.regex.Pattern TAG_PATTERN =
            java.util.regex.Pattern.compile("<(PUNISH|REWARD|SCORE|PERMIT|CARE):([+\\-]?\\d+|[a-z_]+)(?::(\\d+)d|:((?i:yes|no)))?>");

    /**
     * Parses {@code <PUNISH:...>} / {@code <REWARD:...>} tags out of an AI reply.
     * Tags are removed from the visible text; unknown tag shapes are left intact.
     * Package-visible (not private) so unit tests can call it without MockBukkit.
     */
    static ParseResult parseTagsForTest(String text) {
        java.util.List<ParsedTag> tags = new java.util.ArrayList<>();
        if (text == null) return new ParseResult("", tags);
        java.util.regex.Matcher m = TAG_PATTERN.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            Integer dur = m.group(3) == null ? null : Integer.parseInt(m.group(3));
            if (!"PERMIT".equals(m.group(1)) && m.group(4) != null) {
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group())); continue; // not a tag shape we know
            }
            if ("PERMIT".equals(m.group(1)) && m.group(4) == null) { m.appendReplacement(sb, ""); continue; }
            String action = m.group(4) == null ? m.group(2) : m.group(2) + ":" + m.group(4).toLowerCase();
            tags.add(new ParsedTag(m.group(1), action, dur));
            m.appendReplacement(sb, "");
        }
        m.appendTail(sb);
        return new ParseResult(sb.toString().trim().replaceAll("\\s+", " "), tags);
    }

    /**
     * Formats a list of active hypno triggers as a comma-joined
     * "{word} ({type})" string for the {hypno_triggers} placeholder. Returns
     * a friendly fallback when the list is null or empty.
     */
    static String resolveHypnoTriggers(
            java.util.List<com.storynook.PlayerStatsManagement.HypnoTrigger> triggers) {
        if (triggers == null || triggers.isEmpty()) {
            return "none currently active — the clock generates a random "
                 + "trigger word from your server's word list when used";
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (com.storynook.PlayerStatsManagement.HypnoTrigger t : triggers) {
            if (t == null) continue;
            if (!first) sb.append(", ");
            sb.append(t.getWord()).append(" (").append(t.getType()).append(")");
            first = false;
        }
        return sb.toString();
    }

    public void shutdown() {
        stopReminderTask();
        stopAmbientTask();
        aiQueue.shutdown();
        warmupExecutor.shutdownNow();
    }

    /**
     * Plugin-disable variant of {@link #shutdown()}: stops the queue, then waits up to
     * {@code maxWaitMs} for requests already on the wire so their token usage is booked
     * before the usage file is written. Never waits longer than that.
     */
    public void shutdownAndWait(long maxWaitMs) {
        shutdown();
        long deadline = System.currentTimeMillis() + Math.max(0L, maxWaitMs);
        while (System.currentTimeMillis() < deadline) {
            AiRequestQueue.Stats s = aiQueue.stats();
            if (s.running <= 0) return;
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** Which AI providers are in use, for /nanny aistats; null when there is only one or none. */
    public String describeAiAddress() {
        if (aiChain == null || aiChain.size() < 2) return null;
        return aiChain.describe(System.currentTimeMillis());
    }

    /** {requests built, average estimated prompt tokens} since start, for /nanny aistats. */
    public long[] getPromptStats() {
        long n = promptCount.get();
        return new long[]{n, n == 0 ? 0 : promptTokenSum.get() / n};
    }

    /** Snapshot of the AI request queue stats, or null if the queue was never created. */
    public AiRequestQueue.Stats getAiStats() {
        return aiQueue == null ? null : aiQueue.stats();
    }

    /**
     * Starts the ambient idle-chat task. Each Nanny gets her own per-cycle
     * delay in [AMBIENT_MIN_MS, AMBIENT_MAX_MS]. Any successful broadcast —
     * from this task, {@link #fireTriggers}, {@link #speakIfNearby},
     * or {@link #tickReminders} — pushes the next fire time forward via the
     * {@link #broadcast} hook, so we never get "she just spoke, now rambles".
     * Fires {@code idle_following} / {@code idle_raining} / {@code idle_night}
     * / {@code idle_outdoors} / {@code idle_at_home} based on context, with
     * fallback to {@code idle_ambient} if a specific sub-context is empty.
     */
    public void startAmbientTask() {
        if (ambientTask != null) return;
        ambientTask = Bukkit.getScheduler().runTaskTimer(
                plugin, this::tickAmbient, 100L, 100L);
    }

    public void stopAmbientTask() {
        if (ambientTask != null) {
            ambientTask.cancel();
            ambientTask = null;
        }
    }

    private void tickAmbient() {
        if (!plugin.citizensEnabled) return;
        long now = System.currentTimeMillis();
        int radius = configInt("Nanny_Chat_Local_Radius", 30);
        double r2 = (double) radius * radius;

        for (Map.Entry<UUID, NannyEntity> entry : manager.getActiveNannies().entrySet()) {
            UUID nannyUUID = entry.getKey();
            NannyEntity nanny = entry.getValue();
            NannyData data = nanny.getData();
            if (!data.isChatEnabled()) continue;

            Long next = nextAmbientFireAt.get(nannyUUID);
            if (next == null) {
                // First sighting — schedule the first fire
                nextAmbientFireAt.put(nannyUUID, now + randomAmbientDelay());
                continue;
            }
            if (now < next) continue;

            Player target = findAmbientTarget(nanny, data, r2);
            if (target == null) {
                // No one in range — push the timer forward 30s and try again
                nextAmbientFireAt.put(nannyUUID, now + 30_000L);
                continue;
            }

            String category = pickIdleCategory(target, data);
            // Fire through speakIfNearby with a near-zero per-trigger throttle —
            // the per-Nanny MIN_LINE_GAP_MS still gates back-to-back lines.
            // broadcast() resets the timer; if speakIfNearby drops the call
            // (no line / chatEnabled off / out of range), schedule the next try.
            speakIfNearby(target, category, "ambient", 1L, PRI_IDLE);
            // Whether or not it broadcast, the next attempt should be one
            // ambient cycle away — broadcast() already set this when successful;
            // when it didn't, set it explicitly.
            if (!nextAmbientFireAt.containsKey(nannyUUID)
                    || nextAmbientFireAt.get(nannyUUID) <= now) {
                nextAmbientFireAt.put(nannyUUID, now + randomAmbientDelay());
            }
        }
    }

    private Player findAmbientTarget(NannyEntity nanny, NannyData data, double r2) {
        Location here = nanny.getLocation();
        if (here == null || here.getWorld() == null) return null;

        // Owner first if in range
        Player owner = Bukkit.getPlayer(data.getOwnerUUID());
        if (owner != null && owner.isOnline()
                && owner.getWorld().equals(here.getWorld())
                && owner.getLocation().distanceSquared(here) <= r2) {
            return owner;
        }
        // Otherwise any little in range
        for (UUID littleUUID : data.getLittles()) {
            Player p = Bukkit.getPlayer(littleUUID);
            if (p == null || !p.isOnline()) continue;
            if (!p.getWorld().equals(here.getWorld())) continue;
            if (p.getLocation().distanceSquared(here) > r2) continue;
            return p;
        }
        return null;
    }

    private String pickIdleCategory(Player target, NannyData data) {
        String want;
        if (data.isFollowMode()) {
            want = "idle_following";
        } else {
            org.bukkit.World world = target.getWorld();
            if (world == null) return "idle_ambient";
            long time = world.getTime();
            boolean isNight = time >= 13000 && time < 23000;
            boolean isRaining = world.hasStorm();
            // Sky-light proxy for "outdoors" — > 8 means open sky access
            boolean isOutdoors = target.getLocation().getBlock().getLightFromSky() > 8;

            if (isOutdoors && isRaining) want = "idle_raining";
            else if (isOutdoors && isNight) want = "idle_night";
            else if (isOutdoors) want = "idle_outdoors";
            else want = "idle_at_home";
        }
        // Fall back to generic ambient if the sub-context isn't populated yet
        return messages.containsKey(want) ? want : "idle_ambient";
    }

    /**
     * Starts the 60-second potty-reminder loop. For each active Nanny with
     * {@link Capability#POTTY_REMINDERS}, broadcasts a random
     * {@code care_reminder} line when a nearby little's bladder OR bowels
     * exceed the urgency threshold (>= 70). Throttled by the existing
     * per-Nanny {@code lastResponse} map.
     */
    public void startReminderTask() {
        if (reminderTask != null) return;
        reminderTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickReminders, 1200L, 1200L);
    }

    public void stopReminderTask() {
        if (reminderTask != null) {
            reminderTask.cancel();
            reminderTask = null;
        }
    }

    private void tickReminders() {
        if (!plugin.citizensEnabled) return;
        int radius = configInt("Nanny_Chat_Local_Radius", 30);
        int throttleSec = configInt("Nanny_Chat_AI_Cooldown_Seconds", 30);
        long now = System.currentTimeMillis();

        for (Map.Entry<UUID, NannyEntity> entry : manager.getActiveNannies().entrySet()) {
            UUID nannyUUID = entry.getKey();
            NannyEntity nanny = entry.getValue();
            NannyData data = nanny.getData();

            if (!data.isChatEnabled()) continue;
            if (!NannyPolicy.allows(data, Capability.POTTY_REMINDERS)) continue;

            Long last = lastResponse.get(nannyUUID);
            if (last != null && (now - last) < throttleSec * 1000L) continue;

            Location here = nanny.getLocation();
            if (here == null || here.getWorld() == null) continue;

            Player target = null;
            double r2 = radius * radius;
            for (UUID littleUUID : data.getLittles()) {
                Player p = Bukkit.getPlayer(littleUUID);
                if (p == null || !p.isOnline()) continue;
                if (!p.getWorld().equals(here.getWorld())) continue;
                if (p.getLocation().distanceSquared(here) > r2) continue;
                com.storynook.PlayerStatsManagement.PlayerStats stats = plugin.getPlayerStats(littleUUID);
                if (stats == null) continue;
                if (LockWiring.wearsLockingPants(plugin, p)) continue;   // never tell them to use a toilet they cannot use
                if (stats.getBladder() >= 70 || stats.getBowels() >= 70) {
                    target = p;
                    break;
                }
            }
            if (target == null) continue;

            String line = pickBasicLine("care_reminder", data);
            if (line == null) continue;
            lastResponse.put(nannyUUID, now);
            broadcastAimed(nanny, data, applyPlaceholders(line, target, data), target);
        }
    }
}
