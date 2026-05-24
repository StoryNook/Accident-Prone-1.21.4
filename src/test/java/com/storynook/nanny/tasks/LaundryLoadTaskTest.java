package com.storynook.nanny.tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.storynook.nanny.NannyData;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

public class LaundryLoadTaskTest {

    private ServerMock server;

    @BeforeEach public void setup() { server = MockBukkit.mock(); }
    @AfterEach public void teardown() { MockBukkit.unmock(); }

    @Test public void evaluate_returnsNullWhenNannyIsNull() {
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        LaundryLoadTask task = new LaundryLoadTask(null, null);
        assertNull(task.evaluate(null, data, little));
    }

    @Test public void id_isLaundryLoad() {
        assertEquals("laundry_load", new LaundryLoadTask(null, null).id());
    }

    @Test public void actionRangeBlocks_isTwo() {
        assertEquals(2.0, new LaundryLoadTask(null, null).actionRangeBlocks(), 0.0001);
    }
}
