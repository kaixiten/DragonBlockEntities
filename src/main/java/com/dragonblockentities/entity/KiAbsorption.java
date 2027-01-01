package com.dragonblockentities.entity;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.world.WorldEvent;

/** One contact consumes one attack. The visual tail never enters the clash or damage paths. */
final class KiAbsorption {
    static final String ACTION="ki_absorb";
    private static final String DRAINED="DbeConsumedKi";
    private static final int POSE=20;
    private KiAbsorption() {}

    private static DbeMobEntity receiver(EntityLivingBase target,EntityLivingBase source) {
        if (target==null || source==null || target==source || !target.isEntityAlive()) return null;
        DbeMobEntity mob=PlayerMelee.driver(target);
        if (mob==null || !mob.powers.trait().absorbs() || mob instanceof DbeTestEntity
                || mob.companion.party.downed() || Hakai.isMarked(target) || Clash.locked(target)
                || !CombatRules.canHit(source,target)
                || mob.companion.bound() && !mob.companion.hostile(source)) return null;
        return mob;
    }

    private static boolean inFront(EntityLivingBase body,Vec3 travel) {
        double yaw=Math.toRadians(body.renderYawOffset);
        double dot=travel.xCoord*Math.sin(yaw)-travel.zCoord*Math.cos(yaw);
        return dot>.35*travel.lengthVector();
    }

    // Preparation looks ahead but cannot cause a dodge, damage, a gain or a collision.
    static void warn(Entity shot,EntityLivingBase caster,Vec3 from,Vec3 velocity,double radius) {
        Vec3 end=from.addVector(velocity.xCoord*4,velocity.yCoord*4,velocity.zCoord*4);
        KiContact future=KiContact.predict(shot,caster,from,end,radius);
        if (future==null || future.victim==null) return;
        if (KiBarrier.brace(future.victim, caster)) return;
        DbeMobEntity mob=receiver(future.victim,caster);
        if (mob==null || mob.powers.trait()!=FighterPowers.Trait.PALM
                || mob.isActionLocked() || mob.isCasting() || mob.strikeCommitted() || mob.grab.held()
                || mob.reaction.occupied() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || !inFront(future.victim,velocity)) return;
        mob.startAction(ACTION,POSE);
    }

    private static boolean ready(DbeMobEntity mob,EntityLivingBase body,Vec3 travel) {
        return mob.powers.trait()==FighterPowers.Trait.DRAIN
                || mob.isActionLocked() && ACTION.equals(mob.getCurrentAction())
                   && mob.actionTicks()<=POSE-2 && mob.actionTicks()>=4 && inFront(body,travel);
    }

    static boolean take(Entity shot,EntityLivingBase caster,EntityLivingBase body,Vec3 travel,
                        double power,int color,float radius,boolean beam,boolean disc) {
        if (body==null || shot.worldObj.isRemote || shot.isDead || !(power>0) || !Double.isFinite(power)
                || !Float.isFinite(radius) || !(travel.lengthVector()>.0001)) return false;
        if (shot.getEntityData().getBoolean(DRAINED)) return false;
        if (KiBarrier.block(shot, caster, body, travel, power, beam)) {
            shot.getEntityData().setBoolean(DRAINED, true);
            shot.setDead();
            return true;
        }
        DbeMobEntity mob=receiver(body,caster);
        if (mob==null || !ready(mob,body,travel)) return false;
        shot.getEntityData().setBoolean(DRAINED,true);
        boolean palm=mob.powers.trait()==FighterPowers.Trait.PALM;
        int duration=DbeKiIntake.begin(shot,caster,body,palm,
                travel,color,radius,beam,disc);
        if (palm) mob.sustainIntake(duration+1);
        mob.powers.capture(body,power);
        shot.setDead();
        return true;
    }

    /** Optional, unmodified DBC and NPC+ shots. Track projectiles, never scan every entity each tick. */
    public static final class Events {
        private final Map<World,Set<Entity>> shots=new WeakHashMap<>();

        void launch(Entity shot) {
            if (shot instanceof JinRyuu.JRMCore.entity.EntityEnergyAtt
                    || Loader.isModLoaded("customnpcs") && KiRival.npcAttack(shot))
                shots.computeIfAbsent(shot.worldObj,k->Collections.newSetFromMap(new WeakHashMap<>())).add(shot);
        }

        @SubscribeEvent public void unload(WorldEvent.Unload event) {
            if (!event.world.isRemote) shots.remove(event.world);
        }

