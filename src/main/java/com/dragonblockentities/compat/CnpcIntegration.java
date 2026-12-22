package com.dragonblockentities.compat;

import cpw.mods.fml.common.Loader;

/**
 * Entry point of the optional CustomNPC+ integration.
 *
 * <p>Nothing here is loaded (or even verified) unless CustomNPC+ is installed: the real handlers
 * live in {@link CnpcEvents}, and the class is only touched through reflection so a missing
 * dependency can never cause a {@code NoClassDefFoundError}.</p>
 */
public final class CnpcIntegration {

    private CnpcIntegration() {}

    public static void init() {
        if (!Loader.isModLoaded("customnpcs")) return;
        try {
            Class.forName("com.dragonblockentities.compat.CnpcEvents")
                .getMethod("register")
                .invoke(null);
        } catch (Throwable t) {
            System.err.println("[dragonblockentities] CustomNPC+ integration unavailable: " + t);
        }
    }
}
