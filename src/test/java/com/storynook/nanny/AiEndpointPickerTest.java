package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AiEndpointPickerTest {

    @Test
    void noBackupAlwaysMain() {
        AiEndpointPicker p = new AiEndpointPicker(false, 60);
        assertFalse(p.hasBackup());
        p.reportMainFailure(1000);
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(1001));
        assertFalse(p.isOnBackup(1001));
    }

    @Test
    void failureHoldsBackupThenReturnsToMain() {
        AiEndpointPicker p = new AiEndpointPicker(true, 60);
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(0));
        p.reportMainFailure(10_000);
        assertEquals(AiEndpointPicker.Target.BACKUP, p.pick(10_001));
        assertEquals(AiEndpointPicker.Target.BACKUP, p.pick(69_999));
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(70_000));
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(200_000));
    }

    @Test
    void successClearsHold() {
        AiEndpointPicker p = new AiEndpointPicker(true, 60);
        p.reportMainFailure(0);
        assertEquals(AiEndpointPicker.Target.BACKUP, p.pick(1000));
        p.reportMainSuccess();
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(1000));
    }

    @Test
    void secondsUntilRetryRoundsUp() {
        AiEndpointPicker p = new AiEndpointPicker(true, 60);
        assertEquals(0, p.secondsUntilMainRetry(0));
        p.reportMainFailure(0);
        assertEquals(60, p.secondsUntilMainRetry(0));
        assertEquals(1, p.secondsUntilMainRetry(59_001));
        assertEquals(0, p.secondsUntilMainRetry(60_000));
    }

    @Test
    void zeroHoldMeansNoSwitch() {
        AiEndpointPicker p = new AiEndpointPicker(true, 0);
        p.reportMainFailure(5000);
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(5000));
    }

    @Test
    void concurrentReportsDoNotCorruptState() throws Exception {
        AiEndpointPicker p = new AiEndpointPicker(true, 60);
        AtomicInteger bad = new AtomicInteger();
        Thread[] ts = new Thread[8];
        for (int i = 0; i < ts.length; i++) {
            final int n = i;
            ts[i] = new Thread(() -> {
                for (int k = 0; k < 5000; k++) {
                    if (n % 2 == 0) p.reportMainFailure(1000);
                    else p.reportMainSuccess();
                    AiEndpointPicker.Target t = p.pick(1001);
                    if (t == null) bad.incrementAndGet();
                }
            });
            ts[i].start();
        }
        for (Thread t : ts) t.join();
        assertEquals(0, bad.get());
        p.reportMainFailure(2000);
        assertEquals(AiEndpointPicker.Target.BACKUP, p.pick(2001));
        p.reportMainSuccess();
        assertEquals(AiEndpointPicker.Target.MAIN, p.pick(2001));
    }
}
