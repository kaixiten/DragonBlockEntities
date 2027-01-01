package com.dragonblockentities.entity;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Immutable per-mob configuration. Everything that used to be spread over the legacy
 * entity class + render registry + model constructor now lives in one data object, so a
 * new mob is a single profile entry (see {@code MobProfiles}).
 *
 * <p>Values come from the legacy registries (tools/rosterconv) and keep the old gameplay
 * numbers, but the model/animation/texture are now GeckoLib keys instead of Java classes.</p>
 */
public final class MobProfile {

    /** Resource key used for geo/animations/textures, e.g. {@code "general1"}. */
    public final String modelKey;
    /** Texture key (file under textures/entity/), usually the same as modelKey. */
    public final String textureKey;
    /** Registry name used by {@code /summon} and lang files. */
    public final String registryName;

    public final float width;
    public final float height;
    public final double maxHealth;
    public final double attackDamage;
    public final double movementSpeed;
    public final int experienceValue;
    public final float shadowSize;

    /** Legacy model constructor arguments (1 value = uniform, 3 values = per axis). */
    public final float[] modelScale;

    /** Legacy {@code alignment} value (DBC faction-ish number, kept for compatibility). */
    public final int alignment;
    /** Legacy mind state: NEUTRAL / AGGRESSIVE. */
    public final boolean aggressive;
    public final boolean trainer;
    public final boolean canTeleport;
    public final FightingStyle style;
    public final CombatRole role;

    /** Ki attack types (1..6) and colours (1..8) used by the DBC ki system. */
    public final byte[] attackTypes;
    public final byte[] attackColors;

    /** Aura colours (0..255), second layer optional; -1 = no aura at all. */
    public final int auraColor;
    public final int auraColor2;
    public final boolean auraLightning;
    public final boolean godAura;

    /** All skill ids (see {@code SkillRegistry}); kept for compatibility. */
    public final int[] skills;
    /** Skills split by category for the AI: melee / ranged / self. */
    public final int[] meleeSkills;
    public final int[] rangedSkills;
    public final int[] selfSkills;

    /**
     * CN: 每个气功技能单独的颜色（1..8）；未填则回退 Skill.kiColor / attackColors。
     * EN: Per-skill ki colour (1..8); missing entries fall back to Skill.kiColor / attackColors.
     */
    public final Map<Integer, Integer> skillColors;

    private MobProfile(Builder b) {
        this.modelKey = b.modelKey;
        this.textureKey = b.textureKey != null ? b.textureKey : b.modelKey;
        this.registryName = b.registryName;
        this.role = CombatRole.forLook(b.registryName);
        this.width = b.width;
        this.height = b.height;
        this.maxHealth = b.maxHealth;
        this.attackDamage = b.attackDamage;
        this.movementSpeed = b.movementSpeed;
        this.experienceValue = b.experienceValue;
        this.shadowSize = b.shadowSize;
        this.modelScale = b.modelScale;
        this.alignment = b.alignment;
        this.aggressive = b.aggressive;
        this.trainer = b.trainer;
        this.canTeleport = b.canTeleport;
        this.style = b.style;
        this.attackTypes = b.attackTypes;
        this.attackColors = b.attackColors;
        this.auraColor = b.auraColor;
        this.auraColor2 = b.auraColor2;
        this.auraLightning = b.auraLightning;
        this.godAura = b.godAura;
        this.skills = b.skills;
        this.meleeSkills = b.meleeSkills != null ? b.meleeSkills : filterByCategory(b.skills,
            com.dragonblockentities.skill.SkillCategory.MELEE);
        this.rangedSkills = b.rangedSkills != null ? b.rangedSkills : filterByCategory(b.skills,
            com.dragonblockentities.skill.SkillCategory.RANGED);
        this.selfSkills = b.selfSkills != null ? b.selfSkills : filterByCategory(b.skills,
            com.dragonblockentities.skill.SkillCategory.SELF);
        this.skillColors = Collections.unmodifiableMap(new HashMap<Integer, Integer>(b.skillColors));
    }

    /** CN: 取该生物为某技能配置的颜色。 EN: Return this mob's colour override for a skill. */
    public int colorForSkill(int skillId, int fallback) {
        Integer c = skillColors.get(Integer.valueOf(skillId));
        return c == null ? fallback : c.intValue();
    }

