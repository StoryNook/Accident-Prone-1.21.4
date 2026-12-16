package com.storynook.nanny.mining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class OrePreferenceTest {
    private static OrePreference.Request p(String s) {
        return OrePreference.parse(s);
    }

    @Test
    void onlyDiamonds() {
        Set<String> muted = new HashSet<>();
        String reply = OrePreference.apply(muted, p("Nana, I'm only looking for diamonds"));
        assertEquals("All right, I'll only point out diamonds.", reply);
        assertFalse(muted.contains("DIAMOND_ORE"));
        assertEquals(OrePreference.KINDS.size() - 1, muted.size());
    }

    @Test
    void notAfterCoal() {
        Set<String> muted = new HashSet<>();
        assertEquals("All right, I won't point out coal.", OrePreference.apply(muted, p("im not after coal")));
        assertEquals(Set.of("COAL_ORE"), muted);
        OrePreference.apply(muted, p("stop pointing out copper and iron please"));
        assertEquals(Set.of("COAL_ORE", "COPPER_ORE", "IRON_ORE"), muted);
    }

    @Test
    void onlyWithAnException() {
        Set<String> muted = new HashSet<>();
        OrePreference.apply(muted, p("just call out diamonds and gold, not coal"));
        assertFalse(muted.contains("DIAMOND_ORE"));
        assertFalse(muted.contains("GOLD_ORE"));
        assertFalse(muted.contains("NETHER_GOLD_ORE"));
        assertTrue(muted.contains("COAL_ORE"));
        assertTrue(muted.contains("IRON_ORE"));
    }

    @Test
    void addBackAllAndNone() {
        Set<String> muted = new HashSet<>(Set.of("COAL_ORE", "IRON_ORE"));
        assertEquals("All right, I'll point out iron too.", OrePreference.apply(muted, p("I need iron")));
        assertEquals(Set.of("COAL_ORE"), muted);
        // nothing to change: no answer, her normal reply takes over
        assertNull(OrePreference.apply(muted, p("I need iron")));
        assertEquals("All right, I'll point out every ore I see.", OrePreference.apply(muted, p("point out every ore again")));
        assertTrue(muted.isEmpty());
        assertEquals("All right, I won't point out any ore.", OrePreference.apply(muted, p("stop pointing out ores")));
        assertEquals(OrePreference.KINDS.size(), muted.size());
    }

    @Test
    void netheriteAndList() {
        Set<String> muted = new HashSet<>();
        OrePreference.apply(muted, p("I'm only after netherite"));
        assertEquals("I'm pointing out ancient debris.", OrePreference.apply(muted, p("what ores are you looking for?")));
        muted.clear();
        assertEquals("I'm pointing out every ore I see.", OrePreference.listSentence(muted));
    }

    @Test
    void ordinaryChatIsLeftAlone() {
        assertNull(p("I found some diamonds earlier!"));
        assertNull(p("this iron door is stuck"));
        assertNull(p("always love me"));
        assertNull(p("stop that"));
        assertNull(p("what are you looking for?"));
        assertNull(p(null));
    }
}
