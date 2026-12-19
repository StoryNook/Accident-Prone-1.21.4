package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Coverage for {@link DiaperCheckAsk}: asking to be checked, and talk that makes a check come sooner. */
public class DiaperCheckAskTest {

    @Test
    public void recognisesAskingToBeChecked() {
        for (String m : new String[] {"check me", "Nanny, check me please", "can you check my diaper?", "check my diaper",
                "check my pull-up", "check my undies", "diaper check?", "time for a nappy check", "am I wet?", "am i messy",
                "is my diaper full", "Can you check if I'm wet", "check me!"}) {
            assertTrue(DiaperCheckAsk.asksForCheck(m), m);
        }
    }

    @Test
    public void ignoresRefusalsAndOtherChecks() {
        for (String m : new String[] {"don't check me", "do not check my diaper", "never check me", "stop checking my diaper",
                "check me out", "check the chest", "check my inventory", "let me check the map", "I am wet and soggy", "", null}) {
            assertFalse(DiaperCheckAsk.asksForCheck(m), String.valueOf(m));
        }
    }

    @Test
    public void recognisesPottyAndAccidentTalk() {
        for (String m : new String[] {"I need the potty", "i gotta go", "I had an accident", "I wet myself", "need to pee",
                "i pooped", "i think i'm leaking", "the bathroom please"}) {
            assertTrue(DiaperCheckAsk.pottyTalk(m), m);
        }
        for (String m : new String[] {"nice weather", "let's mine some coal", "", null}) {
            assertFalse(DiaperCheckAsk.pottyTalk(m), String.valueOf(m));
        }
    }
}
