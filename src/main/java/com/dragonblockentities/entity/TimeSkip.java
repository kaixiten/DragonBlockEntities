package com.dragonblockentities.entity;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.Vec3;

/** Hit's single-target skip. All decisions, contact and expiry belong to the server. */
final class TimeSkip {
    static final String ACTION = "time_skip";
    private static final int STEP = 5, CONTACT = STEP + 2, LENGTH = 16, COOLDOWN = 160;
    private static final WeakHashMap<EntityLivingBase,WeakReference<TimeSkip>> HELD = new WeakHashMap<>();
    private final DbeMobEntity caster;
    private final EntityLivingBase target;
    private final double aimX, aimY, aimZ;
    private long until;
    private double anchorX, anchorY, anchorZ;

    private TimeSkip(DbeMobEntity caster, EntityLivingBase target) {
        this.caster = caster;
        this.target = target;
        aimX = target.posX;
        aimY = target.posY;
        aimZ = target.posZ;
    }

    static boolean frozen(Entity target) {
        if (!(target instanceof EntityLivingBase) || target.worldObj.isRemote || HELD.isEmpty()) return false;
        WeakReference<TimeSkip> ref = HELD.get(target);
        if (ref == null) return false;
        TimeSkip move = ref.get();
        if (move != null && target.worldObj.getTotalWorldTime() < move.until
                && move.caster.timeSkip == move && move.active() && move.nearAnchor()) return true;
        HELD.remove(target);
        return false;
    }

    private boolean nearAnchor() {
        return target.getDistanceSq(anchorX,anchorY,anchorZ) < .85 * .85
                && caster.getDistanceSqToEntity(target) <= 3.24;
    }

    private static boolean valid(DbeMobEntity mob, EntityLivingBase target) {
        return mob.isEntityAlive() && (mob.combatHost == null || mob.combatHost.isEntityAlive())
                && "dbc_hit".equals(mob.currentModelKey()) && mob.getAttackTarget() == target
                && CombatRules.canHit(mob,target) && !target.noClip && !target.isEntityInvulnerable()
                && !mob.isRiding() && !target.isRiding() && target.riddenByEntity == null
                && !mob.isSkillSuppressed() && !mob.reaction.occupied() && !mob.reaction.holdingGround()
                && !Hakai.isMarked(target) && !Hakai.isMarked(mob)
                && !(target instanceof EntityPlayer && ThrowControl.justDodged((EntityPlayer)target));
    }

    private boolean active() {
        return caster.isActionLocked() && ACTION.equals(caster.getCurrentAction()) && valid(caster,target);
    }

    static boolean tryStart(DbeMobEntity mob, EntityLivingBase target) {
        if (!"dbc_hit".equals(mob.currentModelKey()) || mob.worldObj.isRemote || mob.timeSkip != null
                || mob.ticksExisted < mob.nextTimeSkip || mob.isActionLocked() || mob.strikeCommitted()
                || mob.scriptedMode() != 0 || mob.gripPartner() != null || mob.ki.charging()
                || mob.isCasting() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || mob.companion.rescue.active() || !valid(mob,target) || frozen(target) || frozen(mob)
                || target.width > 1.5 || target.height > 3 || SpinThrow.alreadyHeld(target)
                || target instanceof DbeMobEntity && ((DbeMobEntity)target).gripPartner() != null) return false;
        double dist = mob.getDistanceSqToEntity(target);
        if (dist < .81 || dist > 100 || !mob.canEntityBeSeen(target) || !mob.startAction(ACTION,LENGTH)) return false;
        mob.nextTimeSkip = mob.ticksExisted + COOLDOWN;
        mob.timeSkip = new TimeSkip(mob,target);
        mob.stopForImpact();
        mob.faceEntity(target,180,80);
        mob.playSound("random.orb",.55F,.52F);
        effect(mob,DbeKiImpact.SKIP_TELL);
        return true;
    }

    private static void effect(EntityLivingBase body, byte kind) {
        DbeKiImpact.spawn(body.worldObj, Vec3.createVectorHelper(body.posX,body.boundingBox.minY + body.height*.60,body.posZ),
            Math.max(.7F,Math.min(1.45F,body.height*.56F)),0x78DFFF,kind);
    }

    void end() {
        WeakReference<TimeSkip> ref = HELD.get(target);
        if (ref != null && ref.get() == this) HELD.remove(target);
        if (caster.timeSkip == this) caster.timeSkip = null;
    }

    private void abort() {
        end();
        if (ACTION.equals(caster.getCurrentAction())) caster.cancelAction();
    }

    void tick() {
        int age = LENGTH - caster.actionTicks();
        if (age > CONTACT) {
            if (age >= LENGTH-1 || !caster.isActionLocked() || !ACTION.equals(caster.getCurrentAction())) end();
            return;
        }
        if (!active() || !caster.canEntityBeSeen(target) || SpinThrow.alreadyHeld(target)) {
            abort();
            return;
        }
        caster.stopForImpact();
        caster.motionY = 0;
        caster.faceEntity(target,180,80);
        if (age < STEP) return;
        if (age == STEP) {
            // Commit to the tell. A dash out, a wall or another hold wins before the snap.
            if (target.getDistanceSq(aimX,aimY,aimZ) > 2.25*2.25 || frozen(target)
                    || !caster.moveBehind(target,false,Math.max(1.03,(caster.width+target.width)*.5+.09))) {
                abort();
                return;
            }
            caster.markRearStrikeBlink();
            anchorX = target.posX;
            anchorY = target.posY;
            anchorZ = target.posZ;
            until = caster.worldObj.getTotalWorldTime() + CONTACT - STEP;
            HELD.put(target,new WeakReference<>(this));
            effect(target,DbeKiImpact.SKIP_FIELD);
            caster.playSound("dragonblockentities:combat.flight",.65F,1.68F);
        }
        if (!nearAnchor() || until == 0) { abort(); return; }
        if (age < CONTACT) {
            target.motionX = target.motionY = target.motionZ = 0;
            target.velocityChanged = true;
            if (target instanceof EntityPlayerMP) {
                EntityPlayerMP player = (EntityPlayerMP)target;
                if (player.playerNetServerHandler != null && target.getDistanceSq(anchorX,anchorY,anchorZ) > .04)
                    player.playerNetServerHandler.setPlayerLocation(anchorX,anchorY,anchorZ,player.rotationYaw,player.rotationPitch);
                MeleePause.queue(player);
            }
            return;
        }
        // The lock has expired. Exactly one ordinary server hit, including DBC guard and dodge.
        HELD.remove(target);
        if (caster.worldObj.getTotalWorldTime() > until+1 || !caster.canEntityBeSeen(target)) { abort(); return; }
        HitResponse.Strike hit = new HitResponse.Strike(caster,target,false);
        float power = (float)(caster.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue()
                * caster.skillExecutor().damageMultiplier());
        double before = target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer)target) : target.getHealth();
        boolean landed = hit.melee(target,power);
        double after = target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer)target) : target.getHealth();
        if (hit.blocked || landed || after < before) {
            DbeKiImpact.contact(caster,target,hit.blocked ? DbeKiImpact.GUARD : DbeKiImpact.HEAVY,.69F);
            if (!hit.blocked && target instanceof EntityPlayer) caster.mind.connected(target);
        }
        target.worldObj.playSoundEffect(anchorX,anchorY+target.height*.6,anchorZ,"dig.glass",.56F,1.18F);
    }
}
