package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

public class ProtectionTest {

    private ServerMock server;
    private org.bukkit.plugin.Plugin host;

    @BeforeEach
    public void setup() {
        server = MockBukkit.mock();
        host = MockBukkit.createMockPlugin();
    }

    @AfterEach
    public void teardown() {
        MockBukkit.unmock();
    }

    private static final class Denier implements Listener {
        final AtomicBoolean deny;
        final AtomicBoolean sawAsking = new AtomicBoolean();
        final AtomicInteger calls = new AtomicInteger();
        Denier(boolean deny) { this.deny = new AtomicBoolean(deny); }

        @EventHandler
        public void onInteract(PlayerInteractEvent e) {
            calls.incrementAndGet();
            sawAsking.set(Protection.asking());
            if (deny.get()) e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        }
    }

    @Test
    public void denyingListenerMakesMayUseFalseAndAskingIsScoped() {
        PlayerMock owner = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), owner.getUniqueId(), "TN", null);
        Block block = server.addSimpleWorld("w").getBlockAt(1, 64, 1);
        Denier d = new Denier(true);
        server.getPluginManager().registerEvents(d, host);

        assertFalse(Protection.asking());
        assertFalse(Protection.mayUse(data, null, block));
        assertTrue(d.sawAsking.get());
        assertFalse(Protection.asking());

        // The deny is cached: asking again does not fire the event again.
        int before = d.calls.get();
        assertFalse(Protection.mayUse(data, null, block));
        org.junit.jupiter.api.Assertions.assertEquals(before, d.calls.get());
        Protection.forget(data.getNannyUUID());
    }

    @Test
    public void allowedWhenNobodyDeniesAndFalseWhenNoActorIsOnline() {
        PlayerMock owner = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), owner.getUniqueId(), "TN", null);
        Block block = server.addSimpleWorld("w2").getBlockAt(2, 64, 2);
        assertTrue(Protection.mayUse(data, null, block));

        NannyData nobody = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "TN2", null);
        assertNull(Protection.actor(nobody, null));
        assertFalse(Protection.mayUse(nobody, null, block));
        assertSame(owner, Protection.actor(data, null));
        Protection.forget(data.getNannyUUID());
        Protection.forget(nobody.getNannyUUID());
    }
}
