package com.storynook.nanny;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;

/**
 * Owns the one {@link AiUsageBook} of the server and keeps it on disk
 * ({@code ai_usage.yml}). Created once by {@link Plugin#onEnable()} (after the
 * config is loaded) and kept across {@code /nanny reload}; a reload only calls
 * {@link #configure}.
 *
 * <p>Saving: charges only set a dirty flag. A repeating ASYNC task writes the
 * file when dirty; the write takes a plain-value snapshot under the book's lock
 * and writes outside it (temp file, then move over the old one).</p>
 */
public final class AiUsageStore {

    private static final String FILE_NAME = "ai_usage.yml";
    private static final String CREDIT_LOG_NAME = "ai_credit_log.txt";
    private static final long SAVE_PERIOD_TICKS = 60L * 20L;

    // No field initialiser below touches the plugin: the constructor sets it.
    private final Plugin plugin;
    private final AiUsageBook book = new AiUsageBook(AiUsageBook.Settings.defaults());
    private final AtomicBoolean dirty = new AtomicBoolean(false);
    private final Object fileLock = new Object();
    private volatile boolean enabled;
    /** True when ai_usage.yml could not be read: tracking is paused and nothing is ever written. */
    private volatile boolean loadFailed;
    private volatile int maxMessageLength = 300;
    private volatile Map<String, Double> tiers = java.util.Collections.emptyMap();
    private volatile Map<String, String> tierPermissions = java.util.Collections.emptyMap();
    private volatile Map<String, String> membershipTitles = java.util.Collections.emptyMap();
    private BukkitTask saveTask;

