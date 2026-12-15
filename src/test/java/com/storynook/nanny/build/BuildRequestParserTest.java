package com.storynook.nanny.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link BuildRequestParser}: recognising chat that asks
 * the Nanny to build a farm from a plan.
 */
public class BuildRequestParserTest {

    private static Map<String, String> phrases() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("sugar cane", "cane_row");
        out.put("cane", "cane_row");
        out.put("bamboo", "bamboo_row");
        return out;
    }

    @Test
    public void build() {
        BuildRequestParser.Request r =
                BuildRequestParser.parse("Nana, build a sugar cane farm here", phrases());
        assertEquals(BuildRequestParser.Kind.BUILD, r.kind());
        assertEquals("cane_row", r.blueprintId(), "\"sugar cane\" wins over \"cane\"");

        BuildRequestParser.Request bamboo =
                BuildRequestParser.parse("make me a bamboo farm", phrases());
        assertEquals(BuildRequestParser.Kind.BUILD, bamboo.kind());
        assertEquals("bamboo_row", bamboo.blueprintId());

        BuildRequestParser.Request any =
                BuildRequestParser.parse("build a farm", phrases());
        assertEquals(BuildRequestParser.Kind.BUILD, any.kind());
        assertNull(any.blueprintId(), "she will ask which one");
    }

    @Test
    public void list() {
        BuildRequestParser.Request r =
                BuildRequestParser.parse("what farms can you build?", phrases());
        assertEquals(BuildRequestParser.Kind.LIST, r.kind());
        assertNull(r.blueprintId());

        BuildRequestParser.Request which =
                BuildRequestParser.parse("which farms could you make?", phrases());
        assertEquals(BuildRequestParser.Kind.LIST, which.kind());
    }

    @Test
    public void stop() {
        assertEquals(BuildRequestParser.Kind.STOP,
                BuildRequestParser.parse("stop building", phrases()).kind());
        assertEquals(BuildRequestParser.Kind.STOP,
                BuildRequestParser.parse("cancel the build", phrases()).kind());
        assertEquals(BuildRequestParser.Kind.STOP,
                BuildRequestParser.parse("forget the build please", phrases()).kind());
    }

    @Test
    public void needs() {
        BuildRequestParser.Request r =
                BuildRequestParser.parse("what do you still need for the farm?", phrases());
        assertEquals(BuildRequestParser.Kind.NEEDS, r.kind());
        assertNull(r.blueprintId());
    }

    @Test
    public void notRequests() {
        assertNull(BuildRequestParser.parse("I need to build a house", phrases()),
                "no farm");
        assertNull(BuildRequestParser.parse("nice farm", phrases()),
                "nothing she acts on");
        assertNull(BuildRequestParser.parse(null, phrases()));
        assertNull(BuildRequestParser.parse("", phrases()));
        assertNull(BuildRequestParser.parse("   ", phrases()));
        // With no phrases to go by it is still a build request; she asks which farm.
        assertNull(BuildRequestParser.parse("build a sugar cane farm here", null).blueprintId());
    }
}