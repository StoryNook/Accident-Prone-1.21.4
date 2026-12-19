package com.storynook.nanny.tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.NannyData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/**
 * Evaluate-only tests for {@link EquipDiaperTask}. See {@link ChangeTaskTest}
 * for the rationale behind the test seam (no MockBukkit.load(Plugin.class)).
 */
public class EquipDiaperTaskTest {

    private ServerMock server;
    private Map<UUID, PlayerStats> statsMap;

    @BeforeEach
    public void setup() {
        server = MockBukkit.mock();
        statsMap = new HashMap<>();
    }

    @AfterEach
    public void teardown() {
        MockBukkit.unmock();
    }

    @Test
    public void evaluate_returnsCandidateWhenUnderwearTypeZero() {
        PlayerMock little = server.addPlayer();
        PlayerStats stats = new PlayerStats();
        stats.setUnderwearType(0);
        statsMap.put(little.getUniqueId(), stats);

        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        data.setMoodTier(NannyData.MoodTier.CARING);
        // A little below the Caring threshold (0) is diapered.
        data.getBehaviorScore().put(little.getUniqueId(), -1);
        EquipDiaperTask task = new EquipDiaperTask(statsMap::get, null, null);

        Candidate c = task.evaluate(null, data, little);
        assertNotNull(c);
        assertEquals(65, c.priority());
    }

    @Test
    public void evaluate_leavesATrustedLittleInUnderwear() {
        PlayerMock little = server.addPlayer();
        PlayerStats stats = new PlayerStats();
        stats.setUnderwearType(0);
        statsMap.put(little.getUniqueId(), stats);

        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        data.setMoodTier(NannyData.MoodTier.CARING);
        data.getBehaviorScore().put(little.getUniqueId(), 0);
        EquipDiaperTask task = new EquipDiaperTask(statsMap::get, null, null);
        assertNull(task.evaluate(null, data, little));

        // A strict Nanny wants 10 or more.
        data.setMoodTier(NannyData.MoodTier.STRICT);
        assertNotNull(task.evaluate(null, data, little));
        data.getBehaviorScore().put(little.getUniqueId(), 10);
        assertNull(task.evaluate(null, data, little));
    }

    @Test
    public void evaluate_aDiaperPunishmentAlwaysGetsTheDiaper() {
        PlayerMock little = server.addPlayer();
        PlayerStats stats = new PlayerStats();
        stats.setUnderwearType(0);
        stats.setDiaperPunishment(true);
        statsMap.put(little.getUniqueId(), stats);

        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        data.setMoodTier(NannyData.MoodTier.SWEET);
        data.getBehaviorScore().put(little.getUniqueId(), 100);
        EquipDiaperTask task = new EquipDiaperTask(statsMap::get, null, null);
        assertNotNull(task.evaluate(null, data, little));
    }

    @Test
    public void evaluate_returnsNullWhenAlreadyInDiaper() {
        PlayerMock little = server.addPlayer();
        PlayerStats stats = new PlayerStats();
        stats.setUnderwearType(2); // pull-up
        statsMap.put(little.getUniqueId(), stats);

        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        EquipDiaperTask task = new EquipDiaperTask(statsMap::get, null, null);

        assertNull(task.evaluate(null, data, little));
    }
}
