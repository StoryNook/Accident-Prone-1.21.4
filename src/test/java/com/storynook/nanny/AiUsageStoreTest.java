package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class AiUsageStoreTest {

    // ---- load result ----

    @Test
    void readMissingFileIsOkAndEmpty() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("aiusage").toFile();
        AiUsageStore.LoadResult r = AiUsageStore.read(new java.io.File(dir, "ai_usage.yml"));
        assertTrue(r.ok);
        assertTrue(r.accounts.isEmpty());
    }

    @Test
    void readValidFileLoadsAccounts() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("aiusage").toFile();
        java.io.File f = new java.io.File(dir, "ai_usage.yml");
        UUID id = UUID.randomUUID();
        java.nio.file.Files.writeString(f.toPath(), id + ":\n  purchased: 1500000\n  starterGranted: true\n");
        AiUsageStore.LoadResult r = AiUsageStore.read(f);
        assertTrue(r.ok);
        assertEquals(1, r.accounts.size());
        assertEquals(1500000L, r.accounts.get(id).purchased);
        assertTrue(r.accounts.get(id).starterGranted);
    }

    @Test
    void readGarbageFileFailsAndLeavesItUntouched() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("aiusage").toFile();
        java.io.File f = new java.io.File(dir, "ai_usage.yml");
        String garbage = "abc: [unclosed\n  - : : {\n\t\tbad";
        java.nio.file.Files.writeString(f.toPath(), garbage);
        AiUsageStore.LoadResult r = AiUsageStore.read(f);
        assertFalse(r.ok);
        assertTrue(r.accounts.isEmpty());
        assertEquals(garbage, java.nio.file.Files.readString(f.toPath()));
    }

    private static final Map<String, Double> TIERS = Map.of("tier1", 5.0, "tier2", 10.0);

    // ---- best tier ----

    @Test
    void bestTierMatchesCaseInsensitively() {
        assertEquals("tier1", AiUsageStore.bestTier(Set.of("TIER1"), TIERS));
    }

    @Test
    void bestTierPicksHighestAllowance() {
        assertEquals("tier2", AiUsageStore.bestTier(List.of("tier1", "Tier2"), TIERS));
        assertEquals("tier2", AiUsageStore.bestTier(List.of("Tier2", "tier1"), TIERS));
    }

    @Test
    void bestTierIgnoresUnknownNamesAndEmptyInput() {
        assertNull(AiUsageStore.bestTier(Set.of("vip"), TIERS));
        assertEquals("tier1", AiUsageStore.bestTier(List.of("vip", "tier1"), TIERS));
        assertNull(AiUsageStore.bestTier(Set.of(), TIERS));
        assertNull(AiUsageStore.bestTier(null, TIERS));
        assertNull(AiUsageStore.bestTier(Set.of("tier1"), Map.of()));
    }

    @Test
    void bestTierTieGoesToAlphabeticallyFirst() {
        assertEquals("a", AiUsageStore.bestTier(List.of("b", "a"), Map.of("a", 5.0, "b", 5.0)));
    }

    // ---- account map ----

    @Test
    void accountRoundTrip() {
        AiUsageBook.Account a = new AiUsageBook.Account();
        a.month = "2026-12";
        a.usedMonth = 1_500_000;
        a.promptTokens = 1234;
        a.completionTokens = 567;
        a.starterGranted = true;
        a.starterLeft = 250_000;
        a.purchased = 7_000_000;
        a.guestDay = "2026-12-13";
        a.guestUsedToday = 42;
        a.toldEmpty = true;
        AiUsageBook.Account b = AiUsageStore.fromMap(AiUsageStore.toMap(a));
        assertEquals("2026-12", b.month);
        assertEquals(1_500_000, b.usedMonth);
        assertEquals(1234, b.promptTokens);
        assertEquals(567, b.completionTokens);
        assertTrue(b.starterGranted);
        assertEquals(250_000, b.starterLeft);
        assertEquals(7_000_000, b.purchased);
        assertEquals("2026-12-13", b.guestDay);
        assertEquals(42, b.guestUsedToday);
        assertTrue(b.toldEmpty);
    }

    @Test
    void accountMissingKeysAreDefaultsAndIntegersAreAccepted() {
        AiUsageBook.Account d = AiUsageStore.fromMap(Map.of());
        assertNull(d.month);
        assertNull(d.guestDay);
        assertEquals(0, d.usedMonth);
        assertEquals(0, d.purchased);
        assertFalse(d.starterGranted);
        assertFalse(d.toldEmpty);
        // YAML hands back Integer for small numbers.
        AiUsageBook.Account i = AiUsageStore.fromMap(Map.of("purchased", 5, "usedMonth", 7));
        assertEquals(5, i.purchased);
        assertEquals(7, i.usedMonth);
        assertEquals(0, AiUsageStore.fromMap(null).usedMonth);
    }

    @Test
    void accountSurvivesYamlText() {
        AiUsageBook.Account a = new AiUsageBook.Account();
        a.month = "2026-12";
        a.purchased = 3_000_000_000L; // larger than an int
        YamlConfiguration yc = new YamlConfiguration();
        yc.createSection("x", AiUsageStore.toMap(a));
        try {
            YamlConfiguration back = new YamlConfiguration();
            back.loadFromString(yc.saveToString());
            AiUsageBook.Account b = AiUsageStore.fromMap(back.getConfigurationSection("x").getValues(false));
            assertEquals(3_000_000_000L, b.purchased);
            assertEquals("2026-12", b.month);
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void blankAccountIsNotWorthSaving() {
        AiUsageBook.Account a = new AiUsageBook.Account();
        a.month = "2026-12";
        a.guestDay = "2026-12-13";
        assertTrue(AiUsageStore.isBlank(a));
        a.purchased = 1;
        assertFalse(AiUsageStore.isBlank(a));
    }

    // ---- money formatting ----

    @Test
    void moneyFormatting() {
        assertEquals("$0.00", AiUsageStore.formatMoney(0));
        assertEquals("$5.00", AiUsageStore.formatMoney(5_000_000));
        assertEquals("$1.23", AiUsageStore.formatMoney(1_234_567));
        assertEquals("$0.05", AiUsageStore.formatMoney(50_000));
        assertEquals("$0.01", AiUsageStore.formatMoney(10_000));
        assertEquals("$0.0015", AiUsageStore.formatMoney(1_500));
        assertEquals("$0.0001", AiUsageStore.formatMoney(100));
        assertEquals("$0.0099", AiUsageStore.formatMoney(9_900));
    }

    @Test
    void resetDateText() {
        assertEquals("1 January", AiUsageStore.formatResetDate(AiUsageBook.resetDate(LocalDate.of(2026, 12, 13))));
        assertEquals("1 July", AiUsageStore.formatResetDate(LocalDate.of(2027, 7, 1)));
    }

    // ---- credit log line ----

    @Test
    void creditLogLineHasAllFieldsAndNoTabsInNote() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        String line = AiUsageStore.creditLogLine(Instant.parse("2026-12-13T10:00:00Z"), "CONSOLE", "add",
                "Bob", id, 5_000_000, 6_500_000, "thanks\twith\nbreak");
        assertEquals("2026-12-13T10:00:00Z\tCONSOLE\tadd\tBob\t00000000-0000-0000-0000-000000000001"
                + "\t$5.00\t$6.50\tthanks with break", line);
    }

    // ---- settings from config ----

    @Test
    void settingsFromConfigSection() throws Exception {
        YamlConfiguration yc = new YamlConfiguration();
        yc.loadFromString("Usage:\n  Price_In_Per_Million: 1.5\n  Price_Out_Per_Million: 3\n"
                + "  Tiers:\n    Tier1: 5.0\n    tier2: 10\n  Guest_Daily_Share: 0.5\n  Starter_Credit: 2\n");
        AiUsageBook.Settings s = AiUsageStore.settingsFrom(yc.getConfigurationSection("Usage"));
        assertEquals(1.5, s.priceInPerMillion);
        assertEquals(3.0, s.priceOutPerMillion);
        assertEquals(0.5, s.guestDailyShare);
        assertEquals(2.0, s.starterCredit);
        assertEquals(5.0, s.tierAllowance.get("tier1"));
        assertEquals(10.0, s.tierAllowance.get("tier2"));
        AiUsageBook.Settings d = AiUsageStore.settingsFrom(null);
        assertEquals(0.2, d.guestDailyShare);
        assertTrue(d.tierAllowance.isEmpty());
    }

    @org.junit.jupiter.api.Test
    void tiersCanBeFullyDefinedByTheHost() {
        org.bukkit.configuration.file.YamlConfiguration y = new org.bukkit.configuration.file.YamlConfiguration();
        y.set("Tiers.Supporter.Allowance", 7.5);
        y.set("Tiers.Supporter.Permission", "group.supporter");
        y.set("Tiers.Supporter.Membership_Titles", java.util.List.of("Gold Tier", " Founders "));
        y.set("Tiers.Big Spender.Allowance", 20.0);
        y.set("Tiers.old", 3.0);

        AiUsageBook book = new AiUsageBook(AiUsageStore.settingsFrom(y));
        org.junit.jupiter.api.Assertions.assertEquals(7_500_000, book.allowance("supporter"));
        org.junit.jupiter.api.Assertions.assertEquals(20_000_000, book.allowance("big spender"));
        org.junit.jupiter.api.Assertions.assertEquals(3_000_000, book.allowance("old"));

        java.util.Map<String, String> perms = AiUsageStore.tierPermissionsFrom(y);
        org.junit.jupiter.api.Assertions.assertEquals("group.supporter", perms.get("supporter"));
        org.junit.jupiter.api.Assertions.assertEquals("accidentprone.nanny.tier.big_spender", perms.get("big spender"));
        org.junit.jupiter.api.Assertions.assertEquals("accidentprone.nanny.tier.old", perms.get("old"));

        java.util.Map<String, String> titles = AiUsageStore.membershipTitlesFrom(y);
        org.junit.jupiter.api.Assertions.assertEquals("supporter", titles.get("gold tier"));
        org.junit.jupiter.api.Assertions.assertEquals("supporter", titles.get("founders"));
        org.junit.jupiter.api.Assertions.assertEquals(2, titles.size());
        org.junit.jupiter.api.Assertions.assertTrue(AiUsageStore.tierPermissionsFrom(null).isEmpty());
    }
}
