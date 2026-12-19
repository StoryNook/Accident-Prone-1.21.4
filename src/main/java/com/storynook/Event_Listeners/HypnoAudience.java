package com.storynook.Event_Listeners;

import java.util.Set;
import java.util.UUID;

/**
 * Who a hypnosis trigger word may reach, and which effects may fire (pure Java, unit tested).
 *
 * <p>A word only fires on a player who actually received the line: the chat event's recipient set
 * (or what VentureChat says, or whom a Nanny's line was delivered to). Someone who left the channel,
 * is out of range or never got the line is not touched.
 */
public final class HypnoAudience {

    private HypnoAudience() {}

    /**
     * @param target      the player the word would fire on
     * @param speaker     who said the line ({@code null} for a Nanny, who speaks through code)
     * @param recipients  everyone who received the line; {@code null} or empty means nobody did
     * @param selfTrigger Secret_Menu.Hypno_Self_Trigger: a player's own line may fire their own word
     */
    public static boolean hears(UUID target, UUID speaker, Set<UUID> recipients, boolean selfTrigger) {
        if (target == null || recipients == null || recipients.isEmpty()) return false;
        if (!recipients.contains(target)) return false;
        if (speaker != null && speaker.equals(target) && !selfTrigger) return false;
        return true;
    }

    /**
     * Whether a trigger of this type may fire on this player. Wetting has no switch of its own.
     * Messing needs the server's Messing feature and the player's own messing switch to be on:
     * a player who switched messing off is never messed by a word.
     */
    public static boolean typeAllowed(String type, boolean messingFeatureOn, boolean playerMessingOn) {
        if ("messing".equals(type)) return messingFeatureOn && playerMessingOn;
        return true;
    }

    /**
     * Whether a Nanny may put a word on this little. Permission 0: nobody. 1: caregivers only, and
     * she acts for her owner, so the owner has to be one of the little's caregivers. 2: anyone.
     */
    public static boolean nannyMayHypnotize(int permission, boolean ownerIsCaregiver) {
        if (permission <= 0) return false;
        if (permission == 1) return ownerIsCaregiver;
        return true;
    }
}
