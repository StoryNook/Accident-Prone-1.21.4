package com.storynook.nanny.tasks.carry;

import java.util.UUID;

/**
 * Per-Nanny carry state. Mutable on purpose — fields are updated as the
 * state machine advances. Lifetime is bounded by the carry; cleared on
 * DEPOSITING success or on cleanup.
 */
public final class ActiveCarry {

    public final UUID littleUUID;
    public final CarryDestination destination;
    public final long startedAtMillis;

    public CarryDestination.Target target;
    public CarryPhase phase;
    public int regrabCount;
    public long lastTargetRecheckMillis;
    /** Throttle marker for the MOUNTED-phase diagnostic log line. */
    public long lastMountedLogMillis;
    /** When the little's head cell became solid (0 = it is free); see {@link CarryComfort}. */
    public long headBlockedSince;
    /** How many times this carry has tried its route again because the little's head was stuck. */
    public int repaths;

    public ActiveCarry(UUID littleUUID, CarryDestination destination,
                       CarryDestination.Target target, long startedAtMillis) {
        this.littleUUID = littleUUID;
        this.destination = destination;
        this.target = target;
        this.startedAtMillis = startedAtMillis;
        this.phase = CarryPhase.SEEKING_WARD;
        this.regrabCount = 0;
        this.lastTargetRecheckMillis = 0L;
        this.lastMountedLogMillis = 0L;
    }
}
