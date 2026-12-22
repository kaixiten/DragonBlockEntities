package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;

/** DragonMineZ grab timing, driven by the attacker's existing melee cast clock. */
final class SpinThrow {
    static final int CATCH = 5, RELEASE = 50;
    // Four turns plus 270 degrees. At release the outward radius is perpendicular
    // to the committed attack line, and the tangent points down that line.
    private static final float RELEASE_ANGLE = -1710F;
    private final DbeMobEntity mob;
    private EntityLivingBase victim;
    private SpinThrow holder; // DBE victim only. No persistent data or tick hook on players.
    private long updated;
    private double originX, originY, originZ, lastX, lastY, lastZ;
    private double arcX, arcZ;
    private float yaw;

    SpinThrow(DbeMobEntity mob) { this.mob = mob; }

    static float angle(float tick) {
        if (tick <= 8) return 0;
        if (tick <= RELEASE) {
            float t = (tick-8)/(RELEASE-8);
            return RELEASE_ANGLE*t*(.38F+.62F*t);
        }
        // Only the caster follows through. Match the angular velocity at separation,
        // then plant the front foot and settle facing the original attack line.
        float t = tick - RELEASE;
        if (t < 4) return RELEASE_ANGLE - 33*t*(2-t/4);
        float settle = Math.min(1, (t-4)/5);
        return -1842 + 42*settle*settle*(3-2*settle);
    }

    boolean holding(EntityLivingBase target) {
        if (mob.worldObj != target.worldObj || !mob.isEntityAlive() || !mob.isCasting() || !mob.isActionLocked()) return false;
        boolean spin = mob.getCastingSkill() == SkillRegistry.GRAB.id && "grab".equals(mob.getCurrentAction());
        boolean drive = mob.carryingForDrive();
        if (!spin && !drive) return false;
        if (mob.worldObj.isRemote) return mob.gripPartner() == target;
        return victim == target && mob.getAttackTarget() == target && mob.worldObj.getTotalWorldTime() - updated <= 2;
    }

    boolean held() {
        if (holder == null) return false;
        if (holder.holding(mob)) return true;
        // The owner can unload or die before its next skill tick.
        holder = null;
        mob.grip(null);
        if ("grabbed".equals(mob.getCurrentAction()) || "hit_heavy".equals(mob.getCurrentAction())) mob.cancelAction();
        return false;
    }

    static boolean available(EntityLivingBase target, boolean breakGuard) {
        if (target.ridingEntity != null || target.riddenByEntity != null || target.isDead || target.noClip
                || target.isEntityInvulnerable() || target.width > 1.25F || target.height > 3F) return false;
        if (target instanceof EntityPlayer)
            return !((EntityPlayer)target).capabilities.disableDamage && !((EntityPlayer)target).isPlayerSleeping();
        if (!(target instanceof DbeMobEntity)) return false;
        DbeMobEntity other = (DbeMobEntity)target;
        return !other.getProfile().trainer && !other.companion.rescue.active() && !other.reaction.launched()
                && !other.reaction.countering() && (breakGuard || !other.reaction.preparing());
    }

    static boolean alreadyHeld(EntityLivingBase target) {
        return target instanceof EntityPlayer ? ThrowControl.holderOf((EntityPlayer)target) != null
                : target instanceof DbeMobEntity && ((DbeMobEntity)target).grab.held();
    }

    private double radius(EntityLivingBase target) {
        return (mob.width + target.width) * .5 + .35;
    }

    boolean canStart(EntityLivingBase target) {
        if (!available(target,false) || holder != null || mob.ridingEntity != null || mob.riddenByEntity != null
                || mob.isActionLocked() || mob.scriptedMode() != 0 || mob.companion.rescue.active()
                || mob.footwork.active() || mob.duel.lights.active() || mob.duel.launch.pursuing()
                || mob.getDistanceSqToEntity(target) < .25 || Math.abs(target.posY-mob.posY) > .58) return false;
        if (alreadyHeld(target)) return false;
        // Don't commit in a corner or under a low ceiling. Recheck the moving body every tick.
        double r = radius(target) + target.width*.5;
        AxisAlignedBB space = AxisAlignedBB.getBoundingBox(mob.posX-r, mob.boundingBox.minY+.02, mob.posZ-r,
                mob.posX+r, mob.boundingBox.minY+.6+target.height, mob.posZ+r);
        return clear(target, space);
    }

