package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class NannyRulesTest {

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    private NannyRules shipped() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_rules.yml"), StandardCharsets.UTF_8));
        return NannyRules.load(y);
    }

    private static NannyRules fromString(String yaml) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        return NannyRules.load(y);
    }

    @Test
    public void idsAreUnique() {
        NannyRules rules = shipped();
        assertFalse(rules.all().isEmpty());
        Set<String> seen = new HashSet<>();
        for (NannyRules.Rule r : rules.all()) {
            assertTrue(seen.add(r.id), "duplicate id " + r.id);
        }
    }

    @Test
    public void caringListIsExactlyTheActiveCaringRules() {
        NannyRules rules = shipped();
        List<String> expected = new ArrayList<>();
        for (NannyRules.Rule r : rules.all()) {
            if (r.active && r.moods.contains("CARING") && r.when == null) expected.add(r.id);
        }
        List<String> actual = new ArrayList<>();
        for (NannyRules.Rule r : rules.forNanny("CARING", true, false)) {
            assertTrue(r.active, "inactive rule returned: " + r.id);
            // shipped when-rules are inactive, so none may appear
            actual.add(r.id);
        }
        assertFalse(expected.isEmpty());
        assertEquals(expected, actual);
    }

    @Test
    public void customAndUnknownMoodsActLikeCaring() {
        NannyRules rules = shipped();
        List<NannyRules.Rule> caring = rules.forNanny("CARING", false, false);
        assertEquals(caring, rules.forNanny("CUSTOM", false, false));
        assertEquals(caring, rules.forNanny("nonsense", false, false));
        assertEquals(caring, rules.forNanny("caring", false, false));
    }

    @Test
    public void whenFlagsGateRules() throws Exception {
        NannyRules rules = fromString(
                "rules:\n"
              + "  - id: potty\n"
              + "    moods: [CARING]\n"
              + "    when: potty_encouragement\n"
              + "    text: \"Use the potty.\"\n"
              + "  - id: diaper\n"
              + "    moods: [CARING]\n"
              + "    when: accident_encouragement\n"
              + "    text: \"Use the diaper.\"\n");
        assertEquals(0, rules.forNanny("CARING", false, false).size());
        List<NannyRules.Rule> p = rules.forNanny("CARING", true, false);
        assertEquals(1, p.size());
        assertEquals("potty", p.get(0).id);
        List<NannyRules.Rule> a = rules.forNanny("CARING", false, true);
        assertEquals(1, a.size());
        assertEquals("diaper", a.get(0).id);
        assertEquals(2, rules.forNanny("CARING", true, true).size());
    }

    @Test
    public void looseRulesAreTolerated() throws Exception {
        NannyRules rules = fromString(
                "rules:\n"
              + "  - id: ok\n"
              + "    moods: [CARING]\n"
              + "    text: \"Fine.\"\n"
              + "  - moods: [CARING]\n"
              + "    text: \"No id.\"\n"
              + "  - id: notext\n"
              + "    moods: [CARING]\n");
        assertEquals(1, rules.all().size());
        assertTrue(rules.all().get(0).active);
        assertEquals(1, rules.forNanny("CARING", false, false).size());
        assertEquals(0, NannyRules.load(new YamlConfiguration()).all().size());
    }

    @Test
    public void sayLineFallsBackToCaringThenText() throws Exception {
        NannyRules rules = fromString(
                "rules:\n"
              + "  - id: a\n"
              + "    moods: [CARING, STRICT]\n"
              + "    text: \"Plain text.\"\n"
              + "    say:\n"
              + "      CARING: \"Caring line.\"\n"
              + "      STRICT: \"Strict line.\"\n"
              + "  - id: b\n"
              + "    moods: [CARING]\n"
              + "    text: \"Only text.\"\n");
        NannyRules.Rule a = rules.all().get(0);
        NannyRules.Rule b = rules.all().get(1);
        assertEquals("Strict line.", NannyRules.sayLine(a, "STRICT"));
        assertEquals("Caring line.", NannyRules.sayLine(a, "WARDEN"));
        assertEquals("Caring line.", NannyRules.sayLine(a, "CUSTOM"));
        assertEquals("Only text.", NannyRules.sayLine(b, "STRICT"));
        assertNotNull(NannyRules.sayLine(b, null));
    }

    @Test
    public void asksAboutRulesDetection() {
        assertTrue(NannyRules.asksAboutRules("what are the rules?"));
        assertTrue(NannyRules.asksAboutRules("What rules?"));
        assertTrue(NannyRules.asksAboutRules("remind me of the rules"));
        assertTrue(NannyRules.asksAboutRules("rules?"));
        assertFalse(NannyRules.asksAboutRules("you rule"));
        assertFalse(NannyRules.asksAboutRules("I love ruler jokes"));
        assertFalse(NannyRules.asksAboutRules("ok"));
        assertFalse(NannyRules.asksAboutRules(null));
    }
}
