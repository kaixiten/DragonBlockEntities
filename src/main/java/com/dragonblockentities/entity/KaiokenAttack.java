package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.Vec3;

/** The rush locks one opponent. Kamehameha commits to a line before the hands push forward. */
final class KaiokenAttack {
    // The call starts on contact. Only the draw and thrust remain after the kick.
    static final int CHARGE_TICKS=7;
    private final DbeMobEntity mob;
    private final float power;
    private double dx, dz;
    private int connected, previousBlowTick;

    private static double dashStep(int age) {
        return Math.min(1.42, .60 + .325 * (age - 4));
    }

    private static double firstReach(float width) { return width * .5 + 1.19; }

    static boolean canReach(double gap, float width, double retreat) {
        double reach = firstReach(width);
        for (int age = 4; age <= 8; age++) reach += dashStep(age);
        return gap + retreat * 8 < reach;
    }

    static boolean canStart(DbeMobEntity mob, EntityLivingBase t) {
        return "goku".equals(mob.currentModelKey()) && !mob.isActionLocked() && mob.scriptedMode()==0
                && !mob.reaction.holdingGround() && mob.ridingEntity==null && mob.riddenByEntity==null
                && !SpinThrow.alreadyHeld(t) && !t.noClip && Math.abs(mob.posY-t.posY)<1.6
                && clearOpening(mob, t);
    }

    // Eye contact can clear a low wall while the first dash hits it.
    // Check only to striking range. The rush can cross a gap without a floor.
    private static boolean clearOpening(DbeMobEntity mob, EntityLivingBase t) {
        double x = t.posX - mob.posX, z = t.posZ - mob.posZ;
        double gap = Math.hypot(x, z);
        if (gap < firstReach(t.width)) return true;
        double fraction = (gap - firstReach(t.width) + .01) / gap;
        return mob.pursuit.laneClear(x * fraction, (t.posY - mob.posY) * fraction, z * fraction, true);
    }

    KaiokenAttack(DbeMobEntity mob) {
        this.mob=mob;
        power=(float)(mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue()
                * mob.skillExecutor().damageMultiplier() * SkillRegistry.KAIOKEN_ATTACK.damageScale);
        mob.stopForImpact();
        double angle=Math.toRadians(mob.rotationYaw);
        dx=-Math.sin(angle);
        dz=Math.cos(angle);
        mob.playSound("dragonblockentities:combat.flight",.62F,.74F);
    }

    private void track(EntityLivingBase t, double degrees) {
        double x=t.posX-mob.posX, z=t.posZ-mob.posZ;
        if (Math.hypot(x,z)<.25) return;
        double turn=Math.atan2(dx*z-dz*x,dx*x+dz*z), limit=Math.toRadians(degrees);
        double a=Math.atan2(dz,dx)+Math.max(-limit,Math.min(limit,turn));
        dx=Math.cos(a);
        dz=Math.sin(a);
    }

    private void follow(EntityLivingBase t, double speed) {
        double gap=(t.posX-mob.posX)*dx+(t.posZ-mob.posZ)*dz;
        double step=Math.min(speed,Math.max(0,gap-t.width*.5-.64));
        double rise=Math.max(-.28,Math.min(.28,t.posY-mob.posY));
        mob.kaiokenStep(step*dx,rise,step*dz);
    }

    boolean canContinue(EntityLivingBase t) {
        return mob.isEntityAlive() && mob.isActionLocked() && mob.ridingEntity==null && !mob.grab.held()
                && t!=null && mob.getAttackTarget()==t && CombatRules.canHit(mob,t)
                && !SpinThrow.alreadyHeld(t) && !t.noClip;
    }

    Vec3 aimWave(EntityLivingBase t) {
        if (mob.canEntityBeSeen(t)) track(t,10);
        mob.rotationYawHead=mob.renderYawOffset=mob.rotationYaw=(float)Math.toDegrees(Math.atan2(-dx,dz));
        double distance=Math.max(1,Math.hypot(t.posX-mob.posX,t.posZ-mob.posZ));
        return Vec3.createVectorHelper(mob.posX+dx*distance,t.posY+t.height*.6,mob.posZ+dz*distance);
    }

    float waveDamage() { return power*.38F; }

