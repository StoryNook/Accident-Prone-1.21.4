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

    @Test
    public void waitsBeforeTheFirstUseThenAsksUntilSheSaysIt() {
        TriggerWeave w = new TriggerWeave(new Random(1));
        long t0 = 1_000_000L;
        assertNull(w.due(nanny, little, List.of("cow"), t0), "never straight after the hypnosis");
        assertTrue(w.knows(nanny, little));
        assertNull(w.due(nanny, little, List.of("cow"), t0 + TriggerWeave.FIRST_MIN_MS - 1));
        long later = t0 + TriggerWeave.FIRST_MAX_MS;
        assertEquals("cow", w.due(nanny, little, List.of("cow"), later));
        assertEquals("cow", w.due(nanny, little, List.of("cow"), later + 5), "still due until she has said it");
        w.used(nanny, little, later);
        assertNull(w.due(nanny, little, List.of("cow"), later + TriggerWeave.NEXT_MIN_MS - 1));
        assertEquals("cow", w.due(nanny, little, List.of("cow"), later + TriggerWeave.NEXT_MAX_MS));
    }

    @Test
    public void nothingToSayMeansNothingDue() {
        TriggerWeave w = new TriggerWeave(new Random(2));
        assertNull(w.due(nanny, little, List.of(), 0));
        assertFalse(w.knows(nanny, little));
        assertNull(w.due(nanny, little, List.of(":3/;3"), 0));
        assertFalse(w.knows(nanny, little));
        assertNull(w.due(null, little, List.of("cow"), 0));
    }

    @Test
    public void picksAFormSheCanSay() {
        assertEquals("owo", TriggerWeave.sayable("owo/uwu/:3/;3"));
        assertEquals("Lax", TriggerWeave.sayable("Lax"));
        assertNull(TriggerWeave.sayable(":3"));
        assertNull(TriggerWeave.sayable(null));
    }
}
