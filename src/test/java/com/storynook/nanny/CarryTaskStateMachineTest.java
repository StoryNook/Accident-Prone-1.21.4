package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.tasks.CarryTask;
import com.storynook.nanny.tasks.Result;
import com.storynook.nanny.tasks.carry.CarryDestination;
import com.storynook.nanny.tasks.carry.CarryPhase;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

public class CarryTaskStateMachineTest {

    private ServerMock server;
    private WorldMock world;
    private PlayerMock little;
    private PlayerMock nannyPlayer;
    private NannyData data;
    private CarryTask task;
    private FakeDestination fake;
    private FakeNannyEntity nanny;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        world = new WorldMock();
        world.setName("world");
        server.addWorld(world);
        little = server.addPlayer();
        little.teleport(new Location(world, 0, 64, 0));
        nannyPlayer = server.addPlayer();
        data = new NannyData();
        data.setNannyUUID(UUID.randomUUID());
        data.setOwnerUUID(UUID.randomUUID());
        nanny = new FakeNannyEntity(data, new Location(world, 10, 64, 0), nannyPlayer);
        fake = new FakeDestination();
        task = new CarryTask(null, List.of(fake));
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    @Test
    public void cleanRun_seekToMountToDepositToDone() {
        Location dest = new Location(world, 20, 64, 0);
        task.startCarryForTest(data.getNannyUUID(), little.getUniqueId(), fake,
                new CarryDestination.Target(dest, "t1"));

        // First act: SEEKING_WARD — nanny at (10,64,0), little at (0,64,0), >3 blocks → CONTINUE no-op
        Result r1 = task.act(nanny, data, little);
        assertEquals(Result.CONTINUE, r1);
        assertEquals(CarryPhase.SEEKING_WARD, task.activeFor(data.getNannyUUID()).phase);

        // Move nanny within action range (3 blocks)
        nanny.setLocation(new Location(world, 1, 64, 0));
        Result r2 = task.act(nanny, data, little);
        assertEquals(Result.CONTINUE, r2);
        assertEquals(CarryPhase.MOUNTED, task.activeFor(data.getNannyUUID()).phase);
        assertTrue(nannyPlayer.getPassengers().contains(little));

        // Move nanny within deposit range of target (2 blocks)
        nanny.setLocation(new Location(world, 19, 64, 0));
        Result r3 = task.act(nanny, data, little);
        // Phase transitions to DEPOSITING — next act() does the deposit
        Result r4 = task.act(nanny, data, little);
        assertEquals(Result.DONE, r4);
        assertTrue(fake.depositedOnce);
        assertNull(task.activeFor(data.getNannyUUID()));
    }

    @Test
    public void shiftDismount_resetsToSeekingAndIncrementsRegrabCount() {
        task.startCarryForTest(data.getNannyUUID(), little.getUniqueId(), fake,
                new CarryDestination.Target(new Location(world, 20, 64, 0), "t1"));
        nanny.setLocation(new Location(world, 1, 64, 0));
        task.act(nanny, data, little); // mount

        nannyPlayer.removePassenger(little);
        task.act(nanny, data, little); // detect dismount
        assertEquals(CarryPhase.SEEKING_WARD, task.activeFor(data.getNannyUUID()).phase);
        assertEquals(1, task.activeFor(data.getNannyUUID()).regrabCount);
    }

    @Test
    public void regrabLimit_abortsCarry() {
        task.startCarryForTest(data.getNannyUUID(), little.getUniqueId(), fake,
                new CarryDestination.Target(new Location(world, 20, 64, 0), "t1"));
        nanny.setLocation(new Location(world, 1, 64, 0));

        for (int i = 0; i < 4; i++) {
            task.act(nanny, data, little); // mount
            nannyPlayer.removePassenger(little);
            task.act(nanny, data, little); // detect & re-seek
        }
        assertNull(task.activeFor(data.getNannyUUID()));
    }

    @Test
    public void littleOffline_clearsActiveCarry() {
        task.startCarryForTest(data.getNannyUUID(), little.getUniqueId(), fake,
                new CarryDestination.Target(new Location(world, 20, 64, 0), "t1"));
        nanny.setLocation(new Location(world, 1, 64, 0));
        task.act(nanny, data, little); // mount

        little.disconnect();
        task.act(nanny, data, little);
        assertNull(task.activeFor(data.getNannyUUID()));
    }

    // -------- Test doubles ------------------------------------------------

    static final class FakeDestination implements CarryDestination {
        boolean depositedOnce;
        @Override public String id() { return "fake"; }
        @Override public Capability requiredCapability() { return Capability.BASIC_CARE; }
        @Override public int priority(PlayerStats s, NannyData d, Player w) { return 95; }
        @Override public Target findNearest(Location o, int r, UUID id) {
            return new Target(new Location(o.getWorld(), 20, 64, 0), "t1");
        }
        @Override public boolean deposit(NannyEntity n, Player w, Target t) {
            depositedOnce = true; return true;
        }
    }

    static final class FakeNannyEntity extends NannyEntity {
        private Location loc;
        private final org.bukkit.entity.Entity npcEntity;
        FakeNannyEntity(NannyData d, Location loc, org.bukkit.entity.Entity npc) {
            super(d, null);
            this.loc = loc;
            this.npcEntity = npc;
        }
        @Override public Location getLocation() { return loc; }
        @Override public org.bukkit.entity.Entity getNpcEntity() { return npcEntity; }
        public void setLocation(Location l) { this.loc = l; }
    }
}
