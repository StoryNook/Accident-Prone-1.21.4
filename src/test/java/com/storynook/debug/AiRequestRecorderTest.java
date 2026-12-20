package com.storynook.debug;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class AiRequestRecorderTest {

    private static String sample(String reply) {
        JsonObject req = new JsonObject();
        req.addProperty("model", "m");
        req.addProperty("note", "two\nlines");
        return AiRequestRecorder.line(1234L, "Sammy", "WARDEN", "chat", "m", 56L, req, reply);
    }

    @Test
    void lineHasTheAgreedFieldsOnOneLine(@TempDir Path tmp) throws Exception {
        String l = sample("hello\nthere");
        assertFalse(l.contains("\n"));
        JsonObject o = JsonParser.parseString(l).getAsJsonObject();
        assertEquals(1234L, o.get("t").getAsLong());
        assertEquals("Sammy", o.get("nanny").getAsString());
        assertEquals("WARDEN", o.get("mood").getAsString());
        assertEquals("chat", o.get("category").getAsString());
        assertEquals(56L, o.get("ms").getAsLong());
        assertEquals("two\nlines", o.getAsJsonObject("request").get("note").getAsString());
        assertEquals("hello\nthere", o.get("reply").getAsString());
        assertTrue(JsonParser.parseString(sample(null)).getAsJsonObject().get("reply").isJsonNull());
    }

    @Test
    void appendsOneLinePerRecord(@TempDir Path tmp) throws Exception {
        AiRequestRecorder r = new AiRequestRecorder(tmp.toFile(), true, 1_000_000, s -> { });
        assertTrue(r.record(sample("a")));
        assertTrue(r.record(sample("b")));
        List<String> lines = Files.readAllLines(new File(tmp.toFile(), AiRequestRecorder.FILE_NAME).toPath(), StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
    }

    @Test
    void offByDefaultWritesNothing(@TempDir Path tmp) {
        AiRequestRecorder r = new AiRequestRecorder(tmp.toFile(), false, 1_000_000, s -> { });
        assertFalse(r.record(sample("a")));
        assertFalse(new File(tmp.toFile(), AiRequestRecorder.FILE_NAME).exists());
    }

    @Test
    void rotatesWhenTooBigAndReplacesTheOlderCopy(@TempDir Path tmp) throws Exception {
        File older = new File(tmp.toFile(), AiRequestRecorder.ROTATED_NAME);
        Files.writeString(older.toPath(), "OLD\n");
        AiRequestRecorder r = new AiRequestRecorder(tmp.toFile(), true, 50, s -> { });
        assertTrue(r.record(sample("first")));   // file now over 50 bytes
        assertTrue(r.record(sample("second")));  // rotates first, then writes
        String rotated = Files.readString(older.toPath());
        assertTrue(rotated.contains("first"));
        assertFalse(rotated.contains("OLD"));
        String current = Files.readString(new File(tmp.toFile(), AiRequestRecorder.FILE_NAME).toPath());
        assertTrue(current.contains("second"));
        assertFalse(current.contains("first"));
    }

    @Test
    void aWriteFailureIsLoggedOnceAndSwitchesRecordingOff(@TempDir Path tmp) throws Exception {
        // The "folder" is a plain file, so nothing can be written under it.
        File notADir = new File(tmp.toFile(), "blocked");
        Files.writeString(notADir.toPath(), "x");
        List<String> warnings = new ArrayList<>();
        AiRequestRecorder r = new AiRequestRecorder(notADir, true, 1_000_000, warnings::add);
        assertFalse(r.record(sample("a")));
        assertFalse(r.isEnabled());
        assertFalse(r.record(sample("b")));
        assertEquals(1, warnings.size());
    }
}
