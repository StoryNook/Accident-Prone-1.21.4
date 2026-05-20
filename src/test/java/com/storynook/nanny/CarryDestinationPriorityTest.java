package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.tasks.carry.CribDestination;
import com.storynook.nanny.tasks.carry.TableDestination;
import com.storynook.nanny.tasks.carry.ToiletDestination;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

public class CarryDestinationPriorityTest {

    private ServerMock server;
    private PlayerMock ward;
    private NannyData data;
    private PlayerStats stats;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        ward = server.addPlayer();
        data = new NannyData();
        data.setChangeThreshold(70);
        stats = new PlayerStats();
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    // -------- TableDestination ----------------------------------------------

    @Test
    public void table_returnsMinusOne_whenWardClean() {
        TableDestination d = new TableDestination(null);
        // stats default to 0/0 — under threshold 70
        assertEquals(-1, d.priority(stats, data, ward));
    }

    @Test
    public void table_returnsBasePriority_whenDirtyPastThreshold() {
        TableDestination d = new TableDestination(null);
        stats.setDiaperFullness(80);
        assertEquals(95, d.priority(stats, data, ward));
    }

    @Test
    public void table_bumpsPriority_atFullCapacity() {
        TableDestination d = new TableDestination(null);
        stats.setDiaperFullness(100);
        assertEquals(100, d.priority(stats, data, ward));
    }

    // -------- CribDestination -----------------------------------------------

    @Test
    public void crib_returnsMinusOne_whenWardWellFed() {
        CribDestination d = new CribDestination(null);
        ward.setFoodLevel(20);
        assertEquals(-1, d.priority(stats, data, ward));
    }

    @Test
    public void crib_returnsBasePriority_whenWardHungry() {
        CribDestination d = new CribDestination(null);
        ward.setFoodLevel(6);
        assertEquals(60, d.priority(stats, data, ward));
    }

    // -------- ToiletDestination ---------------------------------------------

    @Test
    public void toilet_returnsMinusOne_whenWardComfortable() {
        ToiletDestination d = new ToiletDestination((com.storynook.Plugin) null, id -> false);
        stats.setBladder(50);
        stats.setBowels(50);
        assertEquals(-1, d.priority(stats, data, ward));
    }

    @Test
    public void toilet_returnsBasePriority_whenBladderHigh() {
        ToiletDestination d = new ToiletDestination((com.storynook.Plugin) null, id -> false);
        stats.setBladder(95);
        assertEquals(100, d.priority(stats, data, ward));
    }

    @Test
    public void toilet_bumpsPriority_nearMax() {
        ToiletDestination d = new ToiletDestination((com.storynook.Plugin) null, id -> false);
        stats.setBowels(99);
        assertEquals(110, d.priority(stats, data, ward));
    }

    @Test
    public void toilet_returnsMinusOne_whenAlreadyOnToilet() {
        ToiletDestination d = new ToiletDestination((com.storynook.Plugin) null, id -> true);
        stats.setBladder(99);
        assertEquals(-1, d.priority(stats, data, ward));
    }
}
