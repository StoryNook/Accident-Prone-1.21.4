package com.storynook.nanny.home;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link HomeScanCursor}: the walk order and the
 * column skipping are pure, so no Bukkit server is needed.
 */
public class HomeScanCursorTest {

    @Test
    public void radiusOneDownZeroUpOneCoversEighteenBlocks() {
        HomeScanCursor cursor = new HomeScanCursor(5, 60, 7, 1, 0, 1);
        assertEquals(18L, cursor.total());

        Set<String> seen = new HashSet<>();
        int count = 0;
        while (cursor.hasNext()) {
            seen.add(cursor.x() + "," + cursor.y() + "," + cursor.z());
            cursor.advance();
            count++;
        }
        assertEquals(18, count);
        assertEquals(18, seen.size(), "every visited block must be distinct");
        assertFalse(cursor.hasNext());
    }

    @Test
    public void firstBlockIsLowestCornerAndYChangesFastest() {
        HomeScanCursor cursor = new HomeScanCursor(5, 60, 7, 1, 0, 1);
        assertEquals(4, cursor.x());
        assertEquals(60, cursor.y());
        assertEquals(6, cursor.z());

        cursor.advance();
        assertEquals(4, cursor.x());
        assertEquals(61, cursor.y(), "y changes fastest");
        assertEquals(6, cursor.z());

        cursor.advance();
        assertEquals(4, cursor.x());
        assertEquals(60, cursor.y(), "y wraps back to the bottom");
        assertEquals(7, cursor.z(), "then z moves on");
    }

    @Test
    public void skipColumnJumpsToTheNextColumnsLowestY() {
        HomeScanCursor cursor = new HomeScanCursor(5, 60, 7, 1, 0, 1);
        cursor.advance(); // (4, 61, 6)
        cursor.skipColumn();
        assertEquals(4, cursor.x());
        assertEquals(60, cursor.y(), "skipColumn lands on the lowest y");
        assertEquals(7, cursor.z(), "and on the next column");
    }

    @Test
    public void radiusZeroDownZeroUpZeroIsExactlyOneBlock() {
        HomeScanCursor cursor = new HomeScanCursor(5, 60, 7, 0, 0, 0);
        assertEquals(1L, cursor.total());
        assertTrue(cursor.hasNext());
        assertEquals(5, cursor.x());
        assertEquals(60, cursor.y());
        assertEquals(7, cursor.z());
        cursor.advance();
        assertFalse(cursor.hasNext());
    }

    @Test
    public void hasNextIsFalseAtTheEnd() {
        HomeScanCursor cursor = new HomeScanCursor(0, 0, 0, 0, 0, 0);
        cursor.advance();
        assertFalse(cursor.hasNext());
        // Advancing past the end stays finished.
        cursor.advance();
        assertFalse(cursor.hasNext());
    }

    @Test
    public void resetStartsOver() {
        HomeScanCursor cursor = new HomeScanCursor(5, 60, 7, 1, 0, 1);
        int visited = 0;
        while (cursor.hasNext()) {
            cursor.advance();
            visited++;
        }
        assertEquals(18, visited);
        assertFalse(cursor.hasNext());

        cursor.reset();
        assertTrue(cursor.hasNext());
        assertEquals(4, cursor.x());
        assertEquals(60, cursor.y());
        assertEquals(6, cursor.z());
        assertEquals(18L, cursor.total());
    }
}