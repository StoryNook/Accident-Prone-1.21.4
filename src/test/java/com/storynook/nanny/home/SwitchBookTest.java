package com.storynook.nanny.home;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.home.SwitchBook.Entry;
import com.storynook.nanny.home.SwitchBook.Kind;
import com.storynook.nanny.home.HomeMap.Pos;

/**
 * Plain-Java coverage for {@link SwitchBook}: the switch knowledge is pure, so
 * every branch is exercised without a Bukkit server.
 */
public class SwitchBookTest {

    private static Entry leverTrap() {
        return new Entry(new Pos(1, 2, 3), true, Kind.TRAP, true,
                List.of(new Pos(4, 2, 3), new Pos(5, 2, 3)),
                List.of(new Pos(4, 1, 3), new Pos(5, 1, 3), new Pos(6, 1, 3)));
    }

    @Test
    public void classifyPistonsWithHoneyIsATrap() {
        assertEquals(Kind.TRAP, SwitchBook.classify(2, true, 0));
    }

    @Test
    public void classifyPistonsWithoutHoneyIsAMachine() {
        assertEquals(Kind.MACHINE, SwitchBook.classify(2, false, 0));
    }

    @Test
    public void classifyDoorsIsADoor() {
        assertEquals(Kind.DOOR, SwitchBook.classify(0, false, 1));
        // Trapdoors that move next to honey are a trap, with no piston involved.
        assertEquals(Kind.TRAP, SwitchBook.classify(0, true, 4));
    }

    @Test
    public void classifyNothing() {
        assertEquals(Kind.NOTHING, SwitchBook.classify(0, true, 0));
        assertEquals(Kind.NOTHING, SwitchBook.classify(0, false, 0));
    }

    @Test
    public void putReplacesAtTheSamePosition() {
        SwitchBook book = new SwitchBook();
        book.put(new Entry(new Pos(1, 2, 3), true, Kind.DOOR, true,
                List.of(new Pos(2, 2, 3)), null));
        book.put(new Entry(new Pos(1, 2, 3), true, Kind.TRAP, false,
                List.of(new Pos(9, 9, 9)), List.of(new Pos(8, 8, 8))));

        assertEquals(1, book.size());
        Entry e = book.get(1, 2, 3);
        assertNotNull(e);
        assertEquals(Kind.TRAP, e.kind);
        assertFalse(e.closedWhenOn);
        assertEquals(1, e.parts.size());
        assertEquals(new Pos(9, 9, 9), e.parts.get(0));
        // A null list becomes an empty one.
        assertEquals(1, e.cell.size());
    }

    @Test
    public void getRemoveAndSize() {
        SwitchBook book = new SwitchBook();
        assertEquals(0, book.size());
        assertNull(book.get(1, 2, 3));

        book.put(new Entry(new Pos(1, 2, 3), true, Kind.DOOR, true,
                List.of(new Pos(2, 2, 3)), null));
        book.put(new Entry(new Pos(7, 8, 9), false, Kind.MACHINE, true,
                List.of(new Pos(7, 9, 9)), null));
        assertEquals(2, book.size());
        assertNotNull(book.get(7, 8, 9));
        assertNull(book.get(1, 2, 4), "one block off is not the same switch");

        assertTrue(book.remove(1, 2, 3));
        assertFalse(book.remove(1, 2, 3), "removing twice reports nothing removed");
        assertEquals(1, book.size());
        assertNull(book.get(1, 2, 3));
    }

    @Test
    public void entriesIsACopy() {
        SwitchBook book = new SwitchBook();
        book.put(new Entry(new Pos(1, 0, 0), true, Kind.DOOR, true, null, null));
        List<Entry> copy = book.entries();
        assertEquals(1, copy.size());
        copy.clear();
        assertEquals(1, book.entries().size());
    }

    @Test
    public void trapHoldingFindsTheTrapByACellPosition() {
        SwitchBook book = new SwitchBook();
        book.put(new Entry(new Pos(1, 2, 3), true, Kind.DOOR, true,
                List.of(new Pos(4, 1, 3)), null));
        book.put(leverTrap());

        Entry holding = book.trapHolding(5, 1, 3);
        assertNotNull(holding);
        assertEquals(Kind.TRAP, holding.kind);
        assertEquals(new Pos(1, 2, 3), holding.at);
        // A DOOR entry is never a trap, and a position outside the cell is not held.
        assertNull(book.trapHolding(6, 2, 3), "outside the cell");
        assertNull(book.trapHolding(0, 0, 0));
    }

    @Test
    public void nearestTrapPicksTheNearerAndIgnoresOtherKinds() {
        SwitchBook book = new SwitchBook();
        book.put(new Entry(new Pos(10, 0, 0), true, Kind.DOOR, true, null, null));
        book.put(new Entry(new Pos(20, 0, 0), true, Kind.TRAP, true, null,
                List.of(new Pos(21, 0, 0))));
        book.put(new Entry(new Pos(30, 0, 0), true, Kind.TRAP, true, null,
                List.of(new Pos(31, 0, 0))));

        Entry near = book.nearestTrap(19.0, 0.5, 0.5);
        assertNotNull(near);
        assertEquals(new Pos(20, 0, 0), near.at);
        Entry far = book.nearestTrap(31.0, 0.5, 0.5);
        assertNotNull(far);
        assertEquals(new Pos(30, 0, 0), far.at);

        SwitchBook none = new SwitchBook();
        none.put(new Entry(new Pos(1, 0, 0), true, Kind.DOOR, true, null, null));
        assertNull(none.nearestTrap(0.5, 0.5, 0.5));
        assertNull(new SwitchBook().nearestTrap(0.5, 0.5, 0.5));
    }

