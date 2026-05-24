package com.storynook;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.Integrations.events.ActionId;

import java.util.Arrays;
import java.util.List;

public class IntegrationsActionIdTest {

    @Test
    public void awarenessActionIdsArePresent() {
        List<String> all = Arrays.asList(ActionId.ALL);
        assertTrue(all.contains(ActionId.TOILET_FALSE_ALARM));
        assertTrue(all.contains(ActionId.TOILET_BLOCKED));
        assertTrue(all.contains(ActionId.CHANGE_INTERRUPTED));
        assertTrue(all.contains(ActionId.NANNY_THREAT_BOUND));
        assertTrue(all.contains(ActionId.BINDING_REMOVED));
    }
}
