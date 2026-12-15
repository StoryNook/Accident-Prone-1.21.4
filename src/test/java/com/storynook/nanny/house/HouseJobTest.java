package com.storynook.nanny.house;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link HouseJob}: the delivered counter, the
 * remaining count, and the encode/decode round trip.
 */
public class HouseJobTest {

    @Test
    public void constructor_clampsWantedAndStartsAtZero() {
        HouseJob job = new HouseJob("smooth_stone", 64, null, 1000L);
        assertEquals("SMOOTH_STONE", job.getOutput(), "output is upper-cased");
        assertEquals(64, job.getWanted());
        assertEquals(0, job.getDelivered());
        assertEquals(64, job.remaining());
        assertFalse(job.isDone());
        assertEquals(1000L, job.getCreatedMs());
        assertNull(job.getRequester());

        HouseJob clamped = new HouseJob("STONE", 0, null, 0L);
        assertEquals(1, clamped.getWanted(), "wanted is at least 1");
        assertEquals(1, clamped.remaining());
    }

    @Test
    public void deliveries_countUpAndNeverGoNegative() {
        HouseJob job = new HouseJob("STONE", 3, null, 0L);
        assertEquals(3, job.remaining());
        assertFalse(job.isDone());

        job.addDelivered(1);
        assertEquals(2, job.remaining());
        job.addDelivered(2);
        assertEquals(3, job.getDelivered());
        assertEquals(0, job.remaining());
        assertTrue(job.isDone());

        // Over-delivery must not make remaining negative.
        job.addDelivered(5);
        assertEquals(0, job.remaining());
        assertTrue(job.isDone());
        assertEquals(8, job.getDelivered(), "the delivered count keeps ticking up");

        // n <= 0 is ignored.
        job.addDelivered(0);
        job.addDelivered(-3);
        assertEquals(0, job.remaining());
        assertEquals(8, job.getDelivered());
    }

    @Test
    public void encodeDecode_roundTripWithoutRequester() {
        HouseJob job = new HouseJob("SMOOTH_STONE", 64, null, 123456789L);
        job.addDelivered(10);
        String line = job.encode();
        assertEquals("SMOOTH_STONE;64;10;;123456789", line);

        HouseJob back = HouseJob.decode(line);
        assertEquals("SMOOTH_STONE", back.getOutput());
        assertEquals(64, back.getWanted());
        assertEquals(10, back.getDelivered(), "a decoded job keeps its delivered count");
        assertEquals(54, back.remaining());
        assertFalse(back.isDone());
        assertNull(back.getRequester());
        assertEquals(123456789L, back.getCreatedMs());
    }

    @Test
    public void encodeDecode_roundTripWithRequester() {
        UUID who = UUID.fromString("d9a4b2c1-0000-4000-8000-aabbccddeeff");
        HouseJob job = new HouseJob("COOKED_BEEF", 8, who, 42L);
        job.addDelivered(8);
        String line = job.encode();
        assertEquals("COOKED_BEEF;8;8;" + who + ";42", line);

        HouseJob back = HouseJob.decode(line);
        assertEquals("COOKED_BEEF", back.getOutput());
        assertEquals(8, back.getWanted());
        assertEquals(8, back.getDelivered());
        assertEquals(0, back.remaining());
        assertTrue(back.isDone());
        assertEquals(who, back.getRequester());
        assertEquals(42L, back.getCreatedMs());
    }

    @Test
    public void decode_rejectsMalformedLines() {
        assertNull(HouseJob.decode(null));
        assertNull(HouseJob.decode(""));
        assertNull(HouseJob.decode("   "));
        assertNull(HouseJob.decode("X;1"), "too few parts");
        assertNull(HouseJob.decode("X;a;0;;5"), "wanted is not a number");
        assertNull(HouseJob.decode("X;5;0;not-a-uuid;5"), "bad UUID");
        assertNull(HouseJob.decode("X;5;0;;not-a-number"), "bad createdMs");
        assertNull(HouseJob.decode("X;5;0;;5;extra"), "too many parts");
        assertNull(HouseJob.decode(";5;0;;5"), "no output");
    }
}
