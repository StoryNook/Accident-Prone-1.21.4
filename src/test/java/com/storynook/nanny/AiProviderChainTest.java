package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class AiProviderChainTest {

    private static AiProviderChain.Provider p(String name, String endpoint) {
        return new AiProviderChain.Provider(name, endpoint, name + "-model", "key", -1.0, -1.0);
    }

    @Test
    void blankEndpointsAreDroppedAndOrderIsKept() {
        AiProviderChain chain = new AiProviderChain(
                Arrays.asList(p("a", "http://a"), p("bad", "  "), p("b", "http://b"), p("c", "http://c")), 60);
        assertEquals(3, chain.size());
        assertFalse(chain.isEmpty());
        assertEquals("a", chain.get(0).name);
        assertEquals("b", chain.get(1).name);
        assertEquals("c", chain.get(2).name);
        assertEquals(Arrays.asList(0, 1, 2), chain.attemptOrder(0));
    }

    @Test
    void nullStringsBecomeEmptyAndNullListIsEmpty() {
        AiProviderChain.Provider n = new AiProviderChain.Provider(null, null, null, null, -1, -1);
        assertEquals("", n.name);
        assertEquals("", n.endpoint);
        assertEquals("", n.model);
        assertEquals("", n.apiKey);
        assertEquals(0, new AiProviderChain(null, 60).size());
        assertEquals(0, new AiProviderChain(Collections.emptyList(), 60).size());
    }

    @Test
    void emptyChain() {
        AiProviderChain chain = new AiProviderChain(Collections.emptyList(), 60);
        assertEquals(0, chain.size());
        assertTrue(chain.isEmpty());
        assertEquals(-1, chain.current(0));
        assertEquals("none", chain.describe(0));
        assertTrue(chain.attemptOrder(0).isEmpty());
    }

    @Test
    void failedProviderIsSkippedUntilTheHoldEnds() {
        AiProviderChain chain = new AiProviderChain(
                Arrays.asList(p("a", "http://a"), p("b", "http://b"), p("c", "http://c")), 60);
        assertEquals(Arrays.asList(0, 1, 2), chain.attemptOrder(1000));
        chain.reportFailure(0, 1000);
        assertEquals(Arrays.asList(1, 2), chain.attemptOrder(1000));
        assertEquals(1, chain.current(1000));
        assertEquals(Arrays.asList(1, 2), chain.attemptOrder(60_999));
        assertEquals(Arrays.asList(0, 1, 2), chain.attemptOrder(61_000));
        assertEquals(0, chain.current(61_000));
    }

    @Test
    void successClearsTheHoldAtOnce() {
        AiProviderChain chain = new AiProviderChain(
                Arrays.asList(p("a", "http://a"), p("b", "http://b")), 60);
        chain.reportFailure(0, 1000);
        assertEquals(Arrays.asList(1), chain.attemptOrder(1000));
        chain.reportSuccess(0);
        assertEquals(Arrays.asList(0, 1), chain.attemptOrder(1000));
    }

    @Test
    void allOnHoldTriesEverythingAnyway() {
        AiProviderChain chain = new AiProviderChain(
                Arrays.asList(p("a", "http://a"), p("b", "http://b"), p("c", "http://c")), 60);
        chain.reportFailure(0, 1000);
        chain.reportFailure(1, 1000);
        chain.reportFailure(2, 1000);
        assertEquals(Arrays.asList(0, 1, 2), chain.attemptOrder(2000));
    }

    @Test
    void singleProviderIsNeverHeld() {
        AiProviderChain chain = new AiProviderChain(Collections.singletonList(p("only", "http://only")), 60);
        chain.reportFailure(0, 1000);
        assertEquals(Arrays.asList(0), chain.attemptOrder(1000));
        assertEquals(0, chain.current(1000));
        assertEquals("only", chain.describe(1000));
    }

    @Test
    void describeListsHeldProviders() {
        AiProviderChain chain = new AiProviderChain(
                Arrays.asList(p("a", "http://a"), p("b", "http://b")), 60);
        assertEquals("a", chain.describe(0));
        chain.reportFailure(0, 1000);
        assertEquals("b (a retried in 40s)", chain.describe(21_000));
        // Once the hold is over the first provider is in use again.
        assertEquals("a", chain.describe(61_000));
    }

    @Test
    void timeoutForGivesTheLastAttemptTheFullTimeout() {
        assertEquals(6000, AiProviderChain.timeoutFor(0, 3, 6000, 20000, 0));
        assertEquals(6000, AiProviderChain.timeoutFor(1, 3, 6000, 20000, 0));
        assertEquals(20000, AiProviderChain.timeoutFor(2, 3, 6000, 20000, 0));
        assertEquals(20000, AiProviderChain.timeoutFor(0, 3, 60000, 20000, 0));
        assertEquals(0, AiProviderChain.timeoutFor(0, 3, 6000, 20000, 40000));
        assertEquals(20000, AiProviderChain.timeoutFor(0, 1, 6000, 20000, 0));
    }

    @Test
    void concurrentReportsDoNotCorruptState() throws Exception {
        List<AiProviderChain.Provider> providers =
                Arrays.asList(p("a", "http://a"), p("b", "http://b"), p("c", "http://c"));
        AiProviderChain chain = new AiProviderChain(providers, 60);
        Thread[] ts = new Thread[8];
        for (int i = 0; i < ts.length; i++) {
            final int n = i;
            ts[i] = new Thread(() -> {
                for (int k = 0; k < 2000; k++) {
                    if (n % 2 == 0) chain.reportFailure(0, 1000);
                    else chain.reportSuccess(0);
                    List<Integer> order = chain.attemptOrder(1001);
                    if (order == null || order.isEmpty()) throw new IllegalStateException("empty order");
                    chain.describe(1001);
                }
            });
            ts[i].start();
        }
        for (Thread t : ts) t.join();
        chain.reportFailure(0, 2000);
        assertEquals(Arrays.asList(1, 2), chain.attemptOrder(2001));
        chain.reportSuccess(0);
        assertEquals(Arrays.asList(0, 1, 2), chain.attemptOrder(2001));
    }
}