package com.dragonblockentities.entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.*;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

/** One private input pause for the victim. No duration or position is accepted from clients. */
public final class MeleePause implements IMessage {
    private static SimpleNetworkWrapper channel;
    private static final AtomicReference<MeleePause> pending = new AtomicReference<>();
    // Only accessed on the server thread, drained once after all finishers.
    private static final Map<EntityPlayerMP, MeleePause> victims = new HashMap<>();
    private int playerId;
    private float x, y, z;

    public static void register() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("DBE|Melee");
        channel.registerMessage(Handler.class, MeleePause.class, 0, Side.CLIENT);
        CounterMeter.register(channel);
        Hakai.register(channel);
        channel.registerMessage(FlightFrame.Handler.class, FlightFrame.class, 4, Side.CLIENT);
        FMLCommonHandler.instance().bus().register(new Dispatch());
    }

    static void flight(DbeMobEntity actor, EntityPlayerMP target) {
        if (target.playerNetServerHandler != null && !target.worldObj.isRemote && target.getDistanceSqToEntity(actor) < 64*64)
            channel.sendTo(new FlightFrame(actor, target), target);
    }

    static void queue(EntityPlayerMP victim) {
        if (victim.playerNetServerHandler != null && !victim.worldObj.isRemote)
            victims.computeIfAbsent(victim, ignored -> new MeleePause());
    }

    // The tracker can send S12 and clear velocityChanged between contact
    // and the end of the world tick. A later pause must not erase that launch.
    static void preserveLaunch(EntityPlayer victim) {
        if (victim.worldObj.isRemote) return;
        MeleePause pause = victims.get(victim);
        if (pause != null) pause.capture(victim);
    }

    private void capture(EntityPlayer p) {
        x = clamp(p.motionX);
        y = clamp(p.motionY);
        z = clamp(p.motionZ);
    }

    public static final class Dispatch {
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void afterEntities(TickEvent.WorldTickEvent event) {
            if (event.phase == TickEvent.Phase.END && event.side.isServer()) flush(event.world);
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void afterServer(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.END) flush(null);
        }

        private void flush(World world) {
            if (victims.isEmpty()) return;
            Iterator<Map.Entry<EntityPlayerMP, MeleePause>> it = victims.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<EntityPlayerMP, MeleePause> entry = it.next();
                EntityPlayerMP p = entry.getKey();
                if (world != null && p.worldObj != world) continue;
                MeleePause pause = entry.getValue();
                it.remove();
                if (!p.isEntityAlive() || p.playerNetServerHandler == null) continue;
                pause.playerId = p.getEntityId();
                if (p.velocityChanged) pause.capture(p);
                channel.sendTo(pause, p);
            }
        }
    }

    private static float clamp(double v) { return (float)Math.max(-3.9, Math.min(3.9, v)); }

    @Override public void toBytes(ByteBuf out) { out.writeInt(playerId).writeFloat(x).writeFloat(y).writeFloat(z); }
    @Override public void fromBytes(ByteBuf in) {
        playerId = in.readInt();
        x = in.readFloat();
        y = in.readFloat();
        z = in.readFloat();
    }

    public static final class Handler implements IMessageHandler<MeleePause, IMessage> {
        @Override public IMessage onMessage(MeleePause pause, MessageContext ctx) {
            // Network thread. Multiple simultaneous hits still cost only one tick.
            pending.set(pause);
            return null;
        }
    }

    public static boolean consume(EntityPlayer player) {
        MeleePause pause = pending.getAndSet(null);
        if (pause == null || player == null || player.getEntityId() != pause.playerId
                || !player.isEntityAlive() || player.isRiding()) return false;
        player.motionX = pause.x;
        // Keep grounded travel in contact with its support during a full stop.
        player.motionY = player.onGround && pause.y == 0 ? -.001 : pause.y;
        player.motionZ = pause.z;
        return true;
    }
}
