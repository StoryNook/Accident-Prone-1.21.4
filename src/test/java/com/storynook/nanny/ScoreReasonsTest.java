package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScoreReasonsTest {
    private static final long MIN = 60_000L;
    private final UUID u = UUID.randomUUID();

    @Test
    void repeatsAreMergedWithACountNewestFirst() {
        ScoreReasons r = new ScoreReasons();
        r.addSignal(u, 0, "chat_naughty", -3);
        r.addSignal(u, MIN, "potty_disobeyed", -8);
        r.addSignal(u, 2 * MIN, "potty_disobeyed", -8);
        r.addSignal(u, 3 * MIN, "potty_disobeyed", -8);
        assertEquals(List.of("used the toilet after you said no (3 times)", "used rude or naughty words"), r.recent(u, 4 * MIN));
    }

    @Test
    void oldReasonsDropOutAfterThirtyMinutes() {
        ScoreReasons r = new ScoreReasons();
        r.addSignal(u, 0, "nanny_assaulted", -15);
        r.addSignal(u, 20 * MIN, "changed_self_to_less", -5);
        assertEquals(List.of("changed themselves without asking"), r.recent(u, 40 * MIN));
        assertTrue(r.recent(u, 60 * MIN).isEmpty());
    }

    @Test
    void onlyTheLastFiveAreKept() {
        ScoreReasons r = new ScoreReasons();
        r.addSignal(u, 0, "nanny_assaulted", -15);
        for (int i = 1; i <= 5; i++) r.addSignal(u, i * MIN, "potty_disobeyed", -8);
        assertEquals(List.of("used the toilet after you said no (5 times)"), r.recent(u, 6 * MIN));
    }

    @Test
    void risesAndUnknownSignalsAreNotReasons() {
        ScoreReasons r = new ScoreReasons();
        r.addSignal(u, 0, "chat_nice", 2);
        r.addSignal(u, 0, "ai_threat_landed", -20);
        r.addSignal(u, 0, "debug_score", -5);
        r.addSignal(u, 0, "potty_disobeyed", +1);
        assertTrue(r.recent(u, MIN).isEmpty());
        assertTrue(r.recent(UUID.randomUUID(), MIN).isEmpty());
    }
}
