package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.storynook.nanny.home.HomeScanner;
import org.junit.jupiter.api.Test;

public class HouseWorkTextTest {

    @Test
    public void prettyLowersCaseAndSpaces() {
        assertEquals("smooth stone", HouseWork.pretty("SMOOTH_STONE"));
        assertEquals("coal", HouseWork.pretty("COAL"));
        assertEquals("", HouseWork.pretty(null));
    }

    @Test
    public void cookTimePerStation() {
        assertEquals(10000L, HomeScanner.cookMs("FURNACE"));
        assertEquals(5000L, HomeScanner.cookMs("SMOKER"));
        assertEquals(5000L, HomeScanner.cookMs("BLAST_FURNACE"));
        assertEquals(10000L, HomeScanner.cookMs("SOMETHING_ELSE"));
    }
}
