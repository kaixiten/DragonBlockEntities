package com.dragonblockentities.compat;

import com.dragonblockentities.lib.DbeLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.entity.EntityLivingBase;

/**
 * Reflection bridge to the optional "CustomNPC+ Gecko Addon" (npcgecko).
 *
 * <p>Kept reflective on purpose: npcgecko is not a dependency of this mod, we only use it when it
 * happens to be present. When it is missing, CNPC+ NPCs can still use our assets manually through
 * CustomNPC+'s own GUI (see docs/CNPC.md).</p>
 */
public final class GeckoBridge {

    private static final Set<String> WARNED = new HashSet<>();
    private static Object apiInstance;
    private static boolean resolved = false;

    private GeckoBridge() {}

    private static synchronized Object api() {
        if (resolved) return apiInstance;
        resolved = true;
        try {
            Class<?> c = Class.forName("com.goodbird.npcgecko.api.AbstractGeckoAPI");
            Object available = c.getMethod("IsAvailable").invoke(null);
            if (Boolean.FALSE.equals(available)) return null;
            apiInstance = c.getMethod("Instance").invoke(null);
        } catch (ClassNotFoundException absent) {
            return null; // optional add-on
        } catch (ReflectiveOperationException | LinkageError | SecurityException | IllegalArgumentException ex) {
            warnOnce("initialization", ex);
        }
        return apiInstance;
    }

    private static synchronized void warnOnce(String operation, Throwable cause) {
        if (cause instanceof InvocationTargetException && cause.getCause() != null) cause = cause.getCause();
        if (cause instanceof VirtualMachineError) throw (VirtualMachineError)cause;
        if (cause instanceof ThreadDeath) throw (ThreadDeath)cause;
        if (WARNED.add(operation)) DbeLog.warn("Optional npcgecko " + operation + " failed", cause);
    }

    public static boolean isAvailable() {
        return api() != null;
    }

    private static void invoke(String method, Object npc, String value) {
        Object api = api();
        if (api == null) return;
        try {
            for (Method m : api.getClass().getMethods()) {
                if (!m.getName().equals(method)) continue;
                Class<?>[] types = m.getParameterTypes();
                if (types.length != 2) continue;
                if (!types[1].isAssignableFrom(String.class)) continue;
                if (!types[0].isInstance(npc)) continue;
                m.invoke(api, npc, value);
                return;
            }
            warnOnce(method, new NoSuchMethodException(method + "(npc, String)"));
        } catch (ReflectiveOperationException | LinkageError | SecurityException | IllegalArgumentException ex) {
            warnOnce(method, ex);
        }
    }

    /** Applies model / animation file / idle animation to a CNPC+ NPC. */
    public static void apply(Object npc, String geo, String animation, String idle) {
        if (!isAvailable()) return;
        invoke("setModel", npc, geo);
        invoke("setAnimationFile", npc, animation);
        invoke("setIdleAnimation", npc, idle);
    }

    /** Legacy helper kept for the script API. */
    public static void applyTextureViaDisplay(EntityLivingBase npc, String texture) {
        // intentionally empty: textures go through CustomNPC+'s own display data
    }
}
