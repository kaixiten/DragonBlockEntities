package com.dragonblockentities.skill;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * All skills of the mod. Ids are referenced by {@code MobProfile.skills} and are stable: new
 * skills must be appended, existing ids must never be reused.
 *
 * <p>Classification ({@link Skill#category}): ki projectiles are all {@link SkillCategory#RANGED};
 * close combat is {@link SkillCategory#MELEE}; self-targeted utility is {@link SkillCategory#SELF}.</p>
 *
 * <p><b>CN:</b> 颜色编号 1=白 2=蓝 3=紫 4=红 5=暗紫 6=绿 7=黄 8=橙；-1=生物 attackColors。
 * 生物可用 {@code MobProfile.skillColor(id, color)} 按技能覆盖。<br>
 * <b>EN:</b> Colour codes 1=white 2=blue 3=purple 4=red 5=dark purple 6=green 7=yellow 8=orange;
 * -1 = mob attackColors. Override per skill with {@code MobProfile.skillColor(id, color)}.</p>
 *
 * <p><b>气功动画（2026-10-14 换）</b>：用 DragonMineZ 的 {@code saga_base.animation.json} 里的剪辑，
 * 已拷进本 mod 的 {@code animations/goku.animation.json}（这三个都是"起手 → 蓄力保持 → 前推发射 → 收招"，
 * 总长 3.0 秒 = 60 tick，蓄力段结束在 1.8333 秒 ≈ 37 tick）：</p>
 * <ul>
 *   <li>{@code ki_kame} —— 双手龟波，放大波/光束（{@code castTicks=37}）</li>
 *   <li>{@code ki_bigbang} —— 单手大弹（{@code castTicks=37}）</li>
 *   <li>{@code ki_barrage} —— 双手连发，1.8333 秒后每 0.0833 秒交替推掌（{@code castTicks=40}，
 *       8 发、每 2 tick 一发正好对上台词的交替推掌）</li>
 *   <li>{@code ki_kienzan} —— 气元斩（蓄力段更短，1.2083 秒 ≈ 24 tick）</li>
 * </ul>
 * <p>{@code minRange} 压到 3 格上下，否则近距离只会平A、永远看不到蓄力。</p>
 * <p>Bolts, waves and impacts use native DBE entities.</p>
 */
public final class SkillRegistry {

    // Cooldown state uses one bit per stable skill ID. Registration order is
    // deliberately independent of wire IDs (e.g. 9 precedes 8).
    private static final Skill[] BY_ID = new Skill[Long.SIZE];
    private static final List<Skill> SKILLS = new ArrayList<>();
    private static final List<Skill> ORDERED = Collections.unmodifiableList(SKILLS);

    private SkillRegistry() {}

    private static Skill add(Skill s) {
        if (s.id <= 0 || s.id >= BY_ID.length || s.id == 7 || s.id == 10 || s.id == 18)
            throw new IllegalArgumentException("Unavailable skill ID " + s.id + " for " + s.name);
        if (BY_ID[s.id] != null)
            throw new IllegalArgumentException("Duplicate skill ID " + s.id + " for " + s.name + " and " + BY_ID[s.id].name);
        BY_ID[s.id] = s;
        SKILLS.add(s);
        return s;
    }

    /** 单手气功剪辑长度（tick）：ki_kame / ki_bigbang 都是 3.0 秒 */
    private static final int KI_ANIM = 60;
    /** 单手气功的发射帧：1.8333 秒 ≈ 37 tick */
    private static final int KI_FIRE = 37;

    /** 1 - rapid small ki blasts（双手连发）。 */
    public static final Skill KI_BARRAGE = add(new Skill(
        1, "Ki Barrage", SkillCategory.RANGED, "ki_barrage", 40, KI_ANIM, 90,
        0.6D, 6, 2, 8, 2, 3F, 40F, 0.7F, 1.5F, true, false, "barrage"));
    /** 2 - charged two hand wave（龟波）。 */
    public static final Skill KI_WAVE = add(new Skill(
        2, "Ki Wave", SkillCategory.RANGED, "ki_kame", KI_FIRE, KI_ANIM, 160,
        1.6D, 3, 2, 1, 0, 3.5F, 48F, 1.1F, 1.1F, true, true, "kame"));
    /** 3 - single heavy ki ball（单手大弹）。 */
    public static final Skill KI_BIG = add(new Skill(
        3, "Big Ki Blast", SkillCategory.RANGED, "ki_bigbang", KI_FIRE, KI_ANIM, 200,
        2.2D, 5, 7, 1, 0, 3.5F, 40F, 1.5F, 2.0F, false, false, "bigbang"));
    /** 4 - disc cutter（气元斩）。 */
    public static final Skill KI_DISK = add(new Skill(
        4, "Destructo Disc", SkillCategory.RANGED, "ki_kienzan", 24, KI_ANIM, 220,
        1.8D, 2, 3, 1, 0, 3.5F, 32F, 1.4F, 1.8F, false, false, "disc"));
    /** 5 - narrow piercing beam（光束）。 */
    public static final Skill KI_LASER = add(new Skill(
        5, "Ki Beam", SkillCategory.RANGED, "ki_kame", KI_FIRE, KI_ANIM, 150,
        1.3D, 1, 6, 1, 0, 3.5F, 44F, 0.8F, 1.8F, true, true, "laser"));
    /** 6 - spinning wave（双手大波）。 */
    public static final Skill KI_WHIRL = add(new Skill(
        6, "Whirl Wave", SkillCategory.RANGED, "ki_kame", KI_FIRE, KI_ANIM, 260,
        2.6D, 4, 8, 1, 0, 3.5F, 36F, 1.3F, 0.9F, true, true, "wave"));
    /** 9 - Spirit Bomb（元气弹）：15 秒蓄力，球在头顶，靠近 3 格会提前发射。 */
    public static final Skill SPIRIT_BOMB = add(new Skill(
        9, "Spirit Bomb", SkillCategory.RANGED, "ki_spiritbomb", 300, 300, 1200,
        8.0D, 5, 2, 1, 1, 0.0F, 64F, 7.5F, 1.2F, false, false, "spirit"));
    /** 8 - afterimage / zanzoken. */
    public static final Skill TELEPORT = add(new Skill(
        8, "Zanzoken", SkillCategory.SELF, "dodge", 8, 12, 120,
        0.0D, 0, -1, 0, 0, 0F, 48F, 0F, 0F, false, false, "jinryuudragonbc:DBC3.teleport"));
    /** 11 - single heavy melee blow. */
    public static final Skill MELEE_HEAVY = add(new Skill(
        11, "Heavy Blow", SkillCategory.MELEE, "power_punch", 6, 15, 140,
        2.0D, 0, -1, 1, 0, 0F, 2.2F, 0F, 0F, false, false, ""));
    /** 13 - Special Beam Cannon: 魔贯光杀炮，紫色螺旋光束。 */
    public static final Skill SPECIAL_BEAM_CANNON = add(new Skill(
        13, "Special Beam Cannon", SkillCategory.RANGED, "ki_special_beam", KI_FIRE, KI_ANIM, 300,
        2.6D, 3, 3, 1, 0, 4.0F, 64F, 0.95F, 2.2F, false, true, "cannon"));
    /** 12 - rapid three hit melee combo. */
    public static final Skill MELEE_COMBO = add(new Skill(
        12, "Rapid Combo", SkillCategory.MELEE, "cross_punch", 3, 10, 180,
        0.7D, 0, -1, 3, 10, 0F, 2.2F, 0F, 0F, false, false, ""));

    public static final Skill PUSH_KICK = add(new Skill(
        14, "Push Kick", SkillCategory.MELEE, "push_kick", 5, 13, 95,
        1.15D, 0, -1, 1, 0, 0F, 2.2F, 0F, 0F, false, false, ""));
    public static final Skill UPPERCUT = add(new Skill(
        15, "Rising Uppercut", SkillCategory.MELEE, "uppercut", 5, 14, 110,
        1.3D, 0, -1, 1, 0, 0F, 2.2F, 0F, 0F, false, false, ""));

    /** 16 - overhead strike from above. Requires an airborne opening. */
    public static final Skill AIR_SMASH = add(new Skill(
        16, "Aerial Smash", SkillCategory.MELEE, "air_hammer", 6, 15, 120,
        1.3D, 0, -1, 1, 0, 0F, 2.2F, 0F, 0F, false, false, ""));

    public static final Skill SWEEP = add(new Skill(
        17, "Low Sweep", SkillCategory.MELEE, "low_sweep", 5, 14, 110,
        1.1D, 0, -1, 1, 0, 0F, 2.05F, 0F, 0F, false, false, ""));
    // ID 18 retired. Never reinterpret a saved test card as a projectile.
    public static final Skill QUICK_SHOT = add(new Skill(
        19, "Quick Ki Shot", SkillCategory.RANGED, "ki_snap", 11, 19, 160,
        .10D, 6, 2, 1, 0, 9F, 22F, .53F, 1.45F, false, false, "snap"));

    /** 20 - A single committed airborne strike. The final check still requires melee contact. */
    public static final Skill FLIGHT_PUNCH = add(new Skill(
        20, "Flying Punch", SkillCategory.MELEE, "flight_punch", 8, 18, 140,
        1.25D, 0, -1, 1, 0, 4F, 7.6F, 0F, 0F, false, false, ""));

    // Only assigned to the matching saga profiles. Windups end at the thrust keys in their own clips.
    public static final Skill GALICK_GUN = add(new Skill(
        21, "Galick Gun", SkillCategory.RANGED, "ki_galick", 38, 60, 180,
        1.65D, 3, 3, 1, 0, 10F, 48F, 1.1F, 1.1F, true, true, "galick"));
    public static final Skill FINAL_FLASH = add(new Skill(
        22, "Final Flash", SkillCategory.RANGED, "ki_finalflash", 60, 80, 1200,
        3.4D, 3, 7, 1, 0, 16F, 64F, 1.55F, 1.2F, true, true, "flash"));
    public static final Skill MASENKO = add(new Skill(
        23, "Masenko", SkillCategory.RANGED, "ki_masenko", 40, 60, 180,
        1.6D, 3, 7, 1, 0, 10F, 48F, 1.0F, 1.2F, true, true, "masenko"));
    public static final Skill FOCUSED_CANNON = add(new Skill(
        24, "Full Power Special Beam Cannon", SkillCategory.RANGED, "ki_focus_cannon", 67, 90, 1200,
        3.8D, 3, 3, 1, 0, 16F, 64F, 1.02F, 2.2F, false, true, "cannon"));

    /** The capture itself never deals damage. Release is the only melee contact. */
    public static final Skill GRAB = add(new Skill(
        25, "Spin Throw", SkillCategory.MELEE, "grab", 50, 59, 210,
        1.4D, 0, -1, 1, 0, .5F, 1.85F, 0F, 0F, false, false, ""));

    public static final Skill FULL_BLAST = add(new Skill(
        26, "Full Power Blast", SkillCategory.RANGED, "ki_bigbang", KI_FIRE, KI_ANIM, 1200,
        3.55D, 5, -1, 1, 0, 14F, 60F, 2.1F, 1.5F, false, false, "power"));
    public static final Skill DEATH_BALL = add(new Skill(
        27, "Death Ball", SkillCategory.RANGED, "ki_ball", 36, KI_ANIM, 1200,
        3.65D, 5, 5, 1, 0, 14F, 62F, 2.4F, 1.3F, true, false, "deathball"));
    public static final Skill FULL_WAVE = add(new Skill(
        28, "Full Power Wave", SkillCategory.RANGED, "ki_kame", KI_FIRE, KI_ANIM, 1200,
        3.4D, 3, -1, 1, 0, 14F, 62F, 1.45F, 1.15F, true, true, "kame"));
    public static final Skill TRI_BEAM = add(new Skill(
        29, "Tri-Beam", SkillCategory.RANGED, "ki_kikoho", KI_FIRE, KI_ANIM, 210,
        1.75D, 3, 7, 1, 0, 11F, 48F, 1.2F, 1F, true, true, "kikoho"));
    public static final Skill BURNING_ATTACK = add(new Skill(
        30, "Burning Attack", SkillCategory.RANGED, "ki_burning", 40, 52, 195,
        1.75D, 5, 8, 1, 0, 10F, 46F, 1.2F, 1.7F, true, false, "burning"));
    public static final Skill FINGER_BEAM = add(new Skill(
        31, "Finger Beam", SkillCategory.RANGED, "ki_laser", 3, 10, 195,
        1.05D, 1, -1, 1, 0, 13F, 36F, .48F, 2.2F, false, true, "laser"));

    /** One grab, one possible physical contact. The windup and the toss deal no damage. */
    public static final Skill BROLY_GRAB = add(new Skill(
        32, "Crushing Drive", SkillCategory.MELEE, "broly_catch", 24, 9, 210,
        1.6D, 0, -1, 1, 0, .5F, 5F, 0F, 0F, false, false, ""));

    public static final Skill GIANT_STOMP = add(new Skill(
        33, "Ground Shock", SkillCategory.MELEE, "giant_stomp", 23, 30, 150,
        1.15D, 0, -1, 1, 0, .35F, 6F, 0F, 0F, false, false, ""));
    public static final Skill GIANT_TOSS = add(new Skill(
        34, "Giant Toss", SkillCategory.MELEE, "giant_toss", 23, 33, 175,
        1.45D, 0, -1, 1, 0, .5F, 3.35F, 0F, 0F, false, false, ""));

    public static final Skill KAIOKEN_ATTACK = add(new Skill(
        35, "Kaioken Attack", SkillCategory.MELEE, "kaioken_attack", 29, 31, 240,
        3.0D, 0, -1, 1, 0, .65F, 6F, 0F, 0F, false, false, ""));

    /** Roshi's electric hold. A short, narrow channel with an interruptible warning. */
    public static final Skill THUNDER_SHOCK = add(new Skill(
        36, "Thunder Shock Surprise", SkillCategory.RANGED, "ki_kikoho", 28, 42, 240,
        1.05D, 3, 7, 1, 0, 7F, 21F, .68F, 1.1F, true, true, "wave"));

    /** Grounded feint into one committed punch. */
    public static final Skill DRUNKEN_FIST = add(new Skill(
        37, "Drunken Fist", SkillCategory.MELEE, "angle_step", 9, 18, 125,
        1.15D, 0, -1, 1, 0, .65F, 2.15F, 0F, 0F, false, false, ""));

    /** Ordinary dodgeable destruction energy. The close-range execution has no projectile. */
    public static final Skill HAKAI_BLAST = add(new Skill(
        38, "Destruction Energy", SkillCategory.RANGED, "ki_bigbang", KI_FIRE, KI_ANIM, 160,
        2.6D, 5, 5, 1, 0, 6F, 40F, 1.45F, 1.9F, false, false, "ball"));

    /** Four alternating attacks and a double palm. The damage scale is the entire string. */
    public static final Skill WOLF_FANG = add(new Skill(
        39, "Wolf Fang Fist", SkillCategory.MELEE, "wolf_fang", 33, 33, 160,
        2.5D, 0, -1, 1, 0, .5F, 2.2F, 0F, 0F, false, false, ""));

    // One uninterrupted cast. The 320 emission ticks share a single cost,
    // release animation and sound. Keep the old numeric ID and action key.
    public static final int RAIN_WINDUP = 40, RAIN_FIRE = 320, RAIN_RECOVER = 14;
    public static final Skill KI_RAIN = add(new Skill(
        40, "Stardust Burst", SkillCategory.RANGED, "ki_rain",
        RAIN_WINDUP, RAIN_WINDUP + RAIN_FIRE + RAIN_RECOVER, 200,
        1.2D, 6, 2, RAIN_FIRE, 1, 10F, 40F, .30F, 2.55F, true, false, "power"));

    public static Skill byId(int id) {
        return id >= 0 && id < BY_ID.length ? BY_ID[id] : null;
    }

    public static List<Skill> all() {
        return ORDERED;
    }

    public static int count() {
        return SKILLS.size();
    }
}