    // Zero moves to the two-handed finisher. A negative value interrupts the whole move.
    int tick(EntityLivingBase t, int age) {
        if (t.getDistanceSqToEntity(mob)>81 || !mob.canEntityBeSeen(t)) return 0;
        // Commit to a line for the first dash. A lateral dodge must be able to beat it.
        if (age<4 || age>=9) track(t,age<4 ? 12 : 18);
        mob.rotationYawHead=mob.renderYawOffset=mob.rotationYaw=(float)Math.toDegrees(Math.atan2(-dx,dz));
        if (age==4 || age==12) CombatSounds.dash(mob,true);
        if (age==5 || age==16 || age==20 || age==25) CombatSounds.swing(mob,false);
        if (age>=4 && age<=8 && connected==0) follow(t,dashStep(age));
        else if (age==9 || age==10) mob.kaiokenStep(-dx*.12,0,-dz*.12);
        else if (age>=11 && age<=15) follow(t,Math.min(1.45,.55+.3*(age-11)));
        else if (age>=16 && age<=29 && connected<4) follow(t,age<=19 ? .26 : age<=24 ? .38 : .18);

        // Confirm each strike once within its active frames, even on a low-TPS server.
        int first=connected==0 ? 6 : connected==1 ? 17 : connected==2 ? 21 : 27;
        int last=connected==0 ? 8 : connected==1 ? 19 : connected==2 ? 24 : 29;
        // The opening dash can land as late as tick eight. A fixed tick 17
        // follow-up could then hit our own ten-tick protection, cancelling the
        // rush and its Kamehameha. Use the existing contact windows, never
        // reset the victim's invulnerability or postpone a genuine dodge.
        if (connected==1 || connected==3) first=Math.max(first,previousBlowTick+10);
        if (connected<4 && age>=first && age<=last) {
            double x=t.posX-mob.posX,z=t.posZ-mob.posZ,along=x*dx+z*dz;
            if (along>.1 && along<firstReach(t.width) && Math.abs(x*dz-z*dx)<t.width*.5+.49
                    && Math.abs(t.posY-mob.posY)<.95 && mob.canEntityBeSeen(t)) {
                if (!strike(mob,t,connected,power,dx,dz)) return -1;
                if (connected==0 && mob.kaiokenActive() && t.isEntityAlive()) mob.startKaiokenCall();
                if (connected==0 || connected==1) previousBlowTick=age;
                connected++;
            } else if (age==last) return 0;
        }
        return SkillRegistry.KAIOKEN_ATTACK.castTicks-age;
    }

    private static final float[] SHARES={.18F,.14F,.14F,.16F};
    private static final float[] HEIGHT={.74F,.55F,.79F,.65F};
    private static final double[] PUSH={.63,.065,.075,.86};

    private static boolean strike(DbeMobEntity mob, EntityLivingBase t, int part, float power, double x, double z) {
        boolean guard=t instanceof EntityPlayer && PlayerRead.blocking((EntityPlayer)t);
        HitResponse.Strike source=new HitResponse.Strike(mob,t);
        double before=vitality(t);
        boolean immune=t.hurtResistantTime>t.maxHurtResistantTime/2;
        boolean accepted=source.melee(t,power*SHARES[part]);
        boolean hit=accepted || vitality(t)<before;
        if (guard || source.blocked) {
            DbeKiImpact.contact(mob,t,DbeKiImpact.GUARD,HEIGHT[part]);
            return false;
        }
        // Vanilla may still protect the target during the rapid body/hook pair.
        // Keep the second touch visible without stripping immunity or repeating damage.
        if (!hit && !(part==2 && immune)) return false;
        DbeKiImpact.contact(mob,t,part>=3 ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT,HEIGHT[part],!hit);
        if (hit && t.isEntityAlive()) {
            if (t instanceof EntityPlayer) mob.mind.connected(t);
            t.motionX=x*PUSH[part];
            t.motionZ=z*PUSH[part];
            t.motionY=part==0 ? .12 : part==3 ? .08 : .015;
            t.velocityChanged=true;
        }
        return true;
    }

    private static double vitality(EntityLivingBase t) {
        return t instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer)t) : t.getHealth();
    }
}
