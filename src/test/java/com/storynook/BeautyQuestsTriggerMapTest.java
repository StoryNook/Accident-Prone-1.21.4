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
 * under {@code BeautyQuests.Quest_Trigger_Map} in the shipped
 * {@code integrations.yml}.
 *
 * <p>Same reasoning as {@link JobsActionMapTest}: an unmapped action can't
 * advance any BeautyQuests stage, and the silent failure mode wastes admin
 * troubleshooting time. This test fails fast when an ActionId is added
 * without the matching YAML row.
 */
public class BeautyQuestsTriggerMapTest {

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void everyActionIdIsMappedInBeautyQuestsTriggerMap() throws Exception {
        Set<String> mappedKeys = loadBeautyQuestsTriggerMapKeys();
        for (String actionId : ActionId.ALL) {
            assertTrue(mappedKeys.contains(actionId),
                    "BeautyQuests.Quest_Trigger_Map in integrations.yml is missing key '"
                            + actionId
                            + "'. Add a row to src/main/resources/integrations.yml "
                            + "(empty string value if there's no default BeautyQuests trigger).");
        }
    }

    private Set<String> loadBeautyQuestsTriggerMapKeys() throws Exception {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("integrations.yml")) {
            assertNotNull(is, "integrations.yml not on the test classpath");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(is, StandardCharsets.UTF_8));
            ConfigurationSection section = y.getConfigurationSection("BeautyQuests.Quest_Trigger_Map");
            assertNotNull(section, "BeautyQuests.Quest_Trigger_Map section missing from integrations.yml");
            return section.getKeys(false);
        }
    }
}
