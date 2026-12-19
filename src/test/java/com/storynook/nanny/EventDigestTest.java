package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

class EventDigestTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 23, 0, 0);

    private static String e(String time, String type, String little) {
        return "[" + time + "] " + type + " | little:" + little + " | details";
    }

    @Test
    void newestFirstPickedOldestFirstShownWithAges() {
        List<String> log = List.of(
                e("2026-12-18 20:00:00", "CHANGED_WARD", "A"),
                e("2026-12-18 22:20:00", "FED_WARD", "A"),
                e("2026-12-18 22:59:30", "WARD_HAD_ACCIDENT", "A"));
        assertEquals(List.of("changed them, 3 hours ago", "fed them or gave them a drink, 40 minutes ago", "they had an accident, just now"),
                EventDigest.recent(log, "A", 5, NOW));
        assertEquals(List.of("fed them or gave them a drink, 40 minutes ago", "they had an accident, just now"),
                EventDigest.recent(log, "A", 2, NOW));
    }

    @Test
    void onlyThisLittleAndOnlyUsefulTypes() {
        List<String> log = List.of(
                e("2026-12-18 22:00:00", "CHANGED_WARD", "B"),
                e("2026-12-18 22:10:00", "NANNY_CHAT", "A"),
                e("2026-12-18 22:11:00", "BEHAVIOR_SCORE_CHANGED", "A"),
                e("2026-12-18 22:12:00", "SEEKING_WARD", "A"),
                e("2026-12-18 22:30:00", "FORCE_FED", "A"));
        assertEquals(List.of("gave them a laxative, 30 minutes ago"), EventDigest.recent(log, "A", 5, NOW));
        assertEquals(2, EventDigest.recent(log, null, 5, NOW).size());
    }

    @Test
    void badInputIsIgnored() {
        assertTrue(EventDigest.recent(null, "A", 3, NOW).isEmpty());
        assertTrue(EventDigest.recent(List.of("garbage", "[x] y"), "A", 3, NOW).isEmpty());
        assertTrue(EventDigest.recent(List.of(e("2026-12-18 22:00:00", "CHANGED_WARD", "A")), "A", 0, NOW).isEmpty());
        assertEquals(List.of("changed them, some time ago"),
                EventDigest.recent(List.of(e("not a time at all....", "CHANGED_WARD", "A")), "A", 3, NOW));
    }
}
