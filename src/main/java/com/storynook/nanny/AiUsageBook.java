package com.storynook.nanny;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Pure-Java money book for AI chat usage. No Bukkit imports, no file access:
 * all money is held as {@code long} micro-dollars (1 dollar = 1_000_000) and
 * every date is passed in as {@link LocalDate} so callers (and tests) control time.
 *
 * <p>Wiring this into the plugin is a later job.</p>
 */
public final class AiUsageBook {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** Configuration for the book. Public final fields; the tier map is copied defensively. */
    public static final class Settings {
        /** Dollars per million prompt tokens. */
        public final double priceInPerMillion;
        /** Dollars per million completion tokens. */
        public final double priceOutPerMillion;
        /** Tier name -> dollars per calendar month. Keys are lower-cased; lookup is case-insensitive. */
        public final Map<String, Double> tierAllowance;
        /**
         * Share of an owner's monthly allowance that guests may spend per day.
         * 1.0 or more = no cap; 0 or less = guests can never spend the owner's money.
         */
        public final double guestDailyShare;
        /** One-time starter credit in dollars (0 = off). */
        public final double starterCredit;

        public Settings(double priceInPerMillion, double priceOutPerMillion,
                        Map<String, Double> tierAllowance, double guestDailyShare, double starterCredit) {
            this.priceInPerMillion = priceInPerMillion;
            this.priceOutPerMillion = priceOutPerMillion;
            this.guestDailyShare = guestDailyShare;
            this.starterCredit = starterCredit;
            Map<String, Double> copy = new LinkedHashMap<>();
            if (tierAllowance != null) {
                for (Map.Entry<String, Double> e : tierAllowance.entrySet()) {
                    if (e.getKey() != null) {
                        copy.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
                    }
                }
            }
            this.tierAllowance = Collections.unmodifiableMap(copy);
        }

        /** Everything off / free: no prices, no tiers, guest share 0.2, no starter credit. */
        public static Settings defaults() {
            return new Settings(0.0, 0.0, Collections.emptyMap(), 0.2, 0.0);
        }
    }

    /** Per-player money state. Public fields so saved accounts can be loaded field by field. */
    public static final class Account {
        /** Current month, format {@code yyyy-MM}; null until the first roll. */
        public String month;
        /** Micro-dollars of the monthly allowance used this month. */
        public long usedMonth;
        /** Prompt tokens billed this month. */
        public long promptTokens;
        /** Completion tokens billed this month. */
        public long completionTokens;
        /** True once the starter credit has been granted (at most once, ever). */
        public boolean starterGranted;
        /** Remaining starter credit in micro-dollars. */
        public long starterLeft;
        /** Purchased credit in micro-dollars. */
        public long purchased;
        /** Current guest day, format {@code yyyy-MM-dd}; null until the first roll. */
        public String guestDay;
        /** Micro-dollars guests spent on the owner today. */
        public long guestUsedToday;
        /** True once the "you are out of money" message has been told for this month. */
        public boolean toldEmpty;
    }

    /** Who pays for a request. */
    public static final class Payer {
        public final UUID id;
        public final String tier;
        public final boolean guestCharge;

        public Payer(UUID id, String tier, boolean guestCharge) {
            this.id = id;
            this.tier = tier;
            this.guestCharge = guestCharge;
        }
    }

    private final Map<UUID, Account> accounts = new HashMap<>();
    private volatile Settings settings;

    public AiUsageBook(Settings s) {
        this.settings = s != null ? s : Settings.defaults();
    }

    /** Replaces the settings (config reload). */
    public synchronized void setSettings(Settings s) {
        this.settings = s != null ? s : Settings.defaults();
    }

    // ------------------------------------------------------------------
    // Static helpers
    // ------------------------------------------------------------------

    /** Dollars -> micro-dollars. */
    public static synchronized long toMicros(double dollars) {
        return Math.round(dollars * 1_000_000);
    }

    /** Micro-dollars -> dollars. */
    public static synchronized double toDollars(long micros) {
        return micros / 1_000_000.0;
    }

    /** The first day of the next month. */
    public static synchronized LocalDate resetDate(LocalDate today) {
        return today.plusMonths(1).withDayOfMonth(1);
    }

    // ------------------------------------------------------------------
    // Rollover
    // ------------------------------------------------------------------

