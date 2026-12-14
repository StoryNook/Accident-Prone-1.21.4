package com.storynook.debug;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * TestEvents is a tiny, dependency-free event log used as a testing aid.
 *
 * <p>When enabled (config {@code Debug.Test_Events}) every interesting plugin
 * event is appended as a single line to {@code <dataFolder>/test-events.log},
 * so a tester or an external script can see what the plugin did by reading a
 * text file instead of watching the game.
 *
 * <p>Line format (no trailing newline in {@link #format}):
 * <pre>
 * 2026-01-02T03:04:05Z accident player=Bob kind=bladder
 * </pre>
 *
 * <p>This class deliberately has no Bukkit imports and never throws: a broken
 * or unwritable log file must never take the plugin down.
 */
public final class TestEvents {

    /** Name of the log file inside the plugin data folder. */
    public static final String LOG_FILE_NAME = "test-events.log";

    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    private static File logFile;
    private static boolean enabled;

    private TestEvents() {
        // Utility class - not instantiable.
    }

    /**
     * Initialise the log. Calling this again replaces the previous target.
     *
     * @param dataFolder the plugin data folder (may be null)
     * @param enabled    whether events should actually be written
     */
    public static synchronized void init(File dataFolder, boolean enabled) {
        TestEvents.enabled = enabled;
        TestEvents.logFile = (dataFolder == null) ? null : new File(dataFolder, LOG_FILE_NAME);
    }

    /**
     * @return true when the event log is switched on.
     */
    public static boolean isEnabled() {
        return enabled;
    }

    /**
     * Append one line to the log file. Does nothing when disabled or when
     * {@link #init(File, boolean)} has not been called. Never throws.
     *
     * @param type      event type, e.g. {@code accident}
     * @param player    player name, may be null (written as {@code player=-})
     * @param keyValues alternating key/value pairs; a trailing unpaired key is
     *                  written as {@code key=}
     */
    public static synchronized void event(String type, String player, String... keyValues) {
        try {
            if (!enabled || logFile == null) {
                return;
            }
            String line = format(Instant.now(), type, player, keyValues);
            append(line);
        } catch (IOException e) {
            // Ignore: logging must never break the game.
        } catch (RuntimeException e) {
            // Ignore: logging must never break the game.
        }
    }

    /**
     * Build a log line (without the trailing newline).
     *
     * @param when      the instant to stamp; null means "now"
     * @param type      event type
     * @param player    player name, may be null
     * @param keyValues alternating key/value pairs
     * @return the formatted line
     */
    static String format(Instant when, String type, String player, String... keyValues) {
        Instant stamp = (when == null) ? Instant.now() : when;
        StringBuilder sb = new StringBuilder();
        sb.append(TIMESTAMP.format(stamp));
        sb.append(' ');
        sb.append(sanitize(type));
        sb.append(" player=");
        sb.append(sanitize(player == null ? "-" : player));
        if (keyValues != null) {
            for (int i = 0; i < keyValues.length; i += 2) {
                sb.append(' ');
                sb.append(sanitize(keyValues[i]));
                sb.append('=');
                if (i + 1 < keyValues.length) {
                    String value = keyValues[i + 1];
                    sb.append(sanitize(value == null ? "null" : value));
                }
            }
        }
        return sb.toString();
    }

    /**
     * Flatten newlines and quote the value when it would otherwise be ambiguous.
     */
    private static String sanitize(String raw) {
        if (raw == null) {
            return "null";
        }
        String flat = raw.replace('\n', ' ').replace('\r', ' ');
        if (flat.indexOf(' ') >= 0 || flat.indexOf('"') >= 0 || flat.indexOf('=') >= 0) {
            return "\"" + flat.replace('"', '\'') + "\"";
        }
        return flat;
    }

    /**
     * Append a single line (UTF-8) to the log file, creating it if missing.
     */
    private static void append(String line) throws IOException {
        File parent = logFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (RandomAccessFile raf = new RandomAccessFile(logFile, "rw")) {
            raf.seek(raf.length());
            raf.write((line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
        }
    }
}