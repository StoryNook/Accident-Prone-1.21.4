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
    private PlayerMock little;
    private NannyData data;
    private PlayerStats stats;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        little = server.addPlayer();
        data = new NannyData();
        data.setChangeThreshold(70);
        stats = new PlayerStats();
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    // -------- TableDestination ----------------------------------------------

    @Test
    public void table_returnsMinusOne_whenLittleClean() {
        TableDestination d = new TableDestination(null);
        // stats default to 0/0 — under threshold 70
        assertEquals(-1, d.priority(stats, data, little));
    }

    @Test
    public void table_returnsBasePriority_whenDirtyPastThreshold() {
        TableDestination d = new TableDestination(null);
        stats.setDiaperFullness(80);
        assertEquals(95, d.priority(stats, data, little));
    }

    @Test
    public void table_bumpsPriority_atFullCapacity() {
        TableDestination d = new TableDestination(null);
        stats.setDiaperFullness(100);
        // +20 at full capacity (NOT +5) so carry-to-table (95+20=115) stays
        // above the in-place ChangeTask (90+20=110) at every fill level.
        // A +5 bonus (=100) loses to ChangeTask's 110 when maxed, making the
        // Nanny change the little where they stand instead of on the table.
        assertEquals(115, d.priority(stats, data, little));
    }

    // -------- CribDestination -----------------------------------------------

    @Test
    public void crib_returnsMinusOne_whenLittleWellFed() {
        CribDestination d = new CribDestination(null);
        little.setFoodLevel(20);
        assertEquals(-1, d.priority(stats, data, little));
    }

    @Test
    public void crib_isNotForAHungryLittle() {
        // A hungry little used to be put in the crib; mealtime is at the high chair now.
        CribDestination d = new CribDestination(null);
        little.setFoodLevel(6);
        assertEquals(-1, d.priority(stats, data, little));
    }

    // -------- ToiletDestination ---------------------------------------------

    @Test
    public void toilet_returnsMinusOne_whenPluginNull() {
        ToiletDestination d = new ToiletDestination((com.storynook.Plugin) null, id -> false);
        stats.setBladder(99);
        assertEquals(-1, d.priority(stats, data, little));
    }

    @Test
    public void toilet_returnsMinusOne_whenAlreadyOnToilet() {
        ToiletDestination d = new ToiletDestination((com.storynook.Plugin) null, id -> true);
        stats.setBladder(99);
        assertEquals(-1, d.priority(stats, data, little));
    }
}
