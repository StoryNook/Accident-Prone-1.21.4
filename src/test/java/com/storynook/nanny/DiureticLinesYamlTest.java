package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/** The diuretic's lines: five clean ones per mood, none names it, none blames a wet diaper. */
public class DiureticLinesYamlTest {
    private static final String[] BANNED = {"damn", "hell ", "crap", "shit", "fuck", "bitch", "ass ", "bastard", "piss"};

    @BeforeEach public void setUp() { MockBukkit.mock(); }
    @AfterEach public void tearDown() { MockBukkit.unmock(); }

    @Test
    public void fiveCleanUnnamingLinesPerMood() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
        for (String cat : new String[] {UseDiaperOrderWiring.CATEGORY_DOSED_HELP, "force_fed_diuretic"}) {
            for (String mood : new String[] {"CARING", "STRICT", "WARDEN"}) {
                List<String> lines = y.getStringList(cat + "." + mood);
                assertEquals(5, lines.size(), cat + " " + mood);
                for (String line : lines) {
                    String low = (line + " ").toLowerCase(Locale.ROOT);
                    for (String bad : BANNED) assertFalse(low.contains(bad), line);
                    assertFalse(low.contains("diuretic") || low.contains("laxative") || low.contains("accident")
                            || low.contains("messy") || low.contains("wet "), line);
                }
            }
            assertTrue(y.getStringList(cat + ".SWEET").isEmpty());
        }
    }
}
