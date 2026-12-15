package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * An ordered list of AI providers (OpenAI chat-completions addresses) that are
 * tried top to bottom for one reply.
 *
 * <p>Pure (no Bukkit) and thread-safe: queue workers report failures and the
 * server thread reads the state for {@code /nanny aistats}. A provider that
 * fails or is too slow is skipped for {@code holdSeconds}; after that it is
 * tried again. When every provider is on hold they are all tried anyway — a
 * slow answer beats staying silent.
 */
public final class AiProviderChain {

    /** One AI address: where to ask, which model, with which key, and what it costs. */
    public static final class Provider {
        /** Short name used in logs and in the config's Order list. */
        public final String name;
        /** OpenAI chat-completions URL. Never blank. */
        public final String endpoint;
        /** Model name to ask for. */
        public final String model;
        /** API key, or "" for a local server that needs none. */
        public final String apiKey;
        /** Dollars per million prompt tokens; negative = use the global price. */
        public final double priceIn;
        /** Dollars per million completion tokens; negative = use the global price. */
        public final double priceOut;

        public Provider(String name, String endpoint, String model, String apiKey,
                        double priceIn, double priceOut) {
            this.name = name == null ? "" : name;
            this.endpoint = endpoint == null ? "" : endpoint;
            this.model = model == null ? "" : model;
            this.apiKey = apiKey == null ? "" : apiKey;
            this.priceIn = priceIn;
            this.priceOut = priceOut;
        }
    }

    private final List<Provider> providers;
    private final long holdMs;
    /** index -> when the hold window ends; guarded by this. */
    private final long[] holdUntilMs;

    public AiProviderChain(List<Provider> providers, int holdSeconds) {
        List<Provider> kept = new ArrayList<>();
        if (providers != null) {
            for (Provider p : providers) {
                if (p != null && p.endpoint != null && !p.endpoint.isBlank()) kept.add(p);
            }
        }
        this.providers = Collections.unmodifiableList(kept);
        this.holdMs = Math.max(0, holdSeconds) * 1000L;
        this.holdUntilMs = new long[this.providers.size()];
    }

    /** How many providers are in the chain. */
    public int size() {
        return providers.size();
    }

    /** True when no usable provider is configured (the AI tier is off). */
    public boolean isEmpty() {
        return providers.isEmpty();
    }

    /** The provider at {@code index}; must be within {@code 0..size()-1}. */
    public Provider get(int index) {
        return providers.get(index);
    }

    /**
     * The indexes to try for one request: every provider that is not inside a
     * hold window, in configured order. When all of them are on hold, all
     * indexes are returned in configured order.
     */
    public synchronized List<Integer> attemptOrder(long nowMs) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < providers.size(); i++) {
            if (holdUntilMs[i] <= nowMs) order.add(i);
        }
        if (order.isEmpty()) {
            for (int i = 0; i < providers.size(); i++) order.add(i);
        }
        return order;
    }

    /** Puts a provider on hold until {@code nowMs + holdSeconds*1000}. Does nothing with a single provider. */
    public synchronized void reportFailure(int index, long nowMs) {
        if (providers.size() < 2) return;
        if (index < 0 || index >= providers.size()) return;
        holdUntilMs[index] = nowMs + holdMs;
    }

    /** Clears a provider's hold window. */
    public synchronized void reportSuccess(int index) {
        if (index < 0 || index >= providers.size()) return;
        holdUntilMs[index] = 0L;
    }

    /** The first index of {@link #attemptOrder(long)}, or -1 when the chain is empty. */
    public synchronized int current(long nowMs) {
        List<Integer> order = attemptOrder(nowMs);
        return order.isEmpty() ? -1 : order.get(0);
    }

    /**
     * Human-readable state for {@code /nanny aistats}: the provider in use,
     * plus a bracket listing any provider that is on hold, for example
     * {@code haiku (local1 retried in 40s, local2 retried in 12s)}.
     */
    public synchronized String describe(long nowMs) {
        if (providers.isEmpty()) return "none";
        StringBuilder sb = new StringBuilder(providers.get(current(nowMs)).name);
        List<String> held = new ArrayList<>();
        for (int i = 0; i < providers.size(); i++) {
            if (holdUntilMs[i] > nowMs) {
                long secs = (holdUntilMs[i] - nowMs + 999L) / 1000L;
                held.add(providers.get(i).name + " retried in " + secs + "s");
            }
        }
        if (!held.isEmpty()) {
            sb.append(" (").append(String.join(", ", held)).append(")");
        }
        return sb.toString();
    }

    /**
     * Timeout in ms for the attempt at {@code position} (0-based) out of
     * {@code attempts}: the last one gets the full timeout, the earlier ones
     * only {@code backupAfterMs} (never more than the full timeout). Returns 0
     * — "do not try, give up" — once {@code elapsedMs} has reached twice the
     * full timeout, so a long chain can never hold a reply for minutes.
     */
    public static int timeoutFor(int position, int attempts, long backupAfterMs,
                                 int fullTimeoutMs, long elapsedMs) {
        if (elapsedMs >= 2L * fullTimeoutMs) return 0;
        if (attempts <= 1 || position >= attempts - 1) return fullTimeoutMs;
        return (int) Math.min(backupAfterMs, (long) fullTimeoutMs);
    }
}