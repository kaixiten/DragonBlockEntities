package com.dragonblockentities.roster;

/** Retired save IDs do not add entries to the gallery or silently enable retired summon commands. */
public final class LegacyLookMapping {
    private LegacyLookMapping() {}

    public static String command(String key) {
        return "legacy_brolyzlssj".equals(key) ? "broly" : key;
    }

    public static String saved(String key) {
        if (key == null) return null;
        switch (key) {
            case "mix_bz_restricted": return "legacy_brolyzssj";
            case "mix_fit_saga_piccolo_1": return "piccolo";
            case "dmz_saga_liu_xing_long": return "legacy_6stars";
            default: return command(key);
        }
    }
}
