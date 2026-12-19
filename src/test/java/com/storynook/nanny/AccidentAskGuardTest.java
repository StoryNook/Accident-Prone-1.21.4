package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class AccidentAskGuardTest {
    @Test
    void demandsToBeToldBeforeAnAccidentAreRecognised() {
        assertTrue(AccidentAskGuard.demandsTellingBeforeAccident("You have to tell me before you have an accident, little one."));
        assertTrue(AccidentAskGuard.demandsTellingBeforeAccident("Accidents happen, but you still must ask me first before it happens."));
        assertTrue(AccidentAskGuard.demandsTellingBeforeAccident("Let me know before you wet yourself next time."));
        assertTrue(AccidentAskGuard.demandsTellingBeforeAccident("Warn me before an accident, do you understand?"));
        assertTrue(AccidentAskGuard.demandsTellingBeforeAccident("Before an accident, you tell Nanny."));
    }

    @Test
    void harmlessRepliesAreLeftAlone() {
        assertFalse(AccidentAskGuard.demandsTellingBeforeAccident("Accidents happen, little one. Let's get you changed."));
        assertFalse(AccidentAskGuard.demandsTellingBeforeAccident("Ask me for the potty earlier next time, when you are awake."));
        assertFalse(AccidentAskGuard.demandsTellingBeforeAccident("You were asleep, nobody blames you."));
        assertFalse(AccidentAskGuard.demandsTellingBeforeAccident("Tell me how you feel."));
        assertFalse(AccidentAskGuard.demandsTellingBeforeAccident(null));
    }

    @Test
    void accidentTalkIsRecognised() {
        assertTrue(AccidentAskGuard.isAccidentTalk("I couldn't control that one! I was asleep."));
        assertTrue(AccidentAskGuard.isAccidentTalk("It was an accident"));
        assertTrue(AccidentAskGuard.isAsleepTalk("I was asleep"));
        assertFalse(AccidentAskGuard.isAccidentTalk("Whatcha doing?"));
        assertFalse(AccidentAskGuard.isAccidentTalk("I need to pee again"));
    }

    @Test
    void onlyAccidentContextsAreGuarded() {
        String bad = "Accidents happen, but you still must tell me before you have one, accident or not.";
        assertTrue(AccidentAskGuard.shouldReplace("bedwetting_reaction", "*event: ...", bad));
        assertTrue(AccidentAskGuard.shouldReplace("accident_reaction_encouraging", "*event: ...", bad));
        assertTrue(AccidentAskGuard.shouldReplace(null, "I couldn't control that one! I was asleep.", bad));
        // a toilet event or ordinary talk is not touched
        assertFalse(AccidentAskGuard.shouldReplace("toilet_false_alarm", "*event: ...", bad));
        assertFalse(AccidentAskGuard.shouldReplace(null, "Whatcha doing?", bad));
        assertFalse(AccidentAskGuard.shouldReplace("bedwetting_reaction", "*event: ...", "Poor thing. Let's change you."));
    }

    @Test
    void blamingForNotTellingIsCaughtOnlyForInvoluntaryOnes() {
        assertTrue(AccidentAskGuard.shouldReplace(null, "I was asleep, I couldn't help it", "You should have told me, little one."));
        assertFalse(AccidentAskGuard.shouldReplace(null, "Can I go to the bathroom?", "You should have told me sooner."));
    }

    @Test
    void lineCategoryFollowsTheStance() {
        assertEquals("accident_no_blame", AccidentAskGuard.lineCategory(false));
        assertEquals("accident_no_blame_encouraging", AccidentAskGuard.lineCategory(true));
    }
}
