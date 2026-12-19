package com.storynook.Event_Listeners;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.List;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Every bundled trigger word is matched as a whole word, ignoring case, never inside a longer word. */
public class HypnoWordListTest {

    @Test
    public void everyWordFiresOnItsOwnAsAWholeWordOnly() throws Exception {
        List<String> words;
        try (InputStream in = HypnoWordListTest.class.getClassLoader().getResourceAsStream("HyponosisWords.yml")) {
            words = YamlConfiguration.loadConfiguration(new InputStreamReader(in)).getStringList("words");
        }
        assertFalse(words.isEmpty());
        for (String raw : words) {
            if (raw.contains("/") || !raw.matches("[A-Za-z]+")) continue;   // alternatives and emoticons are covered elsewhere
            assertTrue(HypnoMatcher.matches("Good morning, " + raw.toUpperCase() + "!", raw, true, true), raw);
            assertFalse(HypnoMatcher.matches("an un" + raw.toLowerCase() + " and " + raw.toLowerCase() + "ing story", raw, true, true),
                    "must not fire inside a longer word: " + raw);
        }
    }
}
