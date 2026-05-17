package com.storynook.nanny.tasks.carry;

/**
 * Phase of an in-flight carry — see CarryTask state machine.
 */
public enum CarryPhase {
    SEEKING_WARD,
    MOUNTED,
    DEPOSITING
}
