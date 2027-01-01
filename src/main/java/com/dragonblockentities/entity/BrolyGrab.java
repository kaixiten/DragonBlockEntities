package com.dragonblockentities.entity;

import JinRyuu.JRMCore.i.ExtendedPlayer;
import com.dragonblockentities.skill.SkillRegistry;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

/** One committed grab. Only the victim's swept hitbox can score a wall hit. */
final class BrolyGrab {
    enum Step { CONTINUE, MISSED, FINISHED }
    private static final double HAND=2.05, CARRY=16, THROW=24, SPEED=1.8;
    private static final int WINDUP=8;
    private final DbeMobEntity mob;
    private double dx, dz, distance, x, y, z;
    private float yaw, damage;
    private EntityLivingBase thrown;
    private int nextRockCheck, lift;
    private boolean rock;

    BrolyGrab(DbeMobEntity mob) { this.mob=mob; }

    boolean canStart(EntityLivingBase t) {
        return thrown==null && !mob.isActionLocked() && mob.scriptedMode()==0
                && !mob.reaction.holdingGround() && !mob.companion.rescue.active()
                && !mob.footwork.active() && !mob.duel.lights.active() && !mob.duel.launch.pursuing()
                && mob.ridingEntity==null && mob.riddenByEntity==null && !mob.grab.held()
                && Math.abs(t.posY-mob.posY)<.85 && Math.hypot(t.posX-mob.posX,t.posZ-mob.posZ)>.45
                && SpinThrow.available(t,true) && !SpinThrow.alreadyHeld(t);
    }

    boolean wallAhead(EntityLivingBase t) {
        double length=Math.hypot(t.posX-mob.posX,t.posZ-mob.posZ);
        if (length<.45) return false;
        Vec3 a=Vec3.createVectorHelper(t.posX,t.boundingBox.minY+t.height*.55,t.posZ);
        Vec3 b=a.addVector((t.posX-mob.posX)*CARRY/length,0,(t.posZ-mob.posZ)*CARRY/length);
        return mob.worldObj.rayTraceBlocks(a,b)!=null;
    }

    // Use the same startup, guard window, ki, cooldown and interrupt path as the normal grab.
    // Search from the player, so a cliff to either side or behind Broly can also be used.
    boolean tryRockSlam(EntityLivingBase t, double gap) {
        if (gap > SkillRegistry.BROLY_GRAB.maxRange || mob.ticksExisted < nextRockCheck
                || !BrolyRock.eligible(mob,t) || mob.getAttackTarget()!=t || !canStart(t)
                || !mob.duel.mayUse((EntityPlayer)t,SkillRegistry.BROLY_GRAB) || !CombatRules.canHit(mob,t)) return false;
        nextRockCheck=mob.ticksExisted+10;
        int bx=MathHelper.floor_double(t.posX), bz=MathHelper.floor_double(t.posZ);
        if (!mob.worldObj.canBlockSeeTheSky(bx,MathHelper.floor_double(t.boundingBox.maxY)+1,bz)) return false;
        double forward=Math.atan2(t.posZ-mob.posZ,t.posX-mob.posX);
        // Lift into the rock face when possible. Also allow a lower cliff or an airborne fight.
        for (int rise=4; rise>=0; rise-=4) {
            if (rise>0 && !BrolyRock.clear(t,t.boundingBox.addCoord(0,rise,0))) continue;
            AxisAlignedBB box=t.boundingBox.getOffsetBoundingBox(0,rise,0);
            for (int i=0; i<16; i++) {
                double a=forward+((i&1)==0 ? i/2 : -(i+1)/2)*Math.PI/8;
                double vx=Math.cos(a), vz=Math.sin(a);
                Contact hit=sweep(t,box,vx,vz,CARRY);
                if (!hit.wall || hit.travel<1 || !mountain(t,hit,t.posX+vx*hit.travel,box.minY,t.posZ+vz*hit.travel)) continue;
                double sx=t.posX-HAND*vx, sz=t.posZ-HAND*vz;
                AxisAlignedBB start=mob.boundingBox.getOffsetBoundingBox(sx-mob.posX,box.minY-rise-mob.boundingBox.minY,sz-mob.posZ);
                if (!BrolyRock.clear(mob,start.addCoord(0,rise,0))) continue;
                // The hand must reach the target before either body rises above a low obstacle.
                Contact reach=sweep(t,t.boundingBox,-vx,-vz,HAND);
                if (reach.wall || reach.unloaded) continue;
                Contact lane=sweep(mob,start.getOffsetBoundingBox(0,rise,0),vx,vz,hit.travel);
                if (lane.wall || lane.unloaded) continue;
                if (!mob.skillExecutor().use(SkillRegistry.BROLY_GRAB)) return false;
                mob.blinkTo(sx,box.minY-rise,sz);
                dx=vx;
                dz=vz;
                yaw=(float)Math.toDegrees(Math.atan2(-dx,dz));
                mob.rotationYaw=mob.rotationYawHead=mob.renderYawOffset=yaw;
                lift=rise;
                rock=true;
                return true;
            }
        }
        return false;
    }

