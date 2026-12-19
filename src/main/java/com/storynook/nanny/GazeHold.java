package com.storynook.nanny;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps track of which Nannies have had Citizens' "look at the nearest player" switched off
 * because their task wants her eyes on her work (the crafting table). Each care tick says
 * whether she should hold her gaze; this answers what to do about the switch, so it is always
 * put back the tick the task stops, is replaced or has nothing left to do.
 */
public final class GazeHold {

    /** What the caller has to do with the LookClose switch. */
    public enum Action { NONE, SUPPRESS, RESTORE }

    private final Set<UUID> held = ConcurrentHashMap.newKeySet();

    /** Call once per care tick per Nanny with whether her task wants her gaze held. */
    public Action update(UUID nanny, boolean wantHold) {
        if (nanny == null) return Action.NONE;
        if (wantHold) return held.add(nanny) ? Action.SUPPRESS : Action.NONE;
        return held.remove(nanny) ? Action.RESTORE : Action.NONE;
    }

    /** She despawned: nothing to restore (a respawned NPC starts with LookClose on). */
    public void forget(UUID nanny) {
        if (nanny != null) held.remove(nanny);
    }

    public boolean isHeld(UUID nanny) {
        return nanny != null && held.contains(nanny);
    }
}
