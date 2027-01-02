package com.dragonblockentities.entity;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.skill.KiColor;
import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

/** Constructs a projectile at contact time. SkillExecutor retains the cast, costs and cooldowns. */
final class ProjectileRelease {
    private ProjectileRelease() {}

    private static int color(DbeMobEntity mob, Skill skill) {
        if (skill == SkillRegistry.SPIRIT_BOMB) return KiColor.rgb(2);
        MobProfile profile = mob.getProfile();
        int index = profile.colorForSkill(skill.id, -1);
        if (index <= 0) index = skill.kiColor;
        if (index <= 0) index = profile.attackColors.length > 0 ? profile.attackColors[0] : 2;
        return KiColor.rgb(index);
    }

    static DbeKiWave beam(DbeMobEntity mob, EntityLivingBase target, Skill skill, Vec3 aim,
                          float damage, int channel) {
        DbeKiWave wave = new DbeKiWave(mob.worldObj);
        wave.setVisualSkillId(skill.id);
        wave.setSpiral(skill.spiral());
        wave.setup(mob.combatHost == null ? mob : mob.combatHost, target, skill.orbSize * .62F, damage,
                color(mob, skill), 0xFFFFFF, channel, aim);
        if (!mob.worldObj.spawnEntityInWorld(wave)) return null;
        CombatSounds.fire(mob, skill);
        if (DbeLog.isDebug())
            DbeLog.debug("wave: {} channel={}t target={} dist={}", skill.name, channel,
                    target == null ? "null" : target.getCommandSenderName(),
                    target == null ? 0.0D : mob.getDistanceToEntity(target));
        return wave;
    }

    static boolean blast(DbeMobEntity mob, EntityLivingBase target, Skill skill, Vec3 aim,
                         float damage, int shotNumber, boolean playerMove, float spiritProgress) {
        boolean barrage = skill == SkillRegistry.KI_BARRAGE;
        boolean destruction = skill == SkillRegistry.HAKAI_BLAST;
        boolean spirit = skill == SkillRegistry.SPIRIT_BOMB;
        int rgb = destruction ? 0xBE5CFF : color(mob, skill);
        Vec3 look = mob.getLook(1.0F);
        double offset = mob.width + .6D;
        double x = mob.posX + look.xCoord * offset;
        double y = mob.posY + mob.height * .55D;
        double z = mob.posZ + look.zCoord * offset;
        float size = skill.orbSize;
        if (spirit) {
            x = mob.posX;
            y = mob.posY + mob.height + 3 + spiritProgress * 5.5;
            z = mob.posZ;
            size = (.12F + 6.48F * (float)Math.pow(spiritProgress, 1.3D)) / .88F;
        } else if (barrage) {
            // Numbered from one. A blocked spawn still consumed the previous hand.
            double side = (shotNumber & 1) != 0 ? .28 : -.28;
            x += look.zCoord * side;
            z -= look.xCoord * side;
        }
        DbeKiBlast blast = new DbeKiBlast(mob.worldObj);
        if (barrage) blast.markBarrage();
        if (skill == SkillRegistry.QUICK_SHOT) blast.markQuickShot();
        if (skill == SkillRegistry.KI_BIG || destruction) blast.markHeavy();
        if (target != null && DbeLog.isDebug())
            DbeLog.debug("aim {} targetEye={} mobEye={} dist={}", skill.name,
                    target.posY + target.getEyeHeight(), mob.posY + mob.height * .55D, mob.getDistanceToEntity(target));

        float spread = skill.shots > 1 ? .12F : 0F;
        float speed = skill.orbSpeed * 1.25F;
        if (playerMove && barrage && target != null) {
            double pace = mob.pursuit.speed(target);
            speed = (float)Math.max(speed, Math.min(5, 1.55 + pace));
            aim = mob.pursuit.aim(target, x, y, z, speed);
            // Bound spread at the target plane, not just at the muzzle.
            spread = (float)Math.min(.052, .54 / Math.max(1, mob.getDistanceToEntity(target)));
        }
        blast.setup(mob.combatHost == null ? mob : mob.combatHost, target, x, y, z, size,
                rgb, destruction ? 0x38085C : rgb, damage, speed, skill == SkillRegistry.QUICK_SHOT ? .06F : .4F,
                false, KiGuidance.LIMIT, spread, aim);
        if (skill == SkillRegistry.KI_DISK) blast.setDisc(true);
        if (spirit) blast.markGatheredSpirit();
        if (!mob.worldObj.spawnEntityInWorld(blast)) return false;
        if (spirit) mob.followSpirit(blast);
        CombatSounds.fire(mob, skill);
        if (DbeLog.isDebug())
            DbeLog.debug("fire: {} {}/{}", skill.name, skill.shots > 1 ? shotNumber : 1, skill.shots);
        return true;
    }
}
