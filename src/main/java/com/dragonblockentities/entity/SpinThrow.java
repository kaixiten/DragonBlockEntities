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
    private boolean toss;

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
        if (mob.worldObj != target.worldObj || !mob.isEntityAlive() || !mob.isActionLocked()) return false;
        if (mob.holdingForHakai())
            return mob.gripPartner() == target && (mob.worldObj.isRemote || victim == target && Hakai.isMarked(target));
        if (!mob.isCasting()) return false;
        boolean spin = mob.getCastingSkill() == SkillRegistry.GRAB.id && "grab".equals(mob.getCurrentAction());
        boolean drive = mob.carryingForDrive();
        if (!spin && !drive && !mob.tossing()) return false;
        // A dodge/counter can be raised by another hit before the caster gets
        // its next skill tick. Stop locking input and drawing the grip now.
        if (target instanceof EntityPlayer && ThrowControl.justDodged((EntityPlayer)target)) return false;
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
        if (target instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer)target;
            return !player.capabilities.disableDamage && !player.isPlayerSleeping() && !ThrowControl.justDodged(player);
        }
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

    boolean canToss(EntityLivingBase target) {
        return mob.getDistanceToEntity(target) <= GiantCombat.reach(mob) && canBegin(target);
    }

    private boolean canBegin(EntityLivingBase target) {
        if (!mob.hasFlightAbility() && !mob.hasLandingSupport(mob.boundingBox)) return false;
        if (!available(target,false) || holder != null || mob.ridingEntity != null || mob.riddenByEntity != null
                || mob.isActionLocked() || mob.scriptedMode() != 0 || mob.companion.rescue.active()
                || mob.footwork.active() || mob.duel.lights.active() || mob.duel.launch.pursuing()
                || mob.getDistanceSqToEntity(target) < .25 || Math.abs(target.posY-mob.posY) > .58) return false;
        return !alreadyHeld(target);
    }

    boolean canStart(EntityLivingBase target) {
        if (!canBegin(target)) return false;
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
        toss = "giant_toss".equals(mob.getCurrentAction());
        originX = mob.posX;
        originY = mob.posY;
        originZ = mob.posZ;
        yaw = mob.rotationYaw;
        mob.stopForImpact();
        mob.motionY = 0;
    }

    boolean advance(EntityLivingBase target, int tick) {
        int catchTick = toss ? 7 : CATCH;
        if (!mob.isActionLocked() || !(toss ? "giant_toss" : "grab").equals(mob.getCurrentAction())
                || !CombatRules.canHit(mob, target) || !available(target,false)
                || mob.getDistanceSq(originX,originY,originZ) > .16 || mob.ridingEntity != null
                || mob.riddenByEntity != null) return false;
        mob.rotationYawHead = mob.renderYawOffset = mob.rotationYaw = yaw;
        mob.motionX = mob.motionY = mob.motionZ = mob.fallDistance = 0;
        // Don't chase an escaped target with an outstretched arm. Once the
        // catch is confirmed, only the existing grip/release rules own the pair.
        if (!toss && tick < catchTick && mob.outsideAirWindup(target)) return false;
        if (tick == catchTick-1) CombatSounds.swing(mob,false);
        if (tick < catchTick) return true;
        DbeMobEntity other = target instanceof DbeMobEntity ? (DbeMobEntity)target : null;
        if (tick == catchTick) {
            double r = Math.toRadians(yaw);
            double forward = (target.posZ-originZ)*Math.cos(r) - (target.posX-originX)*Math.sin(r);
            double distance = mob.getDistanceToEntity(target);
            if ((toss ? forward < .73*distance || distance > GiantCombat.reach(mob)
                    : forward < .35*distance || !mob.canLandStrike(target) || distance > SkillRegistry.GRAB.maxRange)
                    || Math.abs(target.posY-originY) > .58 || alreadyHeld(target)) return false;
        } else if (victim != target || target.getDistanceSq(lastX,lastY,lastZ) > 1.44
                || other != null && (other.grab.holder != this || !other.isActionLocked()
                    || !"grabbed".equals(other.getCurrentAction()))) return false;

        float facing = toss ? yaw : yaw + angle(tick);
        double radians = Math.toRadians(facing);
        double lift = smooth((tick-catchTick)/10.0), push = smooth((tick-19)/4.0);
        // Carry on the caster's right. Wind up outside the shoulder, then
        // return towards the aim line as the arm straightens.
        double side = toss ? mob.height * (.035 + .22*lift - .16*push) : 0;
        double reach = toss ? mob.height*(.415 - .07*lift + .16*push) : radius(target);
        double nextX = originX - Math.sin(radians)*reach - Math.cos(radians)*side;
        double nextZ = originZ + Math.cos(radians)*reach - Math.sin(radians)*side;
        // A player's camera follows the actual body. Keep that body at the release point
        // during the spin. The model follows the same four-turn arc as an NPC on screen.
        double x = !toss && other == null && tick > catchTick ? lastX : nextX;
        double z = !toss && other == null && tick > catchTick ? lastZ : nextZ;
        double y = originY + (toss ? Math.max(0,mob.height*(.245 + .66*lift - .20*push) - target.height*.54)
                : .6*Math.min(1, (tick-catchTick)/7.0));
        // Check the whole chord as well as the end point. Never pull a target through cover.
        AxisAlignedBB swept = target.boundingBox.addCoord(x-target.posX, y-target.posY, z-target.posZ);
        if (!clear(target,swept)) return false;
        if (!toss && other == null && tick > catchTick) {
            AxisAlignedBB arc = target.boundingBox.getOffsetBoundingBox(arcX-target.posX, lastY-target.posY, arcZ-target.posZ);
            if (!clear(target,arc.addCoord(nextX-arcX,y-lastY,nextZ-arcZ))) return false;
        }
        arcX = nextX;
        arcZ = nextZ;
        if (tick == catchTick && !capture(target, "grabbed", (toss ? SkillRegistry.GIANT_TOSS.castTicks : RELEASE)-catchTick+1)) return false;
        refresh();
        lastX = x;
        lastY = y;
        lastZ = z;
        target.motionX = target.motionY = target.motionZ = target.fallDistance = 0;
        target.onGround = false;
        if (target instanceof EntityPlayerMP && ((EntityPlayerMP)target).playerNetServerHandler != null) {
            // Hold velocity instead of repeatedly sending look corrections while the user
            // turns their camera. Re-seat only at capture or when input displaces the body.
            if (tick == catchTick || target.getDistanceSq(x,y,z) > .0144) {
                ((EntityPlayerMP)target).playerNetServerHandler.setPlayerLocation(x,y,z,target.rotationYaw,target.rotationPitch);
            }
            target.motionY = !toss && tick < catchTick+7 ? .6/7 : 0;
            target.velocityChanged = true;
        } else {
            target.setPosition(x,y,z);
            if (other != null) other.rotationYaw = other.renderYawOffset = other.rotationYawHead = facing+180;
        }
        if (toss) {
            if (tick == 20) CombatSounds.swing(mob,true);
            return true;
        }
        // One pass of wind per revolution. The intervals tighten with the spin.
        int pass = (int)((180-angle(tick))/360);
        if (pass > (int)((180-angle(tick-1))/360))
            mob.playSound("dragonblockentities:combat.swing", .24F+.048F*pass, .68F+.11F*pass);
        return true;
    }

    private static double smooth(double t) {
        t = Math.min(1, Math.max(0, t));
        return t*t*(3-2*t);
    }

    // All grabs share one owner, cancellation path and input lock.
    boolean capture(EntityLivingBase target, String pose, int ticks) {
        if (alreadyHeld(target) || target instanceof EntityPlayer && ThrowControl.justDodged((EntityPlayer)target))
            return false;
        if (target instanceof DbeMobEntity) {
            DbeMobEntity other = (DbeMobEntity)target;
            other.stopForImpact();
            other.interruptForHit();
            if (!other.startAction(pose,ticks)) return false;
            other.grab.holder = this;
            other.grip(mob);
        } else if (target instanceof EntityPlayer) {
            // stopUsingItem() would consume a Senzu.
            ((EntityPlayer)target).clearItemInUse();
        }
        victim = target;
        mob.grip(target);
        refresh();
        if (!mob.holdingForHakai()) mob.playSound("dragonblockentities:combat.hook",.66F,.8F);
        return true;
    }

    void refresh() {
        long now = mob.worldObj.getTotalWorldTime();
        if (victim instanceof net.minecraft.entity.player.EntityPlayerMP && PlayerMelee.signal != null && updated != now)
            PlayerMelee.signal.accept((net.minecraft.entity.player.EntityPlayerMP)victim, "GRIP");
        updated = now;
    }

    void endHakai(EntityLivingBase target, boolean interrupted) {
        // The world may already have untracked the victim on disconnect.
        if (victim != target) return;
        if (interrupted && mob.holdingForHakai()) mob.cancelAction();
        if (target instanceof DbeMobEntity) {
            DbeMobEntity other = (DbeMobEntity)target;
            if (other.grab.holder == this && other.isActionLocked() && "stagger".equals(other.getCurrentAction()))
                other.cancelAction();
        }
        drop();
    }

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
        double before = player == null ? target.getHealth() : CombatRules.vitality(player);
        double base = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        HitResponse.Strike strike = new HitResponse.Strike(mob,target);
        TitanBattle.hit(target, strike, (float)(base * multiplier));
        double after = player == null ? target.getHealth() : CombatRules.vitality(player);
        if (after >= before || strike.blocked) {
            if (player != null) mob.duel.resisted(player);
            return;
        }
        if (player != null) mob.ki.landedMelee();
        mob.mind.connected(target);
        if (toss) CombatSounds.contact(mob,target,DbeKiImpact.HEAVY,false);
        else DbeKiImpact.contact(mob,target,DbeKiImpact.HEAVY,.64F);
        if (!target.isEntityAlive() || !CombatRules.canHit(mob,target)) return;
        double dx, dz;
        if (toss) {
            double speed = Math.min(1.86, 1.14 + mob.height*.13);
            dx = -Math.sin(Math.toRadians(yaw))*speed;
            dz = Math.cos(Math.toRadians(yaw))*speed;
        } else {
            // Tangential velocity from the spin, including a player with a fixed viewpoint.
            double omega = Math.toRadians(angle(RELEASE-1) - angle(RELEASE));
            double speed = Math.min(2.15, omega*(radius(target)+.38*target.height));
            dx = (arcZ-originZ)/radius(target)*speed;
            dz = (originX-arcX)/radius(target)*speed;
        }
        if (target instanceof DbeMobEntity) {
            ((DbeMobEntity)target).reaction.thrownBy(mob,dx,dz);
        } else {
            if (target instanceof net.minecraft.entity.player.EntityPlayerMP && PlayerMelee.signal != null)
                PlayerMelee.signal.accept((net.minecraft.entity.player.EntityPlayerMP)target, "HEAVY");
            target.motionX = dx;
            target.motionZ = dz;
            target.motionY = toss ? .72 : .5;
            target.velocityChanged = true;
            // FloatKi can erase vanilla's velocity before local travel. Deliver
            // the same confirmed impulse through DBE's one-update pause too.
            if (target instanceof EntityPlayerMP) MeleePause.queue((EntityPlayerMP)target);
        }
        if (!toss && player != null) mob.duel.thrown(player, dx, dz);
        else mob.duel.knockedBack();
    }
}
