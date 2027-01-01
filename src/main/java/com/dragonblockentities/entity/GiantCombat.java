package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.Vec3;

/** One expanding ground contact per stomp. The ring and server share the same clock. */
public final class GiantCombat {
    public static final int LAND = 13;
    private final Set<Integer> touched = new HashSet<>();
    private final double x, y, z;
    private final float yaw;

    GiantCombat(DbeMobEntity mob) {
        x = mob.posX;
        y = mob.boundingBox.minY;
        z = mob.posZ;
        yaw = mob.rotationYaw;
        mob.stopForImpact();
    }

    public static double radius(double age) {
        double span = SkillRegistry.GIANT_STOMP.castTicks - LAND;
        return SkillRegistry.GIANT_STOMP.maxRange * Math.min(1, Math.max(0, age / span));
    }

    public static double footX(float heading, float width) {
        return width * (-.26*Math.cos(Math.toRadians(heading)) - .20*Math.sin(Math.toRadians(heading)));
    }

    public static double footZ(float heading, float width) {
        return width * (-.26*Math.sin(Math.toRadians(heading)) + .20*Math.cos(Math.toRadians(heading)));
    }

    static double reach(DbeMobEntity mob) {
        return Math.min(SkillRegistry.GIANT_TOSS.maxRange, mob.height*.57);
    }

    static boolean grounded(EntityLivingBase e) {
        return !e.isInWater() && !e.worldObj.getCollidingBoundingBoxes(e,
                e.boundingBox.contract(.04,0,.04).getOffsetBoundingBox(0,-.17,0)).isEmpty();
    }

    boolean tick(DbeMobEntity mob, int tick, double power) {
        if (!mob.isActionLocked() || !"giant_stomp".equals(mob.getCurrentAction())
                || !grounded(mob) || mob.getDistanceSq(x,y,z) > .18) return false;
        mob.rotationYaw = mob.rotationYawHead = mob.renderYawOffset = yaw;
        if (tick == LAND-2) CombatSounds.swing(mob,false);
        if (tick < LAND) return true;
        if (tick == LAND) mob.playSound(CombatSounds.LAND,1.65F,.62F);
        double cx = x + footX(yaw,mob.width), cz = z + footZ(yaw,mob.width);
        double outer = radius(tick-LAND), inner = radius(tick-LAND-1);
        for (Object object : mob.worldObj.getEntitiesWithinAABB(EntityLivingBase.class,
                mob.boundingBox.expand(outer+.6,1,outer+.6))) {
            EntityLivingBase target = (EntityLivingBase)object;
            double dx = target.posX-cx, dz = target.posZ-cz, dist = Math.hypot(dx,dz);
            if (dist > outer + target.width*.5 || dist + target.width*.5 < inner
                    || Math.abs(target.boundingBox.minY-y) > .68 || touched.contains(target.getEntityId())
                    || !CombatRules.canHit(mob,target) || !grounded(target) || SpinThrow.alreadyHeld(target)
                    || (!(target instanceof EntityPlayer) && target != mob.getAttackTarget()
                        && !CombatRules.canAcquire(mob,target))) continue;
            Vec3 from = Vec3.createVectorHelper(cx,y+.35,cz);
            Vec3 to = Vec3.createVectorHelper(target.posX,target.boundingBox.minY+.35,target.posZ);
            if (mob.worldObj.rayTraceBlocks(from,to) != null) continue;
            touched.add(target.getEntityId());
            HitResponse.Strike strike = new HitResponse.Strike(mob,target);
            double before = vitality(target);
            double base = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
            strike.melee(target,(float)(base * power * SkillRegistry.GIANT_STOMP.damageScale));
            if (strike.blocked || vitality(target) >= before || !target.isEntityAlive()) continue;
            mob.mind.connected(target);
            // The ground wave already marks contact. Keep the sound without a second melee ring.
            boolean guard = target instanceof EntityPlayer && PlayerRead.blocking((EntityPlayer) target);
            CombatSounds.contact(mob, target, guard ? DbeKiImpact.GUARD : DbeKiImpact.HEAVY, false);
            double impulse = (1.18 - .079*dist) / Math.max(.1,dist);
            target.motionX = dx*impulse;
            target.motionY = .55;
            target.motionZ = dz*impulse;
            target.velocityChanged = true;
        }
        return true;
    }

    private static double vitality(EntityLivingBase target) {
        return target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer)target)
            : target.getHealth() + target.getAbsorptionAmount();
    }
}
