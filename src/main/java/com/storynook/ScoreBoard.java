package com.storynook;

import org.bukkit.entity.Player;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;

import com.storynook.PlayerStatsManagement.PlayerStats;

import net.md_5.bungee.api.ChatColor;

import org.bukkit.Bukkit;

public class ScoreBoard {

    // Looked up when needed (not in a static initializer) so the pure helpers load without a server.
    private static ScoreboardManager manager() { return Bukkit.getScoreboardManager(); }

    private static String getUnderwearStateString(int wetness, int fullness) {
        int barLength = 40;
        // The bar is full at 100. (Mess was allowed to run to 125, ten marks past the end; with the
        // sagging diaper it goes far beyond 100, so the bar stuck out past its frame.)
        double wetBars = Math.max(0, Math.min(wetness/2.5, barLength));
        double messBars = Math.max(0, Math.min(fullness/2.5, barLength));

        int filledBars = (int) Math.max(wetBars, messBars);
        int lowerBars = (int) Math.min(wetBars, messBars);

        StringBuilder UnderwearState = new StringBuilder();
        if (wetBars > messBars) {
            for (int i = 0; i < lowerBars; i++) {
                UnderwearState.append(ChatColor.GREEN);
                UnderwearState.append("|");
                    
            }
            for (int i = lowerBars; i < filledBars; i++) {
                UnderwearState.append(ChatColor.YELLOW);
                UnderwearState.append("|");
                    
            }
        }
        else if (messBars > wetBars) {
            for (int i = 0; i < lowerBars; i++) {
                    UnderwearState.append(ChatColor.YELLOW);
                    UnderwearState.append("|");
                }
                for (int i = lowerBars; i < filledBars; i++) {
                    UnderwearState.append(ChatColor.GREEN);
                    UnderwearState.append("|");
                }
        }
        else if (messBars == wetBars) {
            for (int i = 0; i < filledBars; i++) {
                UnderwearState.append(ChatColor.GREEN);
                UnderwearState.append("|");
            }
        }

        for (int i = filledBars; i < barLength; i++) {
            UnderwearState.append(ChatColor.RESET);
            UnderwearState.append("|");
        }

        return UnderwearState.toString();
    }

    private static String getBladderBarString(int bladderLevel) {
        int barLength = 10;
        int filledBars = bladderLevel/10;

        StringBuilder bladderBar = new StringBuilder();
        // bladderBar.append(color);  // Use the passed color for the filled part
        for (int i = 0; i < filledBars; i++) {
            bladderBar.append("\uE050");
        }

        // bladderBar.append(ChatColor.RESET);  // Reset color for the empty part
        for (int i = filledBars; i < barLength; i++) {
            bladderBar.append("\uE051");
        }

        return bladderBar.toString();
    }
    private static String getBowelBarString(int bowelLevel) {
        int barLength = 10;
        int filledBars = bowelLevel/10; 

        StringBuilder bowelBar = new StringBuilder();
        for (int i = 0; i < filledBars; i++) {
            bowelBar.append("\uE052");
        }

        for (int i = filledBars; i < barLength; i++) {
            bowelBar.append("\uE053");
        }

        return bowelBar.toString();
    }

    static String getUnderwearStatus(int wetness, int fullness, int type, int designId, int size) {
        char[] stages = com.storynook.DesignRegistry.getStages(type, designId, size);
        int maxWetStages, maxMessStages;
        switch(type) {
        case 0: // Underwear
            maxWetStages = 1;
            maxMessStages = 1;
            break;
        case 1: // Pull-up
            maxWetStages = 3;
            maxMessStages = 1;
            break;
        case 2: // Diaper
            maxWetStages = 4;
            maxMessStages = 2;
            break;
        case 3: // Thick Diaper
            maxWetStages = 5;
            maxMessStages = 3;
            break;
        default:
            maxWetStages = 0;
            maxMessStages = 0;
            break;
        }
        int wetStage = Math.min((int) Math.floor(wetness / (100.0 / maxWetStages)), maxWetStages);
        int messStage = Math.min((int) Math.floor(fullness / (100.0 / maxMessStages)), maxMessStages);

        int stageIndex;

        if (wetStage > 0 && messStage > 0) {
            // Both wet and mess present - calculate combined state
            stageIndex = wetStage + (messStage * maxWetStages) + messStage + (maxMessStages - messStage);
        } else if (wetStage > 0) {
            // Only wet present
            stageIndex = wetStage;
        } else if (messStage > 0) {
            // Only mess present
            stageIndex = maxWetStages + messStage;
        } else {
            // Clean state
            stageIndex = 0;
        }

        // Ensure index doesn't exceed array bounds
        stageIndex = Math.min(stageIndex, stages.length - 1);
        
        return String.valueOf(stages[stageIndex]);
    }
    /**
     * Scoreboard.Style in config.yml: "clean" (default) hides the numbers at the side of
     * each line; "classic" is the board exactly as it was before.
     */
    static boolean cleanStyle() {
        long now = System.currentTimeMillis();
        if (now - cleanStyleAt < 30_000L) return cleanStyleCached;
        boolean v = readCleanStyle();
        cleanStyleCached = v;
        cleanStyleAt = now;
        return v;
    }

    private static boolean cleanStyleCached = true;
    private static long cleanStyleAt = -30_000L - 1L;
    private static final java.util.Map<java.util.UUID, String> lastSignature = new java.util.concurrent.ConcurrentHashMap<>();

