package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link SmeltBook}: which item smelts into which,
 * per station, and the chain route to an output.
 */
public class SmeltBookTest {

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
    public void inputsFor_keepsInsertionOrderAndNoRepeats() {
        assertEquals(List.of("RAW_IRON", "IRON_ORE"), book.inputsFor("IRON_INGOT"));
        assertEquals(List.of("COBBLESTONE"), book.inputsFor("STONE"));
        assertEquals(List.of("STONE"), book.inputsFor("SMOOTH_STONE"));
        assertEquals(List.of("SAND"), book.inputsFor("GLASS"));
        assertEquals(List.of("BEEF"), book.inputsFor("COOKED_BEEF"));
        // Unknown output: empty list, not null.
        assertEquals(List.of(), book.inputsFor("NOT_AN_ITEM"));
        assertEquals(List.of(), book.inputsFor(null));
    }

    @Test
    public void outputOf_returnsFirstRecipeForAnInput() {
        assertEquals("STONE", book.outputOf("COBBLESTONE"));
        assertEquals("SMOOTH_STONE", book.outputOf("STONE"));
        assertEquals("GLASS", book.outputOf("SAND"));
        assertEquals("IRON_INGOT", book.outputOf("RAW_IRON"));
        assertEquals("IRON_INGOT", book.outputOf("IRON_ORE"));
        assertEquals("COOKED_BEEF", book.outputOf("BEEF"));
        assertNull(book.outputOf("NOT_AN_ITEM"));
        assertNull(book.outputOf(null));
    }

    @Test
    public void canSmelt_isPerStation() {
        assertTrue(book.canSmelt(SmeltBook.Station.FURNACE, "COBBLESTONE"));
        assertTrue(book.canSmelt(SmeltBook.Station.FURNACE, "BEEF"));
        assertTrue(book.canSmelt(SmeltBook.Station.SMOKER, "BEEF"));
        assertFalse(book.canSmelt(SmeltBook.Station.SMOKER, "COBBLESTONE"),
                "a smoker only cooks food");
        assertTrue(book.canSmelt(SmeltBook.Station.BLAST_FURNACE, "RAW_IRON"));
        assertTrue(book.canSmelt(SmeltBook.Station.BLAST_FURNACE, "IRON_ORE"));
        assertFalse(book.canSmelt(SmeltBook.Station.BLAST_FURNACE, "BEEF"),
                "a blast furnace only smelts ores");
        assertFalse(book.canSmelt(SmeltBook.Station.FURNACE, "NOT_AN_ITEM"));
        assertFalse(book.canSmelt(null, "COBBLESTONE"));
        assertFalse(book.canSmelt(SmeltBook.Station.FURNACE, null));
    }

    @Test
    public void isOutputAndIsInput_areCaseInsensitiveAndNullSafe() {
        assertTrue(book.isOutput("SMOOTH_STONE"));
        assertTrue(book.isOutput("smooth_stone"));
        assertTrue(book.isOutput("Smooth_Stone"));
        assertFalse(book.isOutput("COBBLESTONE"), "cobblestone is an input, not an output");
        assertFalse(book.isOutput(null));
        assertFalse(book.isOutput("NOT_AN_ITEM"));

        assertTrue(book.isInput("COBBLESTONE"));
        assertTrue(book.isInput("cobblestone"));
        assertTrue(book.isInput("BEEF"));
        assertFalse(book.isInput("GLASS"), "glass is an output, not an input");
        assertFalse(book.isInput(null));
        assertFalse(book.isInput("NOT_AN_ITEM"));
    }

    @Test
    public void outputsAndInputs_areCopies() {
        Set<String> outputs = book.outputs();
        assertEquals(Set.of("STONE", "SMOOTH_STONE", "GLASS", "IRON_INGOT", "COOKED_BEEF"),
                outputs);
        Set<String> inputs = book.inputs();
        assertEquals(Set.of("COBBLESTONE", "STONE", "SAND", "RAW_IRON", "IRON_ORE", "BEEF"),
                inputs);
        // Mutating the copy must not touch the book.
        outputs.clear();
        inputs.clear();
        assertEquals(5, book.outputs().size());
        assertEquals(6, book.inputs().size());
    }

    @Test
    public void add_ignoresNullAndBlankNames() {
        SmeltBook b = new SmeltBook();
        b.add(SmeltBook.Station.FURNACE, null, "STONE");
        b.add(SmeltBook.Station.FURNACE, "COBBLESTONE", null);
        b.add(SmeltBook.Station.FURNACE, "  ", "STONE");
        b.add(SmeltBook.Station.FURNACE, "COBBLESTONE", "   ");
        b.add(null, "COBBLESTONE", "STONE");
        assertEquals(0, b.outputs().size());
        assertEquals(0, b.inputs().size());
        // A good recipe still works afterwards.
        b.add(SmeltBook.Station.FURNACE, "COBBLESTONE", "STONE");
        assertEquals(1, b.outputs().size());
    }

    @Test
    public void chain_walksBackToTheRoot() {
        // COBBLESTONE -> STONE -> SMOOTH_STONE
        List<String> chain = book.chain("SMOOTH_STONE", n -> 0, 3);
        assertEquals(List.of("SMOOTH_STONE", "STONE", "COBBLESTONE"), chain);
    }

    @Test
    public void chain_picksTheInputWithTheLargestStock() {
        Map<String, Integer> stock = Map.of("IRON_ORE", 5, "RAW_IRON", 0);
        List<String> chain = book.chain("IRON_INGOT", stock::get, 3);
        assertEquals(List.of("IRON_INGOT", "IRON_ORE"), chain);

        List<String> chain2 = book.chain("IRON_INGOT", n -> 0, 3);
        assertEquals(List.of("IRON_INGOT", "RAW_IRON"), chain2,
                "all zero: the first input wins");
    }

    @Test
    public void chain_ofAnUnknownItemIsJustItself() {
        assertEquals(List.of("MYSTERY_ITEM"), book.chain("MYSTERY_ITEM", n -> 5, 3));
        assertEquals(List.of("MYSTERY_ITEM"), book.chain("mystery_item", n -> 5, 3));
    }

    @Test
    public void chain_respectsMaxDepth() {
        // maxDepth 1: at most 2 items in the list.
        assertEquals(List.of("SMOOTH_STONE", "STONE"), book.chain("SMOOTH_STONE", n -> 0, 1));
        assertEquals(List.of("SMOOTH_STONE"), book.chain("SMOOTH_STONE", n -> 0, 0));
    }
}
