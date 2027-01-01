package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LookCatalog;

/** Builds combat profiles only for selected variants. Native classes own their kits and stats. */
final class FighterProfileFactory {
    private static final int[] HUES = {
        0xFFFFFF, 0x82BDFF, 0x149DFF, 0xEC4098, 0xFB5747, 0xAF64F2, 0x70ED66, 0xFFCD36, 0xFFFFFF
    };

    private FighterProfileFactory() {}

    static MobProfile variant(LookCatalog.Look data, FighterRules rules, FightingStyle style, AuraStyle aura) {
        String key = data.key;
        int color = data.color;
        if (!data.variant || color < 0 || color >= HUES.length)
            throw new IllegalArgumentException("Invalid DBE variant or color " + key);
        CombatRole role = rules.role;
        double speed = role == CombatRole.CIVILIAN ? .21 : role == CombatRole.HERCULE ? .30 : 3;
        MobProfile.Builder builder = MobProfile.of(key, key).size(data.width, data.height)
                .scale(data.scale).stats(data.health, data.baseAttack, speed)
                .experience(80).alignment(100).aggressive(true).teleport(true)
                .attacks(new byte[]{3, 5, 1}, new byte[]{(byte)color, (byte)color, (byte)color});
        if (data.outerTint >= 0) {
            if (role.ordinary() || aura != AuraStyle.BASE || AuraStyle.whiteBase(key))
                throw new IllegalArgumentException("Conflicting DBE aura for " + key);
            builder.aura(data.outerTint, data.coreTint);
        } else if (!role.ordinary()) {
            builder.aura(AuraStyle.whiteBase(key) ? 0xFFFFFF : HUES[color]);
        }
        return role.equip(builder, style, color, rules.extra);
    }
}
