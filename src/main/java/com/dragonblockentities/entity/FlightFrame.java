package com.dragonblockentities.entity;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.entity.player.EntityPlayerMP;

/** A short-lived display sample, sent only to the player being chased.
 * World position prevents camera movement from dragging a distant NPC.
 * Separation keeps near contact aligned with a locally moving player. */
public final class FlightFrame implements IMessage {
    private static final ConcurrentLinkedQueue<FlightFrame> pending = new ConcurrentLinkedQueue<>();
    public int dimension, id, player, tick;
    public double x,y,z, dx,dy,dz;

    public FlightFrame() {}
    FlightFrame(DbeMobEntity actor, EntityPlayerMP target) {
        dimension = actor.dimension;
        id = (actor.combatHost == null ? actor : actor.combatHost).getEntityId();
        player = target.getEntityId();
        tick = actor.ticksExisted;
        x = actor.posX; y = actor.posY; z = actor.posZ;
        dx = x-target.posX; dy = y-target.posY; dz = z-target.posZ;
    }

    @Override public void toBytes(ByteBuf out) {
        out.writeInt(dimension).writeInt(id).writeInt(player).writeInt(tick);
        // +/-30M blocks in the world, +/-128 relative. No far-origin float drift.
        out.writeInt((int)Math.round(x*64)).writeInt((int)Math.round(y*64)).writeInt((int)Math.round(z*64));
        out.writeShort((int)Math.round(dx*256)).writeShort((int)Math.round(dy*256)).writeShort((int)Math.round(dz*256));
    }
    @Override public void fromBytes(ByteBuf in) {
        dimension = in.readInt(); id = in.readInt(); player = in.readInt(); tick = in.readInt();
        x = in.readInt()/64.; y = in.readInt()/64.; z = in.readInt()/64.;
        dx = in.readShort()/256.; dy = in.readShort()/256.; dz = in.readShort()/256.;
    }

    public static FlightFrame poll() { return pending.poll(); }

    public static final class Handler implements IMessageHandler<FlightFrame,IMessage> {
        @Override public IMessage onMessage(FlightFrame frame, MessageContext context) {
            if (context.side.isClient()) pending.offer(frame);
            return null;
        }
    }
}
