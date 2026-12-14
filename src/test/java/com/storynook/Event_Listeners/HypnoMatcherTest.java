package com.storynook.Event_Listeners;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class HypnoMatcherTest {

    @Test
    public void wholeWordsPreventsSubstringMatch() {
        assertFalse(HypnoMatcher.matches("full speed ahead", "pee", true, false));
        assertTrue(HypnoMatcher.matches("time to pee now", "pee", true, false));
    }

    @Test
    public void wholeWordsOffRestoresOldBehaviour() {
        assertTrue(HypnoMatcher.matches("full speed ahead", "pee", false, false));
    }

    @Test
    public void caseInsensitive() {
        assertTrue(HypnoMatcher.matches("PLEASE stop", "please", true, false));
    }

    @Test
    public void punctuationAroundWord() {
        assertTrue(HypnoMatcher.matches("please, stop!", "please", true, false));
    }

    @Test
    public void slashAlternatives() {
        assertTrue(HypnoMatcher.matches("that is so uwu", "owo/uwu/:3/;3", true, true));
        assertTrue(HypnoMatcher.matches("hello :3", "owo/uwu/:3/;3", true, true));
        assertFalse(HypnoMatcher.matches("hello there", "owo/uwu/:3/;3", true, true));
    }

    @Test
    public void phraseRequiresConsecutiveTokens() {
        assertTrue(HypnoMatcher.matches("be a good girl now", "good girl", true, false));
        assertFalse(HypnoMatcher.matches("good little girl", "good girl", true, false));
    }

    @Test
    public void cuteSpellingsMatch() {
        assertTrue(HypnoMatcher.matches("pwease", "please", true, true));
        assertTrue(HypnoMatcher.matches("pleeease", "please", true, true));
        assertTrue(HypnoMatcher.matches("p-please", "please", true, true));
        assertTrue(HypnoMatcher.matches("p-p-pwease", "please", true, true));
        assertTrue(HypnoMatcher.matches("wittle", "little", true, true));
        assertTrue(HypnoMatcher.matches("wittwe", "little", true, true));
    }

    @Test
    public void cuteSpellingsOff() {
        assertFalse(HypnoMatcher.matches("pwease", "please", true, false));
    }

    @Test
    public void rToWSubstitutionIsOneDirectional() {
        assertFalse(HypnoMatcher.matches("let me go", "wet", true, true));
        assertTrue(HypnoMatcher.matches("i am wet", "wet", true, true));
    }

    @Test
    public void nullAndBlankInputsAreFalse() {
        assertFalse(HypnoMatcher.matches(null, "please", true, true));
        assertFalse(HypnoMatcher.matches("please", null, true, true));
        assertFalse(HypnoMatcher.matches("", "please", true, true));
        assertFalse(HypnoMatcher.matches("   ", "please", true, true));
        assertFalse(HypnoMatcher.matches("please", "", true, true));
        assertFalse(HypnoMatcher.matches("please", "  ", true, true));
    }

    @Test
    public void cuteEqualsHelper() {
        assertTrue(HypnoMatcher.cuteEquals("pleeease", "please"));
        assertTrue(HypnoMatcher.cuteEquals("pwease", "please"));
        assertTrue(HypnoMatcher.cuteEquals("wittwe", "little"));
        assertFalse(HypnoMatcher.cuteEquals("let", "wet"));
    }
}