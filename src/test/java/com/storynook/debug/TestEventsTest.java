package com.storynook.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for the {@link TestEvents} testing aid.
 */
public class TestEventsTest {

    @AfterEach
    public void tearDown() {
        // Never leave the log switched on for the next test.
        TestEvents.init(null, false);
    }

    @Test
    public void disabled_writesNoFile(@TempDir Path tempDir) throws IOException {
        TestEvents.init(tempDir.toFile(), false);
        assertFalse(TestEvents.isEnabled());

        TestEvents.event("accident", "Bob", "kind", "bladder");

        assertFalse(new File(tempDir.toFile(), TestEvents.LOG_FILE_NAME).exists());
    }

    @Test
    public void enabled_appendsOneLinePerCall(@TempDir Path tempDir) throws IOException {
        TestEvents.init(tempDir.toFile(), true);
        assertTrue(TestEvents.isEnabled());

        File log = new File(tempDir.toFile(), TestEvents.LOG_FILE_NAME);
        assertFalse(log.exists());

        TestEvents.event("accident", "Bob", "kind", "bladder");
        TestEvents.event("accident", "Ann", "kind", "bowel");
        TestEvents.event("warning", "Bob", "stat", "bladder");

        assertTrue(log.exists());
        List<String> lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).endsWith(" accident player=Bob kind=bladder"));
        assertTrue(lines.get(1).endsWith(" accident player=Ann kind=bowel"));
        assertTrue(lines.get(2).endsWith(" warning player=Bob stat=bladder"));
    }

    @Test
    public void format_fixedInstant_exactLine() {
        Instant when = Instant.parse("2026-01-02T03:04:05Z");
        assertEquals("2026-01-02T03:04:05Z accident player=Bob kind=bladder",
                TestEvents.format(when, "accident", "Bob", "kind", "bladder"));
    }

    @Test
    public void format_truncatesTimestampToSeconds() {
        Instant when = Instant.parse("2026-01-02T03:04:05.987654321Z");
        assertTrue(TestEvents.format(when, "accident", "Bob").startsWith("2026-01-02T03:04:05Z "));
    }

    @Test
    public void format_quotesValueContainingSpace() {
        assertEquals("2026-01-02T03:04:05Z accident player=Bob reason=\"had to go\"",
                TestEvents.format(Instant.parse("2026-01-02T03:04:05Z"),
                        "accident", "Bob", "reason", "had to go"));
    }

    @Test
    public void format_nullPlayerBecomesDash() {
        assertEquals("2026-01-02T03:04:05Z accident player=-",
                TestEvents.format(Instant.parse("2026-01-02T03:04:05Z"), "accident", null));
    }

    @Test
    public void format_oddKeyValueCountWritesEmptyValue() {
        assertEquals("2026-01-02T03:04:05Z accident player=Bob kind=bladder note=",
                TestEvents.format(Instant.parse("2026-01-02T03:04:05Z"),
                        "accident", "Bob", "kind", "bladder", "note"));
    }

    @Test
    public void format_nullValueWritesNull() {
        assertEquals("2026-01-02T03:04:05Z accident player=Bob kind=null",
                TestEvents.format(Instant.parse("2026-01-02T03:04:05Z"),
                        "accident", "Bob", "kind", null));
    }
}