    /** Drops the remembered board state of a player (quit, or a fresh sidebar). */
    public static void forget(java.util.UUID id) {
        lastSignature.remove(id);
    }

    /** Pure: the (line text, score) pairs of the sidebar, in the order they are added. */
    static java.util.List<java.util.Map.Entry<String, Integer>> buildLines(boolean showUnderwear, boolean clean,
            String underwearImage, boolean fillBar, String underwearState, boolean showFill, String fill,
            boolean messing, String bowelsBar, String bladderBar) {
        java.util.List<java.util.Map.Entry<String, Integer>> l = new java.util.ArrayList<>();
        if (showUnderwear) {
            l.add(new java.util.AbstractMap.SimpleEntry<>(underwearImage, 4));
            if (clean) {
                StringBuilder pad = new StringBuilder();
                for (int i = 0; i < PICTURE_PAD_LINES; i++) {
                    pad.append("\u00A7r");
                    l.add(new java.util.AbstractMap.SimpleEntry<>(pad.toString(), 5 + i));
                }
            }
        }
        if (fillBar) l.add(new java.util.AbstractMap.SimpleEntry<>(underwearState, 3));
        if (showFill) l.add(new java.util.AbstractMap.SimpleEntry<>(fill, 2));
        if (messing) l.add(new java.util.AbstractMap.SimpleEntry<>(bowelsBar, 1));
        l.add(new java.util.AbstractMap.SimpleEntry<>(bladderBar, 0));
        return l;
    }

    /** Pure: one string that is equal exactly when the lines (text and score, in order) are equal. */
    static String signature(java.util.List<java.util.Map.Entry<String, Integer>> lines) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : lines) {
            sb.append(e.getValue()).append('\u0001').append(e.getKey()).append('\u0002');
        }
        return sb.toString();
    }

    private static boolean readCleanStyle() {
        try {
            String style = org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(ScoreBoard.class)
                    .getConfig().getString("Scoreboard.Style", "clean");
            return !"classic".equalsIgnoreCase(style);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static boolean numbersLogged = false;

    /** Empty lines above the underwear picture in the clean style (see updateSidebar). */
    private static final int PICTURE_PAD_LINES = 6;

    /**
     * Hides the score numbers of a sidebar. The server offers this from Minecraft 1.20.3 on
     * Paper; it is reached by name so the plugin still loads on a server without it, where
     * the numbers simply stay.
     */
    static void hideNumbers(Objective objective) {
        try {
            Class<?> format = Class.forName("io.papermc.paper.scoreboard.numbers.NumberFormat");
            Object blank = format.getMethod("blank").invoke(null);
            Objective.class.getMethod("numberFormat", format).invoke(objective, blank);
            if (!numbersLogged) {
                numbersLogged = true;
                Bukkit.getLogger().info("[Accident-Prone] Scoreboard: side numbers hidden (Scoreboard.Style: clean).");
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!numbersLogged) {
                numbersLogged = true;
                Bukkit.getLogger().info("[Accident-Prone] Scoreboard: this server cannot hide the side numbers ("
                        + e.getClass().getSimpleName() + "); showing the classic board.");
            }
        }
    }

    public static void createSidebar(Player player) {
        Scoreboard board = manager().getNewScoreboard();
        Objective objective = board.registerNewObjective("stats", "dummy", " ");
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);  // Show on the right side of the screen
        if (cleanStyle()) hideNumbers(objective);

        player.setScoreboard(board);
        forget(player.getUniqueId());
    }
    public static void updateSidebar(Plugin plugin, Player player, PlayerStats stats, Double bladderFill, Double bowelFill) {
        Scoreboard board = player.getScoreboard();
        Objective objective = board.getObjective("stats");

        if (objective != null) {
            String bladderBar = getBladderBarString((int)stats.getBladder());
            String underwearstate = getUnderwearStateString((int)stats.getDiaperWetness(), (int)stats.getDiaperFullness());
            String underwearImgage = getUnderwearStatus((int)stats.getDiaperWetness(), (int)stats.getDiaperFullness(), (int)stats.getUnderwearType(), stats.getUnderwearDesign(), 1);
            String fill = "\uE050 " + bladderFill + " | \uE052 " + bowelFill;
            boolean messing = stats.getMessing();
            // The picture is drawn far above its own line (it spans roughly the six lines
            // above it), and the board only darkens whole lines. Empty lines above it put
            // the dark backdrop behind all of the picture (clean style).
            java.util.List<java.util.Map.Entry<String, Integer>> lines = buildLines(
                    stats.getshowunderwear(), cleanStyle(), underwearImgage, stats.getfillbar(), underwearstate,
                    stats.getshowfill() && !stats.getHardcore(), fill, messing,
                    messing ? getBowelBarString((int)stats.getBowels()) : null, bladderBar);
            String sig = signature(lines);
            java.util.UUID id = player.getUniqueId();
            if (sig.equals(lastSignature.get(id)) && !board.getEntries().isEmpty()) return;

            board.getEntries().forEach(board::resetScores);
            for (java.util.Map.Entry<String, Integer> e : lines) {
                objective.getScore(e.getKey()).setScore(e.getValue());
            }
            lastSignature.put(id, sig);
        }
    }
}
