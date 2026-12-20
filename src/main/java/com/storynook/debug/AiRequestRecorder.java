package com.storynook.debug;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

/**
 * Opt-in recorder of the requests the Nanny sends to the AI model (config {@code Debug.Record_AI_Requests},
 * off by default). Each request becomes ONE line of {@code <dataFolder>/ai-requests.jsonl}, so real
 * situations can be replayed against other models with {@code tools/model_compare.py}.
 *
 * <p>No Bukkit imports. Writing is synchronized and never throws: the first IOException is passed to the
 * warning callback once and recording switches itself off. When the file passes {@link #maxBytes} it is
 * renamed to {@code ai-requests.1.jsonl}, replacing any older one.
 */
public final class AiRequestRecorder {

    public static final String FILE_NAME = "ai-requests.jsonl";
    public static final String ROTATED_NAME = "ai-requests.1.jsonl";
    public static final long DEFAULT_MAX_BYTES = 20L * 1024 * 1024;

    private final File dir;
    private final long maxBytes;
    private final Consumer<String> warn;
    private boolean on;

    public AiRequestRecorder(File dir, boolean enabled, long maxBytes, Consumer<String> warn) {
        this.dir = dir;
        this.on = enabled && dir != null;
        this.maxBytes = maxBytes;
        this.warn = warn == null ? s -> { } : warn;
    }

    public synchronized boolean isEnabled() {
        return on;
    }

    /** One record as a single line of JSON (no line break inside). {@code reply} null means the request failed. */
    public static String line(long epochMs, String nanny, String mood, String category, String model, long latencyMs,
                              JsonElement request, String reply) {
        JsonObject o = new JsonObject();
        o.addProperty("t", epochMs);
        o.addProperty("nanny", nanny);
        o.addProperty("mood", mood);
        o.addProperty("category", category);
        o.addProperty("model", model);
        o.addProperty("ms", latencyMs);
        o.add("request", request == null ? JsonNull.INSTANCE : request);
        if (reply == null) o.add("reply", JsonNull.INSTANCE); else o.addProperty("reply", reply);
        return o.toString();
    }

    /** Appends one line. Returns true when it was written. Never throws. */
    public synchronized boolean record(String jsonLine) {
        if (!on || jsonLine == null) return false;
        try {
            File file = new File(dir, FILE_NAME);
            if (file.exists() && file.length() > maxBytes) {
                Files.move(file.toPath(), new File(dir, ROTATED_NAME).toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            if (!dir.exists()) dir.mkdirs();
            String text = jsonLine.replace("\r", "").replace("\n", " ") + "\n";
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (IOException | RuntimeException e) {
            on = false;
            try {
                warn.accept("[AiRecord] cannot write " + FILE_NAME + ", recording is now off: " + e);
            } catch (RuntimeException ignored) {
                // a failing log must not matter either
            }
            return false;
        }
    }
}
