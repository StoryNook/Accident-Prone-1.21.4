package com.storynook.nanny;

import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * A Strict or Warden Nanny and a little with the sagging diaper on: while a laxative is working she
 * does not change them, so the diaper can fill until they are stuck; once stuck she leaves them
 * there for a while before the change; and she says what she is doing each time.
 */
public final class HyperMessWait {

    private HyperMessWait() {}

    /** NONE: the ordinary rules. BUILDING: no change yet. HELD: stuck, and left there. RELEASE: time to change. */
    public enum State { NONE, BUILDING, HELD, RELEASE }

    private static final Map<UUID, Long> STUCK_SINCE = new ConcurrentHashMap<>();
    private static final Set<UUID> SAID_BUILDING = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> SAID_HELD = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> SAID_RELEASE = ConcurrentHashMap.newKeySet();
    private static final Random RANDOM = new Random();

    /** The rule itself, apart from the server. */
    public static State decide(boolean sternMood, boolean sagOn, boolean stuck, long stuckForMs,
                               boolean laxativeWorking, double fullness, long holdMs) {
        if (!sternMood || !sagOn) return State.NONE;
        if (stuck) return stuckForMs < holdMs ? State.HELD : State.RELEASE;
        return laxativeWorking && fullness > 0 ? State.BUILDING : State.NONE;
    }

    /** Where this little stands with this Nanny right now. She speaks the first time a state is reached. */
    public static State check(Plugin plugin, NannyData data, PlayerStats stats, Player little) {
        try {
            if (plugin == null || data == null || stats == null || little == null) return State.NONE;
            UUID id = little.getUniqueId();
            NannyData.MoodTier mood = data.getMoodTier();
            boolean stern = mood == NannyData.MoodTier.STRICT || mood == NannyData.MoodTier.WARDEN;
            boolean sagOn = com.storynook.hypermess.SagDriver.on(plugin, stats);
            boolean stuck = plugin.getHypermessManager() != null && plugin.getHypermessManager().isStuck(little);
            long now = System.currentTimeMillis();
            long stuckFor = 0L;
            if (stuck) stuckFor = now - STUCK_SINCE.computeIfAbsent(id, k -> now);
            else STUCK_SINCE.remove(id);
            boolean lax = stats.getLaxEffectDuration() > 0 || stats.getLaxEffectDelay() > 0;
            long holdMs = Math.max(10, Math.min(600,
                    plugin.getConfig().getInt("Nanny.Hypermess_Hold_Seconds", 90))) * 1000L;
            State state = decide(stern, sagOn, stuck, stuckFor, lax, stats.getDiaperFullness(), holdMs);
            switch (state) {
                case BUILDING -> { if (SAID_BUILDING.add(id)) say(plugin, data, little, mood, BUILDING_STRICT, BUILDING_WARDEN); }
                case HELD -> { if (SAID_HELD.add(id)) say(plugin, data, little, mood, HELD_STRICT, HELD_WARDEN); }
                case RELEASE -> { if (SAID_RELEASE.add(id)) say(plugin, data, little, mood, RELEASE_STRICT, RELEASE_WARDEN); }
                default -> { SAID_BUILDING.remove(id); SAID_HELD.remove(id); SAID_RELEASE.remove(id); }
            }
            if (state != State.NONE && com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("nanny_hypermess_wait", little.getName(), "state", state.name());
            }
            return state;
        } catch (RuntimeException e) {
            return State.NONE;
        }
    }

    /** True while she is deliberately not changing (or moving) this little. */
    public static boolean waiting(Plugin plugin, NannyData data, PlayerStats stats, Player little) {
        State s = check(plugin, data, stats, little);
        return s == State.BUILDING || s == State.HELD;
    }

    private static final String[] BUILDING_STRICT = {
        "No change yet, {name}. That laxative has more to do. We'll see how far it goes.",
        "You'll stay as you are for now, {name}. You're not finished, and we both know it.",
    };
    private static final String[] BUILDING_WARDEN = {
        "You'll stay in that until it can hold no more, {name}. I'm in no hurry.",
        "No change. Keep filling it, {name}. I want to see how far it sags before you can't walk.",
    };
    private static final String[] HELD_STRICT = {
        "There. Too full to move. Sit in it a while and think, {name}.",
        "Now you're stuck, {name}. You can stay put until I decide you've had long enough.",
    };
    private static final String[] HELD_WARDEN = {
        "Look at you, {name}. Stuck on your own mess. You can stay right there for now.",
        "Can't move, can you, {name}? Good. Sit in it. I'll come when I choose to.",
    };
    private static final String[] RELEASE_STRICT = {
        "That's long enough, {name}. Hold still and I'll change you.",
        "All right, {name}. Lesson over. Let's get you out of that.",
    };
    private static final String[] RELEASE_WARDEN = {
        "I've seen enough, {name}. Hold still.",
        "Enough sitting in it, {name}. Don't move while I deal with you.",
    };

    private static void say(Plugin plugin, NannyData data, Player little, NannyData.MoodTier mood,
                            String[] strict, String[] warden) {
        try {
            String[] lines = mood == NannyData.MoodTier.WARDEN ? warden : strict;
            String line = lines[RANDOM.nextInt(lines.length)].replace("{name}", little.getName());
            NannyChatEngine chat = plugin.getNannyManager() == null ? null : plugin.getNannyManager().getChatEngine();
            if (chat != null) chat.sayPlain(data, little, line);
        } catch (RuntimeException e) {
            // a line is never worth an error
        }
    }
}
