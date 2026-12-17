package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link DiaperOrderParser}: recognising chat that
 * asks the Nanny to make a number of diapers.
 */
public class DiaperOrderParserTest {

    @Test
    public void makeWithNumber() {
        DiaperOrderParser.Request r = DiaperOrderParser.parse("Nana, make 10 diapers");
        assertEquals(DiaperOrderParser.Kind.MAKE, r.kind());
        assertEquals(10, r.count());
    }

    @Test
    public void makeWithWords() {
        assertEquals(3, DiaperOrderParser.parse("can you craft me a few diapers").count());
        assertEquals(4, DiaperOrderParser.parse("make some more diapers please").count());
        assertEquals(1, DiaperOrderParser.parse("make a diaper").count());
        assertEquals(12, DiaperOrderParser.parse("make a dozen nappies").count());
    }

    @Test
    public void makeIsCapped() {
        assertEquals(64, DiaperOrderParser.parse("make 500 diapers").count());
    }

    @Test
    public void stop() {
        assertEquals(DiaperOrderParser.Kind.STOP,
                DiaperOrderParser.parse("stop making diapers").kind());
        assertEquals(DiaperOrderParser.Kind.STOP,
                DiaperOrderParser.parse("no more diapers thanks").kind());
    }

    @Test
    public void status() {
        assertEquals(DiaperOrderParser.Kind.STATUS,
                DiaperOrderParser.parse("how many diapers are left to make?").kind());
    }

    @Test
    public void notRequests() {
        assertNull(DiaperOrderParser.parse("please change my diaper"),
                "no make/craft verb");
        assertNull(DiaperOrderParser.parse("I need a diaper"),
                "no make/craft verb");
        assertNull(DiaperOrderParser.parse("make me a sandwich"),
                "no diaper mentioned");
        assertNull(DiaperOrderParser.parse(null));
        assertNull(DiaperOrderParser.parse(""));
        assertNull(DiaperOrderParser.parse("   "));
    }

    @Test
    public void thickIsHeard() {
        DiaperOrderParser.Request r = DiaperOrderParser.parse("Nana, can you make a thick diaper");
        assertEquals(DiaperOrderParser.Kind.MAKE, r.kind());
        assertEquals(1, r.count());
        org.junit.jupiter.api.Assertions.assertTrue(r.thick());
        org.junit.jupiter.api.Assertions.assertTrue(DiaperOrderParser.parse("make 3 thick diapers").thick());
        assertEquals(3, DiaperOrderParser.parse("make 3 thick diapers").count());
        org.junit.jupiter.api.Assertions.assertFalse(DiaperOrderParser.parse("make 3 diapers").thick());
    }
}
