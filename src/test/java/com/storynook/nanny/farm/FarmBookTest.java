package com.storynook.nanny.farm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.farm.FarmBook.Farm;
import com.storynook.nanny.home.HomeMap.Pos;

/**
 * Plain-Java coverage for {@link FarmBook}: the farm knowledge is pure, so
 * every branch is exercised without a Bukkit server.
 */
public class FarmBookTest {

    /** A lever farm: two produce names, a box with negative coordinates, two chests. */
    private static Farm caneFarm() {
        return new Farm(new Pos(1, 2, 3), true, List.of("SUGAR_CANE", "BAMBOO"),
                -5, 60, -7, 5, 64, 7,
                List.of(new Pos(2, 2, 3), new Pos(3, 2, 3)), 37);
    }

    /** A button farm she has seen nothing come out of yet. */
    private static Farm unknownFarm() {
        return new Farm(new Pos(7, 8, 9), false, null,
                7, 8, 9, 7, 8, 9, null, 0);
    }

    @Test
    public void putReplacesAtTheSameSwitch() {
        FarmBook book = new FarmBook();
        book.put(new Farm(new Pos(1, 2, 3), true, List.of("WHEAT"),
                0, 0, 0, 1, 1, 1, null, 3));
        book.put(new Farm(new Pos(1, 2, 3), false, List.of("CARROT"),
                2, 2, 2, 3, 3, 3, List.of(new Pos(4, 2, 3)), 9));

        assertEquals(1, book.size());
        Farm f = book.get(1, 2, 3);
        assertNotNull(f);
        assertFalse(f.lever);
        assertEquals(List.of("CARROT"), f.produce);
        assertEquals(9, f.lastYield);
        assertEquals(1, f.chests.size());
    }

    @Test
    public void getRemoveAndSize() {
        FarmBook book = new FarmBook();
        assertEquals(0, book.size());
        assertNull(book.get(1, 2, 3));

        book.put(caneFarm());
        book.put(unknownFarm());
        assertEquals(2, book.size());
        assertNotNull(book.get(7, 8, 9));
        assertNull(book.get(1, 2, 4), "one block off is not the same switch");

        assertTrue(book.remove(1, 2, 3));
        assertFalse(book.remove(1, 2, 3), "removing twice reports nothing removed");
        assertEquals(1, book.size());
        assertNull(book.get(1, 2, 3));
    }

    @Test
    public void farmsIsACopy() {
        FarmBook book = new FarmBook();
        book.put(caneFarm());
        List<Farm> copy = book.farms();
        assertEquals(1, copy.size());
        copy.clear();
        assertEquals(1, book.farms().size());
    }

    @Test
    public void nameIsTheFirstProduceInWords() {
        assertEquals("sugar cane", caneFarm().name());
        assertEquals("farm", unknownFarm().name(), "nothing seen coming out yet");
        assertEquals("farm", new Farm(new Pos(0, 0, 0), true, List.of(),
                0, 0, 0, 0, 0, 0, List.of(), 0).name());
    }

    @Test
    public void inBoxEdges() {
        Farm f = caneFarm();
        assertTrue(f.inBox(-5, 60, -7), "the corner");
        assertTrue(f.inBox(5, 64, 7), "the other corner");
        assertTrue(f.inBox(0, 62, 0), "the middle");
        assertFalse(f.inBox(-6, 62, 0), "one short on x");
        assertFalse(f.inBox(0, 59, 0), "one short on y");
        assertFalse(f.inBox(0, 62, 8), "one short on z");
    }

    @Test
    public void byProducePicksTheLargerYieldAndIgnoresCase() {
        FarmBook book = new FarmBook();
        book.put(new Farm(new Pos(1, 0, 0), true, List.of("WHEAT"),
                0, 0, 0, 1, 1, 1, null, 5));
        book.put(new Farm(new Pos(2, 0, 0), true, List.of("wheat", "CARROT"),
                0, 0, 0, 2, 1, 1, null, 12));
        book.put(new Farm(new Pos(3, 0, 0), true, List.of("CARROT"),
                0, 0, 0, 3, 1, 1, null, 2));

        Farm wheat = book.byProduce("WHEAT");
        assertNotNull(wheat);
        assertEquals(new Pos(2, 0, 0), wheat.at, "the one that gave the most");
        Farm carrot = book.byProduce("carrot");
        assertNotNull(carrot);
        assertEquals(new Pos(2, 0, 0), carrot.at, "case-insensitive, larger yield wins");
        assertNull(book.byProduce("POTATO"), "no farm gives potatoes");
        assertNull(book.byProduce(null));
        assertNull(new FarmBook().byProduce("WHEAT"));
    }

