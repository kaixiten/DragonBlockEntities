package com.dragonblockentities.lib;

/**
 * Mod identity constants.
 *
 * <p>The mod is a GeckoLib based renovation of "Ninjin Entities" (by Hedaox, GPL-3).
 * Runtime prerequisites: Dragon Block C (jinryuudragonblockc) (embedded animation runtime).
 * Optional: CustomNPC+ (customnpcs).</p>
 */
public final class ModVars {

    /** Runtime mod id. Also the asset domain: assets/dragonblockentities/** */
    public static final String MOD_ID = "dragonblockentities";

    /** Human readable name. */
    public static final String MOD_NAME = "Dragon Block Entities";

    /** Keep the Forge annotation and network handshake in sync with the jar. */
    public static final String MOD_VERSION = com.dragonblockentities.Tags.VERSION;

    private ModVars() {}
}
