package com.storynook.nanny.tasks.carry;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.function.Function;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

/**
 * Moves a vehicle together with its riders, on servers that can do it.
 *
 * <p>Spigot's {@code Entity.teleport} refuses (or dismounts) when the entity has passengers. Paper
 * has {@code Entity.teleport(Location, PlayerTeleportEvent.TeleportCause, TeleportFlag...)} and the
 * flag {@code TeleportFlag.EntityState.RETAIN_PASSENGERS}. The plugin is compiled against the Spigot
 * API, so both are looked up by reflection, once, and cached. Where they are missing the lookup says
 * why and {@link HipSeat} carries the old way (on her head) instead.
 *
 * <p>Checked against the Paper API jars for 1.19.3, 1.21.4 and 1.21.11: the method and the enum
 * constant are the same in all three. The 26.x API could not be checked here; if the lookup fails
 * there it just reports the reason.
 */
public final class PassengerTeleport {

    static final String FLAG_CLASS = "io.papermc.paper.entity.TeleportFlag";
    static final String STATE_CLASS = "io.papermc.paper.entity.TeleportFlag$EntityState";
    static final String RETAIN = "RETAIN_PASSENGERS";

    /** A resolved teleport call (never null in a successful lookup). */
    public static final class Handle {
        private final Method method;
        private final Object flags;

        private Handle(Method method, Object flags) {
            this.method = method;
            this.flags = flags;
        }

        /** Teleports {@code entity} and its passengers. Throws on any reflective or server error. */
        public boolean teleport(Entity entity, Location to) throws ReflectiveOperationException {
            return (Boolean) method.invoke(entity, to, TeleportCause.PLUGIN, flags);
        }
    }

    /** The outcome of one lookup: a handle, or the reason there is none. */
    public record Result(Handle handle, String reason) {
        public boolean available() { return handle != null; }
    }

    private static volatile Result cached;

    private PassengerTeleport() {}

    /** The cached lookup against the real class loader (done once). */
    public static Result get() {
        Result r = cached;
        if (r == null) {
            r = resolve(name -> {
                try { return Class.forName(name, false, PassengerTeleport.class.getClassLoader()); }
                catch (ClassNotFoundException e) { throw new IllegalStateException(e.getMessage(), e); }
            });
            cached = r;
        }
        return r;
    }

    /** Test seam: forget the cached lookup. */
    static void resetForTest() { cached = null; }

    /** Looks the Paper API up through {@code loader}; any failure becomes a reason, never an exception. */
    static Result resolve(Function<String, Class<?>> loader) {
        try {
            Class<?> flagType = loader.apply(FLAG_CLASS);
            Class<?> stateType = loader.apply(STATE_CLASS);
            Object retain = null;
            for (Object c : stateType.getEnumConstants()) {
                if (RETAIN.equals(((Enum<?>) c).name())) retain = c;
            }
            if (retain == null) return new Result(null, "no " + RETAIN + " flag");
            Class<?> arrayType = Array.newInstance(flagType, 0).getClass();
            Method m = Entity.class.getMethod("teleport", Location.class, TeleportCause.class, arrayType);
            Object flags = Array.newInstance(flagType, 1);
            Array.set(flags, 0, retain);
            return new Result(new Handle(m, flags), null);
        } catch (Throwable t) {
            return new Result(null, "Paper's passenger teleport is missing ("
                    + t.getClass().getSimpleName() + ")");
        }
    }
}
