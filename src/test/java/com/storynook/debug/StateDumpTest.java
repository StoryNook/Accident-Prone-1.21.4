package com.storynook.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.storynook.PlayerStatsManagement.PlayerStats;

public class StateDumpTest {

    @Test
    public void linesAreSortedAlphabetically() {
        PlayerStats stats = new PlayerStats();
        List<String> lines = StateDump.lines(stats);
        List<String> keys = new ArrayList<>();
        for (String line : lines) {
            keys.add(line.substring(0, line.indexOf('=')));
        }
        List<String> sorted = new ArrayList<>(keys);
        sorted.sort(String::compareTo);
        assertEquals(sorted, keys);
    }

    @Test
    public void everyLineHasEqualsAfterNonEmptyKey() {
        PlayerStats stats = new PlayerStats();
        for (String line : StateDump.lines(stats)) {
            int idx = line.indexOf('=');
            assertTrue(idx > 0, "Line must have '=' after a non-empty key: " + line);
            assertFalse(line.substring(0, idx).isEmpty());
        }
    }

    @Test
    public void knownValueAppearsAsKeyValue() {
        PlayerStats stats = new PlayerStats();
        stats.setBladder(42.5);
        List<String> lines = StateDump.lines(stats);
        assertTrue(lines.contains("bladder=42.5"),
                "Expected bladder=42.5 in dump, got: " + lines);
    }

    @Test
    public void dumpIsNotEmpty() {
        PlayerStats stats = new PlayerStats();
        assertFalse(StateDump.lines(stats).isEmpty());
    }
}