    private boolean mountain(EntityLivingBase t, Contact hit, double px, double feet, double pz) {
        return BrolyRock.mountain(mob.worldObj,px+hit.nx*t.width*.5,feet+t.height*.55,pz+hit.nz*t.width*.5,hit.nx,hit.nz);
    }

    void begin() {
        rock=false;
        lift=0;
        yaw=mob.rotationYaw;
        dx=-Math.sin(Math.toRadians(yaw));
        dz=Math.cos(Math.toRadians(yaw));
        distance=0;
        mob.stopForImpact();
        mob.motionY=0;
        damage=(float)(mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue()
                * SkillRegistry.BROLY_GRAB.damageScale * mob.skillExecutor().damageMultiplier());
    }

    private void pose(String name,int ticks) {
        mob.cancelAction();
        mob.startAction(name,ticks);
    }

    Step advance(EntityLivingBase t,int tick) {
        if (!CombatRules.canHit(mob,t) || !SpinThrow.available(t,true) || mob.ridingEntity!=null
                || mob.riddenByEntity!=null || !mob.isActionLocked()) return Step.MISSED;
        mob.rotationYaw=mob.rotationYawHead=mob.renderYawOffset=yaw;
        mob.motionX=mob.motionY=mob.motionZ=mob.fallDistance=0;
        if (tick<=4) {
            if (tick==4) CombatSounds.dash(mob,true);
            return Step.CONTINUE;
        }
        if ("broly_catch".equals(mob.getCurrentAction())) {
            double rx=t.posX-mob.posX, rz=t.posZ-mob.posZ;
            double along=rx*dx+rz*dz;
            if (along<=.25 || Math.abs(rx*dz-rz*dx)>t.width*.5+.5 || Math.abs(t.posY-mob.posY)>.85)
                return Step.MISSED;
            double step=Math.min(1,Math.max(0,along-HAND));
            if (step>0 && !moveCaster(step)) return Step.MISSED;
            if (along-step>HAND+.01) return tick<8 ? Step.CONTINUE : Step.MISSED;
            if (SpinThrow.alreadyHeld(t) || !mob.canEntityBeSeen(t)) return Step.MISSED;
            if (t instanceof DbeMobEntity) ((DbeMobEntity)t).reaction.driveReaction(false);
            pose("broly_carry",20);
            if (!mob.grab.capture(t,"hit_heavy",20)) return Step.MISSED;
            x=t.posX;
            y=t.posY;
            z=t.posZ;
            return Step.CONTINUE;
        }
        if (!mob.grab.holding(t) || t.getDistanceSq(x,y,z)>6.25
                || t instanceof DbeMobEntity && !((DbeMobEntity)t).grab.held()) return Step.MISSED;
        mob.grab.refresh();
        if (lift>0) {
            AxisAlignedBB held=t.boundingBox.getOffsetBoundingBox(x-t.posX,y-t.posY,z-t.posZ);
            if (!BrolyRock.clear(t,held.addCoord(0,1,0)) || !BrolyRock.clear(mob,mob.boundingBox.addCoord(0,1,0)))
                return Step.MISSED;
            mob.setPosition(mob.posX,mob.posY+1,mob.posZ);
            mob.onGround=false;
            y++;
            lift--;
            place(t,0,0);
            return Step.CONTINUE;
        }
        double step=Math.min(rock ? 1.5 : 1,CARRY-distance);
        // Ease into a full arm extension when catching at point-blank range.
        double gap=(x-mob.posX)*dx+(z-mob.posZ)*dz;
        double follow=Math.max(0,step-Math.max(0,HAND-gap));
        Contact hit=sweep(t,step);
        if (hit.unloaded || !moveCaster(Math.min(follow,hit.travel))) return Step.MISSED;
        distance+=hit.travel;
        place(t,hit.travel,hit.wall ? 0 : step);
        if (hit.wall) {
            mob.grab.drop();
            pose("broly_slam",7);
            // Recheck equipment, saved progress and the real collision, not the predicted destination.
            boolean finish=rock && BrolyRock.eligible(mob,t) && mountain(t,hit,x,t.boundingBox.minY,z);
            if (finish) BrolyRock.record((EntityPlayer)t);
            impact(t,hit,damage,finish);
            return Step.FINISHED;
        }
        if (distance<CARRY) {
            // Wind up during the final eight strides. A nearby wall keeps the
            // straight grip for a slam. Each stride still checks for new obstacles.
            if (!rock && distance==CARRY-WINDUP) {
                Contact remaining=sweep(t,WINDUP);
                if (!remaining.wall && !remaining.unloaded) pose("broly_windup",WINDUP+1);
            }
            return Step.CONTINUE;
        }
        mob.grab.drop();
        pose("broly_throw",8);
        CombatSounds.swing(mob,false);
        // The caster is free to recover. The target no longer has an input lock.
        thrown=t;
        distance=0;
        if (t instanceof DbeMobEntity) ((DbeMobEntity)t).reaction.driveToss();
        velocity(t,SPEED);
        return Step.FINISHED;
    }

