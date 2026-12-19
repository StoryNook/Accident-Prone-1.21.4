package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class RuleTalkGuardTest {

    @Test
    public void detectsTheWord() {
        assertTrue(RuleTalkGuard.mentionsRule("You know the rules, little one."));
        assertTrue(RuleTalkGuard.mentionsRule("That breaks a rule."));
        assertFalse(RuleTalkGuard.mentionsRule("You are ruled by nothing. Brule."));
        assertFalse(RuleTalkGuard.mentionsRule(null));
    }

    @Test
    public void cutsTheLeadingStockSentence() {
        assertEquals("Wait until you truly need to go.",
                RuleTalkGuard.strip("You know the rules, little one. Wait until you truly need to go.", true));
    }

    @Test
    public void cutsTheLeadingClauseButKeepsTheRestOfTheSentence() {
        assertEquals("Ask first.", RuleTalkGuard.strip("You know the rules, ask first.", true));
    }

    @Test
    public void cutsTheTrailingStockClause() {
        assertEquals("Wait for me, Sam.", RuleTalkGuard.strip("Wait for me, Sam, you know the rules.", true));
    }

    @Test
    public void cutsRulesAreRules() {
        assertEquals("Hold on a moment.", RuleTalkGuard.strip("Rules are rules. Hold on a moment.", true));
    }

    @Test
    public void inactiveOrPlainRepliesAreUntouched() {
        String r = "You know the rules, little one. Wait.";
        assertEquals(r, RuleTalkGuard.strip(r, false));
        assertEquals("Good job, little one.", RuleTalkGuard.strip("Good job, little one.", true));
        assertEquals(null, RuleTalkGuard.strip(null, true));
    }

    @Test
    public void neverEmptiesAReply() {
        assertEquals("You know the rules.", RuleTalkGuard.strip("You know the rules.", true));
    }

    @Test
    public void aRealRuleCitationIsKept() {
        String r = "You hit me, Sam. That breaks my rule about gentle hands.";
        assertEquals(r, RuleTalkGuard.strip(r, true));
    }

    @Test
    public void numberedRuleListIsCutAtTheFirstItem() {
        assertEquals("Good job.", RuleTalkGuard.stripRuleList("Good job. These are my rules: 1. Be gentle. 2. Ask first."));
        assertEquals("Behave yourself, little one.", RuleTalkGuard.stripRuleList("My rules:\n1. Be gentle.\n2. Ask first."));
    }

    @Test
    public void ordinaryRepliesKeepTheirNumbers() {
        String one = "Rule number 1. Be gentle.";
        assertEquals(one, RuleTalkGuard.stripRuleList(one));
        String noRules = "You have 2 minutes. Then 3. Go.";
        assertEquals(noRules, RuleTalkGuard.stripRuleList(noRules));
        assertEquals(null, RuleTalkGuard.stripRuleList(null));
    }
}
