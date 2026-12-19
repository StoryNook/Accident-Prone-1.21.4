package com.storynook.nanny.tasks.carry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class PassengerTeleportTest {

    @Test
    public void resolvesAgainstThePaperApiOnTheTestClasspath() {
        PassengerTeleport.Result r = PassengerTeleport.resolve(name -> {
            try { return Class.forName(name); } catch (ClassNotFoundException e) { throw new IllegalStateException(e); }
        });
        assertTrue(r.available(), String.valueOf(r.reason()));
        assertNotNull(r.handle());
        assertNull(r.reason());
    }

    @Test
    public void degradesCleanlyWhenThePaperClassIsAbsent() {
        PassengerTeleport.Result r = PassengerTeleport.resolve(name -> {
            throw new IllegalStateException("no such class " + name);
        });
        assertFalse(r.available());
        assertNull(r.handle());
        assertTrue(r.reason().contains("missing"), r.reason());
    }

    @Test
    public void degradesWhenTheFlagConstantIsMissing() {
        PassengerTeleport.Result r = PassengerTeleport.resolve(name ->
                name.equals(PassengerTeleport.STATE_CLASS) ? NoRetain.class : (Class) Object.class);
        assertFalse(r.available());
    }

    enum NoRetain { OTHER }
}
