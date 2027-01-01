package com.dragonblockentities.entity;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.*;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

/** One private input pause for the victim. No duration or position is accepted from clients. */
public final class MeleePause implements IMessage {
    private static SimpleNetworkWrapper channel;
    private static final AtomicReference<MeleePause> pending = new AtomicReference<>();
    // Only accessed on the server thread, drained once after all finishers.
    private static final Set<EntityPlayerMP> victims = new HashSet<>();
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
        if (victim.playerNetServerHandler != null && !victim.worldObj.isRemote) victims.add(victim);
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
            for (Iterator<EntityPlayerMP> it = victims.iterator(); it.hasNext();) {
                EntityPlayerMP p = it.next();
                if (world != null && p.worldObj != world) continue;
                it.remove();
                if (!p.isEntityAlive() || p.playerNetServerHandler == null) continue;
                MeleePause pause = new MeleePause();
                pause.playerId = p.getEntityId();
                // The rush finisher is decided at server END, after the world
                // tracker. Its pause can arrive after vanilla's next velocity
                // packet. Preserve the confirmed impulse in either order.
                if (p.velocityChanged) {
                    pause.x = clamp(p.motionX);
                    pause.y = clamp(p.motionY);
                    pause.z = clamp(p.motionZ);
                }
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

    public static boolean consume(net.minecraft.entity.player.EntityPlayer player) {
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
