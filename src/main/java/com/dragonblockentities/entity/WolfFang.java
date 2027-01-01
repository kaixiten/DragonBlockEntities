package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;

/** One close-range cast. The target is owned by SkillExecutor, never reacquired here. */
final class WolfFang {
    static final String ACTION = "wolf_fang";
    private static final int[] CONTACT = {4, 8, 13, 18, 26};
    private static final int[] SHARE = {14, 14, 14, 18, 40};
    private static final float[] HEIGHT = {.75F, .48F, .56F, .82F, .64F};

    private int next, lastTick, lastShield, lastHurt, lastRevenge;

    static boolean canStart(DbeMobEntity mob, EntityLivingBase target) {
        if (target == null || target.noClip || SpinThrow.alreadyHeld(target)
                || !mob.onGround && !mob.hasFlightAbility()
                || Math.abs(mob.posY - target.posY) > 1.1) return false;
        if (target instanceof EntityPlayer && ThrowControl.justDodged((EntityPlayer)target)) return false;
        double x = target.posX - mob.posX, z = target.posZ - mob.posZ;
        double yaw = Math.toRadians(mob.rotationYaw);
        return z * Math.cos(yaw) - x * Math.sin(yaw) >= .55 * Math.hypot(x, z);
    }

    boolean recovering() {
        return next == CONTACT.length;
    }

    boolean advance(DbeMobEntity mob, EntityLivingBase target, int elapsed) {
        if (recovering()) return true;
        if (!ACTION.equals(mob.getCurrentAction()) || !canStart(mob, target)) return false;
        if (elapsed == CONTACT[next] - 1) CombatSounds.swing(mob, next != CONTACT.length - 1);
        if (elapsed != CONTACT[next]) return true;
        if (mob.getDistanceToEntity(target) > SkillRegistry.WOLF_FANG.maxRange
                || !CombatRules.canHit(mob, target) || !mob.canEntityBeSeen(target)) return false;

        boolean last = next == CONTACT.length - 1;
        EntityPlayer p = target instanceof EntityPlayer ? (EntityPlayer)target : null;
        boolean guarding = p != null && PlayerRead.blocking(p);
        HitResponse.Strike strike = new HitResponse.Strike(mob, target, !last);
        double attack = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        double total = attack * SkillRegistry.WOLF_FANG.damageScale * mob.skillExecutor().damageMultiplier();
        double before = vitality(target), vx = target.motionX, vy = target.motionY, vz = target.motionZ;
        hit(target, strike, (float)(total * SHARE[next] / 100));
        // An event may have interrupted the cast, countered or changed the target.
        if (!mob.skillExecutor().usingWolfFang() || mob.getAttackTarget() != target) return false;
        if (guarding || strike.blocked) {
            DbeKiImpact.contact(mob, target, DbeKiImpact.GUARD, HEIGHT[next]);
            return false;
        }
        if (!(vitality(target) < before)) return false;
        DbeKiImpact.contact(mob, target, last ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT, HEIGHT[next]);
        next++;
        if (p != null) mob.mind.connected(p);
        if (!target.isEntityAlive()) return true;
        if (last) {
            launch(mob, target, p);
        } else {
            // Do not stack four vanilla launches or pull back a retreating target.
            // Keep the velocity it already had before each contact.
            if (target.getAITarget() == strike.getEntity()) {
                target.motionX = vx;
                target.motionY = vy;
                target.motionZ = vz;
            }
            lastTick = target.ticksExisted;
            lastShield = target.hurtResistantTime;
            lastHurt = target.hurtTime;
            lastRevenge = target.func_142015_aE();
        }
        return true;
    }

    private void hit(EntityLivingBase target, HitResponse.Strike strike, float damage) {
        // Only borrow the remainder of our own previous, confirmed vanilla hit.
        // Never expose the victim to another attacker between contacts.
        int age = target.ticksExisted - lastTick, shield = target.hurtResistantTime;
        boolean linked = next > 0 && age >= 3 && age < 10 && target.maxHurtResistantTime == 20
                && shield > 10 && shield <= lastShield - age + 1 && target.hurtTime <= lastHurt
                && target.func_142015_aE() == lastRevenge && target.getAITarget() == strike.getEntity();
        try {
            if (linked) target.hurtResistantTime = 10;
            strike.melee(target, damage);
        } finally {
            if (linked && target.hurtResistantTime == 10) target.hurtResistantTime = shield;
        }
    }

    private static double vitality(EntityLivingBase t) {
        return t instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer)t) : t.getHealth();
    }

    private static void launch(DbeMobEntity mob, EntityLivingBase t, EntityPlayer p) {
        if (p != null) {
            mob.duel.contact(p, true);
            mob.duel.launch.begin(p, false);
            mob.duel.knockedBack();
            mob.kickLaunch.beginCombo(p, true);
        } else if (t instanceof DbeMobEntity) {
            ((DbeMobEntity)t).reaction.finisher(mob, false);
        } else {
            double dx = t.posX - mob.posX, dz = t.posZ - mob.posZ;
            double speed = 1.55 / Math.max(.1, Math.hypot(dx, dz));
            t.addVelocity(dx * speed, .48, dz * speed);
            t.velocityChanged = true;
        }
    }
}
