package com.storynook.nanny;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

import com.storynook.Plugin;
import com.storynook.Integrations.events.ActionId;

import net.citizensnpcs.api.CitizensAPI;

/**
 * Translates gameplay events into score deltas on a {@link BehaviorScoreboard}.
 *
 * <p>Hooked events:
 * <ul>
 *   <li>{@link EntityDamageByEntityEvent} — punch detection on Nanny NPCs.</li>
 *   <li>{@link AsyncPlayerChatEvent} — word-list matching against
 *       naughty_phrases / nice_phrases / compliance_keywords.</li>
 *   <li>{@link PlayerItemConsumeEvent} — water bottle / food consumption.</li>
 * </ul>
 *
 * <p>Word matching is via word-boundary regex (case-insensitive); see
 * {@link #containsAnyPhrase} which is a static pure function for unit testing.
 */
public class BehaviorSignals implements Listener {

    private final Plugin plugin;
    private final BehaviorScoreboard scoreboard;
    private final NannyManager nannyManager;

    private List<String> naughtyPhrases = List.of();
    private List<String> nicePhrases    = List.of();
    private List<String> complianceKeywords = List.of();

    /** Per-(speakerUUID, category) last-fired timestamps for chat throttling. */
    private final Map<String, Long> chatThrottle = new HashMap<>();

    private static final long NAUGHTY_THROTTLE_MS = 30_000L;
    private static final long NICE_THROTTLE_MS    = 60_000L;
    /** Min ms between two punch-response lines from the same Nanny (avoid spam on rapid punches). */
    private static final long PUNCH_SPEAK_THROTTLE_MS = 4_000L;
    /** Per-nanny last-punch-speak timestamp. */
    private final Map<UUID, Long> lastPunchSpeak = new HashMap<>();
    private static final java.util.List<String> NEUTRAL_PUNCH_LINES = java.util.List.of(
            "Ow! That hurt!",
            "Don't you dare hit Nanny!",
            "Hands to yourself, young one.",
            "I am not your punching bag.",
            "That is NOT how we behave."
    );
    private static final java.util.Map<String, String> THREAT_PUNCH_LINES = java.util.Map.of(
            "Try that again and we'll have words.",      "FORCE_FEED_LAXATIVE",
            "If you hit me again you'll be in serious trouble.", "LEASH_WARD"
    );
    private final java.util.Random punchLineRandom = new java.util.Random();
    /** Gate that filters out non-attack arm swings and duplicate punch reports. */
    private final PunchGate punchGate = new PunchGate();

    public BehaviorSignals(Plugin plugin, BehaviorScoreboard scoreboard, NannyManager nannyManager) {
        this.plugin = plugin;
        this.scoreboard = scoreboard;
        this.nannyManager = nannyManager;
        loadWordLists();
    }

    public void loadWordLists() {
        File f = new File(plugin.getDataFolder(), "nanny_behavior_words.yml");
        if (!f.exists()) return;
        FileConfiguration y = YamlConfiguration.loadConfiguration(f);
        naughtyPhrases = y.getStringList("naughty_phrases");
        nicePhrases = y.getStringList("nice_phrases");
        complianceKeywords = y.getStringList("compliance_keywords");
    }

