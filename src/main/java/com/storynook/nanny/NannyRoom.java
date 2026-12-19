package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Plugin;
import com.storynook.nanny.NannyRoomPolicy.Availability;
import com.storynook.nanny.NannyRoomPolicy.Candidate;
import com.storynook.nanny.NannyRoomPolicy.Route;

/**
 * The private "Nanny chat" room, wired to the server: which Nanny a player's room is, who is in it, and
 * where a line of hers goes. The decisions are in {@link NannyRoomPolicy}; this class only gathers the
 * facts. It never names a VentureChat type; the chat plugin sits behind {@link NannyRoomBridge}.
 *
 * <p>Everything here runs on the main thread (the VentureChat listener hops onto it).
 */
public final class NannyRoom {

    private final Plugin plugin;
    private volatile NannyRoomBridge bridge;
    private volatile Availability lastLogged;

    public NannyRoom(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Called once when VentureChat is present. */
    public void setBridge(NannyRoomBridge bridge) {
        this.bridge = bridge;
    }

    public String channelName() {
        Object o = plugin.getGlobalConfig().get("Nanny_Chat_Room_VC_Channel_Name");
        String s = o instanceof String ? ((String) o).trim() : "Nanny";
        return s;
    }

    private String localChannelName() {
        Object o = plugin.getGlobalConfig().get("Nanny_Chat_VC_Channel_Name");
        return o instanceof String ? (String) o : "Local";
    }

    private double radius() {
        Object o = plugin.getGlobalConfig().get("Nanny_Chat_Room_Radius");
        return o instanceof Number ? ((Number) o).doubleValue() : 0;
    }

    /** Checked live (a HashMap lookup in VentureChat), so a VentureChat reload is noticed without a restart. */
    public Availability availability() {
        NannyRoomBridge b = bridge;
        String name = channelName();
        boolean exists = false;
        if (b != null && !name.isEmpty()) {
            try {
                exists = b.channelExists(name);
            } catch (Throwable t) {
                exists = false;
            }
        }
        return NannyRoomPolicy.availability(b != null, name, exists, localChannelName());
    }

    public boolean isAvailable() {
        return availability() == Availability.AVAILABLE;
    }

    /** Menu text for the join button when the room cannot be used. */
    public String unavailableText() {
        return NannyRoomPolicy.unavailableMenuText(channelName());
    }

    /** Logs one clear line about the room (at enable and on /nanny reload). */
    public void refreshAndLog() {
        Availability a = availability();
        String text = NannyRoomPolicy.describe(a, channelName());
        if (a == Availability.AVAILABLE) {
            plugin.getLogger().info("[NannyChat] " + text);
            try {
                if (bridge != null && bridge.channelIsDistanceBound(channelName())) {
                    plugin.getLogger().warning("[NannyChat] The room channel '" + channelName()
                            + "' has a distance in VentureChat: members far apart will not hear each other. "
                            + "Use distance: 0 for it.");
                }
            } catch (Throwable ignored) {
                // only a hint
            }
        } else if (a == Availability.NO_VENTURECHAT) {
            plugin.getLogger().info("[NannyChat] " + text);
        } else {
            plugin.getLogger().warning("[NannyChat] " + text);
        }
        lastLogged = a;
    }

    // ------------------------------------------------------------------
    // Whose room?
    // ------------------------------------------------------------------

    /** The Nanny whose room this player is in (see {@link NannyRoomPolicy#roomNanny}); null with no Nanny. */
    public UUID roomNannyOf(UUID playerId) {
        if (playerId == null) return null;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return null;
        List<UUID> mine = mgr.getLittleToNannies().get(playerId);
        if (mine == null || mine.isEmpty()) return null;
        List<UUID> memberOf = NannyRoomPolicy.copyOf(mine);
        PlayerStats stats = plugin.getPlayerStats(playerId);
        UUID chosen = stats == null ? null : stats.getRoomNanny();
        Map<UUID, Double> distances = null;
        if (memberOf.size() > 1 && (chosen == null || !memberOf.contains(chosen))) {
            distances = distancesTo(playerId, memberOf, mgr);
        }
        return NannyRoomPolicy.roomNanny(chosen, memberOf, distances);
    }

    private Map<UUID, Double> distancesTo(UUID playerId, List<UUID> nannies, NannyManager mgr) {
        Map<UUID, Double> out = new HashMap<>();
        Player p = Bukkit.getPlayer(playerId);
        if (p == null) return out;
        Location at = p.getLocation();
        for (UUID id : nannies) {
            NannyEntity e = mgr.getActiveNannies().get(id);
            if (e == null) continue;
            Location here = e.getLocation();
            if (here == null || here.getWorld() == null || !here.getWorld().equals(at.getWorld())) continue;
            out.put(id, Math.sqrt(here.distanceSquared(at)));
        }
        return out;
    }

    private Candidate candidate(UUID id, NannyRoomBridge b, String channel) {
        return new Candidate(id, b.isListening(id, channel), roomNannyOf(id));
    }

    /**
     * Narrows VentureChat's recipients of a room line. Returns the ids that keep the line; empty when the
     * speaker has no Nanny.
     */
    public Set<UUID> narrow(Player speaker, Collection<Player> recipients) {
        NannyRoomBridge b = bridge;
        if (b == null || speaker == null) return new HashSet<>();
        String channel = channelName();
        UUID speakerRoom = roomNannyOf(speaker.getUniqueId());
        List<Candidate> cands = new ArrayList<>();
        for (Player p : recipients) {
            if (p != null) cands.add(candidate(p.getUniqueId(), b, channel));
        }
        return NannyRoomPolicy.narrow(speakerRoom, speaker.getUniqueId(), cands);
    }

    /** Everyone online who is in this Nanny's room and listening to it right now. */
    public Set<UUID> audienceOf(NannyData data) {
        NannyRoomBridge b = bridge;
        Set<UUID> out = new HashSet<>();
        if (b == null || data == null) return out;
        String channel = channelName();
        List<Candidate> cands = new ArrayList<>();
        Set<UUID> members = new HashSet<>();
        if (data.getOwnerUUID() != null) members.add(data.getOwnerUUID());
        if (data.getLittles() != null) members.addAll(data.getLittles());
        for (UUID id : members) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            cands.add(candidate(id, b, channel));
        }
        return NannyRoomPolicy.audience(data.getNannyUUID(), null, cands);
    }