        @SubscribeEvent public void beforeFlight(TickEvent.WorldTickEvent event) {
            if (event.phase!=TickEvent.Phase.START || event.world.isRemote) return;
            Set<Entity> active=shots.get(event.world);
            if (active==null || active.isEmpty()) return;
            active.removeIf(e->e.isDead || e.worldObj!=event.world);
            if (active.isEmpty()) return;
            boolean npc=Loader.isModLoaded("customnpcs");
            for(Entity e:active.toArray(new Entity[0])) {
                KiRival info=KiRival.read(e,npc);
                if (!attack(info) || info.field || Clash.locked(info.caster)) continue;
                if (info.rayOrigin!=null) {
                    expandingRay(info);
                    continue;
                }
                Vec3 velocity=Vec3.createVectorHelper(e.motionX,e.motionY,e.motionZ);
                Vec3 start=Vec3.createVectorHelper(e.posX,e.posY,e.posZ);
                if (velocity.lengthVector()<.001) continue;
                double radius=Math.max(.16,Math.min(3.5,info.width));
                Vec3 end=start.addVector(velocity.xCoord,velocity.yCoord,velocity.zCoord);
                KiContact hit=KiContact.predict(e,info.caster,start,end,radius);
                if (hit==null) warn(e,info.caster,start,velocity,radius);
                else if (hit.victim!=null) consume(info,hit.victim,velocity);
            }
        }
        // A ray checks its entire extended segment in its upcoming onUpdate,
        // then reports damage as a melee hit from the owner. Intercept here,
        // without treating unrelated punches by that owner as energy attacks.
        private static void expandingRay(KiRival info) {
            Vec3 dir=info.rayDirection().normalize();
            double reach=Math.min(info.rayLimit,info.rayReach+info.rayStep);
            if (!(reach>0) || !Double.isFinite(reach) || !(dir.lengthVector()>.99)) return;
            double radius=Math.max(.65,info.width)*.5;
            Vec3 tip=info.rayOrigin.addVector(dir.xCoord*reach,dir.yCoord*reach,dir.zCoord*reach);
            KiContact hit=KiContact.predict(info.shot,info.caster,info.rayOrigin,tip,radius);
            if (hit!=null) {
                if (hit.victim!=null) consume(info,hit.victim,dir);
                return;
            }
            double next=Math.min(info.rayStep,(info.rayLimit-reach)/4);
            if (next>0) warn(info.shot,info.caster,tip,
                    Vec3.createVectorHelper(dir.xCoord*next,dir.yCoord*next,dir.zCoord*next),radius);
        }
        private static boolean attack(KiRival info) {
            return info!=null && info.caster!=null && info.caster.isEntityAlive()
                    && info.damage>0 && Float.isFinite(info.damage) && Float.isFinite(info.width);
        }
        private static boolean consume(KiRival info,EntityLivingBase target,Vec3 travel) {
            return take(info.shot,info.caster,target,travel,info.damage,info.rgb,info.width,info.beam,info.disc);
        }

        // Hitscan/point-blank attacks may arrive inside onUpdate before the first world tick.
        @SubscribeEvent(priority=EventPriority.HIGHEST)
        public void contact(LivingAttackEvent event) {
            if (event.entityLiving.worldObj.isRemote || event.ammount<=0) return;
            Entity e=event.source.getSourceOfDamage();
            if (e instanceof EntityLivingBase && !(event.entityLiving instanceof DbeMobEntity)
                    && KiBarrier.melee(event.entityLiving, event.source, event.ammount)) {
                event.setCanceled(true);
                return;
            }
            if (e==null || e instanceof EntityLivingBase || e instanceof DbeKiWave || e instanceof DbeKiBlast) return;
            KiRival info=KiRival.read(e,Loader.isModLoaded("customnpcs"));
            if (!attack(info) || Clash.locked(info.caster)) return;
            if (e.getEntityData().getBoolean(DRAINED)) { event.setCanceled(true); return; }
            EntityLivingBase target=event.entityLiving;
            Vec3 v=Vec3.createVectorHelper(e.motionX,e.motionY,e.motionZ);
            if (v.lengthVector()<.001) v=Vec3.createVectorHelper(target.posX-info.caster.posX,
                    target.posY-info.caster.posY,target.posZ-info.caster.posZ);
            if (consume(info,target,v)) event.setCanceled(true);
        }
    }
}
