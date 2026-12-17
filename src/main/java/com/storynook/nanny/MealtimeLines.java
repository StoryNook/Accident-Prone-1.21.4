package com.storynook.nanny;

import com.storynook.Plugin;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/**
 * What a Nanny says at mealtime in the high chair, put together in code from the pieces in
 * {@code nanny_mealtime.yml}: an opening (about half the time), a middle for the moment, and a
 * closing (about half the time). A few hundred pieces give tens of thousands of lines, so a long
 * sitting does not repeat itself. No AI is asked.
 */
public final class MealtimeLines {

    private MealtimeLines() {}

    public static final String FILE = "nanny_mealtime.yml";
    public static final String[] MOODS = {"SWEET", "CARING", "STRICT", "WARDEN"};
    public static final String[] MOMENTS = {"seat", "idle", "dose", "building", "stay", "stuck", "done"};

    /** How many of her last lines are never said again straight away. */
    static final int REMEMBER = 12;

    private static volatile Map<String, List<String>> pieces;
    private static final Map<UUID, Deque<String>> RECENT = new ConcurrentHashMap<>();
    private static final Random RANDOM = new Random();

    /** "open.SWEET", "close.SWEET" and "<moment>.SWEET" to their lists. */
    static Map<String, List<String>> read(YamlConfiguration y) {
        Map<String, List<String>> out = new HashMap<>();
        for (String mood : MOODS) {
            out.put("open." + mood, y.getStringList("pieces." + mood + ".open"));
            out.put("close." + mood, y.getStringList("pieces." + mood + ".close"));
        }
        ConfigurationSection moments = y.getConfigurationSection("moments");
        if (moments != null) {
            for (String moment : moments.getKeys(false)) {
                for (String mood : MOODS) {
                    out.put(moment + "." + mood, y.getStringList("moments." + moment + "." + mood));
                }
            }
        }
        return out;
    }

    /** The lines that come inside the plugin. */
    static Map<String, List<String>> readDefaults() {
        try (InputStream in = MealtimeLines.class.getClassLoader().getResourceAsStream(FILE)) {
            if (in == null) return new HashMap<>();
            return read(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return new HashMap<>();
        }
    }

    private static Map<String, List<String>> pieces(Plugin plugin) {
        Map<String, List<String>> p = pieces;
        if (p != null) return p;
        p = readDefaults();
        try {
            // A server owner's own copy in the plugin folder wins, moment by moment.
            File own = plugin == null ? null : new File(plugin.getDataFolder(), FILE);
            if (own != null && own.isFile()) {
                for (Map.Entry<String, List<String>> e : read(YamlConfiguration.loadConfiguration(own)).entrySet()) {
                    if (!e.getValue().isEmpty()) p.put(e.getKey(), e.getValue());
                }
            }
        } catch (RuntimeException e) {
            // the lines inside the plugin will do
        }
        pieces = p;
        return p;
    }

    /** Forget what was read, so the file is read again (a reload). */
    public static void reload() {
        pieces = null;
    }

    public static String moodKey(NannyData.MoodTier mood) {
        if (mood == null) return "CARING";
        return switch (mood) {
            case SWEET -> "SWEET";
            case STRICT -> "STRICT";
            case WARDEN -> "WARDEN";
            default -> "CARING";
        };
    }

    /** One line from the three lists; null when there is no middle to say. */
    public static String compose(List<String> open, List<String> middle, List<String> close, Random rng, String name) {
        if (middle == null || middle.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        if (open != null && !open.isEmpty() && rng.nextBoolean()) sb.append(open.get(rng.nextInt(open.size()))).append(' ');
        sb.append(middle.get(rng.nextInt(middle.size())));
        if (close != null && !close.isEmpty() && rng.nextBoolean()) sb.append(' ').append(close.get(rng.nextInt(close.size())));
        return sb.toString().replace("{little}", name == null ? "little one" : name).trim();
    }

    /** How many different lines a moment has in a mood. */
    public static long count(Map<String, List<String>> p, String moment, String mood) {
        List<String> m = p.get(moment + "." + mood);
        if (m == null || m.isEmpty()) return 0;
        return (long) (p.getOrDefault("open." + mood, List.of()).size() + 1) * m.size()
                * (p.getOrDefault("close." + mood, List.of()).size() + 1);
    }

    /** A line for this moment that she has not just said; null when the moment has none. */
    public static String pick(Plugin plugin, NannyData data, Player little, String moment) {
        if (data == null || little == null) return null;
        Map<String, List<String>> p = pieces(plugin);
        String mood = moodKey(data.getMoodTier());
        Deque<String> recent = RECENT.computeIfAbsent(data.getNannyUUID(), k -> new ArrayDeque<>());
        String line = null;
        for (int tries = 0; tries < 8; tries++) {
            line = compose(p.get("open." + mood), p.get(moment + "." + mood), p.get("close." + mood),
                    RANDOM, little.getName());
            if (line == null || !recent.contains(line)) break;
        }
        if (line == null) return null;
        recent.addLast(line);
        while (recent.size() > REMEMBER) recent.removeFirst();
        return line;
    }

    /** Say a line for this moment (or the fallback when the file has none). */
    public static void say(Plugin plugin, NannyData data, Player little, String moment, String fallback) {
        try {
            String line = pick(plugin, data, little, moment);
            if (line == null) line = fallback;
            if (line == null || plugin == null || plugin.getNannyManager() == null) return;
            NannyChatEngine chat = plugin.getNannyManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, little, line);
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_meal_line", little.getName(), "moment", moment);
            }
        } catch (RuntimeException e) {
            // a line is never worth an error
        }
    }

    public static void forget(UUID nannyId) {
        RECENT.remove(nannyId);
    }
}