    private static int[] filterByCategory(int[] ids, com.dragonblockentities.skill.SkillCategory category) {
        if (ids == null || ids.length == 0) {
            return new int[0];
        }
        int[] out = new int[ids.length];
        int n = 0;
        for (int id : ids) {
            com.dragonblockentities.skill.Skill skill = com.dragonblockentities.skill.SkillRegistry.byId(id);
            if (skill != null && skill.category == category) {
                out[n++] = id;
            }
        }
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    public boolean hasAura() {
        return auraColor >= 0;
    }

    /** Packed RGB for the aura, or white when there is none. */
    public int auraRGB() {
        return auraColor < 0 ? 0xFFFFFF : auraColor;
    }

    public int auraRGB2() {
        return auraColor2 < 0 ? auraRGB() : auraColor2;
    }

    public static Builder of(String modelKey, String registryName) {
        return new Builder(modelKey, registryName);
    }

    public static final class Builder {
        private final String modelKey;
        private final String registryName;
        private String textureKey;
        private float width = 0.6F, height = 1.8F;
        private double maxHealth = 1000.0D, attackDamage = 100.0D;
        private double movementSpeed = 0.7D;
        private int experienceValue = 80;
        private float shadowSize = 0.5F;
        private float[] modelScale = { 1.0F };
        private int alignment = 100;
        private boolean aggressive = false;
        private boolean trainer = false;
        private boolean canTeleport = false;
        private FightingStyle style = FightingStyle.BALANCED;
        private byte[] attackTypes = { 1 };
        private byte[] attackColors = { 2 };
        private int auraColor = -1;
        private int auraColor2 = -1;
        private boolean auraLightning = false;
        private boolean godAura = false;
        private int[] skills = new int[0];
        private int[] meleeSkills;
        private int[] rangedSkills;
        private int[] selfSkills;
        private final Map<Integer, Integer> skillColors = new HashMap<Integer, Integer>();

        private Builder(String modelKey, String registryName) {
            this.modelKey = modelKey;
            this.registryName = registryName;
        }

        public Builder texture(String textureKey) { this.textureKey = textureKey; return this; }
        public Builder size(float w, float h) { this.width = w; this.height = h; return this; }
        public Builder stats(double hp, double dmg, double speed) {
            this.maxHealth = hp; this.attackDamage = dmg; this.movementSpeed = speed; return this;
        }
        public Builder experience(int xp) { this.experienceValue = xp; return this; }
        public Builder shadow(float s) { this.shadowSize = s; return this; }
        public Builder scale(float... s) { this.modelScale = s; return this; }
        public Builder alignment(int a) { this.alignment = a; return this; }
        public Builder aggressive(boolean a) { this.aggressive = a; return this; }
        public Builder trainer(boolean t) { this.trainer = t; return this; }
        public Builder style(FightingStyle value) { this.style = value; return this; }
        public Builder teleport(boolean t) { this.canTeleport = t; return this; }
        public Builder attacks(byte[] types, byte[] colors) { this.attackTypes = types; this.attackColors = colors; return this; }
        public Builder aura(int rgb) { this.auraColor = rgb & 0xFFFFFF; return this; }
        public Builder aura(int rgb, int rgb2) { this.aura(rgb); this.auraColor2 = rgb2 & 0xFFFFFF; return this; }
        public Builder auraLightning(boolean v) { this.auraLightning = v; return this; }
        public Builder godAura(boolean v) { this.godAura = v; return this; }
        public Builder skills(int... ids) { this.skills = ids; return this; }
        public Builder meleeSkills(int... ids) { this.meleeSkills = ids; return this; }
        public Builder rangedSkills(int... ids) { this.rangedSkills = ids; return this; }
        public Builder selfSkills(int... ids) { this.selfSkills = ids; return this; }
        /**
         * CN: 按技能覆盖气功颜色。1=白 2=蓝 3=紫 4=红 5=暗紫 6=绿 7=黄 8=橙。
         * EN: Per-skill colour override. 1=white 2=blue 3=purple 4=red 5=dark purple 6=green 7=yellow 8=orange.
         * Example: .skillColor(2, 2) = blue Kamehameha; .skillColor(4, 7) = yellow Destructo Disc.
         */
        public Builder skillColor(int skillId, int colorIndex) {
            this.skillColors.put(Integer.valueOf(skillId), Integer.valueOf(colorIndex));
            return this;
        }

        public MobProfile build() {
            return new MobProfile(this);
        }
    }
}
