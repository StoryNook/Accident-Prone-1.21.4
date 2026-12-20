package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class WordPhrasesTest {
    private static final WordPhrases P = WordPhrases.of(Map.of(
            "right", List.of("right now", "right there", "all right", "that's right"),
            "just", List.of("just"),
            "while", List.of("for a while")));

    static WordPhrases bundled() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                WordPhrasesTest.class.getResourceAsStream("/HyponosisWords.yml"), StandardCharsets.UTF_8));
        ConfigurationSection s = y.getConfigurationSection(WordPhrases.KEY);
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (String k : s.getKeys(false)) m.put(k, s.getStringList(k));
        return WordPhrases.of(m);
    }

    @Test void insideAPhraseFits() {
        assertTrue(P.fits("right", "Rest, right now, little one."));
        assertTrue(P.fits("right", "Everything is all right, puppy."));
        assertTrue(P.fits("right", "You are right there, good."));
        assertTrue(P.fits("while", "Rest for a while, puppy."));
    }

    @Test void outsideAPhraseDoesNot() {
        assertFalse(P.fits("right", "You are nice and dry, right, little puppy."));
        assertFalse(P.fits("right", "Dry, right, little puppy and there."));
        assertFalse(P.fits("right", "Sleep right. Now, puppy."));
        assertFalse(P.fits("right", "Dry, right, there you are."));
        assertFalse(P.fits("while", "Rest a while, puppy."));
    }

    @Test void punctuationBetweenPhraseWordsIsNotAllowed() {
        assertFalse(P.fits("right", "Rest, right, now, puppy."));
        assertFalse(P.fits("right", "Dry, right, little puppy."));
    }

    @Test void apostrophesAndCase() {
        assertTrue(P.fits("right", "That's right, puppy."));
        assertTrue(P.fits("right", "That’s right, puppy."));
        assertTrue(P.fits("right", "REST RIGHT NOW."));
    }

    @Test void bareWordAndNoEntry() {
        assertTrue(P.fits("just", "Just a thing, puppy."));
        assertTrue(P.anyUseFits("just"));
        assertFalse(P.anyUseFits("right"));
        assertTrue(P.fits("banana", "Any banana at all."));
        assertTrue(P.phrasesFor("banana").isEmpty());
        assertEquals(List.of("just"), P.phrasesFor("Just"));
    }

    @Test void resolveFallsBack() {
        WordPhrases b = bundled();
        assertSame(b, WordPhrases.resolve(WordPhrases.empty(), b));
        assertSame(b, WordPhrases.resolve(null, b));
        assertSame(P, WordPhrases.resolve(P, b));
    }

    @Test void bundledFileCoversEveryNannyWord() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                WordPhrasesTest.class.getResourceAsStream("/HyponosisWords.yml"), StandardCharsets.UTF_8));
        List<String> words = y.getStringList(NannyWordList.KEY);
        assertEquals(31, words.size());
        WordPhrases b = bundled();
        for (String w : words) {
            List<String> ph = b.phrasesFor(w);
            assertFalse(ph.isEmpty(), w + " has phrases");
            for (String p : ph) assertTrue(new ArrayList<>(List.of(p.split(" "))).contains(w), p + " holds " + w);
        }
    }
}
