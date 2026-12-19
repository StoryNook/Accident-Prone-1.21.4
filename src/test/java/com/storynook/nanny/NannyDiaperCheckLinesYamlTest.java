package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.DiaperCheckResult.Result;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/** Every result of a diaper check has written lines for every mood in nanny_messages.yml, and none curses. */
public class NannyDiaperCheckLinesYamlTest {

    private static final String[] MOODS = {"SWEET", "CARING", "STRICT", "WARDEN"};
    private static final String[] BANNED = {"damn", "hell ", "crap", "shit", "fuck", "bitch", "ass ", "bastard", "piss"};

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void everyResultHasAtLeastThreeCleanLinesPerMood() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
        for (Result r : Result.values()) {
            for (String mood : MOODS) {
                List<String> lines = y.getStringList(r.category + "." + mood);
                assertTrue(lines.size() >= 3, r.category + "." + mood + " has only " + lines.size() + " lines");
                for (String line : lines) {
                    assertFalse(line.isBlank(), r.category + "." + mood);
                    String low = (line + " ").toLowerCase(Locale.ROOT);
                    for (String bad : BANNED) assertFalse(low.contains(bad), r.category + "." + mood + ": " + line);
                }
            }
        }
    }
}