    private boolean moveCaster(double step) {
        if (step<=0) return true;
        Contact path=sweep(mob,step);
        if (path.wall || path.unloaded) return false;
        mob.setPosition(mob.posX+step*dx,mob.posY,mob.posZ+step*dz);
        mob.onGround=false;
        return true;
    }

    void tickThrown() {
        EntityLivingBase t=thrown;
        if (t==null) return;
        if (!CombatRules.canHit(mob,t) || !mob.isEntityAlive() || t.ridingEntity!=null || t.noClip
                || t instanceof EntityPlayer && ThrowControl.justDodged((EntityPlayer)t)
                || t.getDistanceSq(x,y,z)>9 || SpinThrow.alreadyHeld(t)) {
            thrown=null;
            return;
        }
        double step=Math.min(SPEED,THROW-distance);
        Contact hit=sweep(t,step);
        if (hit.unloaded) { thrown=null; return; }
        distance+=hit.travel;
        boolean end=hit.wall || distance>=THROW-.001;
        place(t,hit.travel,end ? 0 : Math.min(SPEED,THROW-distance));
        if (!end) return;
        thrown=null;
        if (hit.wall) impact(t,hit,damage*.9F,false);
    }

    private void velocity(EntityLivingBase t,double speed) {
        // DBE victims are positioned on the server. Real players also predict
        // the next step locally, without changing the direction of their view.
        t.motionX=t instanceof EntityPlayer ? speed*dx : 0;
        t.motionZ=t instanceof EntityPlayer ? speed*dz : 0;
        t.motionY=t.fallDistance=0;
        t.velocityChanged=true;
    }

    private void place(EntityLivingBase t,double step,double next) {
        x+=dx*step;
        z+=dz*step;
        EntityPlayerMP p=t instanceof EntityPlayerMP ? (EntityPlayerMP)t : null;
        if (p!=null && p.playerNetServerHandler!=null && (next==0 || t.getDistanceSq(x,y,z)>.49))
            p.playerNetServerHandler.setPlayerLocation(x,y,z,t.rotationYaw,t.rotationPitch);
        else t.setPosition(x,y,z);
        if (t instanceof DbeMobEntity)
            t.rotationYaw=t.rotationYawHead=t.renderYawOffset=yaw+180;
        velocity(t,next);
    }

