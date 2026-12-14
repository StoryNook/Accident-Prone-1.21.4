package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.CareRequest.Kind;
import org.junit.jupiter.api.Test;

class CareRequestTest {

    @Test void drink() {
        assertEquals(Kind.DRINK, CareRequest.detect("can I have a drink?"));
        assertEquals(Kind.DRINK, CareRequest.detect("I'm thirsty"));
        assertEquals(Kind.DRINK, CareRequest.detect("Nanny could you get me some water please"));
        assertEquals(Kind.DRINK, CareRequest.detect("may i have my bottle"));
    }

    @Test void food() {
        assertEquals(Kind.FOOD, CareRequest.detect("I'm hungry"));
        assertEquals(Kind.FOOD, CareRequest.detect("can I have a snack"));
    }

    @Test void change() {
        assertEquals(Kind.CHANGE, CareRequest.detect("please change me"));
        assertEquals(Kind.CHANGE, CareRequest.detect("I need a change"));
        assertEquals(Kind.CHANGE, CareRequest.detect("can you change my diaper"));
    }

    @Test void none() {
        assertNull(CareRequest.detect("I'm not thirsty"));
        assertNull(CareRequest.detect("I don't want to eat"));
        assertNull(CareRequest.detect("the water is cold"));
        assertNull(CareRequest.detect("nice weather"));
        assertNull(CareRequest.detect(""));
        assertNull(CareRequest.detect(null));
        assertNull(CareRequest.detect("things change"));
    }

    @Test void fromTag() {
        assertEquals(Kind.DRINK, CareRequest.fromTag("drink"));
        assertEquals(Kind.FOOD, CareRequest.fromTag("FOOD"));
        assertEquals(Kind.CHANGE, CareRequest.fromTag("Change"));
        assertNull(CareRequest.fromTag("potty"));
        assertNull(CareRequest.fromTag(null));
    }

    @Test void grantsWithoutAi() {
        assertTrue(CareRequest.grantsWithoutAi("SWEET", -100));
        assertTrue(CareRequest.grantsWithoutAi("CARING", -100));
        assertTrue(CareRequest.grantsWithoutAi("CUSTOM", -100));
        assertTrue(CareRequest.grantsWithoutAi("whatever", -100));
        assertTrue(CareRequest.grantsWithoutAi(null, -100));
        assertTrue(CareRequest.grantsWithoutAi("STRICT", -10));
        assertFalse(CareRequest.grantsWithoutAi("STRICT", -11));
        assertTrue(CareRequest.grantsWithoutAi("WARDEN", 0));
        assertFalse(CareRequest.grantsWithoutAi("WARDEN", -1));
    }
}
