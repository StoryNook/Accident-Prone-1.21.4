package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class LinePickerTest {
    @Test
    void neverRepeatsWithinTheWindow() {
        LinePicker picker = new LinePicker();
        List<String> lines = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
        Random r = new Random(7);
        List<String> said = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            String s = picker.pick("n:idle", lines, r);
            int from = Math.max(0, said.size() - LinePicker.MEMORY + 1);
            // not among the last MEMORY-1 before it, so no line returns within MEMORY picks
            assertFalse(said.subList(from, said.size()).contains(s), "repeat at " + i);
            said.add(s);
        }
        assertEquals(10, said.stream().distinct().count());
    }

    @Test
    void shortListsStillAlternate() {
        LinePicker picker = new LinePicker();
        Random r = new Random(1);
        String last = null;
        for (int i = 0; i < 100; i++) {
            String s = picker.pick("k", List.of("x", "y"), r);
            assertNotEquals(last, s);
            last = s;
        }
        assertEquals("only", picker.pick("k1", List.of("only"), r));
        assertNull(picker.pick("k2", List.of(), r));
        assertEquals(0, LinePicker.window(1));
        assertEquals(1, LinePicker.window(3));
        assertEquals(4, LinePicker.window(20));
    }

    @Test
    void speakersAndSituationsAreSeparate() {
        LinePicker picker = new LinePicker();
        Random r = new Random(3);
        List<String> two = List.of("x", "y");
        String a = picker.pick("nanny1:idle", two, r);
        // another Nanny is free to say the same line straight away
        boolean same = false;
        for (int i = 0; i < 20 && !same; i++) {
            LinePicker fresh = new LinePicker();
            same = a.equals(fresh.pick("nanny2:idle", two, r));
        }
        assertTrue(same);
        picker.forget("nanny1:");
    }
}
