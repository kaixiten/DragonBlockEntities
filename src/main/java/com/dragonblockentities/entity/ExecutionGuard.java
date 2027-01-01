package com.dragonblockentities.entity;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.util.DamageSource;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.world.WorldEvent;

/** Protect an actual DBE body at the health/death boundary, irrespective of the item used. */
public final class ExecutionGuard {
    private static final Set<DbeMobEntity> detached = Collections.newSetFromMap(new IdentityHashMap<>());

    public static void install() {
        ExecutionGuard events = new ExecutionGuard();
        MinecraftForge.EVENT_BUS.register(events);
        FMLCommonHandler.instance().bus().register(events);
        if (Loader.isModLoaded("thetitans")) TitanBattle.install();
    }

    static boolean protects(Entity target) {
        return target instanceof DbeMobEntity && !(target instanceof DbeTestEntity)
            && ((DbeMobEntity)target).combatHost == null;
    }

    // One pre-swing state, allocated lazily. A forced kill may follow a normal tap.
    private int tick = -1, resistance, hurt;
    private float hp;
    private double x, y, z;
    private boolean velocity;
    private int chainTick = -1;
    private StackTraceElement entry, caller;

    private static ExecutionGuard mark(DbeMobEntity body) {
        if (body.swingBeforeExecution == null) body.swingBeforeExecution = new ExecutionGuard();
        return body.swingBeforeExecution;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void onSwing(AttackEntityEvent event) {
        if (event.entityPlayer.worldObj.isRemote || !protects(event.target)
                || event.entityPlayer.getHeldItem() == null || !event.target.isEntityAlive()) return;
        DbeMobEntity body = (DbeMobEntity)event.target;
        ExecutionGuard m = mark(body);
        m.tick = body.ticksExisted;
        m.hp = body.getHealth();
        m.resistance = body.hurtResistantTime;
        m.hurt = body.hurtTime;
        m.x = body.motionX;
        m.y = body.motionY;
        m.z = body.motionZ;
        m.velocity = body.velocityChanged;
    }

    private static boolean callback(String method) {
        return method.equals("func_77644_a") || method.equals("hitEntity") || method.equals("onLeftClickEntity")
            || method.equals("func_77961_a") || method.equals("onEntitySwing") || method.equals("onImpact")
            || method.equals("func_70184_a") || method.equals("onItemRightClick") || method.equals("func_77659_a");
    }

    private static boolean swing(String method) {
        return method.equals("func_71059_n") || method.equals("attackTargetEntityWithCurrentItem");
    }

    static boolean refuse(DbeMobEntity body) {
        ExecutionGuard m = body.swingBeforeExecution;
        if (m == null || m.tick != body.ticksExisted) return true;
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            if (!swing(frame.getMethodName())) continue;
            m.tick = -1;
            if (body.getHealth() < m.hp) body.setHealth(m.hp);
            body.hurtResistantTime = m.resistance;
            body.hurtTime = m.hurt;
            body.motionX = m.x;
            body.motionY = m.y;
            body.motionZ = m.z;
            body.velocityChanged = m.velocity;
            break;
        }
        return true;
    }

    // Some executions issue many strikes followed by an ordinary low hit inside
    // the same method. Match both that method and its caller, never the whole tick.
    private static void rememberExecution(DbeMobEntity body, StackTraceElement[] frames, int i) {
        if (i + 1 >= frames.length) return;
        ExecutionGuard m = mark(body);
        m.entry = frames[i];
        m.caller = frames[i+1];
        m.chainTick = body.ticksExisted;
    }

    private boolean sameExecution() {
        StackTraceElement[] frames = new Throwable().getStackTrace();
        for (int i = 0; i + 1 < frames.length; i++) {
            if (frames[i].getMethodName().equals(entry.getMethodName())
                    && frames[i].getClassName().equals(entry.getClassName()) && caller.equals(frames[i+1])) return true;
        }
        return false;
    }

