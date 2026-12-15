package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link HouseRequestParser}: recognising chat that
 * asks the Nanny for furnace work.
 */
public class HouseRequestParserTest {

    private SmeltBook book;

    @BeforeEach
    public void setUp() {
        book = new SmeltBook();
        SmeltBook.Station F = SmeltBook.Station.FURNACE;
        SmeltBook.Station S = SmeltBook.Station.SMOKER;
        SmeltBook.Station B = SmeltBook.Station.BLAST_FURNACE;
        book.add(F, "COBBLESTONE", "STONE");
        book.add(F, "STONE", "SMOOTH_STONE");
        book.add(F, "SAND", "GLASS");
        book.add(F, "RAW_IRON", "IRON_INGOT");
        book.add(F, "IRON_ORE", "IRON_INGOT");
        book.add(F, "BEEF", "COOKED_BEEF");
        book.add(S, "BEEF", "COOKED_BEEF");
        book.add(B, "RAW_IRON", "IRON_INGOT");
        book.add(B, "IRON_ORE", "IRON_INGOT");
    }

    @Test
    public void make_withCommaAmount() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("Nana, I need 1,000 smooth stone", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("SMOOTH_STONE", r.output());
        assertEquals(1000, r.count());
    }

    @Test
    public void make_pluralItemWithFurnaceVerb() {
        // "iron ore" is an input: the verb turns it into its output.
        HouseRequestParser.Request r =
                HouseRequestParser.parse("can you smelt 64 iron ore", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("IRON_INGOT", r.output());
        assertEquals(64, r.count());
    }

    @Test
    public void make_verbWithoutAmount() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("please cook the beef", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("COOKED_BEEF", r.output());
        assertEquals(0, r.count(), "no amount was said");
    }

    @Test
    public void make_stacks() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("I need 2 stacks of glass", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("GLASS", r.output());
        assertEquals(128, r.count());

        HouseRequestParser.Request one =
                HouseRequestParser.parse("make me a stack of stone", book);
        assertEquals(HouseRequestParser.Kind.MAKE, one.kind());
        assertEquals("STONE", one.output());
        assertEquals(64, one.count());
    }

    @Test
    public void make_kSuffix() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("smelt 3k cobblestone", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("STONE", r.output(), "cobblestone is an input: smelt it");
        assertEquals(3000, r.count());
    }

    @Test
    public void make_capsAt10000() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("smelt 50000 sand", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("GLASS", r.output());
        assertEquals(10000, r.count());
    }

    @Test
    public void make_longestPhraseWins() {
        // "smooth stone" must win over "stone".
        HouseRequestParser.Request r =
                HouseRequestParser.parse("i need 64 smooth stones", book);
        assertEquals(HouseRequestParser.Kind.MAKE, r.kind());
        assertEquals("SMOOTH_STONE", r.output());
        assertEquals(64, r.count());
    }

    @Test
    public void notRequests() {
        assertNull(HouseRequestParser.parse("I need a glass of water", book),
                "no amount and no furnace verb");
        assertNull(HouseRequestParser.parse("I am hungry", book));
        assertNull(HouseRequestParser.parse("what a lovely stone house", book),
                "no asking phrase");
        assertNull(HouseRequestParser.parse(null, book));
        assertNull(HouseRequestParser.parse("", book));
        assertNull(HouseRequestParser.parse("   ", book));
        assertNull(HouseRequestParser.parse("I need 64 smooth stone", null),
                "null book");
    }

    @Test
    public void cancel() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("stop the smelting please", book);
        assertEquals(HouseRequestParser.Kind.CANCEL, r.kind());
        assertNull(r.output());
        assertEquals(0, r.count());

        assertEquals(HouseRequestParser.Kind.CANCEL,
                HouseRequestParser.parse("cancel the cooking job", book).kind());
        assertEquals(HouseRequestParser.Kind.CANCEL,
                HouseRequestParser.parse("never mind the furnace", book).kind());
        assertEquals(HouseRequestParser.Kind.CANCEL,
                HouseRequestParser.parse("nevermind the order", book).kind());
    }

    @Test
    public void status() {
        HouseRequestParser.Request r =
                HouseRequestParser.parse("how is the smelting going?", book);
        assertEquals(HouseRequestParser.Kind.STATUS, r.kind());
        assertNull(r.output());
        assertEquals(0, r.count());

        assertEquals(HouseRequestParser.Kind.STATUS,
                HouseRequestParser.parse("done yet with the furnace?", book).kind());
        assertEquals(HouseRequestParser.Kind.STATUS,
                HouseRequestParser.parse("status of the cooking job", book).kind());
    }
}
