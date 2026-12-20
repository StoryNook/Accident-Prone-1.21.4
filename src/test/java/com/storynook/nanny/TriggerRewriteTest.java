package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class TriggerRewriteTest {
    private static final String ORIG = "You are nice and dry, good puppy, and I am proud of you.";
    private static final Predicate<String> NO_FOUL = t -> t.toLowerCase().contains("darn");

    private static String why(String word, String orig, String edited) {
        TriggerRewrite.Verdict v = TriggerRewrite.check(word, orig, edited, NO_FOUL);
        return v.accepted() ? "ok" : v.why();
    }

    @Test void goodRewriteIsAccepted() {
        assertEquals("ok", why("still", ORIG, "You are still nice and dry, good puppy, and I am proud of you."));
        assertEquals("ok", why("still", ORIG, "You are nice and dry, good puppy, and I am still proud of you."));
        assertEquals("changed_words", why("keep", ORIG, "You are nice and dry, good puppy, and I keep being proud of you."));
        assertEquals("accepted", TriggerRewrite.check("still", ORIG, "You are still nice and dry, good puppy, and I am proud of you.", NO_FOUL).outcome());
    }

    @Test void modelMayDecline() {
        assertEquals("declined", why("none", ORIG, "NONE"));
        assertEquals("declined", why("still", ORIG, "none."));
        assertEquals("declined", why("still", ORIG, " \"NONE\" "));
        assertEquals("declined", why("still", ORIG, TriggerRewrite.clean(" \"NONE\" ")));
        assertEquals("ok", why("none", ORIG, "You are nice and dry, good puppy, and I am proud of you, none the less."));
        assertEquals("ok", why("still", ORIG, "You are still nice and dry, good puppy, and I am proud, none the less, of you."));
    }

    @Test void wordTwiceOrMissingIsRejected() {
        assertEquals("word_count", why("still", ORIG, "You are still nice and dry, good puppy, and I am still proud of you."));
        assertEquals("word_missing", why("still", ORIG, ORIG));
        assertEquals("word_missing", why("still", ORIG, "You are stillborn and dry, good puppy, and I am proud of you."));
    }

    @Test void firstOrLastWordIsRejected() {
        assertEquals("first_word", why("still", ORIG, "Still you are nice and dry, good puppy, and I am proud of you."));
        assertEquals("last_word", why("still", ORIG, "You are nice and dry, good puppy, and I am proud of you still."));
        assertEquals("last_word", why("still", ORIG, "You are nice and dry, good puppy, and I am proud of you, still!"));
    }

    @Test void onlyAdditionsAreAccepted() {
        String line = "You are still nice and dry, little puppy.";
        assertEquals("changed_words", why("soon", line, "You will be nice and dry soon, little puppy."));
        assertEquals("ok", why("soon", line, "You are still nice and dry, little puppy. See you soon, pup."));
    }

    @Test void meaningChangedIsRejected() {
        assertEquals("meaning", why("still", ORIG, "We should still go outside and look at the horses later."));
        assertEquals("meaning", why("still", ORIG, "You are still nice and soaked, bad puppy, and I am ashamed of you."));
    }

    @Test void tooLongOrTooShortIsRejected() {
        assertEquals("length", why("still", "Good puppy, dry as a bone.",
                "Good puppy, still dry as a bone, and everybody in the whole house is so happy about it today."));
        assertEquals("length", why("still", ORIG, "You are still nice and dry, good puppy, and I am proud of you, so proud, truly, deeply proud."));
        assertEquals("length", why("still", ORIG, "You are still nice."));
    }

    @Test void markupIsRejected() {
        assertEquals("markup", why("still", ORIG, "You are still nice and dry, good puppy, and I am proud of you. <SCORE:+1>"));
        assertEquals("markup", why("still", ORIG, "[Facts] You are still nice and dry, good puppy, and I am proud of you."));
        assertEquals("markup", why("still", ORIG, "*event: You are still nice and dry, good puppy, and I am proud of you."));
        assertEquals("markup", why("still", ORIG, "You are *still* nice and dry, good puppy, and I am proud of you."));
    }

    @Test void quotesAndCapitalsAreRejected() {
        assertEquals("quoted", why("still", ORIG, "You are \"still\" nice and dry, good puppy, and I am proud of you."));
        assertEquals("quoted", why("still", ORIG, "You are 'still' nice and dry, good puppy, and I am proud of you."));
        assertEquals("capitals", why("still", ORIG, "You are STILL nice and dry, good puppy, and I am proud of you."));
    }

    @Test void talkOfTriggersAndFoulWordsAreRejected() {
        assertEquals("mentions_trigger", why("still", ORIG, "You are still nice and dry, good puppy, and I am, my word, proud of you."));
        assertEquals("mentions_trigger", why("still", ORIG, "You are still nice and dry, good puppy, and I am proud of you, hypnosis pup."));
        assertEquals("language", why("still", ORIG, "You are still nice and dry, good puppy, and I am darn proud of you."));
        // already in the original: not "introduced"
        String o = "Say a word to me, good puppy, and I will help you out.";
        assertEquals("ok", why("still", o, "Say a word to me, good puppy, and I will still help you out."));
    }

    @Test void emptyAndSeveralLinesAreRejected() {
        assertEquals("empty", why("still", ORIG, "  "));
        assertEquals("empty", why("still", ORIG, null));
        assertEquals("several_lines", why("still", ORIG, "You are still nice and dry.\nGood puppy, and I am proud of you."));
    }

    @Test void cleanTakesOffTheWrappers() {
        assertEquals("You are still nice.", TriggerRewrite.clean("  \"You are still nice.\"  "));
        assertEquals("You are still nice.", TriggerRewrite.clean("Line: You are still nice."));
        assertEquals("You said \"still\" there.", TriggerRewrite.clean("You said \"still\" there."));
        assertNull(TriggerRewrite.clean(null));
    }

    @Test void requestBodyIsSmallAndHasNoPersona() {
        JsonObject b = JsonParser.parseString(TriggerRewrite.requestBody("m", "soon", "You are still nice and dry, good puppy.")).getAsJsonObject();
        assertEquals("m", b.get("model").getAsString());
        assertEquals(120, b.get("max_tokens").getAsInt());
        assertEquals(0.3, b.get("temperature").getAsDouble(), 1e-9);
        JsonArray msgs = b.getAsJsonArray("messages");
        assertEquals(2, msgs.size());
        assertEquals(TriggerRewrite.SYSTEM, msgs.get(0).getAsJsonObject().get("content").getAsString());
        assertEquals("Word: soon\nLine: You are still nice and dry, good puppy.", msgs.get(1).getAsJsonObject().get("content").getAsString());
    }

    @Test void rewriteWantedFollowsTheSameConditions() {
        assertTrue(TriggerSwap.rewriteWanted("still", "Good job.", null, false, false));              // a chat reply
        assertTrue(TriggerSwap.rewriteWanted("still", "Good job.", "diaper_check_dry", false, false)); // an event
        assertFalse(TriggerSwap.rewriteWanted("still", "Stay still.", null, false, false));            // already holds it
        assertFalse(TriggerSwap.rewriteWanted(null, "Good job.", null, false, false));
        assertFalse(TriggerSwap.rewriteWanted("still", "<SKIP>", null, false, false));
        assertFalse(TriggerSwap.rewriteWanted("still", "", "idle_remark", false, false));
        assertFalse(TriggerSwap.rewriteWanted("still", "Good job.", null, true, false));               // a guard replaced it
        assertFalse(TriggerSwap.rewriteWanted("still", "Good job.", "language_redirect", false, false)); // deny list
        assertFalse(TriggerSwap.rewriteWanted("still", "Here is water.", null, false, true));          // care answer
    }

    private static final WordPhrases PH = WordPhrasesTest.bundled();

    private static String phr(String word, String orig, String edited) {
        TriggerRewrite.Verdict v = TriggerRewrite.check(word, orig, edited, NO_FOUL, PH);
        return v.accepted() ? "ok" : v.why();
    }

    @Test void badPhrasingIsRejected() {
        assertEquals("phrasing", phr("get", "It is nice and dry, good puppy.", "It is nice and dry, get good puppy."));
        assertEquals("phrasing", phr("hold", "Then just close your eyes and sleep, little puppy.", "Then just close your eyes and hold sleep, little puppy."));
        assertEquals("phrasing", phr("away", "Everything is nice and dry for you, Dude.", "Everything is nice and dry for you, away, Dude."));
        assertEquals("phrasing", phr("some", "You are still feeling quite dry, little puppy.", "You are still feeling quite some dry, little puppy."));
        // without phrases the same edits are not stopped by this check
        assertEquals("ok", why("get", "It is nice and dry, good puppy.", "It is nice and dry, get good puppy."));
    }

    @Test void goodPhrasingIsAccepted() {
        assertEquals("ok", phr("right", "Then close your eyes and rest, little puppy.", "Then close your eyes and rest right now, little puppy."));
        assertEquals("ok", phr("while", "Then close your eyes and rest, little puppy.", "Then close your eyes and rest for a while, little puppy."));
        assertEquals("ok", phr("get", "Then close your eyes and rest, little puppy.", "Then close your eyes and get some rest, little puppy."));
    }

    @Test void phrasesAreOfferedInTheRequest() {
        String m = TriggerRewrite.userMessage("right", "Rest, little puppy.", PH);
        assertTrue(m.contains("\nUse it as one of: right now, right here"), m);
        assertEquals("Word: just\nLine: Rest, little puppy.", TriggerRewrite.userMessage("just", "Rest, little puppy.", PH));
        assertEquals("Word: banana\nLine: x", TriggerRewrite.userMessage("banana", "x", PH));
        assertEquals("Word: right\nLine: x", TriggerRewrite.userMessage("right", "x"));
    }
}