    @Test
    public void doorSwitchForMatchesAPartAndTheBlockAboveIt() {
        SwitchBook book = new SwitchBook();
        book.put(new Entry(new Pos(1, 2, 3), true, Kind.DOOR, true,
                List.of(new Pos(4, 2, 3)), null));
        book.put(new Entry(new Pos(9, 9, 9), true, Kind.TRAP, true, null,
                List.of(new Pos(4, 2, 3))));

        Entry byPart = book.doorSwitchFor(4, 2, 3);
        assertNotNull(byPart);
        assertEquals(new Pos(1, 2, 3), byPart.at);
        // The top half of a door: the switch is found through the block below.
        Entry above = book.doorSwitchFor(4, 3, 3);
        assertNotNull(above);
        assertEquals(new Pos(1, 2, 3), above.at);
        assertNull(book.doorSwitchFor(5, 2, 3));
        assertNull(new SwitchBook().doorSwitchFor(4, 2, 3));
    }

    @Test
    public void encodeDecodeRoundTripForALeverTrap() {
        Entry e = leverTrap();
        String line = e.encode();
        assertEquals("1,2,3;L;TRAP;1;4,2,3 5,2,3;4,1,3 5,1,3 6,1,3", line);

        Entry back = SwitchBook.decode(line);
        assertNotNull(back);
        assertEquals(new Pos(1, 2, 3), back.at);
        assertTrue(back.lever);
        assertEquals(Kind.TRAP, back.kind);
        assertTrue(back.closedWhenOn);
        assertEquals(Arrays.asList(new Pos(4, 2, 3), new Pos(5, 2, 3)), back.parts);
        assertEquals(Arrays.asList(new Pos(4, 1, 3), new Pos(5, 1, 3), new Pos(6, 1, 3)), back.cell);
        assertEquals(line, back.encode());
    }

    @Test
    public void encodeDecodeRoundTripForAButtonWithEmptyLists() {
        Entry e = new Entry(new Pos(7, 8, 9), false, Kind.MACHINE, true, null, null);
        String line = e.encode();
        assertEquals("7,8,9;B;MACHINE;1;;", line);

        Entry back = SwitchBook.decode(line);
        assertNotNull(back);
        assertEquals(new Pos(7, 8, 9), back.at);
        assertFalse(back.lever);
        assertEquals(Kind.MACHINE, back.kind);
        assertTrue(back.closedWhenOn);
        assertTrue(back.parts.isEmpty());
        assertTrue(back.cell.isEmpty());
        assertEquals(line, back.encode());
    }

    @Test
    public void decodeRejectsBadInput() {
        assertNull(SwitchBook.decode(null));
        assertNull(SwitchBook.decode(""));
        assertNull(SwitchBook.decode("   "));
        assertNull(SwitchBook.decode("1,2,3"));
        assertNull(SwitchBook.decode("1,2,3;L;BOGUS;1;;"));
        assertNull(SwitchBook.decode("1,2,3;X;TRAP;1;;"));
        assertNull(SwitchBook.decode("a,b,c;L;TRAP;1;;"));
        assertNull(SwitchBook.decode("1,2,3;L;TRAP;2;;"));
        assertNull(SwitchBook.decode("1,2,3;L;TRAP;1;1,2;;"));
    }

    @Test
    public void encodeAllDecodeAllRoundTrip() {
        SwitchBook book = new SwitchBook();
        book.put(leverTrap());
        book.put(new Entry(new Pos(7, 8, 9), false, Kind.NOTHING, false, null, null));

        List<String> lines = book.encodeAll();
        assertEquals(2, lines.size());

        SwitchBook back = SwitchBook.decodeAll(lines);
        assertEquals(2, back.size());
        Entry trap = back.get(1, 2, 3);
        assertNotNull(trap);
        assertEquals(Kind.TRAP, trap.kind);
        assertEquals(3, trap.cell.size());
        Entry nothing = back.get(7, 8, 9);
        assertNotNull(nothing);
        assertEquals(Kind.NOTHING, nothing.kind);
        assertFalse(nothing.closedWhenOn);
        assertEquals(lines, back.encodeAll());
    }

    @Test
    public void decodeAllSkipsBadLinesAndHandlesNull() {
        List<String> lines = new ArrayList<>(Arrays.asList(
                "1,2,3;L;TRAP;1;4,2,3;4,1,3",
                "not a line",
                null,
                "9,9,9;B;MACHINE;1;;"));
        SwitchBook book = SwitchBook.decodeAll(lines);
        assertEquals(2, book.size());
        assertNotNull(book.get(1, 2, 3));
        assertNotNull(book.get(9, 9, 9));

        SwitchBook empty = SwitchBook.decodeAll(null);
        assertNotNull(empty);
        assertEquals(0, empty.size());
        assertTrue(empty.entries().isEmpty());
        assertTrue(empty.encodeAll().isEmpty());
    }
}