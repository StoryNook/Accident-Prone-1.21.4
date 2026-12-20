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
}
