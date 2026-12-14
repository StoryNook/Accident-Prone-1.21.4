package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AiUsageBookTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SPEAKER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final LocalDate TOMORROW = LocalDate.of(2026, 12, 14);
    private static final LocalDate JANUARY = LocalDate.of(2027, 1, 1);

    /** Standard test settings: in 1.0 / out 2.0 per million, tiers Tier1=5, tier2=10, guest 0.2, starter 1.0. */
    private static AiUsageBook.Settings stdSettings() {
        return new AiUsageBook.Settings(1.0, 2.0, Map.of("Tier1", 5.0, "tier2", 10.0), 0.2, 1.0);
    }

    private static AiUsageBook stdBook() {
        return new AiUsageBook(stdSettings());
    }

    // ------------------------------------------------------------------
    // cost
    // ------------------------------------------------------------------

    @Test
    void costIsPromptPlusTwiceCompletion() {
        AiUsageBook book = stdBook();
        assertEquals(2_000_000, book.cost(1_000_000, 500_000));
    }

    @Test
    void costRoundsUp() {
        AiUsageBook book = stdBook();
        // 1 prompt token at 1.0/million = 1 micro exactly.
        assertEquals(1, book.cost(1, 0));
        // 1 prompt token at 0.5/million = 0.5 micro -> rounds up to 1, not 0.
        AiUsageBook half = new AiUsageBook(new AiUsageBook.Settings(0.5, 0.0, Map.of(), 0.2, 0.0));
        assertEquals(1, half.cost(1, 0));
    }

    @Test
    void negativeTokensCountAsZero() {
        AiUsageBook book = stdBook();
        assertEquals(0, book.cost(-100, -500_000));
        assertEquals(1_000_000, book.cost(-100, 500_000));
    }

    // ------------------------------------------------------------------
    // allowance
    // ------------------------------------------------------------------

    @Test
    void allowanceIsCaseInsensitive() {
        AiUsageBook book = stdBook();
        assertEquals(5_000_000, book.allowance("TIER1"));
        assertEquals(5_000_000, book.allowance("tier1"));
        assertEquals(10_000_000, book.allowance("TIER2"));
    }

    @Test
    void allowanceUnknownIsNullEmptyIsZero() {
        AiUsageBook book = stdBook();
        assertEquals(0, book.allowance(null));
        assertEquals(0, book.allowance(""));
        assertEquals(0, book.allowance("nope"));
    }

    // ------------------------------------------------------------------
    // starter credit
    // ------------------------------------------------------------------

    @Test
    void starterGrantedOnceForever() {
        AiUsageBook book = stdBook();
        assertTrue(book.grantStarter(OWNER, TODAY));
        assertEquals(1_000_000, book.get(OWNER, TODAY).starterLeft);
        assertFalse(book.grantStarter(OWNER, TODAY));
        // Spend it all; a further grant is still false.
        book.charge(new AiUsageBook.Payer(OWNER, null, false), 1_000_000, 0, TODAY);
        assertEquals(0, book.get(OWNER, TODAY).starterLeft);
        assertFalse(book.grantStarter(OWNER, TODAY));
    }

    @Test
    void starterOffNeverGrants() {
        AiUsageBook book = new AiUsageBook(new AiUsageBook.Settings(1.0, 2.0, Map.of(), 0.2, 0.0));
        assertFalse(book.grantStarter(OWNER, TODAY));
        assertFalse(book.get(OWNER, TODAY).starterGranted);
        assertEquals(0, book.get(OWNER, TODAY).starterLeft);
    }

    // ------------------------------------------------------------------
    // choosePayer rules a/b
    // ------------------------------------------------------------------

    @Test
    void ownerWithTierPaysNotAsGuest() {
        AiUsageBook book = stdBook();
        AiUsageBook.Payer p = book.choosePayer(OWNER, "Tier1", OWNER, "Tier1", TODAY);
        assertNotNull(p);
        assertEquals(OWNER, p.id);
        assertEquals("Tier1", p.tier);
        assertFalse(p.guestCharge);
    }

    @Test
    void ownerWithNoTierNoCreditIsNull() {
        AiUsageBook book = stdBook();
        assertNull(book.choosePayer(OWNER, null, OWNER, null, TODAY));
    }

    @Test
    void automaticReactionIsPaidByOwner() {
        AiUsageBook book = stdBook();
        AiUsageBook.Payer p = book.choosePayer(null, null, OWNER, "Tier1", TODAY);
        assertNotNull(p);
        assertEquals(OWNER, p.id);
        assertFalse(p.guestCharge);
        assertNull(book.choosePayer(null, null, null, "Tier1", TODAY));
    }

    // ------------------------------------------------------------------
    // choosePayer rule c
    // ------------------------------------------------------------------

    @Test
    void speakerWithTierBudgetPaysForThemselves() {
        AiUsageBook book = stdBook();
        AiUsageBook.Payer p = book.choosePayer(SPEAKER, "Tier1", OWNER, "Tier1", TODAY);
        assertNotNull(p);
        assertEquals(SPEAKER, p.id);
        assertEquals("Tier1", p.tier);
        assertFalse(p.guestCharge);
    }

    // ------------------------------------------------------------------
    // choosePayer rule d (guest cap)
    // ------------------------------------------------------------------

    @Test
    void guestCapBlocksAfterShareOfAllowance() {
        // Owner has no tier: the cap is 0.2 * max(0, available) = 0.2 * starter credit.
        AiUsageBook book = new AiUsageBook(new AiUsageBook.Settings(1.0, 2.0, Map.of(), 0.2, 5.0));
        assertTrue(book.grantStarter(OWNER, TODAY));
        // Guest charge of exactly the cap: 0.2 * 5 dollars = 1_000_000.
        AiUsageBook.Payer guest = book.choosePayer(SPEAKER, null, OWNER, null, TODAY);
        assertNotNull(guest);
        assertTrue(guest.guestCharge);
        assertEquals(1_000_000, book.charge(guest, 1_000_000, 0, TODAY));
        assertEquals(1_000_000, book.get(OWNER, TODAY).guestUsedToday);
        // Cap reached for today (the owner still has 4 dollars, but guests have had their
        // share) and the speaker has no credit of their own -> nobody can pay.
        assertEquals(4_000_000, book.get(OWNER, TODAY).starterLeft);
        assertNull(book.choosePayer(SPEAKER, null, OWNER, null, TODAY));
        // The owner can still talk to their own Nanny.
        assertNotNull(book.choosePayer(OWNER, null, OWNER, null, TODAY));
        // Next day the guest counter resets and guests are allowed again.
        AiUsageBook.Payer next = book.choosePayer(SPEAKER, null, OWNER, null, TOMORROW);
        assertNotNull(next);
        assertTrue(next.guestCharge);
    }

    @Test
    void guestCapResetsNextDay() {
        // Owner has a Tier1 allowance of 5 dollars: cap = 0.2 * 5 = 1_000_000.
        AiUsageBook book = stdBook();
        AiUsageBook.Payer guest = book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY);
        assertNotNull(guest);
        assertTrue(guest.guestCharge);
        assertEquals(1_000_000, book.charge(guest, 1_000_000, 0, TODAY));
        assertEquals(1_000_000, book.get(OWNER, TODAY).guestUsedToday);
        // Cap reached for today: guests have used a fifth of the owner's 5 dollars.
        assertEquals(4_000_000, book.monthlyLeft(OWNER, "Tier1", TODAY));
        assertNull(book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY));
        // Next day the guest counter resets and guests are allowed again.
        AiUsageBook.Payer next = book.choosePayer(SPEAKER, null, OWNER, "Tier1", TOMORROW);
        assertNotNull(next);
        assertEquals(OWNER, next.id);
        assertTrue(next.guestCharge);
    }

    @Test
    void speakerWithUsedUpTierIsTreatedAsGuest() {
        AiUsageBook book = stdBook();
        // Speaker uses up their whole Tier1 allowance.
        book.charge(new AiUsageBook.Payer(SPEAKER, "Tier1", false), 5_000_000, 0, TODAY);
        assertEquals(0, book.monthlyLeft(SPEAKER, "Tier1", TODAY));
        // Now the owner pays as a guest charge.
        AiUsageBook.Payer p = book.choosePayer(SPEAKER, "Tier1", OWNER, "Tier1", TODAY);
        assertNotNull(p);
        assertEquals(OWNER, p.id);
        assertTrue(p.guestCharge);
    }

    // ------------------------------------------------------------------
    // choosePayer rule e
    // ------------------------------------------------------------------

    @Test
    void speakerWithPurchasedCreditPaysWhenOwnerCannot() {
        AiUsageBook book = stdBook();
        book.addCredit(SPEAKER, 3_000_000, TODAY);
        // Owner has no tier and no credit -> cannot pay.
        AiUsageBook.Payer p = book.choosePayer(SPEAKER, null, OWNER, null, TODAY);
        assertNotNull(p);
        assertEquals(SPEAKER, p.id);
        assertFalse(p.guestCharge);
    }

    // ------------------------------------------------------------------
    // guest share extremes
    // ------------------------------------------------------------------

    @Test
    void guestShareOneIsNoCap() {
        AiUsageBook book = new AiUsageBook(new AiUsageBook.Settings(1.0, 2.0, Map.of("Tier1", 5.0), 1.0, 0.0));
        for (int i = 0; i < 3; i++) {
            AiUsageBook.Payer p = book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY);
            assertNotNull(p);
            assertTrue(p.guestCharge);
            book.charge(p, 1_000_000, 0, TODAY);
        }
        assertEquals(3_000_000, book.get(OWNER, TODAY).guestUsedToday);
        // Still allowed after 3_000_000 of guest use.
        assertNotNull(book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY));
    }

    @Test
    void guestShareZeroNeverUsesOwner() {
        AiUsageBook book = new AiUsageBook(new AiUsageBook.Settings(1.0, 2.0, Map.of("Tier1", 5.0), 0.0, 0.0));
        // Speaker has no tier and no credit -> nobody can pay.
        assertNull(book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY));
        // Speaker with purchased credit falls to rule e.
        book.addCredit(SPEAKER, 2_000_000, TODAY);
        AiUsageBook.Payer p = book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY);
        assertNotNull(p);
        assertEquals(SPEAKER, p.id);
        assertFalse(p.guestCharge);
    }

    // ------------------------------------------------------------------
    // charge order and forgiveness
    // ------------------------------------------------------------------

    @Test
    void chargeTakesAllowanceThenStarterThenPurchased() {
        AiUsageBook book = stdBook();
        book.grantStarter(OWNER, TODAY);
        book.addCredit(OWNER, 2_000_000, TODAY);
        // Cost 5_500_000: allowance 5_000_000 + 500_000 of starter.
        assertEquals(5_500_000, book.charge(new AiUsageBook.Payer(OWNER, "Tier1", false), 5_500_000, 0, TODAY));
        AiUsageBook.Account a = book.get(OWNER, TODAY);
        assertEquals(5_000_000, a.usedMonth);
        assertEquals(500_000, a.starterLeft);
        assertEquals(2_000_000, a.purchased);
        // A further 1_000_000 drains the starter and 500_000 of purchased.
        assertEquals(1_000_000, book.charge(new AiUsageBook.Payer(OWNER, "Tier1", false), 1_000_000, 0, TODAY));
        assertEquals(5_000_000, a.usedMonth);
        assertEquals(0, a.starterLeft);
        assertEquals(1_500_000, a.purchased);
        // A charge far larger than everything left: forgiven, nothing negative.
        assertEquals(99_000_000, book.charge(new AiUsageBook.Payer(OWNER, "Tier1", false), 99_000_000, 0, TODAY));
        assertEquals(5_000_000, a.usedMonth);
        assertEquals(0, a.starterLeft);
        assertEquals(0, a.purchased);
        assertEquals(0, book.available(OWNER, "Tier1", TODAY));
    }

    @Test
    void guestChargeAlsoCountsGuestUsedToday() {
        AiUsageBook book = stdBook();
        AiUsageBook.Payer p = book.choosePayer(SPEAKER, null, OWNER, "Tier1", TODAY);
        assertNotNull(p);
        assertTrue(p.guestCharge);
        book.charge(p, 400_000, 0, TODAY);
        assertEquals(400_000, book.get(OWNER, TODAY).guestUsedToday);
    }

    @Test
    void nullPayerChargesNothing() {
        AiUsageBook book = stdBook();
        assertEquals(0, book.charge(null, 1_000_000, 0, TODAY));
        assertTrue(book.all().isEmpty());
    }

    // ------------------------------------------------------------------
    // month rollover
    // ------------------------------------------------------------------

    @Test
    void monthRolloverResetsMonthlyCounters() {
        AiUsageBook book = stdBook();
        book.grantStarter(OWNER, TODAY);
        book.addCredit(OWNER, 2_000_000, TODAY);
        book.charge(new AiUsageBook.Payer(OWNER, "Tier1", false), 5_000_000, 0, TODAY);
        AiUsageBook.Account a = book.get(OWNER, TODAY);
        assertEquals(5_000_000, a.usedMonth);
        assertEquals(5_000_000, a.promptTokens);

        assertEquals(5_000_000, book.monthlyLeft(OWNER, "Tier1", JANUARY));
        assertEquals("2027-01", a.month);
        assertEquals(0, a.usedMonth);
        assertEquals(0, a.promptTokens);
        assertEquals(0, a.completionTokens);
        // Purchases and starter survive the rollover.
        assertEquals(2_000_000, a.purchased);
        assertEquals(1_000_000, a.starterLeft);
        assertTrue(a.starterGranted);
    }

    // ------------------------------------------------------------------
    // addCredit
    // ------------------------------------------------------------------

    @Test
    void addCreditNeverBelowZero() {
        AiUsageBook book = stdBook();
        assertEquals(3_000_000, book.addCredit(OWNER, 3_000_000, TODAY));
        assertEquals(0, book.addCredit(OWNER, -5_000_000, TODAY));
        assertEquals(0, book.get(OWNER, TODAY).purchased);
    }

    // ------------------------------------------------------------------
    // markToldEmpty
    // ------------------------------------------------------------------

    @Test
    void markToldEmptyOncePerMonthAndResetByCredit() {
        AiUsageBook book = stdBook();
        assertTrue(book.markToldEmpty(OWNER, TODAY));
        assertFalse(book.markToldEmpty(OWNER, TODAY));
        // Month rollover clears it.
        assertTrue(book.markToldEmpty(OWNER, JANUARY));
        assertFalse(book.markToldEmpty(OWNER, JANUARY));
        // Adding credit clears it again.
        book.addCredit(OWNER, 1_000_000, JANUARY);
        assertTrue(book.markToldEmpty(OWNER, JANUARY));
        assertFalse(book.markToldEmpty(OWNER, JANUARY));
    }

    // ------------------------------------------------------------------
    // static helpers, all(), put()
    // ------------------------------------------------------------------

    @Test
    void microsConversionRoundTrip() {
        assertEquals(1_000_000, AiUsageBook.toMicros(1.0));
        assertEquals(0.5, AiUsageBook.toDollars(500_000));
    }

    @Test
    void resetDateIsFirstOfNextMonth() {
        assertEquals(JANUARY, AiUsageBook.resetDate(TODAY));
        assertEquals(LocalDate.of(2027, 2, 1), AiUsageBook.resetDate(JANUARY));
    }

    @Test
    void allIsUnmodifiableCopyWithLiveAccounts() {
        AiUsageBook book = stdBook();
        book.addCredit(OWNER, 1_000_000, TODAY);
        Map<UUID, AiUsageBook.Account> all = book.all();
        assertEquals(1, all.size());
        assertTrue(all.containsKey(OWNER));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> all.put(OTHER, new AiUsageBook.Account()));
        // Same live Account objects.
        book.addCredit(OWNER, 500_000, TODAY);
        assertEquals(1_500_000, all.get(OWNER).purchased);
    }

    @Test
    void putLoadsSavedAccountAndRollFixesNulls() {
        AiUsageBook book = stdBook();
        AiUsageBook.Account saved = new AiUsageBook.Account();
        saved.purchased = 7_000_000;
        saved.starterGranted = true;
        saved.starterLeft = 1_000_000;
        book.put(OWNER, saved);
        AiUsageBook.Account a = book.get(OWNER, TODAY);
        assertEquals(7_000_000, a.purchased);
        assertTrue(a.starterGranted);
        assertEquals("2026-12", a.month);
        assertEquals("2026-12-13", a.guestDay);
        // The loaded object is the live one.
        assertSameAccount(saved, a);
    }

    private static void assertSameAccount(AiUsageBook.Account expected, AiUsageBook.Account actual) {
        assertTrue(expected == actual);
    }
}
