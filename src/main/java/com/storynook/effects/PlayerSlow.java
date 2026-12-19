package com.storynook.effects;

import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Bukkit side of {@link SlowHold}: the only code that adds or removes the plugin's Slowness. */
public final class PlayerSlow {
    private PlayerSlow() {}

    private static final SlowHold HOLD = new SlowHold();

    /** Registers (amplifier &gt;= 0) or clears (negative) a reason, then brings the effect in line. */
    public static void set(Player p, String reason, int amplifier) {
        HOLD.set(p.getUniqueId(), reason, amplifier);
        reconcile(p);
    }

    public static void clear(Player p, String reason) {
        set(p, reason, -1);
    }

    public static void reconcile(Player p) {
        PotionEffect cur = p.getPotionEffect(PotionEffectType.SLOWNESS);
        SlowHold.Action a = HOLD.reconcile(p.getUniqueId(), cur == null ? null : cur.getAmplifier(),
                cur == null ? 0 : cur.getDuration());
        switch (a.kind) {
            case APPLY:
                // Same look as the old diaper slowness: no ambient flag, particles and icon as default.
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, SlowHold.DURATION_TICKS, a.amplifier,
                        false, true, true), true);
                break;
            case REMOVE:
                p.removePotionEffect(PotionEffectType.SLOWNESS);
                break;
            default:
                break;
        }
    }

    public static void forget(Player p) {
        HOLD.forget(p.getUniqueId());
    }
}
