package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The rules of the private "Nanny chat" room, with no Bukkit and no VentureChat in sight so every
 * branch can be unit-tested.
 *
 * <p>One VentureChat channel (the "room channel") carries every Nanny's room. Who actually hears a
 * line is decided here: a room belongs to one Nanny, and only the people who belong to that Nanny
 * (her owner and her littles) and are listening to the channel are in it.
 */
public final class NannyRoomPolicy {

    private NannyRoomPolicy() {}

    // ------------------------------------------------------------------
    // Is the room usable at all?
    // ------------------------------------------------------------------

    public enum Availability {
        AVAILABLE, NO_VENTURECHAT, NAME_EMPTY, SAME_AS_LOCAL, CHANNEL_MISSING
    }

    /**
     * @param ventureChatInstalled VentureChat is loaded
     * @param roomChannel          configured name of the room channel
     * @param roomChannelExists    VentureChat knows a channel with that name
     * @param localChannel         the channel the Nanny normally speaks in ("Local")
     */
    public static Availability availability(boolean ventureChatInstalled, String roomChannel,
                                            boolean roomChannelExists, String localChannel) {
        if (!ventureChatInstalled) return Availability.NO_VENTURECHAT;
        if (roomChannel == null || roomChannel.trim().isEmpty()) return Availability.NAME_EMPTY;
        if (localChannel != null && roomChannel.trim().equalsIgnoreCase(localChannel.trim())) {
            return Availability.SAME_AS_LOCAL;
        }
        if (!roomChannelExists) return Availability.CHANNEL_MISSING;
        return Availability.AVAILABLE;
    }

    /** One plain sentence about the state, used in the console and in the menu. */
    public static String describe(Availability a, String roomChannel) {
        String name = roomChannel == null || roomChannel.trim().isEmpty() ? "Nanny" : roomChannel.trim();
        switch (a) {
            case AVAILABLE:
                return "Nanny chat room is on (VentureChat channel '" + name + "').";
            case NO_VENTURECHAT:
                return "Nanny chat room is off: VentureChat is not installed.";
            case NAME_EMPTY:
                return "Nanny chat room is off: Nanny.Chat.Room.VC_Channel_Name is empty.";
            case SAME_AS_LOCAL:
                return "Nanny chat room is off: Nanny.Chat.Room.VC_Channel_Name ('" + name
                        + "') is the same channel as Nanny.Chat.VC_Channel_Name. Give the room its own channel.";
            case CHANNEL_MISSING:
            default:
                return "Nanny chat room is off: VentureChat has no channel named '" + name
                        + "'. Add it to VentureChat's config.yml (see docs/wiki/nanny.md, 'Nanny chat room').";
        }
    }

    /** Short menu text for the join button when the room cannot be used. */
    public static String unavailableMenuText(String roomChannel) {
        String name = roomChannel == null || roomChannel.trim().isEmpty() ? "Nanny" : roomChannel.trim();
        return "Unavailable — needs VentureChat with a '" + name + "' channel";
    }

    // ------------------------------------------------------------------
    // Which Nanny's room is a player in?
    // ------------------------------------------------------------------

    /**
     * The Nanny whose room this player talks to: the one they picked (if she is still one of theirs),
     * else the nearest of theirs (distances known only for Nannies who are standing in the player's
     * world), else the first of theirs. {@code null} when they belong to no Nanny.
     *
     * @param distances Nanny id to distance in blocks; a Nanny missing from the map is not "near"
     */
    public static UUID roomNanny(UUID chosen, List<UUID> memberOf, Map<UUID, Double> distances) {
        if (memberOf == null || memberOf.isEmpty()) return null;
        if (chosen != null && memberOf.contains(chosen)) return chosen;
        UUID best = null;
        double bestDist = Double.MAX_VALUE;
        if (distances != null) {
            for (UUID id : memberOf) {
                Double d = distances.get(id);
                if (d != null && d < bestDist) {
                    bestDist = d;
                    best = id;
                }
            }
        }
        return best != null ? best : memberOf.get(0);
    }

    /** A player who might hear a room line. */
    public static final class Candidate {
        public final UUID player;
        /** They are listening to the room channel. */
        public final boolean listening;
        /** The Nanny whose room they are in (see {@link #roomNanny}); null when they have none. */
        public final UUID roomNanny;

        public Candidate(UUID player, boolean listening, UUID roomNanny) {
            this.player = player;
            this.listening = listening;
            this.roomNanny = roomNanny;
        }
    }

