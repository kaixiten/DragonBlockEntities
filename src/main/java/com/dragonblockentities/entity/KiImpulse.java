package com.dragonblockentities.entity;

import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.Vec3;

/** Server-side displacement. Damage, protection and collision stay with the incoming attack. */
final class KiImpulse {
    private KiImpulse() {}

    static double life(EntityLivingBase target) {
        return target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer)target)
                : target.getHealth()+target.getAbsorptionAmount();
    }

    static boolean movable(EntityLivingBase target) {
        if (target.worldObj.isRemote || !target.isEntityAlive() || target.ridingEntity!=null
                || Clash.locked(target) || DbeMobEntity.isProtectedPlayer(target)) return false;
        if (target instanceof DbeMobEntity) {
            DbeMobEntity npc=(DbeMobEntity)target;
            return !npc.beingThrown() && !npc.tossing() && npc.contest==null;
        }
        return !(target instanceof EntityPlayer) || !PlayerRead.blocking((EntityPlayer)target);
    }

    static Vec3 direction(Entity shot, Entity owner, EntityLivingBase victim) {
        Vec3 dir=Vec3.createVectorHelper(shot.motionX,shot.motionY,shot.motionZ);
        if (dir.lengthVector()<.001 && owner!=null)
            dir=Vec3.createVectorHelper(victim.posX-owner.posX,victim.posY-owner.posY,victim.posZ-owner.posZ);
        return dir.normalize();
    }

    // Don't add a fresh impulse to the previous tick's velocity. A stream of
    // pellets or a held beam should never accelerate the target without bound.
    static void apply(EntityLivingBase victim, Vec3 dir, double speed, double lift, boolean stream) {
        if (!movable(victim) || !(dir.lengthVector()>.01) || !(speed>0)) return;
        double x=dir.xCoord*speed, z=dir.zCoord*speed;
        double y=dir.yCoord*speed+lift*Math.max(0,1-Math.abs(dir.yCoord)*2);
        if (victim instanceof DbeMobEntity) {
            ((DbeMobEntity)victim).reaction.kiImpulse(x,y,z,stream);
        } else {
            victim.motionX=x;
            victim.motionZ=z;
            victim.motionY=y;
            victim.velocityChanged=true;
        }
    }

    static void nativeHit(EntityEnergyAtt shot, EntityLivingBase target) {
        if (shot.isSpiral() || shot.isShield() || shot.isExplosion()) return;
        Vec3 dir=direction(shot,shot.shootingEntity,target);
        if (shot.isWave() && shot.shooterHolds && shot.isContinuesWave() && shot.getShrink()==0
                && target instanceof DbeMobEntity && movable(target)) {
            ((DbeMobEntity)target).reaction.dbcContact(shot,dir);
            return;
        }
        boolean minor=shot.isLaser() || shot.isBarrage() || shot.isDisk();
        apply(target,dir,minor?.22:shot.isLargeBlast()?1.24:.80,minor?.04:shot.isLargeBlast()?.32:.16,false);
    }
}
