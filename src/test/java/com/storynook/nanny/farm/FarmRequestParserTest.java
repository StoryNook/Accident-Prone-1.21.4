package com.storynook.nanny.farm;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link FarmRequestParser}: recognising chat that asks
 * the Nanny about the auto farms in her home.
 */
public class FarmRequestParserTest {

    private static final List<String> KNOWN =
            List.of("WHEAT", "WHEAT_SEEDS", "SUGAR_CANE", "PUMPKIN");

    @Test
    public void run() {
        FarmRequestParser.Request r =
                FarmRequestParser.parse("Nana, run the wheat farm", KNOWN);
        assertEquals(FarmRequestParser.Kind.RUN, r.kind());
        assertEquals("WHEAT", r.produce());

        FarmRequestParser.Request cane =
                FarmRequestParser.parse("can you harvest the sugar cane", KNOWN);
        assertEquals(FarmRequestParser.Kind.RUN, cane.kind());
        assertEquals("SUGAR_CANE", cane.produce());

        FarmRequestParser.Request any =
                FarmRequestParser.parse("use the farm", KNOWN);
        assertEquals(FarmRequestParser.Kind.RUN, any.kind());
        assertNull(any.produce(), "no produce was named");

        FarmRequestParser.Request everyday =
                FarmRequestParser.parse("run the cane farm", KNOWN);
        assertEquals(FarmRequestParser.Kind.RUN, everyday.kind());
        assertEquals("SUGAR_CANE", everyday.produce(), "\"cane\" is sugar cane");
    }

    @Test
    public void keep() {
        FarmRequestParser.Request r =
                FarmRequestParser.parse("keep the pumpkin farm going", KNOWN);
        assertEquals(FarmRequestParser.Kind.KEEP, r.kind());
        assertEquals("PUMPKIN", r.produce());

        FarmRequestParser.Request any =
                FarmRequestParser.parse("look after the farms", KNOWN);
        assertEquals(FarmRequestParser.Kind.KEEP, any.kind());
        assertNull(any.produce());
    }

    @Test
    public void stop() {
        FarmRequestParser.Request r =
                FarmRequestParser.parse("stop running the wheat farm", KNOWN);
        assertEquals(FarmRequestParser.Kind.STOP, r.kind());
        assertEquals("WHEAT", r.produce());
    }

    @Test
    public void list() {
        FarmRequestParser.Request r =
                FarmRequestParser.parse("what farms do you know?", KNOWN);
        assertEquals(FarmRequestParser.Kind.LIST, r.kind());
        assertNull(r.produce());

        FarmRequestParser.Request which =
                FarmRequestParser.parse("which farm is that", KNOWN);
        assertEquals(FarmRequestParser.Kind.LIST, which.kind());
        assertNull(which.produce());
    }

    @Test
    public void notRequests() {
        assertNull(FarmRequestParser.parse("I love this farm", KNOWN),
                "no verb she acts on");
        assertNull(FarmRequestParser.parse("run to the shop", KNOWN),
                "no farm and no harvest");
        assertNull(FarmRequestParser.parse(null, KNOWN));
        assertNull(FarmRequestParser.parse("", KNOWN));
        assertNull(FarmRequestParser.parse("   ", KNOWN));
    }

    @Test
    public void harvestOnItsOwnIsEnough() {
        FarmRequestParser.Request r =
                assertDoesNotThrow(() -> FarmRequestParser.parse("harvest moon tonight", KNOWN));
        assertNotNull(r);
        assertEquals(FarmRequestParser.Kind.RUN, r.kind());
        assertNull(r.produce());
    }
}