    public AiUsageStore(Plugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------
    // Configuration
    // ------------------------------------------------------------------

    /** Applies (or re-applies, on reload) the settings. Safe to call at any time. */
    public void configure(boolean enabled, AiUsageBook.Settings settings, int maxMessageLength) {
        this.enabled = enabled;
        this.maxMessageLength = maxMessageLength;
        book.setSettings(settings);
        this.tiers = settings == null ? java.util.Collections.<String, Double>emptyMap() : settings.tierAllowance;
    }

    public boolean isEnabled() { return enabled && !loadFailed; }

    /** True when the saved file was unreadable at enable (usage tracking paused). */
    public boolean isLoadFailed() { return loadFailed; }

    public int getMaxMessageLength() { return maxMessageLength; }

    public AiUsageBook book() { return book; }

    public void markDirty() { dirty.set(true); }

    /**
     * Marks the book dirty and asks for an immediate background save (for money
     * events: starter grant, /nanny credit). Never writes on the calling thread
     * unless the scheduler is unavailable (plugin disabling).
     */
    public void saveSoon() {
        if (loadFailed) return;
        dirty.set(true);
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, this::saveIfDirty);
        } catch (RuntimeException e) {
            saveIfDirty(); // scheduler not available (shutdown)
        }
    }

    /** Builds the book settings from the {@code Nanny.Chat.AI.Usage} section (null = all defaults). */
    public static AiUsageBook.Settings settingsFrom(ConfigurationSection usage) {
        if (usage == null) return AiUsageBook.Settings.defaults();
        Map<String, Double> tiers = new LinkedHashMap<>();
        ConfigurationSection ts = usage.getConfigurationSection("Tiers");
        if (ts != null) {
            for (String k : ts.getKeys(false)) {
                // Either "name: 5.0" or a section with Allowance / Permission / Membership_Titles.
                ConfigurationSection one = ts.getConfigurationSection(k);
                tiers.put(k, one != null ? one.getDouble("Allowance", 0.0) : ts.getDouble(k, 0.0));
            }
        }
        return new AiUsageBook.Settings(
                usage.getDouble("Price_In_Per_Million", 0.0),
                usage.getDouble("Price_Out_Per_Million", 0.0),
                tiers,
                usage.getDouble("Guest_Daily_Share", 0.2),
                usage.getDouble("Starter_Credit", 0.0));
    }

    // ------------------------------------------------------------------
    // Tier of a player
    // ------------------------------------------------------------------

    /**
     * Pure part of the tier choice: of the held names, the one that matches a
     * configured tier (case-insensitive) with the highest allowance. Ties go to
     * the alphabetically first name. Returns the configured (lower-case) name,
     * or null when nothing matches.
     */
    /** Default permission node for a tier that does not name its own. */
    public static String defaultPermission(String tierName) {
        return "accidentprone.nanny.tier." + tierName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    /** Tier name (lower case) -> the permission node that grants it. Pure; unit tested. */
    public static Map<String, String> tierPermissionsFrom(ConfigurationSection usage) {
        Map<String, String> out = new LinkedHashMap<>();
        ConfigurationSection ts = usage == null ? null : usage.getConfigurationSection("Tiers");
        if (ts == null) return out;
        for (String k : ts.getKeys(false)) {
            ConfigurationSection one = ts.getConfigurationSection(k);
            String node = one == null ? null : one.getString("Permission");
            out.put(k.toLowerCase(Locale.ROOT), node == null || node.trim().isEmpty() ? defaultPermission(k) : node.trim());
        }
        return out;
    }

    /** Membership tier title (lower case, as Patreon / Subscribestar report it) -> tier name (lower case). */
    public static Map<String, String> membershipTitlesFrom(ConfigurationSection usage) {
        Map<String, String> out = new LinkedHashMap<>();
        ConfigurationSection ts = usage == null ? null : usage.getConfigurationSection("Tiers");
        if (ts == null) return out;
        for (String k : ts.getKeys(false)) {
            ConfigurationSection one = ts.getConfigurationSection(k);
            if (one == null) continue;
            for (String title : one.getStringList("Membership_Titles")) {
                if (title != null && !title.trim().isEmpty()) {
                    out.put(title.trim().toLowerCase(Locale.ROOT), k.toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /** Re-reads which permission and which membership titles grant each tier. */
    public void configureTiers(ConfigurationSection usage) {
        this.tierPermissions = tierPermissionsFrom(usage);
        this.membershipTitles = membershipTitlesFrom(usage);
    }

    public static String bestTier(Collection<String> held, Map<String, Double> allowance) {
        if (held == null || allowance == null) return null;
        String best = null;
        double bestValue = Double.NEGATIVE_INFINITY;
        for (String h : held) {
            if (h == null) continue;
            String key = h.toLowerCase(Locale.ROOT);
            Double value = null;
            for (Map.Entry<String, Double> e : allowance.entrySet()) {
                if (e.getKey() != null && e.getKey().toLowerCase(Locale.ROOT).equals(key)) {
                    value = e.getValue();
                    key = e.getKey().toLowerCase(Locale.ROOT);
                    break;
                }
            }
            if (value == null) continue;
            if (best == null || value > bestValue || (value == bestValue && key.compareTo(best) < 0)) {
                best = key;
                bestValue = value;
            }
        }
        return best;
    }

    /**
     * The player's tier, or null. First the membership system's named tier
     * (Patreon / SubscribeStar title kept in the player's stats while the
     * membership is ACTIVE), when it matches a configured tier name; otherwise,
     * for an online player, the best {@code accidentprone.nanny.tier.<name>}
     * permission. Main thread only (reads player stats and permissions).
     */
    public String tierOf(UUID id) {
        if (id == null) return null;
        Map<String, Double> tiers = this.tiers;
        if (tiers.isEmpty()) return null;
        PlayerStats stats = plugin.getPlayerStats(id);
        if (stats != null && "ACTIVE".equals(stats.getNannyMembershipStatus())) {
            String named = stats.getNannyMembershipTier();
            if (named != null && !named.isEmpty()) {
                // The host can map a membership title to a tier; otherwise the title must equal a tier name.
                String mapped = membershipTitles.get(named.trim().toLowerCase(Locale.ROOT));
                String t = bestTier(java.util.Collections.singletonList(mapped != null ? mapped : named), tiers);
                if (t != null) return t;
            }
        }
        Player p = Bukkit.getPlayer(id);
        if (p == null) return null;
        java.util.List<String> held = new java.util.ArrayList<>();
        Map<String, String> perms = this.tierPermissions;
        for (String name : tiers.keySet()) {
            String node = perms.get(name.toLowerCase(Locale.ROOT));
            if (node == null) node = defaultPermission(name);
            // isPermissionSet: an operator has every permission by default, which must not
            // hand them the top tier. A tier counts only when it was actually assigned.
            if (p.isPermissionSet(node) && p.hasPermission(node)) held.add(name);
        }
        return bestTier(held, tiers);
    }

    // ------------------------------------------------------------------
    // Account <-> map
    // ------------------------------------------------------------------

    public static Map<String, Object> toMap(AiUsageBook.Account a) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (a.month != null) m.put("month", a.month);
        m.put("usedMonth", a.usedMonth);
        m.put("promptTokens", a.promptTokens);
        m.put("completionTokens", a.completionTokens);
        m.put("starterGranted", a.starterGranted);
        m.put("starterLeft", a.starterLeft);
        m.put("purchased", a.purchased);
        if (a.guestDay != null) m.put("guestDay", a.guestDay);
        m.put("guestUsedToday", a.guestUsedToday);
        m.put("toldEmpty", a.toldEmpty);
        return m;
    }

    public static AiUsageBook.Account fromMap(Map<String, Object> m) {
        AiUsageBook.Account a = new AiUsageBook.Account();
        if (m == null) return a;
        a.month = str(m.get("month"));
        a.usedMonth = num(m.get("usedMonth"));
        a.promptTokens = num(m.get("promptTokens"));
        a.completionTokens = num(m.get("completionTokens"));
        a.starterGranted = bool(m.get("starterGranted"));
        a.starterLeft = num(m.get("starterLeft"));
        a.purchased = num(m.get("purchased"));
        a.guestDay = str(m.get("guestDay"));
        a.guestUsedToday = num(m.get("guestUsedToday"));
        a.toldEmpty = bool(m.get("toldEmpty"));
        return a;
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof String) {
            try { return Long.parseLong(((String) o).trim()); } catch (NumberFormatException e) { return 0L; }
        }
        return 0L;
    }

    private static boolean bool(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        return o instanceof String && Boolean.parseBoolean((String) o);
    }

    /** True when an account holds nothing worth saving (the month and day are re-derived on load). */
    static boolean isBlank(AiUsageBook.Account a) {
        return a.usedMonth == 0 && a.promptTokens == 0 && a.completionTokens == 0
                && !a.starterGranted && a.starterLeft == 0 && a.purchased == 0
                && a.guestUsedToday == 0 && !a.toldEmpty;
    }

    // ------------------------------------------------------------------
    // Formatting
    // ------------------------------------------------------------------

    /** Micro-dollars as {@code $1.23}; four decimals when non-zero and below one cent. */
    public static String formatMoney(long micros) {
        BigDecimal dollars = BigDecimal.valueOf(micros, 6);
        long abs = Math.abs(micros);
        int scale = (abs != 0 && abs < 10_000) ? 4 : 2;
        BigDecimal r = dollars.setScale(scale, RoundingMode.HALF_UP);
        if (r.signum() < 0) return "-$" + r.negate().toPlainString();
        return "$" + r.toPlainString();
    }

    /** {@code 1 January}. */
    public static String formatResetDate(LocalDate d) {
        return d.getDayOfMonth() + " " + d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    /** One line of the credit log (tab separated, no line breaks inside fields). */
    public static String creditLogLine(Instant when, String by, String action, String targetName,
                                       UUID target, long amountMicros, long newBalanceMicros, String note) {
        return String.join("\t",
                when.toString(), clean(by), clean(action), clean(targetName), String.valueOf(target),
                formatMoney(amountMicros), formatMoney(newBalanceMicros), clean(note));
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    // ------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------

    private File file() { return new File(plugin.getDataFolder(), FILE_NAME); }

    /** Result of reading the saved file: either the accounts, or the reason it failed. */
    public static final class LoadResult {
        public final boolean ok;
        public final Map<UUID, AiUsageBook.Account> accounts;
        public final String error;

        LoadResult(boolean ok, Map<UUID, AiUsageBook.Account> accounts, String error) {
            this.ok = ok;
            this.accounts = accounts;
            this.error = error;
        }
    }

    /**
     * Reads a usage file without touching it. A missing file is normal (ok, empty).
     * A file that cannot be parsed is a failure (parse errors throw, they are not
     * swallowed as an empty file). Pure apart from reading; unit tested.
     */
    public static LoadResult read(File f) {
        Map<UUID, AiUsageBook.Account> out = new LinkedHashMap<>();
        if (f == null || !f.exists()) return new LoadResult(true, out, null);
        try {
            YamlConfiguration yc = new YamlConfiguration();
            yc.load(f);
            for (String key : yc.getKeys(false)) {
                ConfigurationSection s = yc.getConfigurationSection(key);
                if (s == null) continue;
                UUID id;
                try {
                    id = UUID.fromString(key);
                } catch (IllegalArgumentException e) {
                    continue;
                }
                out.put(id, fromMap(s.getValues(false)));
            }
            return new LoadResult(true, out, null);
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException | RuntimeException e) {
            return new LoadResult(false, new LinkedHashMap<>(), String.valueOf(e.getMessage()));
        }
    }

    /** Reads {@code ai_usage.yml} into the book. Call once at enable, after the config is loaded. */
    public void load() {
        File f = file();
        LoadResult r = read(f);
        if (!r.ok) {
            loadFailed = true;
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            File copy = new File(f.getParentFile(), FILE_NAME + ".broken-" + stamp);
            String copied;
            try {
                Files.copy(f.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
                copied = "A copy was saved as " + copy.getName() + ".";
            } catch (IOException | RuntimeException e) {
                copied = "Could not save a copy (" + e.getMessage() + ").";
            }
            plugin.getLogger().severe("[AiUsage] " + FILE_NAME + " could not be read (" + r.error + "). "
                    + copied + " AI usage tracking is PAUSED and nothing will be written until the file is fixed"
                    + " or removed and the server is restarted.");
            return;
        }
        for (Map.Entry<UUID, AiUsageBook.Account> e : r.accounts.entrySet()) {
            book.put(e.getKey(), e.getValue());
        }
        plugin.getLogger().info("[AiUsage] loaded " + r.accounts.size() + " account(s).");
    }

    /** Starts the repeating async save task (once; later calls do nothing). */
    public synchronized void start() {
        if (saveTask != null) return;
        saveTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::saveIfDirty,
                SAVE_PERIOD_TICKS, SAVE_PERIOD_TICKS);
    }

    /** Cancels the task and writes once more if anything changed. Called from onDisable. */
    public synchronized void shutdown() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        saveIfDirty();
    }

    /** Writes the file if the dirty flag is set. Safe from any thread. */
    public void saveIfDirty() {
        if (loadFailed) return;
        if (!dirty.getAndSet(false)) return;
        try {
            writeSnapshot();
        } catch (IOException | RuntimeException e) {
            dirty.set(true); // try again next round
            plugin.getLogger().warning("[AiUsage] save failed: " + e.getMessage());
        }
    }

    private void writeSnapshot() throws IOException {
        if (loadFailed) return;
        // 1. Plain-value snapshot under the book's lock (its methods lock on the book).
        Map<String, Map<String, Object>> snap = new LinkedHashMap<>();
        synchronized (book) {
            for (Map.Entry<UUID, AiUsageBook.Account> e : book.all().entrySet()) {
                if (isBlank(e.getValue())) continue;
                snap.put(e.getKey().toString(), toMap(e.getValue()));
            }
        }
        // 2. Build and write outside the lock.
        YamlConfiguration yc = new YamlConfiguration();
        for (Map.Entry<String, Map<String, Object>> e : snap.entrySet()) {
            yc.createSection(e.getKey(), e.getValue());
        }
        byte[] bytes = yc.saveToString().getBytes(StandardCharsets.UTF_8);
        synchronized (fileLock) {
            File target = file();
            File dir = target.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            File tmp = new File(dir, FILE_NAME + ".tmp");
            Files.write(tmp.toPath(), bytes);
            try {
                Files.move(tmp.toPath(), target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** Appends one line to {@code ai_credit_log.txt} (off the server thread when possible). */
    public void appendCreditLog(String line) {
        final byte[] bytes = (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8);
        Runnable write = () -> {
            synchronized (fileLock) {
                try {
                    File f = new File(plugin.getDataFolder(), CREDIT_LOG_NAME);
                    File dir = f.getParentFile();
                    if (dir != null && !dir.exists()) dir.mkdirs();
                    Files.write(f.toPath(), bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException e) {
                    plugin.getLogger().warning("[AiUsage] could not write " + CREDIT_LOG_NAME + ": " + e.getMessage());
                }
            }
        };
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, write);
        } catch (RuntimeException e) {
            write.run(); // scheduler not available (plugin disabling)
        }
    }
}
