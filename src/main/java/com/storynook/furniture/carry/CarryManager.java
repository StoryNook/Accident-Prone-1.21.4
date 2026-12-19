package com.storynook.furniture.carry;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import com.storynook.Plugin;

/**
 * Tracks active caregiver↔little carry relationships. The
 * {@link org.bukkit.event.entity.EntityDismountEvent} handler is the single chokepoint that
 * returns the saddle on any dismount cause.
 */
public class CarryManager implements Listener {

    private final Map<UUID, UUID> caregiverToLittle = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> littleToCaregiver = new ConcurrentHashMap<>();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, StruggleState> struggleStates = new ConcurrentHashMap<>();

    private final Plugin plugin;

    /** Production constructor — wires saddle return through the plugin reference. */
    public CarryManager(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Test constructor — pure-data, no Bukkit listeners fire. */
    public CarryManager() {
        this.plugin = null;
    }

    public void recordCarry(UUID caregiver, UUID little) {
        caregiverToLittle.put(caregiver, little);
        littleToCaregiver.put(little, caregiver);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("carry_start",
                    com.storynook.debug.TestNames.of(little),
                    "caregiver", com.storynook.debug.TestNames.of(caregiver));
        }
    }

    public void clearCarry(UUID caregiver) {
        UUID little = caregiverToLittle.remove(caregiver);
        if (little != null) littleToCaregiver.remove(little);
        if (little != null && com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("carry_end",
                    com.storynook.debug.TestNames.of(little),
                    "caregiver", com.storynook.debug.TestNames.of(caregiver));
        }
    }

    public void clearCarryByLittle(UUID little) {
        UUID caregiver = littleToCaregiver.remove(little);
        if (caregiver != null) caregiverToLittle.remove(caregiver);
        if (caregiver != null && com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("carry_end",
                    com.storynook.debug.TestNames.of(little),
                    "caregiver", com.storynook.debug.TestNames.of(caregiver));
        }
    }

    public boolean isCarrying(UUID caregiver) { return caregiverToLittle.containsKey(caregiver); }
    public boolean isBeingCarried(UUID little)  { return littleToCaregiver.containsKey(little); }

    public UUID littleOf(UUID caregiver) { return caregiverToLittle.get(caregiver); }
    public UUID caregiverOf(UUID little) { return littleToCaregiver.get(little); }

    public void setCooldown(UUID caregiver, long endTick) {
        cooldowns.put(caregiver, endTick);
    }

    public boolean isOnCooldown(UUID caregiver, long currentTick) {
        Long end = cooldowns.get(caregiver);
        return end != null && currentTick < end;
    }

    public Map<UUID, UUID> activeCarries() {
        return new HashMap<>(caregiverToLittle);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDismount(EntityDismountEvent event) {
        if (plugin == null) return;
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        if (!(event.getEntity() instanceof Player little)) return;
        UUID caregiverUuid = littleToCaregiver.get(little.getUniqueId());
        if (caregiverUuid == null) return;
        // Off the carrier (set down, shift, pushed): damage cover from the carry ends in about 2 s.
        com.storynook.nanny.tasks.carry.CarryDamageListener.shield()
                .released(little.getUniqueId(), System.currentTimeMillis());

        Player caregiver = Bukkit.getPlayer(caregiverUuid);
        clearCarryByLittle(little.getUniqueId());

        ItemStack saddle = new ItemStack(Material.SADDLE, 1);
        if (caregiver != null) {
            Map<Integer, ItemStack> leftover = caregiver.getInventory().addItem(saddle);
            if (!leftover.isEmpty()) {
                caregiver.getWorld().dropItemNaturally(caregiver.getLocation(), saddle);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleEnter(org.bukkit.event.vehicle.VehicleEnterEvent event) {
        if (plugin == null) return;
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        if (!(event.getEntered() instanceof Player caregiver)) return;
        UUID littleUuid = caregiverToLittle.get(caregiver.getUniqueId());
        if (littleUuid == null) return;
        Player little = Bukkit.getPlayer(littleUuid);
        if (little == null) return;

        // Vanilla will dismount the little when caregiver mounts. Re-add one tick later.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (caregiver.isOnline() && little.isOnline()) {
                caregiver.addPassenger(little);
            }
        }, 1L);
    }

    public StruggleState struggleStateFor(UUID little) {
        return struggleStates.computeIfAbsent(little, k -> new StruggleState());
    }

    @EventHandler
    public void onSneakToggle(org.bukkit.event.player.PlayerToggleSneakEvent event) {
        onStruggleInput(event.getPlayer());
    }

    @EventHandler
    public void onMoveForJump(org.bukkit.event.player.PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (p.getVehicle() == null) return;
        if (event.getFrom().getY() < event.getTo().getY()
            && (event.getTo().getY() - event.getFrom().getY()) > 0.4
            && event.getFrom().getY() == Math.floor(event.getFrom().getY())) {
            onStruggleInput(p);
        }
    }

    private void onStruggleInput(Player little) {
        if (plugin == null) return;
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        if (!isBeingCarried(little.getUniqueId())) return;
        UUID caregiverUuid = littleToCaregiver.get(little.getUniqueId());
        Player caregiver = Bukkit.getPlayer(caregiverUuid);
        if (caregiver == null) return;

        StruggleState s = struggleStateFor(little.getUniqueId());
        long now = System.currentTimeMillis() / 50L;   // approximate ticks (50ms/tick)
        if (s.recordEvent(now)) {
            applyStruggleBurst(caregiver, little);
        }
    }

    private void applyStruggleBurst(Player caregiver, Player little) {
        caregiver.addPotionEffect(new PotionEffect(
            PotionEffectType.SLOWNESS, 100, 1, true, true, true));
        if (caregiver.getVehicle() != null && !(caregiver.getVehicle() instanceof Player)) {
            caregiver.leaveVehicle();
        }
        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks = 0;
            @Override
            public void run() {
                ticks += 20;
                if (ticks > 100) { cancel(); return; }
                if (!little.isOnline()) { cancel(); return; }
                little.setExhaustion(little.getExhaustion() + 0.5f);
                var stats = plugin.getPlayerStats(little.getUniqueId());
                if (stats != null) {
                    stats.setBladder(Math.min(10.0, stats.getBladder() + 0.1));
                    Object messing = plugin.getGlobalConfig().get("Messing");
                    if (messing instanceof Boolean && (Boolean) messing) {
                        stats.setBowels(Math.min(10.0, stats.getBowels() + 0.1));
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }
}
