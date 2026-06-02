package com.storynook;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import com.storynook.Integrations.events.ActionId;

/**
 * Coverage gate: every constant in {@link ActionId#ALL} MUST appear as a key
 * under {@code Jobs.Action_Map} in the shipped {@code integrations.yml}.
 *
 * <p>An action that's declared but absent from the map silently fails to ever
 * dispatch a Jobs payout — admins map nothing to it and never get a clue why
 * their event isn't firing. This test fails fast at build time when someone
 * adds a new ActionId without the matching YAML row.
 */
public class JobsActionMapTest {

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void everyActionIdIsMappedInJobsActionMap() throws Exception {
        Set<String> mappedKeys = loadJobsActionMapKeys();
        for (String actionId : ActionId.ALL) {
            assertTrue(mappedKeys.contains(actionId),
                    "Jobs.Action_Map in integrations.yml is missing key '" + actionId
                            + "'. Add a row to src/main/resources/integrations.yml "
                            + "(empty string value if there's no default Jobs action name).");
        }
    }

    private Set<String> loadJobsActionMapKeys() throws Exception {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("integrations.yml")) {
            assertNotNull(is, "integrations.yml not on the test classpath");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(is, StandardCharsets.UTF_8));
            ConfigurationSection section = y.getConfigurationSection("Jobs.Action_Map");
            assertNotNull(section, "Jobs.Action_Map section missing from integrations.yml");
            return section.getKeys(false);
        }
    }
}