    /** True when this player's own room is {@code data}'s room. */
    private boolean isHerRoom(NannyData data, UUID playerId) {
        return data.getNannyUUID() != null && data.getNannyUUID().equals(roomNannyOf(playerId));
    }

    /** The player has her room as their current channel. */
    public boolean inHerRoomNow(NannyData data, Player p) {
        NannyRoomBridge b = bridge;
        if (b == null || p == null || data == null || !isAvailable()) return false;
        return b.isInChannel(p.getUniqueId(), channelName()) && isHerRoom(data, p.getUniqueId());
    }

    /** The player listens to her room (without it being their current channel). */
    public boolean hearsHerRoom(NannyData data, Player p) {
        NannyRoomBridge b = bridge;
        if (b == null || p == null || data == null || !isAvailable()) return false;
        return b.isListening(p.getUniqueId(), channelName()) && isHerRoom(data, p.getUniqueId());
    }

    /** Whether the Nanny is near enough to hear the room line of this speaker. */
    public boolean nannyHears(NannyEntity nanny, Player speaker) {
        if (nanny == null || speaker == null) return false;
        Location here = nanny.getLocation();
        Location at = speaker.getLocation();
        if (here == null || here.getWorld() == null || at == null || at.getWorld() == null) return false;
        boolean same = here.getWorld().equals(at.getWorld());
        return NannyRoomPolicy.nannyHears(same, same ? Math.sqrt(here.distanceSquared(at)) : 0, radius());
    }

    /** True when this chat message came in the room channel. */
    public boolean isRoomChannel(String channel) {
        return channel != null && channel.equalsIgnoreCase(channelName());
    }

    // ------------------------------------------------------------------
    // Her lines
    // ------------------------------------------------------------------

    public Route routeFor(NannyData data, Player aimed, boolean globalReplyPending) {
        boolean avail = isAvailable();
        boolean now = avail && inHerRoomNow(data, aimed);
        boolean hears = avail && (now || hearsHerRoom(data, aimed));
        return NannyRoomPolicy.route(avail, data.isTalksInLocal(), data.isTalksInGlobal(),
                globalReplyPending, now, hears);
    }

    /**
     * Whether the plugin's own prompt about this little (event reaction) could still reach them through
     * the room even though she does not talk in Local.
     */
    public boolean canReach(NannyData data, Player little) {
        return little != null && isAvailable()
                && (inHerRoomNow(data, little) || hearsHerRoom(data, little));
    }

    /** Sends her line into her room. Returns who got it, or null when it could not be sent. */
    public Set<UUID> sendToRoom(NannyData data, String line, Player aimed) {
        NannyRoomBridge b = bridge;
        if (b == null) return null;
        Set<UUID> to = audienceOf(data);
        if (aimed != null && aimed.isOnline() && b.isInChannel(aimed.getUniqueId(), channelName())) {
            to.add(aimed.getUniqueId());
        }
        return b.sendToRoom(channelName(), data, line, to);
    }

    public Set<UUID> sendToChannel(String channel, NannyData data, String line, Player primary) {
        NannyRoomBridge b = bridge;
        if (b == null || channel == null) return null;
        return b.sendToChannel(channel, data, line, primary);
    }

    // ------------------------------------------------------------------
    // Join / leave (menu)
    // ------------------------------------------------------------------

    /** The player is in this Nanny's room right now. */
    public boolean isIn(NannyData data, Player p) {
        return inHerRoomNow(data, p);
    }

    /** Makes this Nanny's room the player's room and their current channel. */
    public boolean join(NannyData data, Player p) {
        NannyRoomBridge b = bridge;
        if (b == null || !isAvailable() || data == null || p == null) return false;
        PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
        if (stats != null) stats.setRoomNanny(data.getNannyUUID());
        return b.join(p, channelName());
    }

    public void leave(Player p) {
        NannyRoomBridge b = bridge;
        if (b == null || p == null) return;
        b.leave(p, channelName());
    }

    /** The availability that was last written to the console (for tests and diagnostics). */
    public Availability lastLogged() {
        return lastLogged;
    }
}