    // A number alone cannot distinguish a high-power DBC strike from an execution.
    static boolean rejects(DbeMobEntity body, DamageSource source, float damage) {
        if (!protects(body) || body.worldObj.isRemote) return false;
        // Repeated sentinel attacks already identify themselves. A lightning
        // burst can issue 2,500 of them in one tick. Only inspect the stack for
        // a possible follow-up or an anonymous source after these cheap tests.
        if (!Float.isFinite(damage) || damage == Float.MAX_VALUE
                || damage >= 1.0e9F && TitanBattle.fromTitan(source)) return refuse(body);
        ExecutionGuard m = body.swingBeforeExecution;
        if (m != null && m.chainTick == body.ticksExisted && m.sameExecution()) return refuse(body);
        if (damage < 1.0e9F || source == null) return false;
        if (TitanBattle.inTitanCall()) return refuse(body);
        if (source == DamageSource.generic || source == DamageSource.outOfWorld
                || !source.isUnblockable() && !source.isDamageAbsolute()) return false;
        if (source.getEntity() == null) return refuse(body);
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            if (callback(frame.getMethodName())) return refuse(body);
        }
        return false;
    }

    // Covers late changes to the damage and callers using ForgeHooks.onLivingHurt directly.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void onHurt(LivingHurtEvent event) {
        if (!(event.entityLiving instanceof DbeMobEntity)) return;
        DbeMobEntity body = (DbeMobEntity)event.entityLiving;
        if (rejects(body, event.source, event.ammount)) event.setCanceled(true);
    }

    private static boolean command(String type) {
        return type.startsWith("net.minecraft.command.") || type.startsWith("com.dragonblockentities.command.");
    }

    static boolean forcedZero(DbeMobEntity body, float lifeBefore) {
        if (!(lifeBefore > 0) || body.worldObj == null || body.worldObj.isRemote || !protects(body)) return false;
        StackTraceElement[] frames = new Throwable().getStackTrace();
        int i = 0;
        while (i < frames.length && (frames[i].getClassName().equals(ExecutionGuard.class.getName())
                || frames[i].getClassName().equals(DbeMobEntity.class.getName())
                || frames[i].getClassName().equals(net.minecraft.entity.DataWatcher.class.getName()))) i++;
        if (i == frames.length) return false;
        String method = frames[i].getMethodName(), type = frames[i].getClassName();
        // Only a direct damage write counts. An event handler nested in damageEntity
        // cannot inherit that permission by calling setHealth(0).
        if ((type.equals(EntityLivingBase.class.getName()) || type.startsWith("JinRyuu."))
                && (method.equals("damageEntity") || method.equals("func_70665_d"))) return false;
        if (method.equals("readEntityFromNBT") || method.equals("func_70037_a")
                || method.equals("readFromNBT") || method.equals("func_70020_e") || command(type)) return false;
        if (TitanBattle.titanFrame(type) || callback(method)) rememberExecution(body, frames, i);
        return refuse(body);
    }

    private static boolean attackOwner(String name) {
        try {
            Class<?> owner = Class.forName(name, false, ExecutionGuard.class.getClassLoader());
            return Item.class.isAssignableFrom(owner)
                || Entity.class.isAssignableFrom(owner) && !DbeMobEntity.class.isAssignableFrom(owner);
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    static boolean forcedRemoval(DbeMobEntity body) {
        if (body.worldObj == null || body.worldObj.isRemote || !protects(body) || !(body.getHealth() > 0)) return false;
        boolean immediate = false, attack = false, first = true;
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String method = frame.getMethodName(), type = frame.getClassName();
            if (command(type)) return false;
            if (type.equals(ExecutionGuard.class.getName()) || type.equals(DbeMobEntity.class.getName())) continue;
            if (method.equals("func_72973_f") || method.equals("removePlayerEntityDangerously")) {
                immediate = true;
                continue;
            }
            if (method.equals("func_72900_e") || method.equals("removeEntity")) continue;
            if (first) {
                // Preserve normal mob despawn, world transfer, party dismissal and other DBE cleanup.
                if (type.startsWith("com.dragonblockentities.") || type.equals("net.minecraft.entity.Entity")
                        || type.equals("net.minecraft.entity.EntityLiving") || type.equals(EntityLivingBase.class.getName())) return false;
                first = false;
                attack = attackOwner(type);
            }
            if (attack || callback(method) || swing(method) || method.equals("func_70652_k")
                    || method.equals("attackEntityAsMob") || method.equals("func_70097_a")
                    || method.equals("attackEntityFrom") || TitanBattle.titanFrame(type)) {
                if (immediate && body.worldObj.getEntityByID(body.getEntityId()) == body) detached.add(body);
                return refuse(body);
            }
        }
        return false;
    }

    // removePlayerEntityDangerously unlinks the object even if setDead was refused.
    // Repair only that recorded removal, with the original object and only in a loaded chunk.
    @SubscribeEvent public void end(TickEvent.WorldTickEvent event) {
        World world = event.world;
        if (world.isRemote || event.phase != TickEvent.Phase.END || detached.isEmpty()) return;
        for (DbeMobEntity body : new ArrayList<>(detached)) {
            if (body.worldObj != world) continue;
            detached.remove(body);
            if (!body.isEntityAlive() || !protects(body)
                    || world.getEntityByID(body.getEntityId()) != null || contains(world.loadedEntityList, body)
                    || !world.getChunkProvider().chunkExists(body.chunkCoordX, body.chunkCoordZ)) continue;
            // Chunk.removeEntityAtIndex leaves addedToChunk true on 1.7.10.
            // Inspect actual membership before linking the same body again.
            boolean present = false;
            for (java.util.List<?> slice : world.getChunkFromChunkCoords(body.chunkCoordX, body.chunkCoordZ).entityLists)
                if (contains(slice, body)) { present = true; break; }
            if (!present) world.spawnEntityInWorld(body);
        }
    }

    private static boolean contains(java.util.List<?> entities, Entity body) {
        for (Object candidate : entities) {
            if (candidate == body || candidate instanceof Entity
                    && body.getUniqueID().equals(((Entity)candidate).getUniqueID())) return true;
        }
        return false;
    }

    @SubscribeEvent public void unload(WorldEvent.Unload e) {
        if (!e.world.isRemote) detached.removeIf(b -> b.worldObj == e.world);
    }
}
