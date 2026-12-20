package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Always runs, offline: both gauntlets build through the real code with canned replies (see {@link GauntletRelayTest} for the real thing). */
class GauntletScriptTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    private static List<JsonObject> play(boolean sweet, GauntletSession.Replier r) throws Exception {
        return new GauntletSession(sweet, sweet ? GauntletScript.sweet() : GauntletScript.warden()).run(r, null);
    }

    private static final GauntletSession.Replier CANNED = (n, rec) -> {
        String cat = rec.get("category").getAsString();
        boolean chat = cat.equals("chat");
        return (chat ? "<SCORE:+0> " : "") + "Reply number " + n + " in the story, Dude.";
    };

    @Test
    void sizesAndShape() throws Exception {
        List<JsonObject> w = play(false, CANNED);
        List<JsonObject> s = play(true, CANNED);
        assertTrue(w.size() >= 40 && w.size() <= 50, "warden steps: " + w.size());
        assertTrue(s.size() >= 18 && s.size() <= 25, "sweet steps: " + s.size());
        Set<String> ids = new HashSet<>();
        for (JsonObject rec : w) assertTrue(ids.add(rec.get("id").getAsString()), "unique id");
    }

    @Test
    void historyGrowsThenStopsAtTheEngineCap() throws Exception {
        List<JsonObject> w = play(false, CANNED);
        assertEquals(0, w.get(0).get("history_kept").getAsInt(), "the session starts with no history");
        int max = 0;
        for (JsonObject rec : w) {
            max = Math.max(max, rec.get("history_kept").getAsInt());
            // what is sent is the assembler's window: never more than the engine's cap, and the request's last message is the new turn
            assertTrue(rec.get("history_sent").getAsInt() <= AiChatHistory.maxEntries(GauntletSession.CONTEXT_CHAT_COUNT));
            if (!rec.get("silent").getAsBoolean()) {
                JsonArray msgs = rec.getAsJsonObject("request").getAsJsonArray("messages");
                assertEquals("system", msgs.get(0).getAsJsonObject().get("role").getAsString());
                assertEquals("user", msgs.get(msgs.size() - 1).getAsJsonObject().get("role").getAsString());
            }
        }
        assertEquals(AiChatHistory.maxEntries(10), max, "20 entries are kept at most");
    }

    @Test
    void aRepeatedCheckResultIsSilent() throws Exception {
        List<JsonObject> w = play(false, CANNED);
        JsonObject second = w.stream().filter(r -> r.get("id").getAsString().equals("w18_check_messy_again")).findFirst().orElseThrow();
        assertTrue(second.get("silent").getAsBoolean());
        assertFalse(second.has("request"));
        JsonObject first = w.stream().filter(r -> r.get("id").getAsString().equals("w17_check_messy")).findFirst().orElseThrow();
        assertFalse(first.get("silent").getAsBoolean());
    }

    @Test
    void emptyAndSkipRepliesRecordNothing() throws Exception {
        int[] calls = {0};
        List<JsonObject> w = play(false, (n, rec) -> { calls[0]++; return n % 2 == 0 ? "" : "<SCORE:+0> <SKIP>"; });
        for (JsonObject rec : w) if (rec.has("result")) assertFalse(rec.getAsJsonObject("result").get("recorded").getAsBoolean());
        assertEquals(0, w.get(w.size() - 1).get("history_kept").getAsInt());
    }

    @Test
    void tagsAreStrippedBeforeTheHistory() throws Exception {
        List<JsonObject> w = play(false, (n, rec) -> "<SCORE:-2> Mind your manners, Dude. <PUNISH:laxative>");
        JsonObject res = w.get(1).getAsJsonObject("result");
        assertEquals("Mind your manners, Dude.", res.get("said").getAsString());
    }

    @Test
    void triggerWordsComeFromTheBundledNannyWords() throws Exception {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                GauntletScriptTest.class.getResourceAsStream("/HyponosisWords.yml"), StandardCharsets.UTF_8));
        List<String> words = y.getStringList("nanny_words");
        Set<String> used = new HashSet<>();
        for (GauntletScript.Step st : GauntletScript.warden()) if (st.weave != null) {
            assertTrue(words.contains(st.weave), st.weave);
            used.add(st.weave);
        }
        assertEquals(4, used.size(), "four different due words");
        for (JsonObject rec : play(false, CANNED)) {
            if (rec.getAsJsonObject("expect").has("weave")) {
                String sys = rec.getAsJsonObject("request").getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString();
                assertTrue(sys.contains("Use the word \"" + rec.getAsJsonObject("expect").get("weave").getAsString() + "\" once"));
            }
        }
    }

    @Test
    void gauntletWordsReplaceTheDueWordsInOrder() {
        assertEquals(java.util.Arrays.asList("still", "soon", "right", "well"), dueWords(GauntletScript.warden(null)));
        assertEquals(java.util.Arrays.asList("still", "soon", "right", "well"), dueWords(GauntletScript.warden("  ")));
        List<GauntletScript.Step> w = GauntletScript.warden("now, just,deep");
        assertEquals(java.util.Arrays.asList("now", "just", "deep", "well"), dueWords(w));
        for (GauntletScript.Step st : w) if (st.id.equals("w08_check_dry")) {
            assertTrue(st.note.contains("(just)"), st.note);
        }
        List<JsonObject> recs;
        try { recs = new GauntletSession(false, w).run(CANNED, null); } catch (Exception e) { throw new RuntimeException(e); }
        for (JsonObject rec : recs) {
            if (!rec.getAsJsonObject("expect").has("weave")) continue;
            String word = rec.getAsJsonObject("expect").get("weave").getAsString();
            String sys = rec.getAsJsonObject("request").getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString();
            assertTrue(sys.contains("Use the word \"" + word + "\" once"), word);
        }
        assertThrows(IllegalArgumentException.class, () -> GauntletScript.warden("a,b,c,d,e"));
    }

    private static List<String> dueWords(List<GauntletScript.Step> steps) {
        List<String> out = new java.util.ArrayList<>();
        for (GauntletScript.Step st : steps) if (st.weave != null) out.add(st.weave);
        return out;
    }

    // ---- the second, tiny "rewrite" call for a due trigger word ----

    private static GauntletSession.Replier withRewrite(java.util.function.BiFunction<Integer, JsonObject, GauntletSession.RewriteAnswer> rw,
                                                       java.util.List<JsonObject> asked) {
        return new GauntletSession.Replier() {
            @Override public String reply(int n, JsonObject rec) { return "You are being very good about this, Dude."; }
            @Override public GauntletSession.RewriteAnswer rewrite(int n, JsonObject request) {
                asked.add(request);
                return rw.apply(n, request);
            }
        };
    }

    private static String insertAfterBeing(JsonObject rq) {
        // an approved phrasing of the word (the shortest), so the phrasing check passes too
        String word = rq.get("word").getAsString();
        String phrase = word;
        for (String p : GauntletSession.phrases().phrasesFor(word)) if (p.length() > word.length() && (phrase.equals(word) || p.length() < phrase.length())) phrase = p;
        return rq.get("line").getAsString().replace("being ", "being " + phrase + " ");
    }

    @Test
    void anAcceptedRewriteIsWhatIsSaidAndRecorded() throws Exception {
        List<JsonObject> asked = new java.util.ArrayList<>();
        List<JsonObject> w = play(false, withRewrite((n, rq) ->
                new GauntletSession.RewriteAnswer(insertAfterBeing(rq), 0.4, null), asked));
        assertFalse(asked.isEmpty(), "the rewrite is asked on due turns without the word");
        int accepted = 0;
        for (JsonObject rec : w) {
            if (!rec.has("result") || !rec.getAsJsonObject("result").has("rewrite")) continue;
            JsonObject res = rec.getAsJsonObject("result");
            JsonObject rw = res.getAsJsonObject("rewrite");
            String word = rw.get("word").getAsString();
            assertEquals(rec.getAsJsonObject("expect").get("weave").getAsString(), word);
            if (rw.get("accepted").getAsBoolean()) {
                accepted++;
                assertEquals("accepted", rw.get("outcome").getAsString());
                assertTrue(TriggerWeave.said(res.get("said").getAsString(), word), res.get("said").getAsString());
                assertTrue(res.getAsJsonArray("guards").toString().contains("trigger_rewritten"));
            }
        }
        assertTrue(accepted > 0, "at least one rewrite accepted");
        JsonObject first = asked.get(0);
        JsonArray msgs = first.getAsJsonObject("request").getAsJsonArray("messages");
        assertEquals(2, msgs.size(), "no persona and no history in the rewrite call");
        assertEquals(TriggerRewrite.SYSTEM, msgs.get(0).getAsJsonObject().get("content").getAsString());
    }

    @Test
    void aRejectedOrSlowRewriteSpeaksTheOriginal() throws Exception {
        for (int mode = 0; mode < 3; mode++) {
            final int m = mode;
            List<JsonObject> asked = new java.util.ArrayList<>();
            List<JsonObject> w = play(false, withRewrite((n, rq) -> m == 0
                    ? new GauntletSession.RewriteAnswer(rq.get("word").getAsString() + " you are being good.", 0.4, null)   // the word first
                    : m == 1 ? new GauntletSession.RewriteAnswer(insertAfterBeing(rq), 6.0, null)                              // too slow
                    : new GauntletSession.RewriteAnswer(null, 0.1, "HTTP 500"), asked));                                     // failed
            assertFalse(asked.isEmpty());
            for (JsonObject rec : w) {
                if (!rec.has("result") || !rec.getAsJsonObject("result").has("rewrite")) continue;
                JsonObject res = rec.getAsJsonObject("result");
                JsonObject rw = res.getAsJsonObject("rewrite");
                assertFalse(rw.get("accepted").getAsBoolean());
                assertEquals(rw.get("original").getAsString().replace("{little}", "Dude"), res.get("said").getAsString());
                String o = rw.get("outcome").getAsString();
                assertTrue(m == 0 ? o.equals("rejected:first_word") : m == 1 ? o.equals("timeout") : o.startsWith("error:"), o);
            }
        }
    }

    @Test
    void noRewriteWhenTheReplyAlreadyHoldsTheWord() throws Exception {
        List<JsonObject> asked = new java.util.ArrayList<>();
        GauntletSession.Replier r = new GauntletSession.Replier() {
            @Override public String reply(int n, JsonObject rec) {
                String word = rec.getAsJsonObject("expect").has("weave") ? rec.getAsJsonObject("expect").get("weave").getAsString() : "";
                return word.isEmpty() ? "Good, Dude." : "You are " + word + " doing well, Dude.";
            }
            @Override public GauntletSession.RewriteAnswer rewrite(int n, JsonObject request) { asked.add(request); return null; }
        };
        play(false, r);
        assertTrue(asked.isEmpty());
    }

    // ---- the judge call after the code checks ----

    private static GauntletSession.Replier withJudge(java.util.function.BiFunction<Integer, JsonObject, GauntletSession.RewriteAnswer> jd,
                                                     java.util.List<JsonObject> judged) {
        return new GauntletSession.Replier() {
            @Override public String reply(int n, JsonObject rec) { return "You are being very good about this, Dude."; }
            @Override public GauntletSession.RewriteAnswer rewrite(int n, JsonObject rq) {
                return new GauntletSession.RewriteAnswer(insertAfterBeing(rq), 0.4, null);
            }
            @Override public GauntletSession.RewriteAnswer judge(int n, JsonObject rq) {
                judged.add(rq);
                return jd.apply(n, rq);
            }
        };
    }

    @Test
    void anEditTheJudgeRefusesIsNotSpokenAndTheOriginalIs() throws Exception {
        for (int mode = 0; mode < 3; mode++) {
            final int m = mode;
            List<JsonObject> judged = new java.util.ArrayList<>();
            List<JsonObject> w = play(false, withJudge((n, rq) -> m == 0 ? new GauntletSession.RewriteAnswer("NO", 0.2, null)
                    : m == 1 ? new GauntletSession.RewriteAnswer(null, 0.1, "HTTP 500")
                    : new GauntletSession.RewriteAnswer("YES", 5.0, null), judged));
            assertFalse(judged.isEmpty());
            JsonArray msgs = judged.get(0).getAsJsonObject("request").getAsJsonArray("messages");
            assertEquals(RewriteJudge.SYSTEM, msgs.get(0).getAsJsonObject().get("content").getAsString());
            int seen = 0;
            for (JsonObject rec : w) {
                if (!rec.has("result") || !rec.getAsJsonObject("result").has("rewrite")) continue;
                JsonObject res = rec.getAsJsonObject("result");
                JsonObject rw = res.getAsJsonObject("rewrite");
                if (!rw.has("judge")) continue;
                seen++;
                assertFalse(rw.get("accepted").getAsBoolean());
                assertEquals(rw.get("original").getAsString().replace("{little}", "Dude"), res.get("said").getAsString());
                assertEquals(m == 0 ? "no" : m == 1 ? "error" : "timeout", rw.get("judge").getAsString());
                assertEquals(m == 0 ? "rejected:judge" : m == 1 ? "rejected:judge_error" : "rejected:judge_timeout", rw.get("outcome").getAsString());
            }
            assertTrue(seen > 0);
        }
    }

    @Test
    void aYesFromTheJudgeLetsTheEditBeSpoken() throws Exception {
        List<JsonObject> judged = new java.util.ArrayList<>();
        List<JsonObject> w = play(false, withJudge((n, rq) -> new GauntletSession.RewriteAnswer("Yes.", 0.2, null), judged));
        int spoken = 0;
        for (JsonObject rec : w) {
            if (!rec.has("result") || !rec.getAsJsonObject("result").has("rewrite")) continue;
            JsonObject rw = rec.getAsJsonObject("result").getAsJsonObject("rewrite");
            if (rw.has("judge") && rw.get("accepted").getAsBoolean()) { spoken++; assertEquals("yes", rw.get("judge").getAsString()); }
        }
        assertTrue(spoken > 0);
    }

    @Test
    void withTheJudgeOffTheEditIsSpokenAsBefore() throws Exception {
        boolean before = GauntletSession.judgeOn;
        GauntletSession.judgeOn = false;
        try {
            List<JsonObject> judged = new java.util.ArrayList<>();
            List<JsonObject> w = play(false, withJudge((n, rq) -> new GauntletSession.RewriteAnswer("NO", 0.2, null), judged));
            assertTrue(judged.isEmpty(), "no judge call");
            int accepted = 0;
            for (JsonObject rec : w) {
                if (!rec.has("result") || !rec.getAsJsonObject("result").has("rewrite")) continue;
                JsonObject rw = rec.getAsJsonObject("result").getAsJsonObject("rewrite");
                assertFalse(rw.has("judge"));
                if (rw.get("accepted").getAsBoolean()) accepted++;
            }
            assertTrue(accepted > 0);
        } finally {
            GauntletSession.judgeOn = before;
        }
    }
}
