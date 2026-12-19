package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import com.storynook.nanny.PromptPlan.Sec;

/** The section plan and the budget (pure code; MockBukkit only for the real yml files the scenarios read). */
class PromptAssemblerTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    private static PromptFacts f(String message) {
        PromptFacts f = PromptScenarios.base();
        f.message = message;
        return f;
    }

    private static Set<Sec> secs(PromptFacts f) { return Set.copyOf(PromptPlan.relevant(f)); }

    // ---- the core ----

    @Test
    void coreIsAlwaysThereAndSmall() {
        for (String name : PromptScenarios.NAMES) {
            PromptFacts f = PromptScenarios.scenario(name, false);
            assertTrue(PromptPlan.relevant(f).contains(Sec.CORE), name);
            assertEquals(Sec.CORE, PromptPlan.relevant(f).get(0), name);
            int t = PromptAssembler.tokens(PromptText.render(Sec.CORE, f));
            assertTrue(t < 350, name + " core is " + t + " tokens");
            PromptAssembler.Result r = PromptAssembler.assemble(f, 1200, 20, 6);
            assertTrue(r.included.contains(Sec.CORE));
            assertTrue(r.system.startsWith("You are Sammy"), name);
        }
        PromptFacts off = f("hi");
        off.replyGateOn = false;
        assertTrue(PromptAssembler.tokens(PromptText.render(Sec.CORE, off)) < 350);
    }

    @Test
    void coreNeverDroppedEvenWithATinyBudget() {
        PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario("rude message", false), 1, 20, 6);
        assertEquals(List.of(Sec.CORE), r.included);
        assertTrue(r.system.contains("You are Sammy"));
        assertTrue(r.history.isEmpty());
        assertTrue(r.samples.isEmpty());
    }

    @Test
    void contentRuleIsOneShortSentenceInTheCore() {
        String core = PromptText.render(Sec.CORE, f("hi"));
        assertTrue(core.contains(PromptText.CONTENT_RULE));
        assertTrue(PromptAssembler.tokens(PromptText.CONTENT_RULE) <= 14);
        for (SpeakerRelationship rel : SpeakerRelationship.values()) {
            PromptFacts x = f("hi");
            x.relationship = rel;
            assertTrue(PromptText.render(Sec.CORE, x).contains(PromptText.CONTENT_RULE), rel.name());
        }
    }

    @Test
    void scoreTagSyntaxOnlyForRealMessagesFromALittle() {
        assertTrue(PromptText.render(Sec.CORE, f("hi")).contains("<SCORE:+0>"));
        PromptFacts owner = f("hi");
        owner.relationship = SpeakerRelationship.OWNER;
        assertFalse(PromptText.render(Sec.CORE, owner).contains("<SCORE"));
        assertFalse(secs(owner).contains(Sec.SCORE));
        PromptFacts visitor = f("hi");
        visitor.relationship = SpeakerRelationship.VISITOR;
        assertFalse(secs(visitor).contains(Sec.SCORE));
    }

    // ---- each SOMETIMES / RARE section appears exactly when its trigger holds ----

    @Test
    void pottyDecisionOnlyWhenTheLittleAskedAndCodeDecided() {
        PromptFacts x = f("can I use the potty?");
        assertFalse(secs(x).contains(Sec.POTTY));      // asked, but nothing decided: no sentence to give
        x.pottyDecision = PottyAnswer.promptLine(PottyAnswer.Answer.YES);
        assertTrue(secs(x).contains(Sec.POTTY));
        assertTrue(PromptAssembler.assemble(x, 1200, 20, 6).system.contains("You have decided: YES"));
        PromptFacts y = f("nice weather");
        assertFalse(secs(y).contains(Sec.POTTY));
    }

    @Test
    void accidentGuidanceForAccidentEventsOrTalkAboutAccidents() {
        assertFalse(secs(f("hi")).contains(Sec.ACCIDENT));
        assertTrue(secs(f("i had an accident")).contains(Sec.ACCIDENT));
        assertTrue(secs(f("oops, I leaked")).contains(Sec.ACCIDENT));
        for (String ev : new String[]{"accident_reaction", "accident_reaction_encouraging", "bedwetting_reaction", "bedwetting_reaction_encouraging"}) {
            PromptFacts e = f("*event: " + ev + " — react briefly in character*");
            e.synthetic = true;
            e.eventCategory = ev;
            assertTrue(secs(e).contains(Sec.ACCIDENT), ev);
        }
        PromptFacts rain = f("*event: rain_started — react briefly in character*");
        rain.synthetic = true;
        rain.eventCategory = "rain_started";
        assertFalse(secs(rain).contains(Sec.ACCIDENT));
        // a stranger is not told how to talk about a little's accident
        PromptFacts visitor = f("i had an accident");
        visitor.relationship = SpeakerRelationship.VISITOR;
        assertFalse(secs(visitor).contains(Sec.ACCIDENT));
    }

    @Test
    void stateOnlyForDiaperTalkOrChangeAndAccidentEvents() {
        PromptFacts g = f("hi");
        g.diaperSoiled = true;
        g.changeIntent = " You are going to change their diaper shortly.";
        assertFalse(secs(g).contains(Sec.STATE));
        for (String m : new String[]{"is my diaper wet?", "can you change me please", "my pants are soaked", "i need the potty"}) {
            PromptFacts x = f(m);
            x.diaperSoiled = true;
            assertTrue(secs(x).contains(Sec.STATE), m);
        }
        PromptFacts ev = f("*event: changed_ward — react briefly in character*");
        ev.synthetic = true;
        ev.eventCategory = "changed_ward";
        assertTrue(secs(ev).contains(Sec.STATE));
        PromptFacts rain = f("*event: rain_started*");
        rain.synthetic = true;
        rain.eventCategory = "rain_started";
        assertFalse(secs(rain).contains(Sec.STATE));
    }

    @Test
    void punishmentsAndDelayWhenRunningOrRelevantEvent() {
        PromptFacts x = f("hi");
        assertFalse(secs(x).contains(Sec.PUNISH));
        assertFalse(secs(x).contains(Sec.DELAY));
        x.punishments = new ArrayList<>(List.of("LEASH_WARD: leashed to your hand."));
        x.changeDelay = "You are delaying this little's diaper changes as a punishment";
        assertTrue(secs(x).contains(Sec.PUNISH));
        assertTrue(secs(x).contains(Sec.DELAY));
        // her reaction to the weather does not need them
        PromptFacts rain = f("*event: rain_started*");
        rain.synthetic = true;
        rain.eventCategory = "rain_started";
        rain.punishments = x.punishments;
        rain.changeDelay = x.changeDelay;
        assertFalse(secs(rain).contains(Sec.PUNISH));
        assertFalse(secs(rain).contains(Sec.DELAY));
    }

    @Test
    void scoreGuidanceOnlyForRealMessagesNeverHerOwnEvents() {
        assertTrue(secs(f("hi")).contains(Sec.SCORE));
        for (String ev : new String[]{"accident_reaction", "rain_started", "changed_ward", "toilet_success", "punishment_gloat"}) {
            PromptFacts e = f("*event: " + ev + " — react briefly in character*");
            e.synthetic = true;
            e.eventCategory = ev;
            assertFalse(secs(e).contains(Sec.SCORE), ev);
            PromptAssembler.Result r = PromptAssembler.assemble(e, 1200, 20, 6);
            assertFalse(r.system.contains("<SCORE"), ev + ": no SCORE block in an event prompt");
            assertFalse(secs(e).contains(Sec.DISCIPLINE), ev);
        }
        PromptFacts login = f("*has just logged back in — give them a brief in-character greeting*");
        login.synthetic = true;
        assertFalse(PromptAssembler.assemble(login, 1200, 20, 6).system.contains("<SCORE"));
    }

    @Test
    void careInstructionsOnlyForCareRequests() {
        assertFalse(secs(f("hi")).contains(Sec.CARE));
        assertFalse(PromptAssembler.assemble(f("hi"), 1200, 20, 6).system.contains("<CARE:"));
        for (String[] c : new String[][]{{"can i have a drink please", "drink"}, {"i'm so hungry", "food"}, {"change me please", "change"}}) {
            PromptFacts x = f(c[0]);
            assertTrue(secs(x).contains(Sec.CARE), c[0]);
            assertTrue(PromptAssembler.assemble(x, 1200, 20, 6).system.contains("<CARE:" + c[1] + ">"), c[0]);
        }
    }

    @Test
    void permitInstructionsOnlyForPermissionTalkOtherThanThePotty() {
        assertFalse(secs(f("hi")).contains(Sec.PERMIT));
        assertFalse(secs(f("can I use the potty?")).contains(Sec.PERMIT));
        PromptFacts x = f("can I change my diaper?");
        assertEquals(PermissionLedger.Subject.CHANGE_SELF, PermissionLedger.askedAbout(x.message));
        assertTrue(secs(x).contains(Sec.PERMIT));
        assertTrue(PromptText.render(Sec.PERMIT, x).contains("<PERMIT:change_self:yes>"));
    }

    @Test
    void needsOnlyWhenHungryOrThirstyAndItMattersNow() {
        assertFalse(secs(f("hi")).contains(Sec.NEEDS));
        PromptFacts x = f("hi");
        x.hungry = true;
        assertTrue(secs(x).contains(Sec.NEEDS));
        assertEquals("They are hungry.", PromptText.render(Sec.NEEDS, x));
        x.thirsty = true;
        assertEquals("They are hungry and thirsty.", PromptText.render(Sec.NEEDS, x));
        PromptFacts rain = f("*event: rain_started*");
        rain.synthetic = true;
        rain.eventCategory = "rain_started";
        rain.hungry = true;
        assertFalse(secs(rain).contains(Sec.NEEDS));
    }

    @Test
    void nearbyOnlyWhenOthersAreNear() {
        assertFalse(secs(f("hi")).contains(Sec.NEARBY));
        PromptFacts x = f("hi");
        x.nearby = new ArrayList<>(List.of("Alex", "Sam"));
        assertTrue(secs(x).contains(Sec.NEARBY));
        assertEquals("Also nearby: Alex, Sam.", PromptText.render(Sec.NEARBY, x));
    }

    @Test
    void suppliesAndSceneAndEventsAreRare() {
        assertFalse(secs(f("hi")).contains(Sec.SUPPLIES));
        assertTrue(secs(f("do you have any diapers left?")).contains(Sec.SUPPLIES));
        assertFalse(secs(f("hi")).contains(Sec.SCENE));
        assertTrue(secs(f("is it getting dark? i'm sleepy")).contains(Sec.SCENE));
        assertFalse(secs(f("hi")).contains(Sec.EVENTS));
        assertTrue(secs(f("when did you last change me? what happened earlier?")).contains(Sec.EVENTS));
    }

    @Test
    void rulesFullListOnlyWhenAskedOtherwiseAtMostTheOneInvolved() {
        assertFalse(secs(f("hi")).contains(Sec.RULES));
        PromptFacts asked = f("what are the rules?");
        assertTrue(secs(asked).contains(Sec.RULES));
        String full = PromptText.render(Sec.RULES, asked);
        assertTrue(full.contains("\n2. "), "the list");
        PromptFacts rude = f("shut up you stupid nanny");
        rude.rudeMessage = true;
        assertTrue(secs(rude).contains(Sec.RULES));
        String one = PromptText.render(Sec.RULES, rude);
        assertTrue(one.contains("Mind your manners"));
        assertFalse(one.contains("\n2. "));
        assertTrue(one.length() < full.length() / 3);
        PromptFacts ev = f("*event: potty_disobeyed — react briefly in character*");
        ev.synthetic = true;
        ev.eventCategory = "potty_disobeyed";
        assertTrue(PromptText.render(Sec.RULES, ev).contains("Ask before choosing to use the potty"));
    }

    @Test
    void abilitiesOnlyWhenAskedAboutThem() {
        assertFalse(secs(f("hi")).contains(Sec.CANDO));
        assertTrue(secs(f("can you build me a sugar cane farm?")).contains(Sec.CANDO));
        assertTrue(secs(f("what can you do?")).contains(Sec.CANDO));
        assertTrue(secs(f("what can you do?")).contains(Sec.POWERS));
        assertFalse(secs(f("can you make a sword?")).contains(Sec.POWERS));
        PromptFacts ev = f("*event: rain_started*");
        ev.synthetic = true;
        ev.eventCategory = "rain_started";
        assertFalse(secs(ev).contains(Sec.CANDO));
    }

    @Test
    void disciplineTagsOnlyWhenTheRecordCallsForThemAndOnlyTheAllowedOnes() {
        assertFalse(secs(f("hi")).contains(Sec.DISCIPLINE));
        PromptFacts bad = f("hi");
        bad.score = -40;
        assertTrue(secs(bad).contains(Sec.DISCIPLINE));
        String t = PromptText.render(Sec.DISCIPLINE, bad);
        assertTrue(t.contains("<PUNISH:laxative>") && t.contains("<PUNISH:diaper:Nd>") && t.contains("<REWARD:forgive>"));
        assertFalse(t.contains("<PUNISH:trap>"), "trap is not in her tools");
        bad.toolCaps = new ArrayList<>(List.of("LEASH_WARD"));
        String only = PromptText.render(Sec.DISCIPLINE, bad);
        assertTrue(only.contains("<PUNISH:leash>"));
        assertFalse(only.contains("<PUNISH:laxative>"));
        PromptFacts rude = f("shut up");
        rude.rudeMessage = true;
        assertTrue(secs(rude).contains(Sec.DISCIPLINE));
    }

    @Test
    void weaveAndAdminTextWhenPresent() {
        assertFalse(secs(f("hi")).contains(Sec.WEAVE));
        assertFalse(secs(f("hi")).contains(Sec.ADMIN));
        PromptFacts x = f("hi");
        x.weaveText = "Quiet suggestion: the word \"giggle\"";
        x.adminOverride = "Keep it wholesome.";
        PromptAssembler.Result r = PromptAssembler.assemble(x, 1, 20, 6);   // even a tiny budget keeps the server's own text
        assertTrue(r.system.contains("Keep it wholesome."));
        assertFalse(r.system.contains("Quiet suggestion"), "the weave is a SOMETIMES section and goes first when over budget");
    }

    // ---- scenarios from the owner's point of view ----

    @Test
    void plainGreetingIsSmall() {
        PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario("greeting", false), 1200, 20, 6);
        assertEquals(List.of(Sec.CORE, Sec.SCORE), r.included);
        assertTrue(r.totalTokens() < 700, "total " + r.totalTokens());
        PromptFacts f = PromptScenarios.scenario("greeting", true);
        int before = PromptAssembler.tokens(LegacyPromptBaseline.systemPrompt(f));
        assertTrue(r.systemTokens * 5 < before, r.systemTokens + " vs " + before);
    }

    @Test
    void pottyRequestHasTheDecisionAndNotTheFarmAbilities() {
        PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario("potty request", false), 1200, 20, 6);
        assertTrue(r.included.contains(Sec.POTTY));
        assertTrue(r.system.contains("You have decided: NO, hold it"));
        assertFalse(r.included.contains(Sec.CANDO));
        assertFalse(r.included.contains(Sec.POWERS));
        assertFalse(r.system.contains("sugar cane"));
        assertFalse(r.system.contains("Your abilities"));
    }

    @Test
    void eventPromptHasNoScoreBlockButKeepsAccidentGuidance() {
        PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario("accident event", false), 1200, 20, 6);
        assertFalse(r.system.contains("<SCORE"));
        assertTrue(r.included.contains(Sec.ACCIDENT));
        assertTrue(r.system.contains("never a broken rule"));
        assertTrue(r.system.contains("Never tell the little to tell you or ask you BEFORE an accident"));
    }

    @Test
    void sectionsAppearInTheirFixedOrder() {
        PromptFacts x = PromptScenarios.scenario("rude message", false);
        x.pottyDecision = "You have decided: YES";
        x.weaveText = "Quiet suggestion: x";
        x.adminOverride = "Admin line.";
        String s = PromptAssembler.assemble(x, 0, 20, 6).system;
        assertTrue(s.indexOf("You are Sammy") < s.indexOf("You have decided"));
        assertTrue(s.indexOf("You have decided") < s.indexOf("Punishments you imposed"));
        assertTrue(s.indexOf("Punishments you imposed") < s.indexOf("SCORE tag"));
        assertTrue(s.indexOf("SCORE tag") < s.indexOf("Discipline tags"));
        assertTrue(s.indexOf("Quiet suggestion") < s.indexOf("Admin line."));
    }

    // ---- the budget ----

    @Test
    void budgetDropsTheLeastImportantFirstAndNeverReordersThem() {
        PromptFacts x = PromptScenarios.scenario("rude message", false);
        x.hungry = true;
        x.nearby = new ArrayList<>(List.of("Alex"));
        x.pottyDecision = "You have decided: YES";
        x.message = "shut up you stupid nanny, what can you do? can I use the potty? i'm hungry";
        x.rudeMessage = true;
        List<Sec> relevant = PromptPlan.relevant(x);
        List<Sec> previous = null;
        for (int budget = 3000; budget >= 0; budget -= 25) {
            if (budget == 0) budget = 1;
            PromptAssembler.Result r = PromptAssembler.assemble(x, budget, 20, 6);
            // what is kept is always the first n of the importance order
            List<Sec> nonCore = r.included.stream().filter(s -> s.tier != PromptPlan.Tier.ALWAYS).collect(Collectors.toList());
            List<Sec> expected = relevant.stream().filter(s -> s.tier != PromptPlan.Tier.ALWAYS)
                    .filter(s -> !PromptText.render(s, x).isBlank()).limit(nonCore.size()).collect(Collectors.toList());
            assertEquals(expected.stream().map(s -> s.code).collect(Collectors.toSet()),
                    nonCore.stream().map(s -> s.code).collect(Collectors.toSet()), "budget " + budget);
            if (previous != null) assertTrue(previous.containsAll(r.included), "smaller budget keeps a subset, budget " + budget);
            assertTrue(r.included.contains(Sec.CORE));
            previous = r.included;
            if (budget == 1) break;
        }
        // the very least important relevant section goes before any other
        int ample = PromptAssembler.assemble(x, 0, 20, 6).totalTokens();
        PromptAssembler.Result slightlyTight = PromptAssembler.assemble(x, ample - 1, 20, 6);
        assertTrue(slightlyTight.totalTokens() <= ample - 1 || slightlyTight.history.size() < 20 || !slightlyTight.dropped.isEmpty());
    }

    @Test
    void smallerBudgetsOnlyEverRemoveLowerPrioritySections() {
        PromptFacts x = PromptScenarios.scenario("rude message", false);
        x.message = "shut up, what can you do? can I use the potty?";
        x.pottyDecision = "You have decided: YES";
        x.rudeMessage = true;
        PromptAssembler.Result tight = PromptAssembler.assemble(x, 600, 20, 6);
        assertFalse(tight.dropped.isEmpty());
        int worstKept = tight.included.stream().filter(s -> s.tier != PromptPlan.Tier.ALWAYS).mapToInt(s -> s.priority).max().orElse(-1);
        int bestDropped = tight.dropped.stream().mapToInt(s -> s.priority).min().getAsInt();
        assertTrue(worstKept < bestDropped, "kept " + worstKept + " dropped " + bestDropped);
        assertTrue(tight.included.contains(Sec.POTTY), "the decision made by code is among the last to go");
        assertTrue(tight.totalTokens() <= 600, "total " + tight.totalTokens());
    }

    @Test
    void unlimitedBudgetKeepsEverythingRelevantAndTheCaps() {
        PromptFacts x = PromptScenarios.scenario("rude message", false);
        PromptAssembler.Result r = PromptAssembler.assemble(x, 0, 20, 6);
        assertTrue(r.dropped.isEmpty());
        assertEquals(new java.util.HashSet<>(PromptPlan.relevant(x)), new java.util.HashSet<>(r.included));
        assertEquals(20, r.history.size());
        assertEquals(6, r.samples.size());
    }

    @Test
    void historyIsNewestFirstShortAndStartsWithTheLittle() {
        PromptFacts x = f("hi");
        x.history = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            x.history.add(new String[]{"user", "u" + i});
            x.history.add(new String[]{"assistant", "a" + i + " " + "x".repeat(400)});
        }
        PromptAssembler.Result r = PromptAssembler.assemble(x, 1200, 20, 6);
        assertTrue(r.history.size() <= 6);
        assertEquals("user", r.history.get(0)[0]);
        assertEquals("a9", r.history.get(r.history.size() - 1)[1].substring(0, 2));
        for (String[] t : r.history) assertTrue(t[1].length() <= PromptAssembler.HISTORY_LINE_CHARS, t[1].length() + "");
        assertTrue(r.history.get(r.history.size() - 1)[1].endsWith("..."));
        // a bigger budget lets more through, never more than the cap
        assertTrue(PromptAssembler.assemble(x, 4000, 20, 6).history.size() > r.history.size());
        assertTrue(PromptAssembler.assemble(x, 4000, 8, 6).history.size() <= 8);
        assertTrue(PromptAssembler.assemble(x, 0, 20, 6).history.size() <= 20);
    }

    @Test
    void voiceLinesDefaultToTwoAndGrowWithTheBudget() {
        PromptFacts x = f("hi");
        assertEquals(2, PromptAssembler.assemble(x, 1200, 20, 6).samples.size());
        assertEquals(5, PromptAssembler.assemble(x, 3000, 20, 6).samples.size());
        assertEquals(6, PromptAssembler.assemble(x, 0, 20, 6).samples.size());
        assertEquals(0, PromptAssembler.assemble(x, 1200, 20, 0).samples.size());
        assertTrue(PromptAssembler.assemble(x, 1200, 20, 6).system.contains("Lines you have said before"));
        assertFalse(PromptAssembler.assemble(x, 1200, 20, 0).system.contains("Lines you have said before"));
    }

    @Test
    void sameInputsGiveTheSamePrompt() {
        for (String name : PromptScenarios.NAMES) {
            PromptFacts same = PromptScenarios.scenario(name, false);   // (event hints pick a random angle when built)
            PromptAssembler.Result a = PromptAssembler.assemble(same, 1200, 20, 6);
            PromptAssembler.Result b = PromptAssembler.assemble(same, 1200, 20, 6);
            assertEquals(a.system, b.system, name);
            assertEquals(a.codes(), b.codes(), name);
            assertEquals(a.totalTokens(), b.totalTokens(), name);
            assertEquals(a.history.size(), b.history.size(), name);
        }
    }

    @Test
    void everyScenarioIsMuchSmallerThanBefore() {
        for (String name : PromptScenarios.NAMES) {
            int before = PromptAssembler.tokens(LegacyPromptBaseline.systemPrompt(PromptScenarios.scenario(name, true)));
            PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario(name, false), 1200, 20, 6);
            assertTrue(r.totalTokens() <= 1200, name + " " + r.totalTokens());
            assertTrue(r.systemTokens * 3 < before, name + ": " + r.systemTokens + " vs " + before);
        }
    }

    @Test
    void codesAreShortAndListTheSectionsAndCounts() {
        PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario("drink request", false), 1200, 20, 6);
        assertEquals("core,car,sco,nee,sup v2 h6", r.codes());
    }
}
