package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** One live projectile per side. A beam terminates at the seam, a sphere touches it. */
final class KiSide {
    final Entity shot;
    final double radius;
    // A defensive field stays attached to its caster, only its pressure front travels.
    private Entity field;
    double height() { return shot instanceof DbeKiWave ? ((DbeKiWave)shot).muzzleHeight() : .65; }
    double forward() { return shot instanceof DbeKiWave ? ((DbeKiWave)shot).muzzleForward() : 0; }

    KiSide(DbeKiWave wave) {
        shot = wave;
        radius = 0;
    }

    KiSide(DbeKiBlast ball) {
        shot = ball;
        radius = ball.visualSize() * (ball.isSpirit() ? .88 : .60);
    }

    boolean gatheredSpirit() {
        return shot instanceof DbeKiBlast && ((DbeKiBlast)shot).gatheredSpirit();
    }

    // Keep the shooting hand even when the cast has already finished. The
    // projectile, unlike the caster's current action, still identifies the move.
    String pressAction() {
        if (shot instanceof DbeKiBlast)
            return ((DbeKiBlast)shot).isSpirit() ? "ki_press_ball" : "ki_press_single";
        return ((DbeKiWave)shot).isSpiral() || ((DbeKiWave)shot).visualSkillId() == SkillRegistry.FINGER_BEAM.id
                ? "ki_press_single" : "ki_press_wave";
    }

    static KiSide from(KiRival rival, EntityLivingBase target) {
        EntityLivingBase p = rival.caster;
        if (rival.shot instanceof DbeKiWave) return new KiSide((DbeKiWave)rival.shot);
        if (rival.shot instanceof DbeKiBlast) return new KiSide((DbeKiBlast)rival.shot);
        if (rival.beam) {
            DbeKiWave wave = new DbeKiWave(p.worldObj);
            if (rival.spiral) {
                wave.setSpiral(true);
                wave.setVisualSkillId(SkillRegistry.SPECIAL_BEAM_CANNON.id);
            } else if (rival.laser) wave.setVisualSkillId(SkillRegistry.FINGER_BEAM.id);
            wave.setup(p, target, Math.max(.42f, rival.width), rival.damage, rival.rgb, 0xffffff, 100);
            return new KiSide(wave);
        }
        Entity old = rival.shot;
        DbeKiBlast ball = new DbeKiBlast(p.worldObj);
        float size = rival.width / (rival.spirit ? .88f : .60f);
        float speed = (float)Math.sqrt(old.motionX * old.motionX + old.motionY * old.motionY + old.motionZ * old.motionZ);
        ball.setup(p, target, old.posX, old.posY, old.posZ, size, rival.rgb, 0xffffff,
                rival.damage, Math.max(.1f, speed), .4f, false, 0, 0);
        ball.setSpirit(rival.spirit);
        ball.setDisc(rival.disc);
        if (rival.heavy) ball.markHeavy();
        if (rival.barrage) ball.markBarrage();
        ball.holdForClash();
        KiSide side = new KiSide(ball);
        if (rival.field) side.field = old;
        return side;
    }

    // Only the DBE side draws the seam. No transient impact entities are needed.
    void start(Clash duel, EntityLivingBase contactTarget, KiSide opposite) {
        if (shot instanceof DbeKiWave) ((DbeKiWave)shot).channel(duel, contactTarget != null,
                opposite.radius > 0 ? opposite.shot.getEntityId() : -1);
        else {
            DbeKiBlast blast = (DbeKiBlast)shot;
            blast.holdForClash();
            if (contactTarget != null) blast.showContact(contactTarget);
        }
    }

    Vec3 placeBall(Vec3 seam, Vec3 axis, int sign, boolean againstBall) {
        DbeKiBlast ball = (DbeKiBlast)shot;
        double along = sign * radius;
        Vec3 center = seam.addVector(axis.xCoord * along, axis.yCoord * along, axis.zCoord * along);
        // Keep the centre on the firing line. Only compress the visible shell when
        // there is actual ground underneath it; high-altitude casts retain full size.
        MovingObjectPosition ground = shot.worldObj.rayTraceBlocks(center.addVector(0, 0, 0),
                center.addVector(0, -radius * 1.04, 0));
        double visible = radius;
        if (ground != null) {
            // Two balls share a fixed tangent point. Their centres move with their
            // radii, so account for that vertical travel when fitting each shell.
            double slope = againstBall ? sign * axis.yCoord : 0;
            double limit = ((againstBall ? seam : center).yCoord - ground.hitVec.yCoord) / (1.04 - slope);
            visible = Math.min(radius, Math.max(.1, limit));
        }
        visible = ball.setClashRadius(visible);
        double shift = sign * (radius - visible);
        if (againstBall) center = center.addVector(-axis.xCoord * shift, -axis.yCoord * shift, -axis.zCoord * shift);
        ball.pushTo(center.xCoord, center.yCoord, center.zCoord);
        return againstBall ? seam : seam.addVector(axis.xCoord * shift, axis.yCoord * shift, axis.zCoord * shift);
    }

    void finish(boolean won, EntityLivingBase target) {
        if (field != null) {
            shot.setDead();
            if (!won && !field.isDead) field.setDead();
        } else if (!won) shot.setDead();
        else if (shot instanceof DbeKiWave) ((DbeKiWave)shot).channel(null, false, -1);
        else ((DbeKiBlast)shot).releaseFromClash(target);
    }
}
