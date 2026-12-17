package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.Test;

public class TriggerWeaveTest {

    private final UUID nanny = UUID.randomUUID();
    private final UUID little = UUID.randomUUID();
    private static final List<String> COW = List.of("cow");

    @Test
    public void restsAfterTheHypnosisThenStaysWantedUntilSaid() {
        TriggerWeave w = new TriggerWeave(new Random(1));
        long t0 = 1_000_000L;
        assertNull(w.due(nanny, little, COW, t0, 1.0), "never straight after the hypnosis");
        assertTrue(w.knows(nanny, little));
        assertNull(w.due(nanny, little, COW, t0 + TriggerWeave.REST_MIN_MS - 1, 1.0));
        long later = t0 + TriggerWeave.REST_MAX_MS;
        assertEquals("cow", w.due(nanny, little, COW, later, 1.0));
        assertEquals("cow", w.due(nanny, little, COW, later + 5, 0.0), "still wanted until she has said it");
        w.used(nanny, little, later);
        assertNull(w.due(nanny, little, COW, later + TriggerWeave.REST_MIN_MS - 1, 1.0));
        assertEquals("cow", w.due(nanny, little, COW, later + TriggerWeave.REST_MAX_MS, 1.0));
    }

    @Test
    public void aReplyOnlySometimesCarriesTheWord() {
        TriggerWeave w = new TriggerWeave(new Random(7));
        w.due(nanny, little, COW, 0, 1.0);
        long now = TriggerWeave.REST_MAX_MS;
        assertNull(w.due(nanny, little, COW, now, 0.0), "no chance, no word");
        int chosen = 0;
        for (int i = 0; i < 2000; i++) {
            if (w.due(nanny, little, COW, now, TriggerWeave.CHANCE) != null) {
                chosen++;
                w.used(nanny, little, now);
            }
            now += TriggerWeave.REST_MAX_MS;
        }
        assertTrue(chosen > 120 && chosen < 290, "about one reply in ten, got " + chosen);
    }

    @Test
    public void nothingToSayMeansNothingDue() {
        TriggerWeave w = new TriggerWeave(new Random(2));
        assertNull(w.due(nanny, little, List.of(), 0, 1.0));
        assertFalse(w.knows(nanny, little));
        assertNull(w.due(nanny, little, List.of(":3/;3"), 0, 1.0));
        assertFalse(w.knows(nanny, little));
        assertNull(w.due(null, little, COW, 0, 1.0));
    }

    @Test
    public void picksAFormSheCanSay() {
        assertEquals("owo", TriggerWeave.sayable("owo/uwu/:3/;3"));
        assertEquals("Lax", TriggerWeave.sayable("Lax"));
        assertNull(TriggerWeave.sayable(":3"));
        assertNull(TriggerWeave.sayable(null));
    }
}
