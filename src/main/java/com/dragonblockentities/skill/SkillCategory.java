package com.dragonblockentities.skill;

/** Classification of a skill: who it is aimed at and how it is delivered. */
public enum SkillCategory {
    /** Ranged ki projectiles (all kiType > 0 casts). */
    RANGED,
    /** Close combat strikes resolved through the melee attack chain. */
    MELEE,
    /** Self-targeted utility (zanzoken and the like). */
    SELF
}
