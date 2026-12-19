package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** The written lines for her laxative and for carrying a trigger word (nanny_messages.yml). */
public class LaxWeaveLinesYamlTest {

    private static final String[] MOODS = {"SWEET", "CARING", "STRICT", "WARDEN"};

    private static YamlConfiguration yaml() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                LaxWeaveLinesYamlTest.class.getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
    }

    @Test
    public void everyLaxativeCategoryHasLinesForEveryMood() {
        YamlConfiguration y = yaml();
        for (String cat : new String[]{"lax_pending", "lax_working", "lax_ended"}) {
            for (String mood : MOODS) {
                List<String> lines = y.getStringList(cat + "." + mood);
                assertTrue(lines.size() >= 2, cat + "." + mood);
                for (String l : lines) assertFalse(l.contains("{word}"), cat + " has no word placeholder");
            }
        }
    }

    @Test
    public void everyCarrierLineHoldsTheWordPlaceholderExactlyOnce() {
        YamlConfiguration y = yaml();
        for (String mood : MOODS) {
            List<String> lines = y.getStringList("weave_carrier." + mood);
            assertTrue(lines.size() >= 3, mood);
            for (String l : lines) {
                int first = l.indexOf("{word}");
                assertTrue(first >= 0 && l.indexOf("{word}", first + 1) < 0, mood + ": " + l);
            }
        }
    }

    @Test
    public void aMoodThatNeverAdmitsTheDoseEarlyStillHasAnAnswerWhenAsked() {
        YamlConfiguration y = yaml();
        assertTrue(y.getStringList("lax_pending.STRICT").size() > 0);
        assertTrue(y.getStringList("lax_pending.WARDEN").size() > 0);
    }
}
