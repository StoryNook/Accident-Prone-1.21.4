package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.NannyPolicy;
import com.storynook.nanny.SupplyPolicy;
import com.storynook.nanny.UnderwearPolicy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Care task: equip a diaper or pull-up on a little who has no absorbent
 * undergarment (underwearType == 0, i.e. plain non-absorbent underwear).
 *
 * <p>Extracted from {@code NannyCareEngine.doEquipDiaper}. Priority 65 —
 * less urgent than hunger/thirst because plain underwear isn't dangerous.
 *
 * <p>Test seam mirrors {@link ChangeTask}.
 */
public final class EquipDiaperTask implements NannyTask {

    private final java.util.function.Function<java.util.UUID, PlayerStats> statsLookup;
    private final NannyCareEngine engine;
    private final Plugin plugin;

    public EquipDiaperTask(Plugin plugin, NannyCareEngine engine) {
        this(plugin == null ? uuid -> null : plugin::getPlayerStats, engine, plugin);
    }

    /** Test-only constructor — supply a custom stats resolver. */
    public EquipDiaperTask(java.util.function.Function<java.util.UUID, PlayerStats> statsLookup,
                           NannyCareEngine engine, Plugin plugin) {
        this.statsLookup = statsLookup;
        this.engine = engine;
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "equip";
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        PlayerStats stats = statsLookup.apply(little.getUniqueId());
        if (stats == null) return null;
        if (stats.getUnderwearType() != 0) return null;
        if (data.isOutOf("diapers")) return null;
        if (staysInUnderwear(data, little, stats)) return null;
        return new Candidate(65, little, little.getLocation(), "equip");
    }

    /**
     * The little has earned plain underwear (see {@link UnderwearPolicy}). Never when a diaper is
     * being forced: a diaper punishment, or a score low enough that her provided supplies would
     * be the harsh diaper (Provided_Supplies.Harsh_Below_Score). A Warden who has run out of her
     * own diapers is not counted as forcing one here, otherwise her threshold could never be met.
     */
    private boolean staysInUnderwear(NannyData data, Player little, PlayerStats stats) {
        UnderwearPolicy.Settings s = UnderwearPolicy.fromConfig(plugin == null ? null : plugin.getGlobalConfig());
        if (!s.enabled()) return false;
        int score = data.getBehaviorScore().getOrDefault(little.getUniqueId(), 0);
        boolean forced = stats.isDiaperPunishment() || harshDiaperForced(data, score);
        boolean stays = UnderwearPolicy.mayStayInUnderwear(s, data.getMoodTier(), score, forced);
        // She lets them stay in underwear: she no longer holds them to the type she last chose.
        if (stays && data.getPutInType(little.getUniqueId()) >= 0) data.clearPutInType(little.getUniqueId());
        return stays;
    }

    private boolean harshDiaperForced(NannyData data, int score) {
        if (plugin == null) return false;
        String mood = data.getMoodTier() == null ? null : data.getMoodTier().name();
        return SupplyPolicy.choose(mood, plugin.isProvidedSuppliesEnabled(), plugin.getProvidedSuppliesMoods(),
                true, score, plugin.getProvidedSuppliesHarshBelowScore(),
                NannyPolicy.allows(data, Capability.BINDING_LEGGINGS)) == SupplyPolicy.Source.PROVIDED_HARSH;
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        NannyInventoryManager inv = engine.getInventoryManager();
        // Provided supplies (stricter moods): decide before anything is taken from her.
        final int wantedType = data.restoreWanted(little.getUniqueId(), System.currentTimeMillis());
        boolean hasOwn = inv.countAvailable(data, NannyInventoryManager::isCleanDiaper) > 0;
        boolean ownFits = hasOwn && (wantedType < 0
                || inv.countAvailable(data, NannyInventoryManager.cleanDiaperAtLeast(wantedType)) > 0);
        ItemStack craftedOwn = null;
        if (!hasOwn) {
            craftedOwn = inv.tryCraftDiaper(data);
            hasOwn = craftedOwn != null;
            ownFits = hasOwn && (wantedType < 0 || wantedType <= 2);
        }
        SupplyPolicy.Source source = NannyCareEngine.supplySourceOrDefault(
                engine, data, little, ownFits, Capability.BINDING_LEGGINGS);
        boolean provided = source == SupplyPolicy.Source.PROVIDED
                || source == SupplyPolicy.Source.PROVIDED_HARSH;
        boolean harsh = source == SupplyPolicy.Source.PROVIDED_HARSH;
        ItemStack diaper;
        String harshKind = "";
        if (provided) {
            if (craftedOwn != null) inv.storeOrDrop(data, craftedOwn, null);
            diaper = engine.conjureDiaper(harsh, little, data, wantedType);
            if (harsh) harshKind = String.valueOf(engine.harshDiaperKind(diaper));
        } else {
            ItemStack preferred = wantedType >= 0
                    ? inv.takeOne(data, NannyInventoryManager.cleanDiaperAtLeast(wantedType)) : null;
            if (preferred != null && craftedOwn != null) inv.storeOrDrop(data, craftedOwn, null);
            diaper = preferred != null ? preferred : craftedOwn != null ? craftedOwn
                    : inv.takeOne(data, NannyInventoryManager::isCleanDiaper);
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
        if (diaper == null) {
            engine.warnLowSupplies(data, little, "diapers");
            return Result.FAIL_RETRY;
        }
        engine.equipReturningWorn(data, little, diaper);
        PlayerStats nowWearing = statsLookup.apply(little.getUniqueId());
        if (nowWearing != null) data.setPutInType(little.getUniqueId(), nowWearing.getUnderwearType());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("change",
                    com.storynook.debug.TestNames.of(little),
                    "by", "nanny_equip");
        }
        nanny.faceLocation(little.getEyeLocation());
        NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
        if (log != null) {
            log.log(NannyEventLog.NannyEventType.EQUIPPED_WARD, little.getUniqueId(),
                    "cmd=" + (diaper.getItemMeta() != null && diaper.getItemMeta().hasCustomModelData()
                            ? diaper.getItemMeta().getCustomModelData() : 0)
                    + (provided ? (harsh ? " provided_harsh:" + harshKind : " provided") : ""));
        }
        engine.speakPostAction(little, "equipped_diaper");
        return Result.DONE;
    }
}
