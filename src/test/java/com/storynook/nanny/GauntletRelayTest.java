package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * File relay for tools/model_gauntlet.py. The container this runs in has no network, so for step N it writes
 * {@code req-N.json} (the request body and what the checker needs) into the directory named by
 * {@code -Dgauntlet.dir=DIR}, waits for {@code rep-N.json} ({"raw": the model's reply, or null}) written by the
 * host, feeds the reply through the engine's steps into the history, writes {@code res-N.json} (what was said
 * and recorded) and goes on. When a due trigger word is missing from a reply and the plugin would ask the model for
 * a tiny rewrite (see {@link TriggerRewrite}), the same exchange happens as {@code req-N-rewrite.json} /
 * {@code rep-N-rewrite.json} ({"raw", "error", "seconds"}) before {@code res-N.json} is written; {@code -Dgauntlet.rewrite=false}
 * plays without it, an edit that passes the code checks then gets the yes/no judge call ({@link RewriteJudge}) as
 * {@code req-N-judge.json} / {@code rep-N-judge.json} (same shape; {@code -Dgauntlet.judge=false} plays without), {@code -Dgauntlet.rewrite.timeout.ms=3000} is the cap. A step the engine would stay silent on (a repeated diaper-check result) gets a
 * req file with "silent": true and no wait. The end is {@code done.json}. Create a file named {@code abort}
 * in the directory to stop cleanly. Skipped unless the property is set, so the normal test run never waits.
 * Other properties: {@code gauntlet.which} = warden | sweet, {@code gauntlet.timeout} = seconds to wait for each reply (default 3600).
 */
class GauntletRelayTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    static void writeAtomic(Path file, String text) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void relay() throws Exception {
        String dirProp = System.getProperty("gauntlet.dir");
        Assumptions.assumeTrue(dirProp != null && !dirProp.isBlank(), "set -Dgauntlet.dir=DIR to run a gauntlet through the file relay");
        Path dir = Path.of(dirProp);
        String which = System.getProperty("gauntlet.which", "warden");
        long timeoutMs = Long.parseLong(System.getProperty("gauntlet.timeout", "3600")) * 1000L;
        boolean sweet = which.equals("sweet");
        assertTrue(sweet || which.equals("warden"), "gauntlet.which must be warden or sweet");
        List<GauntletScript.Step> steps = sweet ? GauntletScript.sweet() : GauntletScript.warden();
        GauntletSession session = new GauntletSession(sweet, steps);
        Path abort = dir.resolve("abort");

        GauntletSession.Replier relay = new GauntletSession.Replier() {
            /** Writes the request file, waits for the reply file written by the host and returns it. */
            private JsonObject exchange(String reqName, String repName, JsonObject req, int n) throws Exception {
                writeAtomic(dir.resolve(reqName), req.toString());
                Path rep = dir.resolve(repName);
                long deadline = System.currentTimeMillis() + timeoutMs;
                while (!Files.exists(rep)) {
                    if (Files.exists(abort)) throw new IllegalStateException("aborted");
                    if (System.currentTimeMillis() > deadline) throw new IllegalStateException("no reply file for step " + n);
                    Thread.sleep(150);
                }
                return JsonParser.parseString(Files.readString(rep, StandardCharsets.UTF_8)).getAsJsonObject();
            }

            private String text(JsonObject r, String key) {
                return r.has(key) && !r.get(key).isJsonNull() ? r.get(key).getAsString() : null;
            }

            @Override public String reply(int n, JsonObject rec) throws Exception {
                return text(exchange("req-" + n + ".json", "rep-" + n + ".json", rec, n), "raw");
            }

            /** The third call, the judge of an edit that passed the code checks: req-N-judge.json / rep-N-judge.json. */
            @Override public GauntletSession.RewriteAnswer judge(int n, JsonObject request) throws Exception {
                JsonObject r = exchange("req-" + n + "-judge.json", "rep-" + n + "-judge.json", request, n);
                return new GauntletSession.RewriteAnswer(text(r, "raw"), r.has("seconds") ? r.get("seconds").getAsDouble() : 0.0, text(r, "error"));
            }

            /** The second call of a step with a due trigger word: req-N-rewrite.json / rep-N-rewrite.json. */
            @Override public GauntletSession.RewriteAnswer rewrite(int n, JsonObject request) throws Exception {
                JsonObject r = exchange("req-" + n + "-rewrite.json", "rep-" + n + "-rewrite.json", request, n);
                return new GauntletSession.RewriteAnswer(text(r, "raw"), r.has("seconds") ? r.get("seconds").getAsDouble() : 0.0, text(r, "error"));
            }
        };
        int total = steps.size();
        try {
            session.run(relay, (n, rec) -> {
                try {
                    if (rec.get("silent").getAsBoolean()) {
                        writeAtomic(dir.resolve("req-" + n + ".json"), rec.toString());
                    }
                    JsonObject res = rec.has("result") ? rec.getAsJsonObject("result") : new JsonObject();
                    writeAtomic(dir.resolve("res-" + n + ".json"), res.toString());
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
        } catch (IllegalStateException e) {
            JsonObject d = new JsonObject();
            d.addProperty("ok", false);
            d.addProperty("error", String.valueOf(e.getMessage()));
            d.addProperty("steps", total);
            writeAtomic(dir.resolve("done.json"), d.toString());
            if ("aborted".equals(e.getMessage())) return;
            throw e;
        }
        writeAtomic(dir.resolve("done.json"), "{\"ok\":true,\"steps\":" + total + "}");
    }
}
