package com.dragonblockentities.skill;

import com.dragonblockentities.roster.LookCatalog;

/**
 * Data driven skill definition. Skills are shared by every mob: the profile lists the ids it can
 * use, the executor decides when to fire one and which animation to play.
 */
public final class Skill {

    public final int id;
    public final String name;
    /** Classification: RANGED for ki projectiles, MELEE for close combat, SELF for self buffs. */
    public final SkillCategory category;
    /** Animation clip played while casting (see the model's animation json). */
    public final String animation;
    /** Ticks the animation runs before the projectile is released (蓄力段长度). */
    public final int castTicks;
    /** Full length of the clip in ticks — used as the action lock so the release pose is not cut off. */
    public final int animTicks;
    public final int cooldownTicks;
    /** Damage = mob attackDamage * damageScale. */
    public final double damageScale;
    /** DBC ki attack type: 1 ki, 2 disk, 3 wave, 4 whirled wave, 5 big ki, 6 small ki. */
    public final int kiType;
    /** DBC ki colour 1..8, or -1 to use the mob's own attack colour. */
    /**
     * CN: 技能默认气功颜色（1..8），-1=用生物 attackColors；生物可用 MobProfile.skillColor 覆盖。
     * EN: Default ki colour (1..8), -1 = mob attackColors; MobProfile.skillColor overrides it.
     * 1=white 2=blue 3=purple 4=red 5=dark purple 6=green 7=yellow 8=orange.
     */
    public final int kiColor;
    /** How many projectiles are released in a burst. */
    public final int shots;
    /** Ticks between the shots of a burst. */
    public final int shotInterval;
    /** Distance bracket in which the AI will pick this skill. */
    public final float minRange;
    public final float maxRange;
    /** NPC+ 弹幕（EntityAbilityOrb）的视觉大小：0.5 小连发 / 0.9 标准 / 1.4 大波。 */
    public final float orbSize;
    /** NPC+ 弹幕速度（格/tick）。 */
    public final float orbSpeed;
    /** 蓄力时双手都出现聚气点（连发/龟波这类双手姿势）。 */
    public final boolean bothHands;
    /** 气功波（光束型）：弹幕画成沿飞行方向拉长的光柱，而不是一颗球。 */
    public final boolean beam;
    /** Ranged skills select a pair of positional charge/fire recordings. */
    public final String sound;

    Skill(int id, String name, SkillCategory category, String animation, int castTicks, int animTicks,
          int cooldownTicks, double damageScale, int kiType, int kiColor, int shots, int shotInterval,
          float minRange, float maxRange, float orbSize, float orbSpeed, boolean bothHands, boolean beam, String sound) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.animation = animation;
        this.castTicks = castTicks;
        this.animTicks = animTicks;
        this.cooldownTicks = cooldownTicks;
        this.damageScale = damageScale;
        this.kiType = kiType;
        this.kiColor = kiColor;
        this.shots = shots;
        this.shotInterval = shotInterval;
        this.minRange = minRange;
        this.maxRange = maxRange;
        this.orbSize = orbSize;
        this.orbSpeed = orbSpeed;
        this.bothHands = bothHands;
        this.beam = beam;
        this.sound = sound;
    }

    /** Portion of a windup before the visible energy reaches the hands, in ticks. */
    public int chargeDelay() {
        if (this == SkillRegistry.KI_RAIN) return 5;
        if (spiral()) return 10;
        if (this == SkillRegistry.FINAL_FLASH) return 20;
        if (this == SkillRegistry.GALICK_GUN || this == SkillRegistry.MASENKO) return 4;
        return "ki_kame".equals(animation) ? 12 : 0;
    }

    /** Barrage hands aim separately. Other shots commit before the release frame. */
    public boolean lockAim(int remaining) {
        return category == SkillCategory.RANGED && this != SkillRegistry.KI_BARRAGE
                && remaining <= (ultimate() ? 24 : 10);
    }

    public boolean ultimate() {
        return this == SkillRegistry.SPIRIT_BOMB || this == SkillRegistry.FINAL_FLASH || this == SkillRegistry.FOCUSED_CANNON
                || this == SkillRegistry.FULL_BLAST || this == SkillRegistry.DEATH_BALL || this == SkillRegistry.FULL_WAVE;
    }

    private static boolean voicedBy(String registryKey, String actor) {
        LookCatalog.Look look = registryKey == null ? null : LookCatalog.get(registryKey);
        return look != null && look.voicedBy(actor);
    }

    private String kiRecording(String registryKey, boolean charge) {
        // The rush starts a shortened call before the synced skill switches to KI_WAVE.
        if (this == SkillRegistry.KAIOKEN_ATTACK)
            return voicedBy(registryKey, "goku") ? (charge ? "kaioken" : "kame") : "kame_fx";
        switch (sound) {
            case "cannon":
                if (voicedBy(registryKey, "piccolo")) return sound;
                return charge && this == SkillRegistry.FOCUSED_CANNON ? "cannon_full_fx" : "cannon_fx";
            case "kame": return voicedBy(registryKey, "goku") ? sound : "kame_fx";
            case "flash":
            case "galick": return voicedBy(registryKey, "vegeta") ? sound : sound + "_fx";
            case "disc": return voicedBy(registryKey, "krillin") ? sound : "disc_fx";
            case "bigbang": return voicedBy(registryKey, "vegeta") ? sound : "ball";
            case "deathball": return voicedBy(registryKey, "frieza") ? sound : "power";
            case "masenko": return voicedBy(registryKey, "gohan") ? sound : "wave";
            case "burning": return voicedBy(registryKey, "trunks") ? sound : "ball";
            case "kikoho": return charge || voicedBy(registryKey, "tien") ? sound : "power";
            case "spirit": return voicedBy(registryKey, "goku") ? sound : "power";
            default: return sound;
        }
    }

    public String kiCue(String registryKey, boolean charge) {
        return "dragonblockentities:combat.ki." + kiRecording(registryKey, charge)
                + (charge ? "_charge" : "_fire");
    }

    public boolean spiral() {
        return this == SkillRegistry.SPECIAL_BEAM_CANNON || this == SkillRegistry.FOCUSED_CANNON;
    }

    /** A SELF skill affects the caster instead of releasing projectiles. */
    public boolean isSelf() {
        return category == SkillCategory.SELF;
    }
}