    /** Pure helper: word-boundary regex match against any phrase in the list. */
    public static boolean containsAnyPhrase(String message, List<String> phrases) {
        if (message == null || phrases == null || phrases.isEmpty()) return false;
        String lower = message.toLowerCase();
        for (String phrase : phrases) {
            String quoted = Pattern.quote(phrase.toLowerCase());
            if (Pattern.compile("\\b" + quoted + "\\b").matcher(lower).find()) {
                return true;
            }
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Punch detection
    // -------------------------------------------------------------------------

    /**
     * Primary punch path — Citizens swallows {@code EntityDamageByEntityEvent} and
     * {@code NPCLeftClickEvent} for protected Player NPCs (the Nanny is one), so we
     * detect punches via the arm-swing animation + a 4-block ray-cast for the target.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerAnimation(org.bukkit.event.player.PlayerAnimationEvent event) {
        try {
            if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_enabled"))) return;
            if (!plugin.citizensEnabled) return;
            if (event.getAnimationType() != org.bukkit.event.player.PlayerAnimationType.ARM_SWING) return;
            Player p = event.getPlayer();
            org.bukkit.util.RayTraceResult rtr = p.getWorld().rayTraceEntities(
                    p.getEyeLocation(), p.getEyeLocation().getDirection(), 4.0,
                    e -> e != null && !e.equals(p) && e instanceof org.bukkit.entity.LivingEntity);
            org.bukkit.entity.Entity target = rtr == null ? null : rtr.getHitEntity();
            if (target == null || !CitizensAPI.getNPCRegistry().isNPC(target)) return;
            // The swing packet can arrive in the same tick BEFORE the interact/drop
            // event is processed, so defer one tick: by then a same-tick non-attack
            // mark is in place and the gate rejects it.
            final Player puncher = p;
            final org.bukkit.entity.Entity npc = target;
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    applyPunchScore(puncher, npc, "swing");
                } catch (Throwable t) {
                    plugin.getLogger().warning("[BehaviorSignals] onPlayerAnimation error: "
                            + t.getClass().getSimpleName() + ": " + t.getMessage());
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("[BehaviorSignals] onPlayerAnimation error: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Fallback path for non-protected NPCs (other plugins' Citizens NPCs we might hit). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_enabled"))) return;
        if (!(event.getDamager() instanceof Player)) return;
        if (!plugin.citizensEnabled) return;
        if (!CitizensAPI.getNPCRegistry().isNPC(event.getEntity())) return;
        applyPunchScore((Player) event.getDamager(), event.getEntity(), "damage");
    }

    // -------------------------------------------------------------------------
    // Non-attack arm-swing markers — these actions swing the arm but are NOT
    // punches. LOWEST priority and NOT ignoreCancelled: we must see the action
    // even when another handler cancels it.
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractSwingMarker(org.bukkit.event.player.PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        org.bukkit.event.block.Action action = event.getAction();
        if (action != org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                && action != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        punchGate.markNonAttack(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntitySwingMarker(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        punchGate.markNonAttack(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDropItemSwingMarker(org.bukkit.event.player.PlayerDropItemEvent event) {
        punchGate.markNonAttack(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPlaceSwingMarker(org.bukkit.event.block.BlockPlaceEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        punchGate.markNonAttack(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuitPunchGateCleanup(org.bukkit.event.player.PlayerQuitEvent event) {
        punchGate.forget(event.getPlayer().getUniqueId());
    }

    /** True if the Nanny (given mood + config flag + custom-cap toggles) may
     *  pick from the threat-line pool. CUSTOM requires at least one of the
     *  two threat capabilities to be enabled in customSettings. */
    public static boolean shouldUseThreatPool(NannyData.MoodTier mood, boolean flagOn,
                                              boolean customAllowsLax, boolean customAllowsLeash) {
        if (!flagOn) return false;
        if (mood == null) return false;
        switch (mood) {
            case STRICT:
            case WARDEN:
                return true;
            case CUSTOM:
                return customAllowsLax || customAllowsLeash;
            case SWEET:
            case CARING:
            default:
                return false;
        }
    }

    private static String capToTag(String capName) {
        switch (capName) {
            case "FORCE_FEED_LAXATIVE":  return "laxative";
            case "FORCE_FEED_DIURETIC":  return "diuretic";
            case "LEASH_WARD":           return "leash";
            case "BINDING_LEGGINGS":     return "binding";
            case "LOCKING_PANTS":        return "pants";
            case "HYPNOSIS_USE":         return "hypno";
            case "DIAPER_PUNISHMENT":    return "diaper";
            case "TRAP_USE":             return "trap";
            default:                     return capName.toLowerCase();
        }
    }

    private void applyPunchScore(Player puncher, org.bukkit.entity.Entity npcEntity, String via) {
        for (NannyEntity nanny : nannyManager.getActiveNannies().values()) {
            if (!npcEntity.equals(nanny.getNpcEntity())) continue;
            NannyData data = nanny.getData();
            if (!punchGate.allowPunch(puncher.getUniqueId(), data.getNannyUUID(), System.currentTimeMillis())) return;
            // BASIC threat discharge — if an ArmedThreat is set for this little and not
            // expired, enact it now and discharge instead of picking a punch line.
            NannyData.ArmedThreat threat = data.getArmedThreats().get(puncher.getUniqueId());
            if (threat != null && threat.expiresAtMs > System.currentTimeMillis()
                    && data.getChatTier() == NannyData.ChatTier.BASIC) {
                DisciplineDispatcher dispatcher = nannyManager.getDisciplineDispatcher();
                if (dispatcher != null) {
                    String tag = capToTag(threat.capName);
                    dispatcher.enactFromTag(data, puncher, tag, null);
                    plugin.getIntegrationsBus().fire(puncher,
                            com.storynook.Integrations.events.ActionId.NANNY_THREAT_BOUND, puncher,
                            java.util.Map.of("cap", threat.capName, "source", "basic"));
                }
                data.getArmedThreats().remove(puncher.getUniqueId());
                data.markDirty();
                return;  // discharge happens INSTEAD of the line pick
            }
            int before = scoreboard.getScore(data, puncher.getUniqueId());
            scoreboard.record(data, puncher.getUniqueId(), "nanny_assaulted", -15);
            int after = scoreboard.getScore(data, puncher.getUniqueId());
            plugin.getLogger().info("[BehaviorSignals] punch (" + via + ") -> score "
                    + before + " -> " + after + " on " + data.getName() + " by " + puncher.getName());
            plugin.getIntegrationsBus().fire(puncher, ActionId.NANNY_ASSAULTED, puncher,
                    java.util.Map.of("nanny", data.getNannyUUID().toString()));
            // Visual + audio feedback. Player NPCs ignore EntityEffect.HURT — Paper's
            // playHurtAnimation sends the proper packet for any entity including players,
            // but is not in spigot-api so we call it reflectively.
            try {
                org.bukkit.Location loc = npcEntity.getLocation();
                if (loc.getWorld() != null) {
                    loc.getWorld().playSound(loc, org.bukkit.Sound.ENTITY_PLAYER_HURT, 1.0f, 1.0f);
                    loc.getWorld().spawnParticle(org.bukkit.Particle.DAMAGE_INDICATOR,
                            loc.clone().add(0, 1, 0), 5, 0.2, 0.4, 0.2, 0.0);
                }
                // Knockback — away from puncher, slight upward pop.
                org.bukkit.util.Vector away = npcEntity.getLocation().toVector()
                        .subtract(puncher.getLocation().toVector());
                if (away.lengthSquared() > 0.0001) {
                    away.normalize().multiply(0.5).setY(0.25);
                    npcEntity.setVelocity(away);
                }
                try {
                    float yaw = puncher.getLocation().getYaw();
                    java.lang.reflect.Method m = npcEntity.getClass().getMethod("playHurtAnimation", float.class);
                    m.invoke(npcEntity, yaw);
                } catch (NoSuchMethodException nsm) {
                    // Spigot fallback — no hurt-anim packet API. Sound+particle still fire.
                }
            } catch (Throwable ignored) {}

            // Verbal scold — throttled per-nanny so rapid punches don't spam chat.
            // AI tier: route through the AI as a synthetic chat event so she scolds in character.
            // BASIC tier: random pick from a fixed pool.
            long now = System.currentTimeMillis();
            Long last = lastPunchSpeak.get(data.getNannyUUID());
            if (last == null || (now - last) >= PUNCH_SPEAK_THROTTLE_MS) {
                lastPunchSpeak.put(data.getNannyUUID(), now);
                NannyChatEngine chat = nannyManager.getChatEngine();
                if (chat != null) {
                    if (data.getChatTier() == NannyData.ChatTier.AI) {
                        chat.fireSynthetic(puncher, "*just punched you in the face*");
                    } else {
                        // BASIC tier — pick a line; threat-flagged picks arm a threat for the little.
                        boolean flagOn = Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Threats_Basic_Threat_Detection"));
                        boolean customLax   = data.getCustomSettings().getOrDefault("FORCE_FEED_LAXATIVE", false);
                        boolean customLeash = data.getCustomSettings().getOrDefault("LEASH_WARD", false);
                        boolean useThreatPool = shouldUseThreatPool(data.getMoodTier(), flagOn, customLax, customLeash);

                        if (useThreatPool && punchLineRandom.nextInt(NEUTRAL_PUNCH_LINES.size() + THREAT_PUNCH_LINES.size())
                                >= NEUTRAL_PUNCH_LINES.size()) {
                            // Picked a threat. Use a fresh random sample from the threat map.
                            java.util.List<java.util.Map.Entry<String, String>> entries =
                                    new java.util.ArrayList<>(THREAT_PUNCH_LINES.entrySet());
                            java.util.Map.Entry<String, String> picked = entries.get(punchLineRandom.nextInt(entries.size()));
                            String line = picked.getKey();
                            String capName = picked.getValue();

                            long armMs = ((Number) plugin.getGlobalConfig()
                                    .getOrDefault("Nanny_Threats_Basic_Arm_Duration_Seconds", 60)).longValue() * 1000L;
                            data.getArmedThreats().put(puncher.getUniqueId(),
                                    new NannyData.ArmedThreat(capName, System.currentTimeMillis() + armMs));
                            data.markDirty();
                            chat.speak(nanny, data, line);
                        } else {
                            String line = NEUTRAL_PUNCH_LINES.get(punchLineRandom.nextInt(NEUTRAL_PUNCH_LINES.size()));
                            chat.speak(nanny, data, line);
                        }
                    }
                }
            }
            // Punishment escalation: if the puncher is serving a diaper-punishment
            // from THIS Nanny, react by dosing them with water + laxative. Cooldowns
            // inside triggerPunishmentOverdose prevent spam.
            NannyCareEngine care = nannyManager.getCareEngine();
            if (care != null) care.triggerPunishmentOverdose(data, puncher);

            // Reactive discipline: inject a transient task so the arbiter preempts
            // whatever the Nanny is doing and runs DisciplineDispatcher on the next
            // care tick. TTL=3 (~6s) is enough for the next 40-tick cycle to fire.
            // Priority defaults to 100 + mood modifier (see ReactiveDisciplineTask).
            if (care != null && care.getArbiter() != null) {
                care.getArbiter().injectReactive(data.getNannyUUID(),
                        new com.storynook.nanny.tasks.ReactiveDisciplineTask(
                                plugin, care, data.getNannyUUID(), puncher.getUniqueId(),
                                com.storynook.nanny.tasks.ReactiveDisciplineTask.Severity.MODERATE,
                                "nanny_assaulted"),
                        3);
            }
            return;
        }
    }

    // -------------------------------------------------------------------------
    // Chat sentiment
    // -------------------------------------------------------------------------

    // No ignoreCancelled — VentureChat cancels AsyncPlayerChatEvent and reposts
    // its own VentureChatEvent; we still want to score the speaker's words.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_enabled"))) return;
        Player speaker = event.getPlayer();
        String message = event.getMessage();
        Bukkit.getScheduler().runTask(plugin, () -> handleChatOnMainThread(speaker, message));
    }

    private void handleChatOnMainThread(Player speaker, String message) {
        boolean naughty = containsAnyPhrase(message, naughtyPhrases);
        boolean nice    = containsAnyPhrase(message, nicePhrases);
        if (!naughty && !nice) return;

        int radius = 30;
        Object r = plugin.getGlobalConfig().get("Nanny_Chat_Local_Radius");
        if (r instanceof Number) radius = ((Number) r).intValue();

        for (NannyEntity nanny : nannyManager.getActiveNannies().values()) {
            org.bukkit.Location here = nanny.getLocation();
            if (here == null) continue;
            if (here.getWorld() == null || !here.getWorld().equals(speaker.getWorld())) continue;
            if (here.distanceSquared(speaker.getLocation()) > (double) radius * radius) continue;
            NannyData data = nanny.getData();
            // Speaker relationship gate. Now that VentureChat routing means the
            // Nanny hears chat from anyone in local range (not just owner+littles),
            // we must not score visitors against this Nanny — they aren't her
            // little, and a behavior record for a non-little is meaningless.
            // Owner chat is also unscored: the owner commands the Nanny, the
            // little is the one being judged.
            SpeakerRelationship rel = data.relationshipOf(speaker.getUniqueId());
            if (rel != SpeakerRelationship.LITTLE) continue;
            if (naughty && checkThrottle(speaker.getUniqueId(), "naughty", NAUGHTY_THROTTLE_MS)) {
                int before = scoreboard.getScore(data, speaker.getUniqueId());
                scoreboard.record(data, speaker.getUniqueId(), "chat_naughty", -3);
                int after = scoreboard.getScore(data, speaker.getUniqueId());
                plugin.getLogger().info("[BehaviorSignals] chat naughty -> score "
                        + before + " -> " + after + " on " + data.getName() + " by " + speaker.getName());
                plugin.getIntegrationsBus().fire(speaker, ActionId.BEHAVIOR_NAUGHTY, speaker,
                        java.util.Map.of("delta", -3));
                // Punishment escalation: naughty chat during active diaper-punishment
                // triggers an extra dose. Cooldowns inside the method gate spam.
                NannyCareEngine care = nannyManager.getCareEngine();
                if (care != null) care.triggerPunishmentOverdose(data, speaker);
            }
            if (nice && checkThrottle(speaker.getUniqueId(), "nice", NICE_THROTTLE_MS)) {
                int before = scoreboard.getScore(data, speaker.getUniqueId());
                scoreboard.record(data, speaker.getUniqueId(), "chat_nice", +2);
                int after = scoreboard.getScore(data, speaker.getUniqueId());
                plugin.getLogger().info("[BehaviorSignals] chat nice -> score "
                        + before + " -> " + after + " on " + data.getName() + " by " + speaker.getName());
                plugin.getIntegrationsBus().fire(speaker, ActionId.BEHAVIOR_NICE, speaker,
                        java.util.Map.of("delta", 2));
            }
        }
    }

    private boolean checkThrottle(UUID speaker, String category, long ms) {
        String key = speaker + ":" + category;
        long now = System.currentTimeMillis();
        Long last = chatThrottle.get(key);
        if (last != null && (now - last) < ms) return false;
        chatThrottle.put(key, now);
        return true;
    }

    // -------------------------------------------------------------------------
    // Proactive hydration / feeding
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_enabled"))) return;
        ItemStack item = event.getItem();
        if (item == null) return;
        if (!isWaterOrFood(item)) return;
        Player p = event.getPlayer();
        for (NannyEntity nanny : nannyManager.getActiveNannies().values()) {
            NannyData data = nanny.getData();
            if (!data.getOwnerUUID().equals(p.getUniqueId())
                    && !data.getLittles().contains(p.getUniqueId())) continue;
            scoreboard.record(data, p.getUniqueId(), "proactive_consume", +1);
            plugin.getIntegrationsBus().fire(p, ActionId.BEHAVIOR_NICE, p,
                    java.util.Map.of("delta", 1, "reason", "consume"));
        }
    }

    private boolean isWaterOrFood(ItemStack item) {
        if (item == null) return false;
        if (NannyInventoryManager.isWaterBottle(item)) return true;
        if (NannyInventoryManager.isAnyFood(item)) return true;
        return false;
    }
}