    /**
     * Gets-or-creates the account for {@code id} and applies rollovers:
     * a new month zeroes the monthly counters and clears {@code toldEmpty};
     * a new day zeroes {@code guestUsedToday}.
     */
    private Account roll(UUID id, LocalDate today) {
        Account a = accounts.computeIfAbsent(id, k -> new Account());
        String month = today.format(MONTH);
        if (a.month == null || !a.month.equals(month)) {
            a.month = month;
            a.usedMonth = 0;
            a.promptTokens = 0;
            a.completionTokens = 0;
            a.toldEmpty = false;
        }
        String day = today.format(DAY);
        if (a.guestDay == null || !a.guestDay.equals(day)) {
            a.guestDay = day;
            a.guestUsedToday = 0;
        }
        return a;
    }

    // ------------------------------------------------------------------
    // Money queries
    // ------------------------------------------------------------------

    /** Micro-dollars of monthly allowance for a tier name (null, empty or unknown = 0). */
    public synchronized long allowance(String tier) {
        if (tier == null || tier.isEmpty()) return 0;
        Double dollars = settings.tierAllowance.get(tier.toLowerCase(Locale.ROOT));
        return dollars == null ? 0 : toMicros(dollars);
    }

    /**
     * Cost of a request in micro-dollars: {@code ceil(prompt * priceIn + completion * priceOut)}
     * (price per million tokens in dollars is the same number as micro-dollars per token).
     * Negative token counts count as 0.
     */
    public synchronized long cost(long promptTokens, long completionTokens) {
        long p = Math.max(0, promptTokens);
        long c = Math.max(0, completionTokens);
        return (long) Math.ceil(p * settings.priceInPerMillion + c * settings.priceOutPerMillion);
    }

    /** Micro-dollars of the monthly allowance still left for this player. */
    public synchronized long monthlyLeft(UUID id, String tier, LocalDate today) {
        Account a = roll(id, today);
        return Math.max(0, allowance(tier) - a.usedMonth);
    }

    /** Everything the player can spend: monthly left + starter left + purchased. */
    public synchronized long available(UUID id, String tier, LocalDate today) {
        Account a = roll(id, today);
        return monthlyLeft(id, tier, today) + a.starterLeft + a.purchased;
    }

    /**
     * Adds (or removes, when negative) purchased credit; never below 0.
     * Returns the new {@code purchased} balance.
     */
    public synchronized long addCredit(UUID id, long micros, LocalDate today) {
        Account a = roll(id, today);
        a.purchased = Math.max(0, a.purchased + micros);
        a.toldEmpty = false;
        return a.purchased;
    }

    /** The rolled account (the live object). */
    public synchronized Account get(UUID id, LocalDate today) {
        return roll(id, today);
    }

    /** An unmodifiable copy of the account map (same Account objects). */
    public synchronized Map<UUID, Account> all() {
        return Collections.unmodifiableMap(new HashMap<>(accounts));
    }

    /** Loads a saved account (null {@code month} / {@code guestDay} are fixed by the next roll). */
    public synchronized void put(UUID id, Account a) {
        if (id != null && a != null) accounts.put(id, a);
    }

    // ------------------------------------------------------------------
    // Starter credit
    // ------------------------------------------------------------------

