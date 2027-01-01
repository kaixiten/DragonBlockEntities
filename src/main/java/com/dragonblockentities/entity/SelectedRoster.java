package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LegacyLookMapping;
import com.dragonblockentities.roster.LookCatalog;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.World;

/** Compatibility facade for callers that need live combat profiles or entity construction. */
public final class SelectedRoster {
    private SelectedRoster() {}

    public static final class Look {
        public final String key, geometry, label, fighterId;
        final FighterRules rules;
        public final float[] scale;
        public final float width, height;
        public final boolean variant;
        public final FightingStyle fightingStyle;
        public final MeleeBank meleeBank;
        public final AuraStyle aura;
        final MobProfile profile;
        final double baseAttack;

        public boolean giant() { return rules.giant; }
        public boolean voicedBy(String actor) { return rules.voiced && fighterId.equals(actor); }

        Look(LookCatalog.Look data) {
            key = data.key;
            geometry = data.geometry;
            label = data.label;
            scale = new float[]{data.scale};
            width = data.width;
            height = data.height;
            aura = AuraStyle.valueOf(data.aura);
            variant = data.variant;
            fightingStyle = FightingStyle.valueOf(data.style);
            baseAttack = data.baseAttack;
            rules = FighterRules.require(key);
            fighterId = data.fighterId;
            meleeBank = rules.bank;
            profile = variant ? FighterProfileFactory.variant(data, rules, fightingStyle, aura) : null;
        }
    }

    private static final Map<String, Look> ALL = profiles();

    private static Map<String, Look> profiles() {
        Map<String, Look> result = new LinkedHashMap<>();
        for (String key : LookCatalog.keys()) {
            try {
                result.put(key, new Look(LookCatalog.get(key)));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Invalid fighter profile " + key, error);
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public static Look get(String key) { return ALL.get(LegacyLookMapping.command(key)); }
    static Look restoredLook(String key) { return ALL.get(LegacyLookMapping.saved(key)); }
    public static Set<String> keys() { return ALL.keySet(); }
    public static boolean isVariant(String key) { return LookCatalog.isVariant(key); }

    public static DbeMobEntity create(String key, World world) {
        return FighterFactory.create(get(key), world);
    }

    static void validate() {
        for (DbeEntities.Entry entry : DbeEntities.entries()) {
            Look look = get(entry.profile.registryName);
            if (look==null || look.variant) throw new IllegalStateException("Missing base look "+entry.profile.registryName);
        }
        for (Look look : ALL.values()) if (look.variant) MobProfiles.put(look.profile);
    }
}
