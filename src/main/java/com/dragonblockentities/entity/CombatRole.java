package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;

/** Overrides for individual fighters, independent of appearance, current HP and faction. */
public enum CombatRole {
    REGULAR, ROSHI, CIVILIAN, HERCULE, DESTROYER;

    public boolean ordinary() { return this == CIVILIAN || this == HERCULE; }

    static CombatRole forLook(String key) {
        FighterRules rules = FighterRules.get(key);
        return rules == null ? REGULAR : rules.role;
    }

    MobProfile equip(MobProfile.Builder builder, FightingStyle style, int color, int[] extra) {
        if (ordinary()) {
            // No inherited ki attacks, instant movement, aura or aerial finishers.
            builder.teleport(false).style(style).attacks(new byte[0], new byte[0]);
            if (this == CIVILIAN) return builder.skills().build();
            return builder.skills(SkillRegistry.MELEE_HEAVY.id, SkillRegistry.PUSH_KICK.id,
                    SkillRegistry.SWEEP.id).build();
        }
        if (this == ROSHI) {
            // Zanzoken uses the existing ground-safe counter. Keep the two
            // Kamehameha strengths, without the generic blast and barrage kit.
            return builder.style(FightingStyle.WAVE).teleport(true)
                    .attacks(new byte[]{3}, new byte[]{2})
                    .skills(SkillRegistry.KI_WAVE.id, SkillRegistry.FULL_WAVE.id,
                            SkillRegistry.THUNDER_SHOCK.id, SkillRegistry.DRUNKEN_FIST.id,
                            SkillRegistry.TELEPORT.id, SkillRegistry.MELEE_HEAVY.id,
                            SkillRegistry.MELEE_COMBO.id, SkillRegistry.PUSH_KICK.id,
                            SkillRegistry.UPPERCUT.id, SkillRegistry.SWEEP.id, SkillRegistry.GRAB.id)
                    .skillColor(SkillRegistry.KI_WAVE.id, 2).skillColor(SkillRegistry.FULL_WAVE.id, 2)
                    .skillColor(SkillRegistry.THUNDER_SHOCK.id, 7).build();
        }
        if (this == DESTROYER) {
            extra = java.util.Arrays.copyOf(extra, extra.length + 1);
            extra[extra.length - 1] = SkillRegistry.HAKAI_BLAST.id;
            builder.skillColor(SkillRegistry.HAKAI_BLAST.id, 5);
        }
        return style.equip(builder, color, extra).build();
    }
}
