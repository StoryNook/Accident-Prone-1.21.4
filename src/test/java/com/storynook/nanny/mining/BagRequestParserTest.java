package com.storynook.nanny.mining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link BagRequestParser}: recognising chat that asks
 * the Nanny about what she carries.
 */
public class BagRequestParserTest {

    private static final List<String> CARRIED =
            List.of("RAW_IRON", "COAL", "COBBLESTONE", "DIAMOND");

    @Test
    public void list() {
        assertEquals(BagRequestParser.Kind.LIST,
                BagRequestParser.parse("Nana, what are you carrying?", CARRIED).kind());
        assertEquals(BagRequestParser.Kind.LIST,
                BagRequestParser.parse("show me your bag", CARRIED).kind());
    }

    @Test
    public void giveAll() {
        assertEquals(BagRequestParser.Kind.GIVE_ALL,
                BagRequestParser.parse("give me everything", CARRIED).kind());
        assertEquals(BagRequestParser.Kind.GIVE_ALL,
                BagRequestParser.parse("empty your bag please", CARRIED).kind());
    }

    @Test
    public void give() {
        BagRequestParser.Request iron =
                BagRequestParser.parse("give me the iron", CARRIED);
        assertEquals(BagRequestParser.Kind.GIVE, iron.kind());
        assertEquals("RAW_IRON", iron.item());

        BagRequestParser.Request diamonds =
                BagRequestParser.parse("hand me the diamonds", CARRIED);
        assertEquals(BagRequestParser.Kind.GIVE, diamonds.kind());
        assertEquals("DIAMOND", diamonds.item());

        BagRequestParser.Request cobble =
                BagRequestParser.parse("pass the cobblestone", CARRIED);
        assertEquals(BagRequestParser.Kind.GIVE, cobble.kind());
        assertEquals("COBBLESTONE", cobble.item());
    }

    @Test
    public void notRequests() {
        assertNull(BagRequestParser.parse("give me the gold", CARRIED),
                "she carries no gold");
        assertNull(BagRequestParser.parse("I give up", CARRIED),
                "give verb but nothing she carries");
        assertNull(BagRequestParser.parse("hold on a second", CARRIED),
                "no this/these/it/them");
        assertNull(BagRequestParser.parse(null, CARRIED));
        assertNull(BagRequestParser.parse("", CARRIED));
        assertNull(BagRequestParser.parse("   ", CARRIED));
    }

    @Test
    public void take() {
        assertEquals(BagRequestParser.Kind.TAKE,
                BagRequestParser.parse("can you hold this", CARRIED).kind());
        assertEquals(BagRequestParser.Kind.TAKE,
                BagRequestParser.parse("take these for me", CARRIED).kind());
    }

    @org.junit.jupiter.api.Test
    public void holdingItInIsNotABagRequest() {
        for (String s : new String[] {"hold it", "I'm trying to hold it", "I can't hold it much longer",
                "do I have to hold it?", "can you help me hold it in", "I can't take it any more", "keep it up"}) {
            org.junit.jupiter.api.Assertions.assertNull(BagRequestParser.parse(s, CARRIED), s);
        }
        org.junit.jupiter.api.Assertions.assertEquals(BagRequestParser.Kind.TAKE,
                BagRequestParser.parse("can you hold it for me", CARRIED).kind());
        org.junit.jupiter.api.Assertions.assertEquals(BagRequestParser.Kind.TAKE,
                BagRequestParser.parse("take them for me please", CARRIED).kind());
        org.junit.jupiter.api.Assertions.assertEquals(BagRequestParser.Kind.TAKE,
                BagRequestParser.parse("hold this", CARRIED).kind());
    }

    @org.junit.jupiter.api.Test
    public void askingPolitelyForSomeOfWhatSheHolds() {
        java.util.List<String> holding = java.util.List.of("GLASS_BOTTLE", "TORCH");
        BagRequestParser.Request r = BagRequestParser.parse("Can I have 2 glass bottles?", holding);
        org.junit.jupiter.api.Assertions.assertEquals(BagRequestParser.Kind.GIVE, r.kind());
        org.junit.jupiter.api.Assertions.assertEquals("GLASS_BOTTLE", r.item());
        org.junit.jupiter.api.Assertions.assertEquals(2, r.count());
        org.junit.jupiter.api.Assertions.assertEquals(1, BagRequestParser.parse("i need a torch", holding).count());
        org.junit.jupiter.api.Assertions.assertEquals(0, BagRequestParser.parse("give me the torches", holding).count());
        org.junit.jupiter.api.Assertions.assertNull(BagRequestParser.parse("can I have a hug?", holding));
        org.junit.jupiter.api.Assertions.assertNull(BagRequestParser.parse("I need a change", holding));
    }
}