    private boolean clear(EntityLivingBase target, AxisAlignedBB box) {
        return mob.worldObj.checkChunksExist(MathHelper.floor_double(box.minX),MathHelper.floor_double(box.minY),
                MathHelper.floor_double(box.minZ), MathHelper.floor_double(box.maxX),MathHelper.floor_double(box.maxY),
                MathHelper.floor_double(box.maxZ)) && mob.worldObj.getCollidingBoundingBoxes(target, box).isEmpty()
                && !mob.worldObj.isAnyLiquid(box) && !mob.worldObj.func_147470_e(box);
    }

    void begin() {
        originX = mob.posX;
        originY = mob.posY;
        originZ = mob.posZ;
        yaw = mob.rotationYaw;
        mob.stopForImpact();
        mob.motionY = 0;
    }

    boolean advance(EntityLivingBase target, int tick) {
        if (!mob.isActionLocked() || !"grab".equals(mob.getCurrentAction())
                || !CombatRules.canHit(mob, target) || !available(target,false)
                || mob.getDistanceSq(originX,originY,originZ) > .16 || mob.ridingEntity != null
                || mob.riddenByEntity != null) return false;
        mob.rotationYawHead = mob.renderYawOffset = mob.rotationYaw = yaw;
        mob.motionX = mob.motionY = mob.motionZ = mob.fallDistance = 0;
        if (tick == CATCH-1) CombatSounds.swing(mob,false);
        if (tick < CATCH) return true;
        DbeMobEntity other = target instanceof DbeMobEntity ? (DbeMobEntity)target : null;
        if (tick == CATCH) {
            if (!mob.canLandStrike(target) || mob.getDistanceToEntity(target) > SkillRegistry.GRAB.maxRange
                    || Math.abs(target.posY-originY) > .58 || alreadyHeld(target)) return false;
        } else if (victim != target || target.getDistanceSq(lastX,lastY,lastZ) > 1.44
                || other != null && (other.grab.holder != this || !other.isActionLocked()
                    || !"grabbed".equals(other.getCurrentAction()))) return false;

        float facing = yaw + angle(tick);
        double radians = Math.toRadians(facing);
        double nextX = originX - Math.sin(radians)*radius(target);
        double nextZ = originZ + Math.cos(radians)*radius(target);
        // A player's camera follows the actual body. Keep that body at the release point
        // during the spin. The model follows the same four-turn arc as an NPC on screen.
        double x = other == null && tick > CATCH ? lastX : nextX;
        double z = other == null && tick > CATCH ? lastZ : nextZ;
        double y = originY + .6*Math.min(1, (tick-CATCH)/7.0);
        // Check the whole chord as well as the end point. Never pull a target through cover.
        AxisAlignedBB swept = target.boundingBox.addCoord(x-target.posX, y-target.posY, z-target.posZ);
        if (!clear(target,swept)) return false;
        if (other == null && tick > CATCH) {
            AxisAlignedBB arc = target.boundingBox.getOffsetBoundingBox(arcX-target.posX, lastY-target.posY, arcZ-target.posZ);
            if (!clear(target,arc.addCoord(nextX-arcX,y-lastY,nextZ-arcZ))) return false;
        }
        arcX = nextX;
        arcZ = nextZ;
        if (tick == CATCH && !capture(target, "grabbed", RELEASE-CATCH+1)) return false;
        refresh();
        lastX = x;
        lastY = y;
        lastZ = z;
        target.motionX = target.motionY = target.motionZ = target.fallDistance = 0;
        target.onGround = false;
        if (target instanceof EntityPlayerMP && ((EntityPlayerMP)target).playerNetServerHandler != null) {
            // Hold velocity instead of repeatedly sending look corrections while the user
            // turns their camera. Re-seat only at capture or when input displaces the body.
            if (tick == CATCH || target.getDistanceSq(x,y,z) > .0144) {
                ((EntityPlayerMP)target).playerNetServerHandler.setPlayerLocation(x,y,z,target.rotationYaw,target.rotationPitch);
            }
            target.motionY = tick < CATCH+7 ? .6/7 : 0;
            target.velocityChanged = true;
        } else {
            target.setPosition(x,y,z);
            if (other != null) other.rotationYaw = other.renderYawOffset = other.rotationYawHead = facing+180;
        }
        // One pass of wind per revolution. The intervals tighten with the spin.
        int pass = (int)((180-angle(tick))/360);
        if (pass > (int)((180-angle(tick-1))/360))
            mob.playSound("dragonblockentities:combat.swing", .24F+.048F*pass, .68F+.11F*pass);
        return true;
    }

