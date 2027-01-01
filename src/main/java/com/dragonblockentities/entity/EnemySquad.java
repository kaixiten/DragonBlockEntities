package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.MathHelper;

/** An opt-in PvE unit. Named arena teams and unaffiliated fighters never enter these tactics. */
public final class EnemySquad {
    private final DbeMobEntity mob;
    private String id="";
    private final List<DbeMobEntity> nearby=new ArrayList<>();
    // Indices into the current scan. Never retain a second set of entity references.
    private int[] available;
    private int scan,moveAt;
    private long shotAt;
    private long relievedUntil;
    private EntityPlayer assistedTarget;
    private double x,y,z;
    private boolean flying;
    private String role="搜索";
    EnemySquad(DbeMobEntity m) { mob=m; }
    public void join(String squad) {
        if(mob.companion.bound() || !mob.combatTeam().isEmpty()) throw new IllegalStateException("Already on a team");
        id=squad; nearby.clear(); scan=0;
    }
    public String id() { return id; }
    public String role() {
        if(mob.getAttackTarget()==null) return "搜索";
        if(mob.reaction.staggered()) return "受击";
        if(mob.isCasting() && "掩护射击".equals(role)) return role;
        return mob.brain().state()==NpcBrain.State.SUPPORT?role:"主攻";
    }
    void hitBy(EntityPlayer player) {
        if(!active() || !CombatRules.canAcquire(mob,player)) return;
        assistedTarget=player;
        relievedUntil=mob.worldObj.getTotalWorldTime()+24;
    }
    public boolean active() { return !id.isEmpty(); }
    boolean friend(EntityLivingBase other) {
        return active() && other instanceof DbeMobEntity && id.equals(((DbeMobEntity)other).squad.id);
    }
    void save(NBTTagCompound tag) { if(active()) tag.setString("DbeEnemyUnit",id); }
    void load(NBTTagCompound tag) {
        if(!mob.companion.bound() && mob.combatTeam().isEmpty()) id=tag.getString("DbeEnemyUnit");
    }

    private void scan() {
        if(mob.ticksExisted<scan) return;
        scan=mob.ticksExisted+8;
        nearby.clear();
        for(Object o:mob.worldObj.getEntitiesWithinAABB(DbeMobEntity.class,mob.boundingBox.expand(48,32,48))) {
            DbeMobEntity ally=(DbeMobEntity)o;
            if(friend(ally) && ally.isEntityAlive()) nearby.add(ally);
        }
        if(!nearby.contains(mob)) nearby.add(mob);
        nearby.sort(Comparator.comparingInt(DbeMobEntity::getEntityId));
    }
    // Defer to the first member who still sees a valid target. Do not break a cast or a companion's interception.
    EntityLivingBase focus(EntityLivingBase current) {
        scan();
        if(mob.isActionLocked() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || current!=null && !(current instanceof EntityPlayer)) return current;
        long now=mob.worldObj.getTotalWorldTime();
        for(DbeMobEntity ally:nearby) {
            EnemySquad unit=ally.squad;
            if(unit.relievedUntil<=now) { unit.assistedTarget=null; continue; }
            EntityPlayer threat=unit.assistedTarget;
            if(ally.isEntityAlive() && CombatRules.canAcquire(mob,threat) && mob.getDistanceSqToEntity(threat)<=48*48
                    && mob.canEntityBeSeen(threat)) return threat;
        }
        for(DbeMobEntity ally:nearby) {
            EntityLivingBase target=ally.getAttackTarget();
            if(!ally.isEntityAlive() || !(target instanceof EntityPlayer) || !CombatRules.canAcquire(mob,target)
                    || target.getDistanceSqToEntity(mob)>48*48 || !ally.canEntityBeSeen(target)) continue;
            return target;
        }
        return current;
    }

    // Lead rotates every 2.5 seconds. During a stun the next ready member immediately takes over.
    boolean support(EntityPlayer target) {
        scan();
        if(mob.isActionLocked() || mob.strikeCommitted() || mob.skillExecutor().isBusy() || mob.isCasting()
                || mob.skillExecutor().isWaveActive() || mob.reaction.occupied() || mob.ki.charging()
                || mob.duel.lights.active() || mob.contest!=null || mob.scriptedMode()!=0) return false;
        int count=0,index=-1;
        long tick=mob.worldObj.getTotalWorldTime();
        if (available == null || available.length < nearby.size()) available = new int[nearby.size()];
        for (int i = 0; i < nearby.size(); i++) {
            DbeMobEntity fighter = nearby.get(i);
            if(!fighter.isEntityAlive() || fighter.getAttackTarget()!=target || fighter.reaction.staggered()
                    || fighter.getDistanceSqToEntity(target)>32*32 || !fighter.canEntityBeSeen(target)) continue;
            if(fighter==mob) index=count;
            available[count++] = i;
        }
        if(count<2 || index<0) return false;
        int front=(int)((tick/50)%count);
        for(int i=0;i<count;i++) {
            int alternate=(front+i)%count;
            if(nearby.get(available[alternate]).squad.relievedUntil<=tick) { front=alternate;break; }
        }
        int lane=(index+count-front)%count;
        if(lane==0) return false;
        boolean cover=lane==count-1 && !mob.getProfile().role.ordinary()
                && (count>2 || tick%50<23) && (mob.skillExecutor().ready(SkillRegistry.QUICK_SHOT)
                    || mob.skillExecutor().ready(SkillRegistry.KI_BARRAGE));
        role=cover?"掩护":"包抄";
        // Offset from the lead's approach vector, not the player's constantly turning camera.
        DbeMobEntity lead = nearby.get(available[front]);
        double a=Math.atan2(lead.posZ-target.posZ,lead.posX-target.posX);
        double bearing=a+(lane%2==1?1:-1)*(cover?1.7:2.32);
        double radius=cover?10.2:3.45;
        x=target.posX+Math.cos(bearing)*radius+MathHelper.clamp_double(target.motionX*3,-2,2);
        z=target.posZ+Math.sin(bearing)*radius+MathHelper.clamp_double(target.motionZ*3,-2,2);
        y=target.boundingBox.minY;
        flying=mob.canUseFlight() && (!target.onGround || Math.abs(y-mob.posY)>2);
        if(cover && tick>=shotAt && !mob.isSkillSuppressed() && mob.canEntityBeSeen(target)
                && mob.skillExecutor().coverShot(target)) {
            shotAt=tick+40;
            role="掩护射击";
        }
        return true;
    }
    void move(EntityLivingBase target) {
        mob.faceEntity(target,50,35);
        mob.rotationYawHead=mob.rotationYaw;
        if(mob.isCasting() || mob.skillExecutor().isBusy() || mob.isActionLocked()) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        double d=Math.hypot(x-mob.posX,z-mob.posZ);
        if(flying || d<.9) mob.getNavigator().clearPathEntity();
        else if(mob.ticksExisted>=moveAt) {
            moveAt=mob.ticksExisted+5;
            if(!mob.getNavigator().tryMoveToXYZ(x,y,z,1.18))
                mob.getNavigator().tryMoveToEntityLiving(target,1.05);
        }
    }
    boolean airSupport() { return flying && mob.brain().state()==NpcBrain.State.SUPPORT; }
    double x() { return x; }
    double y() { return y; }
    double z() { return z; }
}
