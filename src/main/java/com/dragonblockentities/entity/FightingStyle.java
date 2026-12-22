package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;

/** Character preferences are applied only after the common tactical checks. */
public enum FightingStyle {
    BALANCED(SkillRegistry.KI_WAVE, SkillRegistry.SPIRIT_BOMB, 11),
    ASSAULT(SkillRegistry.GALICK_GUN, SkillRegistry.FINAL_FLASH, 13),
    CONTROL(SkillRegistry.MASENKO, SkillRegistry.FOCUSED_CANNON, 8),
    BRAWLER(SkillRegistry.KI_BIG, SkillRegistry.FULL_BLAST, 13),
    WAVE(SkillRegistry.KI_WAVE, SkillRegistry.FULL_WAVE, 11),
    BLAST(SkillRegistry.KI_WAVE, SkillRegistry.FULL_BLAST, 10),
    DISC(SkillRegistry.KI_DISK, SkillRegistry.FULL_WAVE, 9),
    TRI_BEAM(SkillRegistry.TRI_BEAM, SkillRegistry.FULL_BLAST, 9),
    PRECISION(SkillRegistry.FINGER_BEAM, SkillRegistry.FULL_BLAST, 8),
    EMPEROR(SkillRegistry.FINGER_BEAM, SkillRegistry.DEATH_BALL, 9),
    DESTROYER(SkillRegistry.KI_BIG, SkillRegistry.DEATH_BALL, 12),
    SWORDSMAN(SkillRegistry.BURNING_ATTACK, SkillRegistry.FULL_BLAST, 12),
    PRODIGY(SkillRegistry.MASENKO, SkillRegistry.FULL_WAVE, 11);

    final Skill wave;
    final Skill ultimate;
    final int rushRange;

    FightingStyle(Skill wave, Skill ultimate, int rushRange) {
        this.wave = wave;
        this.ultimate = ultimate;
        this.rushRange = rushRange;
    }

    /** Keep every decision-tree preference in the same fighter's actual skill list. */
    public MobProfile.Builder equip(MobProfile.Builder b, int color, int... extra) {
        int[] base = {1, 8, 11, 12, 14, 15, 16, 17, 19, 20, 25, wave.id, ultimate.id};
        int[] ids = java.util.Arrays.copyOf(base, base.length + extra.length);
        System.arraycopy(extra, 0, ids, base.length, extra.length);
        b.style(this).skills(ids).skillColor(1, color).skillColor(19, color);
        if (wave == SkillRegistry.KI_WAVE || wave == SkillRegistry.KI_BIG || wave == SkillRegistry.FINGER_BEAM)
            b.skillColor(wave.id, color);
        if (this == DISC) b.skillColor(wave.id, 7);
        if (this == PRODIGY || this == DISC) b.skillColor(ultimate.id, 2);
        if (this == BRAWLER || this == DESTROYER) b.skillColor(2, color);
        return b;
    }

    // No style forces a raw opener. Alternate after a confirmed contact and
    // leave blocking, altitude and low reserves to the shared decision tree.
    Skill afterContact(DbeMobEntity mob, int lastMove, boolean close) {
        if (this == BALANCED || mob.mind.needsKi()) return null;
        Skill skill;
        if (this == ASSAULT) {
            skill = lastMove == SkillRegistry.MELEE_COMBO.id ? SkillRegistry.UPPERCUT : SkillRegistry.MELEE_COMBO;
        } else if (this == BRAWLER || this == DESTROYER) {
            skill = lastMove == SkillRegistry.UPPERCUT.id ? SkillRegistry.MELEE_HEAVY : SkillRegistry.UPPERCUT;
        } else if (this == SWORDSMAN || this == PRODIGY) {
            skill = lastMove == SkillRegistry.MELEE_COMBO.id ? SkillRegistry.PUSH_KICK : SkillRegistry.MELEE_COMBO;
        } else if (this == CONTROL || this == PRECISION || this == EMPEROR || this == TRI_BEAM) {
            skill = close || lastMove != SkillRegistry.PUSH_KICK.id ? SkillRegistry.PUSH_KICK : SkillRegistry.SWEEP;
        } else return null;
        return mob.skillExecutor().ready(skill) && mob.ki.canPay(skill) ? skill : null;
    }

    // A moving firing lane favours a volley. A narrow cannon needs a longer,
    // steady sightline. The caller still checks range, resource reserve and cooldown.
    Skill preferredShot(double gap, double lateral, double retreat, int observed) {
        if (this == ASSAULT) {
            if (gap <= 23 && (lateral > .09 || retreat > .06)) return SkillRegistry.KI_BARRAGE;
            if (gap >= 14 && lateral < .10) return wave;
        } else if (this == PRECISION || this == EMPEROR) {
            if (gap >= 15 && lateral < .09 && observed >= 120) return wave;
        } else if (this == DISC && gap >= 12 && lateral > .06) {
            return wave;
        } else if (this == CONTROL) {
            if (gap >= 18 && observed >= 140 && lateral < .06 && Math.abs(retreat) < .08)
                return SkillRegistry.SPECIAL_BEAM_CANNON;
            if (gap >= 13 && lateral < .13) return wave;
        }
        return null;
    }
}