    // Both grabs share one owner, cancellation path and input lock.
    boolean capture(EntityLivingBase target, String pose, int ticks) {
        if (alreadyHeld(target)) return false;
        if (target instanceof DbeMobEntity) {
            DbeMobEntity other = (DbeMobEntity)target;
            other.stopForImpact();
            other.interruptForHit();
            if (!other.startAction(pose,ticks)) return false;
            other.grab.holder = this;
            other.grip(mob);
        } else {
            // stopUsingItem() would consume a Senzu.
            ((EntityPlayer)target).clearItemInUse();
        }
        victim = target;
        mob.grip(target);
        refresh();
        mob.playSound("dragonblockentities:combat.hook",.66F,.8F);
        return true;
    }

    void refresh() { updated = mob.worldObj.getTotalWorldTime(); }

    void drop() {
        if (victim instanceof DbeMobEntity) {
            DbeMobEntity other = (DbeMobEntity)victim;
            if (other.grab.holder == this) {
                other.grab.holder = null;
                other.grip(null);
                if ("grabbed".equals(other.getCurrentAction()) || "hit_heavy".equals(other.getCurrentAction())) other.cancelAction();
            }
        }
        mob.grip(null);
        victim = null;
    }

    void release(EntityLivingBase target, double multiplier) {
        if (target != victim) return;
        drop();
        EntityPlayer player = target instanceof EntityPlayer ? (EntityPlayer)target : null;
        float before = player == null ? target.getHealth() : CombatRules.vitality(player);
        double base = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        HitResponse.Strike strike = new HitResponse.Strike(mob,target);
        target.attackEntityFrom(strike, (float)(base * multiplier));
        float after = player == null ? target.getHealth() : CombatRules.vitality(player);
        if (after >= before || strike.blocked) {
            if (player != null) mob.duel.resisted(player);
            return;
        }
        mob.mind.connected(target);
        DbeKiImpact.contact(mob,target,DbeKiImpact.HEAVY,.64F);
        if (!target.isEntityAlive() || !CombatRules.canHit(mob,target)) return;
        // v = omega * r at the outstretched body's centre of mass. Use the ideal arc
        // for both kinds of target, including a player whose viewpoint stayed still.
        double omega = Math.toRadians(angle(RELEASE-1) - angle(RELEASE));
        double speed = Math.min(2.15, omega*(radius(target)+.38*target.height));
        double dx = (arcZ-originZ)/radius(target)*speed;
        double dz = (originX-arcX)/radius(target)*speed;
        if (target instanceof DbeMobEntity) {
            ((DbeMobEntity)target).reaction.thrownBy(mob,dx,dz);
        } else {
            target.motionX = dx;
            target.motionZ = dz;
            target.motionY = .5;
            target.velocityChanged = true;
        }
        mob.duel.knockedBack();
    }
}
