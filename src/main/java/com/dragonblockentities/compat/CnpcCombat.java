package com.dragonblockentities.compat;

import com.dragonblockentities.entity.DbeMobEntity;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.*;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.ai.EntityAIBase;
import net.minecraft.entity.ai.EntityAITasks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingEvent;
import noppes.npcs.entity.EntityCustomNpc;

/** Leave NPC+ target acquisition, quests and factions alone. Only compete for action tasks. */
public final class CnpcCombat {
    private static SimpleNetworkWrapper channel;
    static final Queue<Frame> queue = new ConcurrentLinkedQueue<>();

    static void register() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("DBE|Npc");
        channel.registerMessage(Handler.class, Frame.class, 0, Side.CLIENT);
        MinecraftForge.EVENT_BUS.register(new CnpcCombat());
    }

    @SubscribeEvent(priority = cpw.mods.fml.common.eventhandler.EventPriority.LOWEST)
    public void attack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (event.entityLiving.worldObj.isRemote || event.ammount <= 0
                || !(event.source.getEntity() instanceof net.minecraft.entity.player.EntityPlayer)) return;
        DbeMobEntity driver = CnpcModels.combatModel(event.entityLiving);
        if (driver != null && driver.avoidsHostHit(event.entityLiving, event.source)) event.setCanceled(true);
    }

    // JRMCore applies HP changes inside LivingHurt and then clears ammount.
    // Record the pre-hit value first. Only real loss is confirmed by the driver.
    @SubscribeEvent(priority = cpw.mods.fml.common.eventhandler.EventPriority.HIGHEST)
    public void hurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.entityLiving.worldObj.isRemote || event.ammount <= 0) return;
        DbeMobEntity driver = CnpcModels.combatModel(event.entityLiving);
        if (driver != null) event.ammount = driver.noteHostHit(event.entityLiving, event.source, event.ammount);
    }

    // A player hit handled by vanilla still has an amount here. JRMCore
    // clears it after its direct HP write, so the guard cannot be paid twice.
    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.LOWEST)
    public void finish(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.entityLiving.worldObj.isRemote || event.ammount <= 0
                || !(event.source.getEntity() instanceof net.minecraft.entity.player.EntityPlayer)) return;
        DbeMobEntity driver = CnpcModels.combatModel(event.entityLiving);
        if (driver != null) event.ammount = driver.guardHostPunch(event.entityLiving, event.source, event.ammount);
    }

    @SubscribeEvent(priority=cpw.mods.fml.common.eventhandler.EventPriority.LOWEST)
    public void death(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.entityLiving.worldObj.isRemote || !(event.entityLiving instanceof EntityCustomNpc)) return;
        EntityCustomNpc npc=(EntityCustomNpc)event.entityLiving;
        DbeMobEntity driver=CnpcModels.model(npc);
        if (driver!=null) {
            driver.tickHostPowers(npc,true);
            // NPC+ can revive the same ID without resending its spawn data.
            if (CnpcModels.updateOutfit(npc,driver,true))
                broadcast(npc,driver,driver.hostResetFrame(),false);
        }
    }

    @SubscribeEvent public void update(LivingEvent.LivingUpdateEvent event) {
        if (event.entityLiving.worldObj.isRemote || !(event.entityLiving instanceof EntityCustomNpc)) return;
        EntityCustomNpc npc = (EntityCustomNpc)event.entityLiving;
        CnpcModels.advanceTransformation(npc);
        if (!CnpcModels.nativeModel(npc)) return;
        boolean enabled=CnpcModels.enabled(npc);
        boolean killed=npc.isKilled();
        // A display-only skin must not attach a combat task or run powers.
        // Avoid constructing its server driver when nothing has changed.
        if (!enabled) {
            int saved=npc.modelData.extra.getByte(DbeMobEntity.OUTFIT_TAG);
            if (killed ? saved==0 : DbeMobEntity.injuryStage(npc.getHealth(),npc.getMaxHealth())<=saved) return;
        }
        DbeMobEntity model=CnpcModels.model(npc);
        if (model != null) {
            boolean changed=CnpcModels.updateOutfit(npc,model,killed);
            if (enabled) model.tickHostPowers(npc,killed);
            boolean intake=enabled && npc.getAttackTarget()==null && !killed && model.tickIdleIntake();
            // Use the existing eight-word frame. In a live fight the regular
            // task publishes this change along with the current chase offset.
            if (intake || changed && (killed || !enabled || !model.drivingHost(npc)))
                broadcast(npc,model,killed ? model.hostResetFrame() : model.hostFrame(),false);
        }
        if (!enabled) return;
        // CNPC rebuilds this list on editor saves, respawns and changes to its tactical mode.
        EntityAITasks tasks = npc.tasks;
        List<?> entries = tasks.taskEntries;
        for (Object entry : entries)
            if (((EntityAITasks.EntityAITaskEntry)entry).action instanceof Fight) return;
        tasks.addTask(-1, new Fight(npc));
        // 1.7.10 checks tasks in insertion order, not priority order. The built-in melee
        // task clears the NPC's target in resetTask, so it must not start before Fight.
        java.util.Collections.rotate(entries, 1);
    }

    private static void broadcast(EntityCustomNpc npc, DbeMobEntity driver, int[] state, boolean fast) {
        channel.sendToAllAround(new Frame(npc,driver.getProfile().registryName,state,fast),
                new NetworkRegistry.TargetPoint(npc.dimension,npc.posX,npc.posY,npc.posZ,96));
    }

    private static final class Fight extends EntityAIBase {
        private final EntityCustomNpc npc;
        private DbeMobEntity driver;
        private int[] last;
        private boolean tracking;

        Fight(EntityCustomNpc npc) {
            this.npc = npc;
            setMutexBits(0x7fffffff);
        }

        @Override public boolean shouldExecute() {
            EntityLivingBase target = npc.getAttackTarget();
            return target != null && target != npc && npc.isEntityAlive() && target.isEntityAlive()
                    && target.worldObj == npc.worldObj && npc.getDistanceSqToEntity(target) <= 64 * 64
                    && CnpcModels.enabled(npc) && CnpcModels.model(npc) != null;
        }

        @Override public boolean continueExecuting() {
            return shouldExecute() && driver == CnpcModels.model(npc);
        }

        @Override public void startExecuting() {
            driver = CnpcModels.model(npc);
            npc.getNavigator().clearPathEntity();
            last = null;
        }

        @Override public void updateTask() {
            if (driver == null || !continueExecuting()) return;
            driver.tickHost(npc, npc.stats.getAttackStrength(), npc.stats.aggroRange);
            if (npc.getAttackTarget() != null) npc.getLookHelper().setLookPositionWithEntity(npc.getAttackTarget(), 45, 45);
            publish(driver.hostFrame());
        }

        @Override public void resetTask() {
            if (driver == null) return;
            driver.detachHost();
            publish(driver.hostResetFrame());
            driver = null;
            npc.getNavigator().clearPathEntity();
        }

        private void publish(int[] state) {
            boolean fast = npc.getAttackTarget() != null && driver.trackingFastTarget();
            if (!fast && !tracking && Arrays.equals(last, state) && npc.ticksExisted % 20 != 0) return;
            tracking = fast;
            last = state;
            broadcast(npc,driver,state,fast);
        }
    }

    // Server-to-client only. The client never chooses a target, a skill or a damage amount.
    public static final class Frame implements IMessage {
        int dimension, id, target = -1;
        float dx, dy, dz;
        String key;
        int[] state;
        public Frame() {}
        Frame(EntityCustomNpc npc, String key, int[] state, boolean fast) {
            if (fast) {
                EntityLivingBase player = npc.getAttackTarget();
                target = player.getEntityId();
                dx = (float)(npc.posX-player.posX);
                dy = (float)(npc.posY-player.posY);
                dz = (float)(npc.posZ-player.posZ);
            }
            dimension = npc.dimension;
            id = npc.getEntityId();
            this.key = key;
            this.state = state;
        }
        @Override public void toBytes(ByteBuf out) {
            out.writeInt(dimension).writeInt(id);
            ByteBufUtils.writeUTF8String(out, key);
            for (int value : state) out.writeInt(value);
            if (target >= 0) out.writeInt(target).writeFloat(dx).writeFloat(dy).writeFloat(dz);
        }
        @Override public void fromBytes(ByteBuf in) {
            dimension = in.readInt();
            id = in.readInt();
            key = ByteBufUtils.readUTF8String(in);
            state = new int[8];
            for (int i = 0; i < state.length; i++) state[i] = in.readInt();
            if (in.readableBytes() >= 16) {
                target = in.readInt();
                dx = in.readFloat(); dy = in.readFloat(); dz = in.readFloat();
            }
        }
    }

    public static final class Handler implements IMessageHandler<Frame,IMessage> {
        @Override public IMessage onMessage(Frame frame, MessageContext ctx) {
            queue.offer(frame);
            return null;
        }
    }
}
