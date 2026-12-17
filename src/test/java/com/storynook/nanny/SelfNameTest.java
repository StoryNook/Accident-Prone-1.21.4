package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

public class SelfNameTest {

    /** A Random whose next double is fixed. */
    private static Random fixed(double value) {
        return new Random() {
            @Override public double nextDouble() { return value; }
        };
    }

    @Test
    public void sometimesUsesHerOwnName() {
        assertEquals("Tell Waterford what you see. Waterford's here.",
                SelfName.vary("Tell Nanny what you see. Nanny's here.", "Waterford", fixed(0.0)));
        assertEquals("Tell Nanny what you see.",
                SelfName.vary("Tell Nanny what you see.", "Waterford", fixed(0.9)));
    }

    @Test
    public void leavesOtherUsesOfTheWordAlone() {
        assertEquals("Your Nanny said no. I am a Nanny, not a toy.",
                SelfName.vary("Your Nanny said no. I am a Nanny, not a toy.", "Waterford", fixed(0.0)));
        assertEquals("Nanny's low on {nanny}'s supplies",
                SelfName.vary("Nanny's low on {nanny}'s supplies", "Waterford", fixed(0.0)));
        assertEquals("Come to Nanny.", SelfName.vary("Come to Nanny.", "Nanny", fixed(0.0)));
        assertEquals("Come to Nanny.", SelfName.vary("Come to Nanny.", "$1{x}", fixed(0.0)));
        assertEquals("Come to Nanny.", SelfName.vary("Come to Nanny.", null, fixed(0.0)));
    }

    @Test
    public void skinNamesMustBePlayerNames() {
        assertTrue(SelfName.isPlayerName("Story_Nook"));
        assertFalse(SelfName.isPlayerName("I don't need diapers!"));
        assertFalse(SelfName.isPlayerName("ab"));
        assertFalse(SelfName.isPlayerName(null));
    }
}