    @Test
    public void nearestPicksTheNearerSwitch() {
        FarmBook book = new FarmBook();
        book.put(new Farm(new Pos(10, 0, 0), true, List.of("WHEAT"),
                0, 0, 0, 10, 1, 1, null, 1));
        book.put(new Farm(new Pos(20, 0, 0), true, List.of("CARROT"),
                0, 0, 0, 20, 1, 1, null, 1));
        book.put(new Farm(new Pos(30, 0, 0), true, List.of("POTATO"),
                0, 0, 0, 30, 1, 1, null, 1));

        Farm near = book.nearest(19.0, 0.5, 0.5);
        assertNotNull(near);
        assertEquals(new Pos(20, 0, 0), near.at);
        Farm far = book.nearest(31.0, 0.5, 0.5);
        assertNotNull(far);
        assertEquals(new Pos(30, 0, 0), far.at);

        assertNull(new FarmBook().nearest(0.5, 0.5, 0.5));
    }

    @Test
    public void encodeDecodeRoundTripForALeverFarm() {
        Farm f = caneFarm();
        String line = f.encode();
        assertEquals("1,2,3;L;SUGAR_CANE,BAMBOO;-5,60,-7,5,64,7;2,2,3 3,2,3;37", line);

        Farm back = FarmBook.decode(line);
        assertNotNull(back);
        assertEquals(new Pos(1, 2, 3), back.at);
        assertTrue(back.lever);
        assertEquals(Arrays.asList("SUGAR_CANE", "BAMBOO"), back.produce);
        assertEquals(-5, back.minX);
        assertEquals(60, back.minY);
        assertEquals(-7, back.minZ);
        assertEquals(5, back.maxX);
        assertEquals(64, back.maxY);
        assertEquals(7, back.maxZ);
        assertEquals(Arrays.asList(new Pos(2, 2, 3), new Pos(3, 2, 3)), back.chests);
        assertEquals(37, back.lastYield);
        assertEquals(line, back.encode());
    }

    @Test
    public void encodeDecodeRoundTripForAButtonWithNothingKnown() {
        Farm f = unknownFarm();
        String line = f.encode();
        assertEquals("7,8,9;B;;7,8,9,7,8,9;;0", line);

        Farm back = FarmBook.decode(line);
        assertNotNull(back);
        assertEquals(new Pos(7, 8, 9), back.at);
        assertFalse(back.lever);
        assertTrue(back.produce.isEmpty());
        assertTrue(back.chests.isEmpty());
        assertEquals(0, back.lastYield);
        assertEquals(line, back.encode());
    }

    @Test
    public void decodeRejectsBadInput() {
        assertNull(FarmBook.decode(null));
        assertNull(FarmBook.decode(""));
        assertNull(FarmBook.decode("   "));
        assertNull(FarmBook.decode("1,2,3;L"), "too few fields");
        assertNull(FarmBook.decode("1,2,3;L;WHEAT;1,2,3;;5"), "box too short");
        assertNull(FarmBook.decode("1,2,3;X;WHEAT;1,2,3,1,2,3;;5"));
        assertNull(FarmBook.decode("a,b,c;L;WHEAT;1,2,3,1,2,3;;5"));
        assertNull(FarmBook.decode("1,2,3;L;WHEAT;1,2,3,1,2,3;1,2;;5"), "bad chest");
        assertNull(FarmBook.decode("1,2,3;L;WHEAT;1,2,3,1,2,3;;five"));
    }

    @Test
    public void encodeAllDecodeAllRoundTrip() {
        FarmBook book = new FarmBook();
        book.put(caneFarm());
        book.put(unknownFarm());

        List<String> lines = book.encodeAll();
        assertEquals(2, lines.size());

        FarmBook back = FarmBook.decodeAll(lines);
        assertEquals(2, back.size());
        Farm cane = back.get(1, 2, 3);
        assertNotNull(cane);
        assertTrue(cane.lever);
        assertEquals(2, cane.produce.size());
        assertEquals(2, cane.chests.size());
        assertEquals(37, cane.lastYield);
        Farm unknown = back.get(7, 8, 9);
        assertNotNull(unknown);
        assertFalse(unknown.lever);
        assertTrue(unknown.produce.isEmpty());
        assertEquals(lines, back.encodeAll());
    }

    @Test
    public void decodeAllSkipsBadLinesAndHandlesNull() {
        List<String> lines = new ArrayList<>(Arrays.asList(
                "1,2,3;L;WHEAT;1,2,3,1,2,3;;5",
                "not a line",
                null,
                "9,9,9;B;;9,9,9,9,9,9;;0"));
        FarmBook book = FarmBook.decodeAll(lines);
        assertEquals(2, book.size());
        assertNotNull(book.get(1, 2, 3));
        assertNotNull(book.get(9, 9, 9));

        FarmBook empty = FarmBook.decodeAll(null);
        assertNotNull(empty);
        assertEquals(0, empty.size());
        assertTrue(empty.farms().isEmpty());
        assertTrue(empty.encodeAll().isEmpty());
    }
}