package com.storynook.nanny.tasks;

import com.storynook.nanny.ChangeDelayWiring;
import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Event_Listeners.Changing;
import com.storynook.Event_Listeners.DiaperPail;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyAwarenessHelper;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyPolicy;
import com.storynook.nanny.SelfChangeRule;
import com.storynook.nanny.SupplyPolicy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Care task: change a little's diaper when wetness or fullness exceeds the
 * change threshold (or both at 100/100 when the little is under diaper
 * punishment). Priority 90 + 20 severity bonus when at 100/100.
 *
 * <p>Extracted from {@code NannyCareEngine.doChange}. See spec
 * docs/superpowers/specs/2026-05-16-nanny-task-dispatch-design.md.
 *
 * <p><b>Test seam:</b> the {@code Plugin} reference is held only to forward
 * to {@link Plugin#getPlayerStats(java.util.UUID)} inside evaluate() / act().
 * Production wires it as the real plugin; unit tests can supply a stub via
 * {@link #ChangeTask(java.util.function.Function, NannyCareEngine, Plugin)}.
 */
public final class ChangeTask implements NannyTask {

    private final java.util.function.Function<java.util.UUID, PlayerStats> statsLookup;
    private final NannyCareEngine engine;
    private final Plugin plugin;

    public ChangeTask(Plugin plugin, NannyCareEngine engine) {
        this(plugin == null ? uuid -> null : plugin::getPlayerStats, engine, plugin);
    }

    /** Test-only constructor — supply a custom stats resolver. */
    public ChangeTask(java.util.function.Function<java.util.UUID, PlayerStats> statsLookup,
                      NannyCareEngine engine, Plugin plugin) {
        this.statsLookup = statsLookup;
        this.engine = engine;
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "change";
    }

    /** Putting a little back in what she chose: above equip (65), below every real need. */
    static final int PUT_BACK_PRIORITY = 72;

    /** The type she wants the little put back in, or -1 when nothing is wanted (or they already wear it). */
    private static int restoreWanted(NannyData data, Player little, PlayerStats stats) {
        int wanted = data.restoreWanted(little.getUniqueId(), System.currentTimeMillis());
        if (wanted < 0) return -1;
        if (stats.getUnderwearType() >= wanted || stats.isDiaperPunishment()) {
            data.clearRestore(little.getUniqueId());
            return -1;
        }
        return wanted;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        // Keep the latch alive while a timed change is in flight so the
        // arbiter doesn't drop us mid-change for the same little. The boost
        // is large enough to win against the post-change "clean" state of
        // the same task on the next tick.
        if (Changing.isNannyChangeInProgress(little.getUniqueId())) {
            return new Candidate(115, little, little.getLocation(), "change");
        }

        PlayerStats stats = statsLookup.apply(little.getUniqueId());
        if (stats == null) return null;

        boolean needsChange;
        if (stats.isDiaperPunishment()) {
            needsChange = stats.getDiaperWetness() >= 100 && stats.getDiaperFullness() >= 100;
        } else if (engine == null) {
            // Test-only path: engine not wired; fall back to bare threshold check.
            needsChange = stats.getDiaperWetness() >= 70 || stats.getDiaperFullness() >= 70;
        } else {
            // Refusal gate: honors per-little refusal state and mood-configured unlock condition.
            needsChange = engine.shouldChangeLittle(data, stats, little);
        }
        // Stuck on a hyper mess: only a change frees them, so she never waits for more (not even
        // during a diaper punishment, which otherwise wants the diaper wet AND messy first).
        // Strict and Warden: a laxative at work is left to fill the diaper, and a little who has
        // just got stuck is left sitting there for a while (see HyperMessWait).
        // A little who swapped what she chose for something lighter is put back in it (see SelfChangeRule).
        boolean putBack = restoreWanted(data, little, stats) >= 0;
        if (waitingOnHyperMess(data, stats, little)) {
            notePutBack(data, little, putBack ? SelfChangeRule.putBackBlocker(true, false, false) : null);
            return null;
        }
        if (!needsChange && stuck(little)) needsChange = true;
        // She finds out that an ordinary change is due by checking (see DiaperCheckTask). What she
        // notices without looking (it leaks, the little is stuck, a rash has formed) and a diaper
        // punishment (it wants 100/100) are not held back; with the toggle off she just knows.
        if (needsChange && engine != null && !stats.isDiaperPunishment() && mustCheckFirst(data, stats, little)) {
            needsChange = false;
        }
        // The delayed change (a punishment): she waits an extra while before the change; a hyper mess,
        // a formed rash and a change by hand are not held back (see ChangeDelay). A put-back is not delayed.
        if (plugin != null && engine != null
                && ChangeDelayWiring.waitMs(plugin, data, stats, little, needsChange, stuck(little)) > 0) {
            needsChange = false;
        }
        if (!needsChange && !putBack) {
            notePutBack(data, little, null);
            return null;
        }

        // A mood with provided supplies never runs out: she conjures one (see act()).
        if (data.isOutOf("diapers") && !canProvide(data)) {
            notePutBack(data, little, putBack ? SelfChangeRule.putBackBlocker(false, true, false) : null);
            return null;
        }
        notePutBack(data, little, null);
        int priority = 90;
        if (stats.getDiaperWetness() >= 100 || stats.getDiaperFullness() >= 100) priority += 20;
        if (!needsChange) priority = SelfChangeRule.putBackPriority(data.getMoodTier());

        return new Candidate(priority, little, little.getLocation(), "change");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        // Already running for this little — keep the latch, wait for the
        // timer callback to finish the work.
        if (Changing.isNannyChangeInProgress(little.getUniqueId())) {
            return Result.CONTINUE;
        }

        PlayerStats stats = statsLookup.apply(little.getUniqueId());
        if (stats == null) return Result.FAIL_RETRY;

        com.storynook.nanny.NannyInventoryManager inv = engine.getInventoryManager();
        // Provided supplies (stricter moods): decide before anything is taken from her.
        // Crafting from her own materials counts as an own diaper.
        // The type she wants the little put back in (-1: an ordinary change). Her own diapers count
        // only when one is at least that type; otherwise a mood with provided supplies conjures the
        // exact type rather than put the little in something lighter than she chose.
        final int wantedType = data.restoreWanted(little.getUniqueId(), System.currentTimeMillis());
        boolean hasOwn = inv.countAvailable(data, com.storynook.nanny.NannyInventoryManager::isCleanDiaper) > 0;
        boolean ownFits = hasOwn && (wantedType < 0 || inv.countAvailable(data,
                com.storynook.nanny.NannyInventoryManager.cleanDiaperAtLeast(wantedType)) > 0);
        ItemStack craftedOwn = null;
        if (!hasOwn) {
            craftedOwn = inv.tryCraftDiaper(data);
            hasOwn = craftedOwn != null;
            ownFits = hasOwn && (wantedType < 0 || wantedType <= 2);   // a crafted diaper is a plain diaper
        }
        SupplyPolicy.Source source = NannyCareEngine.supplySourceOrDefault(
                engine, data, little, ownFits, Capability.BINDING_LEGGINGS);
        final boolean provided = source == SupplyPolicy.Source.PROVIDED
                || source == SupplyPolicy.Source.PROVIDED_HARSH;
        final boolean harsh = source == SupplyPolicy.Source.PROVIDED_HARSH;
        ItemStack cleanDiaper;
        String harshKind = "";
        if (provided) {
            if (craftedOwn != null) inv.storeOrDrop(data, craftedOwn, null);
            cleanDiaper = engine.conjureDiaper(harsh, little, data, wantedType);
            if (harsh) harshKind = String.valueOf(engine.harshDiaperKind(cleanDiaper));
        } else {
            ItemStack preferred = wantedType >= 0
                    ? inv.takeOne(data, com.storynook.nanny.NannyInventoryManager.cleanDiaperAtLeast(wantedType)) : null;
            if (preferred != null && craftedOwn != null) inv.storeOrDrop(data, craftedOwn, null);
            cleanDiaper = preferred != null ? preferred : craftedOwn != null ? craftedOwn
                    : inv.takeOne(data, com.storynook.nanny.NannyInventoryManager::isCleanDiaper);
            // An ordinary change gets a plain diaper. An "evil" Nanny who is allowed to bind slips a
            // cursed one in now and then.
            boolean mayCurse = data.getCraftingMode() == NannyData.CraftingMode.EVIL
                    && com.storynook.nanny.NannyPolicy.allows(data, Capability.BINDING_LEGGINGS);
            cleanDiaper = mayCurse && java.util.concurrent.ThreadLocalRandom.current()
                        .nextInt(com.storynook.nanny.NannyInventoryManager.EVIL_CURSE_ONE_IN) == 0
                    ? com.storynook.nanny.NannyInventoryManager.withCurse(cleanDiaper)
                    : com.storynook.nanny.NannyInventoryManager.withoutCurse(cleanDiaper);
        }
        if (com.storynook.debug.TestEvents.isEnabled()) {
            if (harsh) {
                com.storynook.debug.TestEvents.event("nanny_supply", little.getName(),
                        "task", id(), "source", source.name(), "harsh", harshKind);
            } else {
                com.storynook.debug.TestEvents.event("nanny_supply", little.getName(),
                        "task", id(), "source", source.name());
            }
        }
        if (cleanDiaper == null) {
            if (wantedType >= 0) notePutBack(data, little, "she has no clean diaper to put on and no provided supplies");
            engine.warnLowSupplies(data, little, "diapers");
            return Result.FAIL_RETRY;
        }
        final String supplyDetail = provided ? (harsh ? " provided_harsh:" + harshKind : " provided") : "";

        // Snapshot pre-change state for the soiled-pail item and the event
        // log. Captured BEFORE the timer starts so the soiled stand-in
        // reflects what the little was wearing when the change began.
        final int preType = stats.getUnderwearType();
        final int preWet  = (int) stats.getDiaperWetness();
        final int preMess = (int) stats.getDiaperFullness();
        final int preRash = (int) stats.getRashPoints();

        // Phase 5a: unlock armor for the duration so applyChange + the
        // leggings-slot mutation don't trip ArmorLockListener. Relock in
        // both the success and cancel callbacks — the unlock should be
        // reverted whether or not the change completed.
        final boolean hadLockingPants = com.storynook.nanny.LockWiring.wearsLockingPants(plugin, little);
        final Boolean wasLocked = data.getLockedArmor().get(little.getUniqueId());
        final boolean armorLockingActive = NannyPolicy.allows(data, Capability.ARMOR_LOCK)
                && wasLocked != null && wasLocked;
        if (armorLockingActive) {
            data.getLockedArmor().put(little.getUniqueId(), false);
        }

        final com.storynook.nanny.NannyInventoryManager invFinal = inv;
        final ItemStack cleanDiaperFinal = cleanDiaper;

        Runnable onSuccess = () -> {
            PlayerStats nowWearing = statsLookup.apply(little.getUniqueId());
            if (nowWearing != null) data.setPutInType(little.getUniqueId(), nowWearing.getUnderwearType());
            ItemStack soiled = Changing.createDirtyDiaperItem(little, preType, preWet, preMess, preRash);
            if (soiled != null) {
                ItemStack soiledLeft = invFinal.addToPersonalInventory(data, soiled);
                if (soiledLeft != null) {
                    boolean pailed = DiaperPail.deposit(little.getLocation(), 30.0, soiledLeft);
                    if (!pailed) {
                        java.util.Map<Integer, ItemStack> leftover = little.getInventory().addItem(soiledLeft);
                        for (ItemStack drop : leftover.values()) {
                            little.getWorld().dropItemNaturally(little.getLocation(), drop);
                        }
                    }
                }
            }
            if (soiled == null) {
                // Clean or only lightly used: nothing for a pail. It goes back to the little (at their
                // feet if their inventory is full), as when a player changes them.
                ItemStack back = Changing.createCleanReturnItem(preType, preWet, preMess);
                if (back != null) {
                    java.util.Map<Integer, ItemStack> left = little.getInventory().addItem(back);
                    for (ItemStack drop : left.values()) {
                        little.getWorld().dropItemNaturally(little.getLocation(), drop);
                    }
                }
            }
            nanny.faceLocation(little.getEyeLocation());
            engine.carryLocks(data, little, hadLockingPants);   // the pants come off for the change and go back on; the locks are her saved orders
            if (armorLockingActive) {
                data.getLockedArmor().put(little.getUniqueId(), true);
                data.markDirty();
            }
            NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.CHANGED_WARD, little.getUniqueId(),
                        "wetness=" + preWet + " fullness=" + preMess + supplyDetail);
            }
            engine.speakPostAction(little, "changed_ward");
            NannyAwarenessHelper.onChangeSucceeded(plugin, data, little.getUniqueId());
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("change",
                        com.storynook.debug.TestNames.of(little),
                        "by", "nanny");
            }
        };

        Runnable onCancel = () -> {
            // Return the unused clean diaper so it isn't lost (never a provided one:
            // generated items must not enter her inventory).
            if (!provided) invFinal.storeOrDrop(data, cleanDiaperFinal, null);
            if (armorLockingActive) {
                data.getLockedArmor().put(little.getUniqueId(), true);
            }
            NannyAwarenessHelper.onChangeInterrupted(plugin, data, little);
        };

        boolean started = Changing.startNannyTimedChange(
                nanny.getNpcEntity(), little, cleanDiaperFinal, onSuccess, onCancel);
        if (!started) {
            // Race with another tick / another Nanny. Hand the diaper back
            // and let the in-flight timer run.
            if (!provided) invFinal.storeOrDrop(data, cleanDiaperFinal, null);
            if (armorLockingActive) {
                data.getLockedArmor().put(little.getUniqueId(), true);
            }
        }
        return Result.CONTINUE;
    }

    /** The last put-back reason logged per (Nanny, little): logged once, again only when it changes; null clears. */
    private static final java.util.Map<String, String> lastPutBackWhy = new java.util.concurrent.ConcurrentHashMap<>();

    private void notePutBack(NannyData data, Player little, String why) {
        String key = data.getNannyUUID() + ":" + little.getUniqueId();
        if (why == null) {
            lastPutBackWhy.remove(key);
            return;
        }
        if (why.equals(lastPutBackWhy.put(key, why))) return;
        if (plugin != null) {
            plugin.getLogger().info("[Discipline] " + little.getName() + " (" + data.getName()
                    + ") cannot put them back: " + why);
        }
    }

    private boolean canProvide(NannyData data) {
        return plugin != null && plugin.isProvidedSuppliesEnabled() && data.getMoodTier() != null
                && plugin.getProvidedSuppliesMoods().contains(data.getMoodTier().name());
    }

    /** Whether she has to look at this little before she changes them (see DiaperCheckWiring#mustCheckFirst). */
    private boolean mustCheckFirst(NannyData data, PlayerStats stats, Player little) {
        com.storynook.nanny.DiaperCheckWiring checks = engine.getDiaperChecks();
        return checks != null && plugin != null && checks.mustCheckFirst(data, little, stats);
    }

    private static boolean stuck(Player little) {
        try {
            com.storynook.Plugin p = org.bukkit.plugin.java.JavaPlugin.getPlugin(com.storynook.Plugin.class);
            return p.getHypermessManager() != null && p.getHypermessManager().isStuck(little);
        } catch (RuntimeException | LinkageError e) {
            return false;   // unit tests have no plugin
        }
    }

    private static boolean waitingOnHyperMess(NannyData data, PlayerStats stats, Player little) {
        try {
            com.storynook.Plugin p = org.bukkit.plugin.java.JavaPlugin.getPlugin(com.storynook.Plugin.class);
            return com.storynook.nanny.HyperMessWait.waiting(p, data, stats, little);
        } catch (RuntimeException | LinkageError e) {
            return false;   // unit tests have no plugin
        }
    }
}
