package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Verifies the item-specific low-supply categories in nanny_messages.yml.
 * New players must be able to tell exactly what the Nanny needs, so each
 * of {@code low_supplies_diapers}, {@code low_supplies_food} and
 * {@code low_supplies_water} must have at least 3 lines per mood tier, and
 * every line must name the item it is about.
 */
public class NannyNeedLinesYamlTest {

    private static final String[] CATEGORIES = {
            "low_supplies_diapers", "low_supplies_food", "low_supplies_water"
    };
    private static final String[] MOODS = {"SWEET", "CARING", "STRICT", "WARDEN"};

    /**
     * MockBukkit.mock() initialises the static Bukkit server so
     * {@link YamlConfiguration} loads correctly.
     */
    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    private YamlConfiguration loadMessages() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"),
                StandardCharsets.UTF_8));
    }

    @Test
    public void eachCategoryHasAtLeastThreeLinesPerMood() {
        YamlConfiguration y = loadMessages();
        for (String category : CATEGORIES) {
            for (String mood : MOODS) {
                List<String> lines = y.getStringList(category + "." + mood);
                assertNotNull(lines, category + "." + mood + " missing");
                assertTrue(lines.size() >= 3,
                        category + "." + mood + " has only " + lines.size() + " lines");
            }
        }
    }

    @Test
    public void diapersLinesMentionDiapers() {
        YamlConfiguration y = loadMessages();
        for (String mood : MOODS) {
            for (String line : y.getStringList("low_supplies_diapers." + mood)) {
                assertTrue(line.toLowerCase().contains("diaper"),
                        "low_supplies_diapers." + mood + " line does not mention diapers: " + line);
            }
        }
    }

    @Test
    public void foodLinesMentionFoodOrSnack() {
        YamlConfiguration y = loadMessages();
        for (String mood : MOODS) {
            for (String line : y.getStringList("low_supplies_food." + mood)) {
                String lower = line.toLowerCase();
                assertTrue(lower.contains("food") || lower.contains("snack"),
                        "low_supplies_food." + mood + " line does not mention food or snack: " + line);
            }
        }
    }

    @Test
    public void waterLinesMentionWaterOrDrink() {
        YamlConfiguration y = loadMessages();
        for (String mood : MOODS) {
            for (String line : y.getStringList("low_supplies_water." + mood)) {
                String lower = line.toLowerCase();
                assertTrue(lower.contains("water") || lower.contains("drink"),
                        "low_supplies_water." + mood + " line does not mention water or drink: " + line);
            }
        }
    }
}