    private void impact(EntityLivingBase t,Contact hit,float amount,boolean rockSlam) {
        DbeMobEntity npc=t instanceof DbeMobEntity ? (DbeMobEntity)t : null;
        if (npc!=null) npc.reaction.driveReaction(false);
        EntityPlayer p=t instanceof EntityPlayer ? (EntityPlayer)t : null;
        ExtendedPlayer dbc=p==null ? null : ExtendedPlayer.get(p);
        boolean blocking=dbc!=null && dbc.getBlocking()==1;
        // Suppress only the active guard during this damage call. Attributes,
        // passive defense, armor and hurt immunity stay on the normal mob path.
        if (p!=null && p.isBlocking()) p.clearItemInUse();
        if (blocking) dbc.setBlocking(0);
        double before = p == null ? 0 : CombatRules.vitality(p);
        boolean hurt;
        try {
            hurt=TitanBattle.hit(t,new HitResponse.Strike(mob,t),amount);
        } finally {
            if (blocking && p.isEntityAlive() && dbc.getBlocking()==0) dbc.setBlocking(1);
        }
        DbeKiImpact.terrain(t,false,hit.nx,hit.nz,rockSlam);
        if (p != null && CombatRules.vitality(p) < before) mob.ki.landedMelee();
        if (hurt) {
            if (npc!=null && npc.isEntityAlive()) npc.reaction.driveReaction(true);
            mob.mind.connected(t);
        }
        velocity(t,0);
        mob.duel.knockedBack();
    }

    private static final class Contact {
        double travel,nx,nz;
        boolean wall,unloaded;
        Contact(double travel) { this.travel=travel; }
    }

    // Continuous X/Z slab test. The enclosing sweep is only the broad phase:
    // a diagonal drive must miss a block beside its path, even at throw speed.
    private Contact sweep(EntityLivingBase t,double step) {
        AxisAlignedBB box=t==mob ? mob.boundingBox :
            t.boundingBox.getOffsetBoundingBox(x-t.posX,y-t.posY,z-t.posZ);
        return sweep(t,box,dx,dz,step);
    }

    private Contact sweep(EntityLivingBase t,AxisAlignedBB box,double dx,double dz,double step) {
        Contact result=new Contact(step);
        AxisAlignedBB area=box.addCoord(dx*step,0,dz*step);
        int x0=MathHelper.floor_double(area.minX), x1=MathHelper.floor_double(area.maxX);
        int z0=MathHelper.floor_double(area.minZ), z1=MathHelper.floor_double(area.maxZ);
        int y0=MathHelper.floor_double(area.minY)-1, y1=MathHelper.floor_double(area.maxY);
        if (!mob.worldObj.checkChunksExist(x0,y0,z0,x1,y1,z1)) {
            result.unloaded=true;
            return result;
        }
        List<AxisAlignedBB> boxes=new ArrayList<>();
        for(int i=x0;i<=x1;i++) for(int k=z0;k<=z1;k++) for(int j=y0;j<=y1;j++)
            mob.worldObj.getBlock(i,j,k).addCollisionBoxesToList(mob.worldObj,i,j,k,area,boxes,t);
        for (AxisAlignedBB b:boxes) {
            if (b.maxY<=box.minY+1e-6 || b.minY>=box.maxY-1e-6) continue;
            double nearX=Double.NEGATIVE_INFINITY,nearZ=nearX;
            double farX=Double.POSITIVE_INFINITY,farZ=farX;
            if (Math.abs(dx)<1e-7) {
                if (box.maxX<=b.minX || box.minX>=b.maxX) continue;
            } else {
                nearX=(dx>0 ? b.minX-box.maxX : b.maxX-box.minX)/dx;
                farX=(dx>0 ? b.maxX-box.minX : b.minX-box.maxX)/dx;
            }
            if (Math.abs(dz)<1e-7) {
                if (box.maxZ<=b.minZ || box.minZ>=b.maxZ) continue;
            } else {
                nearZ=(dz>0 ? b.minZ-box.maxZ : b.maxZ-box.minZ)/dz;
                farZ=(dz>0 ? b.maxZ-box.minZ : b.minZ-box.maxZ)/dz;
            }
            double enter=Math.max(nearX,nearZ);
            if (enter<-.001 || enter>result.travel || enter>=Math.min(farX,farZ)) continue;
            result.travel=Math.max(0,enter-.001);
            result.nx=nearX>nearZ ? Math.signum(dx) : 0;
            result.nz=nearX>nearZ ? 0 : Math.signum(dz);
            result.wall=true;
        }
        return result;
    }
}