    /**
     * Who hears a line said in {@code roomNanny}'s room: the speaker (when given) and every candidate who
     * listens to the channel and is in that same room. People of another Nanny, and people with no Nanny,
     * never do.
     */
    public static Set<UUID> audience(UUID roomNanny, UUID speaker, Collection<Candidate> candidates) {
        Set<UUID> out = new HashSet<>();
        if (roomNanny == null) return out;
        if (candidates != null) {
            for (Candidate c : candidates) {
                if (c == null || c.player == null) continue;
                if (c.listening && roomNanny.equals(c.roomNanny)) out.add(c.player);
            }
        }
        if (speaker != null) out.add(speaker);
        return out;
    }

    /**
     * Narrows VentureChat's own recipient set for a room line: only people in the audience stay.
     * A speaker with no Nanny gets an empty result (the line goes nowhere).
     */
    public static Set<UUID> narrow(UUID speakerRoomNanny, UUID speaker,
                                   Collection<Candidate> recipients) {
        if (speakerRoomNanny == null) return new HashSet<>();
        Set<UUID> keep = audience(speakerRoomNanny, null, recipients);
        // The speaker only sees their own line when they would hear the room.
        if (speaker != null && recipients != null) {
            boolean present = false;
            for (Candidate c : recipients) if (c != null && speaker.equals(c.player)) present = true;
            if (present) keep.add(speaker);
        }
        return keep;
    }

    /** Whether the Nanny herself is close enough to hear the room. {@code radius <= 0} means no limit in her world. */
    public static boolean nannyHears(boolean sameWorld, double distance, double radius) {
        if (!sameWorld) return false;
        return radius <= 0 || distance <= radius;
    }

    // ------------------------------------------------------------------
    // Where does a line of hers go?
    // ------------------------------------------------------------------

    public enum Route {
        /** Into her private room. */
        ROOM,
        /** To the listeners of the (non-distance) channel she was answering in. */
        GLOBAL_CHANNEL,
        /** Today's behaviour: the local channel (or nearby players). */
        LOCAL,
        /** She does not say it. */
        SILENT
    }

    /**
     * @param roomAvailable      the room works (VentureChat and its channel are there)
     * @param talksInLocal       owner setting "Talks in Local"
     * @param talksInGlobal      owner setting "Talks in Global"
     * @param globalReplyPending she is answering a message that was said in a non-distance channel
     * @param targetInRoomNow    the little the line is aimed at has the room as their current channel (her room)
     * @param targetCanHearRoom  that little listens to the room (her room)
     */
    public static Route route(boolean roomAvailable, boolean talksInLocal, boolean talksInGlobal,
                              boolean globalReplyPending, boolean targetInRoomNow, boolean targetCanHearRoom) {
        if (roomAvailable && targetInRoomNow) return Route.ROOM;
        if (talksInGlobal && globalReplyPending) return Route.GLOBAL_CHANNEL;
        if (talksInLocal) return Route.LOCAL;
        if (roomAvailable && targetCanHearRoom) return Route.ROOM;
        return Route.SILENT;
    }

    /**
     * Whether she takes part in a message at all, before the reply gate. The caller has already checked
     * that the speaker is within her Local radius (or that it is a room line).
     *
     * <p>A line on a channel without a distance (Global) is "global chat" only when Talks in Global is on
     * (her reply then goes to that channel). With it off, such a line from someone standing near her is
     * treated as nearby chat: she takes part only if Talks in Local is on, and replies the Local way.
     *
     * @param syntheticReachable the plugin's own prompt about a little she could still reach through the room
     */
    public static boolean mayTakePart(boolean roomMessage, boolean globalChannel, boolean talksInLocal,
                                      boolean talksInGlobal, boolean syntheticReachable) {
        if (roomMessage) return true;
        if (globalChannel && talksInGlobal) return true;
        return talksInLocal || syntheticReachable;
    }

    /** True when her reply to this line goes to the whole channel it was said in (only with Talks in Global on). */
    public static boolean repliesToChannel(boolean roomMessage, boolean globalChannel, boolean talksInGlobal) {
        return !roomMessage && globalChannel && talksInGlobal;
    }

    /** Copy helper so callers never hand a live list to the policy from another thread. */
    public static List<UUID> copyOf(Collection<UUID> in) {
        return in == null ? new ArrayList<>() : new ArrayList<>(in);
    }
}