    /**
     * Grants the one-time starter credit if the setting is on and the account has
     * never been granted. An account is granted at most once, for ever, even if
     * the setting changes later.
     */
    public synchronized boolean grantStarter(UUID id, LocalDate today) {
        Account a = roll(id, today);
        if (settings.starterCredit > 0 && !a.starterGranted) {
            a.starterGranted = true;
            a.starterLeft = toMicros(settings.starterCredit);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Payer selection
    // ------------------------------------------------------------------

    /**
     * Decides who pays for a request, or null when nobody can pay.
     *
     * <ol>
     *   <li>a. {@code owner == null} -> null</li>
     *   <li>b. speaker null (automatic reaction) or the owner themself: the owner pays</li>
     *   <li>c. the speaker has a tier with budget left: the speaker pays</li>
     *   <li>d. otherwise the owner pays as a guest charge, if the guest cap allows it</li>
     *   <li>e. otherwise the speaker pays from their own credit</li>
     *   <li>f. otherwise null</li>
     * </ol>
     */
    public synchronized Payer choosePayer(UUID speaker, String speakerTier, UUID owner, String ownerTier,
                                          LocalDate today) {
        if (owner == null) return null;
        roll(owner, today);
        if (speaker != null) roll(speaker, today);

        // b. automatic reaction or the owner themself: the owner pays.
        if (speaker == null || speaker.equals(owner)) {
            if (available(owner, ownerTier, today) > 0) {
                return new Payer(owner, ownerTier, false);
            }
            return null;
        }

        // c. the speaker has a tier with budget left.
        if (monthlyLeft(speaker, speakerTier, today) > 0) {
            return new Payer(speaker, speakerTier, false);
        }

        // d. the owner pays as a guest charge, if the guest cap allows it.
        double share = settings.guestDailyShare;
        if (share > 0) {
            Account ownerAccount = roll(owner, today);
            long ownerAvailable = available(owner, ownerTier, today);
            if (ownerAvailable > 0) {
                boolean allowed;
                if (share >= 1.0) {
                    allowed = true; // no cap
                } else {
                    long cap = (long) (share * Math.max(allowance(ownerTier), ownerAvailable));
                    allowed = ownerAccount.guestUsedToday < cap;
                }
                if (allowed) {
                    return new Payer(owner, ownerTier, true);
                }
            }
        }

        // e. the speaker pays from their own credit.
        Account speakerAccount = roll(speaker, today);
        if (speakerAccount.starterLeft + speakerAccount.purchased > 0) {
            return new Payer(speaker, speakerTier, false);
        }

        // f. nobody can pay.
        return null;
    }

    // ------------------------------------------------------------------
    // Charging
    // ------------------------------------------------------------------

    /**
     * Bills a payer: adds the token counts to their account and takes the cost
     * from the monthly allowance first, then starter credit, then purchased
     * credit. Anything beyond everything the payer has is forgiven (balances
     * stop at zero). When {@code p.guestCharge} is true the full cost is also
     * added to the payer's {@code guestUsedToday}. Returns the cost.
     * A null payer returns 0 and changes nothing.
     */
    public synchronized long charge(Payer p, long promptTokens, long completionTokens, LocalDate today) {
        return charge(p, promptTokens, completionTokens, today, -1.0, -1.0);
    }

    /**
     * As {@link #charge(Payer, long, long, LocalDate)}, but an AI provider with its own
     * prices is billed at those: a price of 0 or more replaces the configured one for
     * this charge only; a negative price means "use the configured price".
     */
    public synchronized long charge(Payer p, long promptTokens, long completionTokens, LocalDate today,
                                    double priceInPerMillion, double priceOutPerMillion) {
        if (p == null) return 0;
        Account a = roll(p.id, today);
        double in = priceInPerMillion >= 0 ? priceInPerMillion : settings.priceInPerMillion;
        double out = priceOutPerMillion >= 0 ? priceOutPerMillion : settings.priceOutPerMillion;
        long cost = (long) Math.ceil(Math.max(0, promptTokens) * in + Math.max(0, completionTokens) * out);
        a.promptTokens += Math.max(0, promptTokens);
        a.completionTokens += Math.max(0, completionTokens);

        long remaining = cost;
        // 1. monthly allowance (never above the allowance).
        long allowance = allowance(p.tier);
        long fromAllowance = Math.min(remaining, Math.max(0, allowance - a.usedMonth));
        a.usedMonth += fromAllowance;
        remaining -= fromAllowance;
        // 2. starter credit.
        long fromStarter = Math.min(remaining, a.starterLeft);
        a.starterLeft -= fromStarter;
        remaining -= fromStarter;
        // 3. purchased credit.
        long fromPurchased = Math.min(remaining, a.purchased);
        a.purchased -= fromPurchased;
        // Anything left over is forgiven.

        if (p.guestCharge) {
            a.guestUsedToday += cost;
        }
        return cost;
    }

    // ------------------------------------------------------------------
    // "Out of money" notice
    // ------------------------------------------------------------------

    /**
     * Returns true the first time it is called for an account whose
     * {@code toldEmpty} is false (and sets it), false afterwards.
     */
    public synchronized boolean markToldEmpty(UUID id, LocalDate today) {
        Account a = roll(id, today);
        if (!a.toldEmpty) {
            a.toldEmpty = true;
            return true;
        }
        return false;
    }
}
