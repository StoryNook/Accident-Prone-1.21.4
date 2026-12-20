package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

public class NannyWordListTest {

    private static final List<String> BUNDLED = List.of("now", "just", "still");

    @Test
    void anOldFileWithoutTheKeyGetsTheBundledList() {
        assertEquals(BUNDLED, NannyWordList.resolve(null, BUNDLED));
        assertEquals(BUNDLED, NannyWordList.resolve(List.of(), BUNDLED));
        assertEquals(BUNDLED, NannyWordList.resolve(List.of("  ", "a", "x1", "owo/uwu"), BUNDLED), "nothing usable counts as missing");
    }

    @Test
    void aConfiguredListWinsAndIsCleaned() {
        assertEquals(List.of("soon", "keep"), NannyWordList.resolve(Arrays.asList(" Soon ", null, "keep", "SOON", "owo/uwu", ":3"), BUNDLED));
    }

    @Test
    void neverNullAndEmptyWhenBothAreEmpty() {
        assertTrue(NannyWordList.resolve(null, null).isEmpty());
    }
}
