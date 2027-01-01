package com.dragonblockentities.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EntityDamageSourceIndirect;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** Tamagami III's actual weapon. A return is strictly visual and cannot damage a second time. */
public final class DbeHammer extends Entity {
    static final String THROW = "hammer_throw", CATCH = "hammer_catch";
    private static final int WINDUP = 8, LOCK = 40, COOLDOWN = 120;
    private static final int RETURN = 20;
    private DbeMobEntity wielder;
    private EntityLivingBase owner;
    private float damage;
    private int age;
    private double vx,vy,vz;

    public DbeHammer(World world) {
        super(world);
        noClip = true;
        setSize(.72F,.72F);
        renderDistanceWeight = 6;
    }

    private static boolean third(DbeMobEntity mob) {
        String key = mob.currentModelKey();
        return "tamagami_3".equals(key) || "dmz_saga_tamagami_3_powered".equals(key);
    }

    static boolean tryStart(DbeMobEntity mob, EntityLivingBase target) {
        if (!third(mob) || mob.worldObj.isRemote || mob.ticksExisted < mob.nextHammer
                || mob.hammer != null || mob.isActionLocked() || mob.strikeCommitted()
                || mob.isSkillSuppressed() || mob.isCasting() || mob.ki.charging()
                || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || mob.reaction.occupied() || mob.companion.rescue.active()
                || !CombatRules.canHit(mob,target)) return false;
        double range = mob.getDistanceSqToEntity(target);
        if (range < 36 || range > 484 || !mob.canEntityBeSeen(target) || !mob.startAction(THROW,LOCK)) return false;
        mob.nextHammer = mob.ticksExisted + WINDUP + 10;
        mob.getNavigator().clearPathEntity();
        mob.faceEntity(target,180,60);
        return true;
    }

    static void tick(DbeMobEntity mob) {
        if (mob.hammer != null) {
            DbeHammer shot = mob.hammer;
            if (shot.isDead || !third(mob) || mob.worldObj.getEntityByID(shot.getEntityId()) != shot) {
                shot.setDead();
            }
            return;
        }
        if (!mob.isActionLocked() || !THROW.equals(mob.getCurrentAction())) return;
        EntityLivingBase target = mob.getAttackTarget();
        if (!third(mob) || !CombatRules.canHit(mob,target) || mob.isSkillSuppressed()) {
            mob.cancelAction();
            return;
        }
        mob.faceEntity(target,45,35);
        if (mob.actionTicks() != LOCK - WINDUP) return;
        if (!mob.canEntityBeSeen(target)) { mob.cancelAction(); return; }
        DbeHammer shot = new DbeHammer(mob.worldObj);
        shot.wielder = mob;
        shot.owner = mob.combatHost == null ? mob : mob.combatHost;
        shot.damage = (float)mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        Vec3 from = shot.socket();
        Vec3 aim = Vec3.createVectorHelper(target.posX-from.xCoord,
                target.boundingBox.minY+target.height*.56-from.yCoord,target.posZ-from.zCoord).normalize();
        // Spawn with a fixed heading. Keep it through recall, even if the owner moves.
        float yaw = (float)Math.toDegrees(Math.atan2(-aim.xCoord, aim.zCoord));
        float pitch = (float)Math.toDegrees(Math.atan2(-aim.yCoord, Math.hypot(aim.xCoord, aim.zCoord)));
        shot.setPositionAndRotation(from.xCoord, from.yCoord, from.zCoord, yaw, pitch);
        shot.vx = aim.xCoord*1.55;
        shot.vy = aim.yCoord*1.55;
        shot.vz = aim.zCoord*1.55;
        if (mob.worldObj.spawnEntityInWorld(shot)) {
            mob.hammer = shot;
            mob.nextHammer = mob.ticksExisted + COOLDOWN;
            mob.setHammerAway(true);
            CombatSounds.swing(mob,false);
        } else mob.cancelAction();
    }

    // World-space centre of the head in the extended release/catch pose.
    private Vec3 socket() {
        double a = Math.toRadians(owner.renderYawOffset), s = Math.sin(a), c = Math.cos(a);
        return Vec3.createVectorHelper(owner.posX+c*.58-s*1.96,owner.boundingBox.minY+owner.height*.71,
                owner.posZ+s*.58+c*1.96);
    }

    @Override protected void entityInit() { dataWatcher.addObject(RETURN,(byte)0); }
    public boolean returning() { return dataWatcher.getWatchableObjectByte(RETURN)!=0; }

    @Override public void onUpdate() {
        super.onUpdate();
        if (worldObj.isRemote) return;
        if (owner==null || !owner.isEntityAlive() || owner.worldObj!=worldObj || wielder.hammer!=this
                || worldObj.getEntityByID(owner.getEntityId())!=owner || !third(wielder)
                || wielder.combatHost!=null && wielder.combatHost!=owner || ++age>30) {
            setDead();
            return;
        }
        Vec3 from=Vec3.createVectorHelper(posX,posY,posZ);
        if (returning()) {
            Vec3 hand=socket();
            double distance=from.distanceTo(hand);
            if (distance<=2.25) { setPosition(hand.xCoord,hand.yCoord,hand.zCoord); setDead(); return; }
            double f=2.25/distance;
            setPosition(posX+(hand.xCoord-posX)*f,posY+(hand.yCoord-posY)*f,posZ+(hand.zCoord-posZ)*f);
            return;
        }
        Vec3 end=from.addVector(vx,vy,vz);
        KiContact hit=null;
        if (age==1) {
            Vec3 chest=Vec3.createVectorHelper(owner.posX,from.yCoord,owner.posZ);
            hit=KiContact.trace(this,owner,chest,from,.31);
        }
        if (hit==null) hit=KiContact.trace(this,owner,from,end,.38);
        if (hit==null) setPosition(end.xCoord,end.yCoord,end.zCoord);
        if (hit==null && age<15) return;
        dataWatcher.updateObject(RETURN,(byte)1);
        if (hit==null) return;
        setPosition(hit.point.xCoord,hit.point.yCoord,hit.point.zCoord);
        if (hit.victim!=null && CombatRules.canHit(wielder,hit.victim)) {
            EntityLivingBase v=hit.victim;
            double before=KiImpulse.life(v);
            TitanBattle.hit(v,new EntityDamageSourceIndirect("mob",this,owner).setProjectile(),damage);
            if (KiImpulse.life(v)<before) {
                v.addVelocity(vx*.33,.21,vz*.33);
                v.velocityChanged=true;
            }
        }
        DbeKiImpact.spawn(worldObj,hit.point,.59F,0xffd884,DbeKiImpact.HEAVY);
        playSound(CombatSounds.LAND,.65F,.82F);
    }

    @Override public void setDead() {
        super.setDead();
        if (wielder==null || wielder.hammer!=this) return;
        wielder.hammer=null;
        wielder.setHammerAway(false);
        if (wielder.isActionLocked() && THROW.equals(wielder.getCurrentAction())) {
            wielder.cancelAction();
            if (wielder.isEntityAlive() && third(wielder)) wielder.startAction(CATCH,6);
        }
    }

    // The equipment belongs to the mob. Never restore an independent duplicate.
    @Override protected void readEntityFromNBT(NBTTagCompound tag) { setDead(); }
    @Override protected void writeEntityToNBT(NBTTagCompound tag) {}
    @Override public boolean writeToNBTOptional(NBTTagCompound tag) { return false; }
}
