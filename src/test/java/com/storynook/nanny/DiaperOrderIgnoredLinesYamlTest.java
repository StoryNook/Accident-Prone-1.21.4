package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/** The "held it after I told you to use your diaper" lines: five clean ones for every mood, none blaming a wet or messy diaper. */
public class DiaperOrderIgnoredLinesYamlTest {

    private static final String[] MOODS = {"SWEET", "CARING", "STRICT", "WARDEN"};
    private static final String[] BANNED = {"damn", "hell ", "crap", "shit", "fuck", "bitch", "ass ", "bastard", "piss"};

    @BeforeEach
    public void setUp() { MockBukkit.mock(); }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    @Test
    public void fiveCleanLinesPerMood() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
        for (String mood : MOODS) {
            List<String> lines = y.getStringList(UseDiaperOrderWiring.CATEGORY + "." + mood);
            assertEquals(5, lines.size(), mood);
            for (String line : lines) {
                String low = (line + " ").toLowerCase(Locale.ROOT);
                for (String bad : BANNED) assertFalse(low.contains(bad), mood + ": " + line);
                assertFalse(low.contains("accident") || low.contains("messy") || low.contains("wet "), mood + ": " + line);
            }
        }
    }
}
