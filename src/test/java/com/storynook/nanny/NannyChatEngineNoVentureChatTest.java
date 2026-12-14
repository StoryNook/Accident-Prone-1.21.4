package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Guards the class-loading bug where {@link NannyChatEngine} (a Bukkit
 * Listener) declared VentureChat types in its fields or method signatures.
 * Bukkit reflects over every declared member of a listener at registration
 * time, so any {@code mineverse.*} type there makes registration fail with
 * {@code NoClassDefFoundError} on servers without VentureChat installed.
 *
 * <p>VentureChat is on the test classpath, so reflection resolves fine here;
 * the point is that the listener class must not mention it at all.
 */
public class NannyChatEngineNoVentureChatTest {

    private static final String VC_PREFIX = "mineverse.";

    @Test
    public void noDeclaredFieldUsesVentureChat() {
        List<String> offenders = new ArrayList<>();
        for (Field f : NannyChatEngine.class.getDeclaredFields()) {
            String name = f.getType().getName();
            if (name.startsWith(VC_PREFIX)) {
                offenders.add("field " + f.getName() + " : " + name);
            }
        }
        assertTrue(offenders.isEmpty(),
                "NannyChatEngine declares VentureChat-typed field(s): " + offenders);
    }

    @Test
    public void noDeclaredMethodUsesVentureChat() {
        List<String> offenders = new ArrayList<>();
        for (Method m : NannyChatEngine.class.getDeclaredMethods()) {
            String ret = m.getReturnType().getName();
            if (ret.startsWith(VC_PREFIX)) {
                offenders.add("method " + m.getName() + " returns " + ret);
            }
            for (Class<?> p : m.getParameterTypes()) {
                String pname = p.getName();
                if (pname.startsWith(VC_PREFIX)) {
                    offenders.add("method " + m.getName() + " takes " + pname);
                }
            }
        }
        assertTrue(offenders.isEmpty(),
                "NannyChatEngine declares VentureChat-typed method(s): " + offenders);
    }
}