package com.dragonblockentities.entity;

import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReference;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.*;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;

/** Server-owned counter meter. Only the owner receives updates, never a client request to refill. */
public final class CounterMeter implements IMessage {
    private static final String KEY = "DbeCounterEnergy";
    private static SimpleNetworkWrapper channel;
    private static final WeakHashMap<EntityPlayerMP, State> meters = new WeakHashMap<>();
    private static final AtomicReference<CounterMeter> pending = new AtomicReference<>();
    public int playerId, dimension, value;
    public boolean ready;

    static void register(SimpleNetworkWrapper net) {
        channel = net;
        net.registerMessage(Handler.class, CounterMeter.class, 1, Side.CLIENT);
        Events events = new Events();
        FMLCommonHandler.instance().bus().register(events);
        MinecraftForge.EVENT_BUS.register(events);
    }

    private static final class State {
        final CounterEnergy energy = new CounterEnergy();
        int sent = -1, lastDimension, saved;
        boolean wasReady;
        double before = -1;

        State(EntityPlayerMP p) {
            NBTTagCompound tag = p.getEntityData();
            if (tag.hasKey(KEY, 99)) energy.restore(tag.getInteger(KEY));
            saved = energy.amount();
        }

        void publish(EntityPlayerMP p, boolean visible) {
            if (saved != energy.amount()) {
                saved = energy.amount();
                p.getEntityData().setInteger(KEY, saved);
            }
            int amount = visible ? saved : -1;
            if (p.playerNetServerHandler == null || amount < 0 && sent < 0) return;
            // Send whole bars, spending, impact bonuses and readiness immediately.
            // Natural regeneration needs only a handful of packets per second.
            if (amount >= 0 && sent >= 0 && p.dimension == lastDimension && wasReady == energy.ready()
                    && amount / CounterEnergy.BAR == sent / CounterEnergy.BAR
                    && Math.abs(sent - amount) < 5 && p.ticksExisted % 100 != 0) return;
            CounterMeter packet = new CounterMeter();
            packet.playerId = p.getEntityId();
            packet.dimension = lastDimension = p.dimension;
            packet.value = sent = amount;
            packet.ready = wasReady = energy.ready();
            channel.sendTo(packet, p);
        }
    }

    static boolean spend(EntityPlayerMP p) {
        State state = meters.computeIfAbsent(p, State::new);
        if (!state.energy.spend()) return false;
        state.publish(p, true);
        return true;
    }

    static void hurt(EntityPlayerMP p) {
        State state = meters.computeIfAbsent(p, State::new);
        state.before = -1;
        state.energy.hurt();
        state.publish(p, true);
    }

    public static final class Events {
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void attacking(LivingAttackEvent event) {
            if (!(event.entityLiving instanceof EntityPlayerMP) || !(event.source.getEntity() instanceof EntityLivingBase)) return;
            EntityPlayerMP p = (EntityPlayerMP)event.entityLiving;
            if (p.worldObj.isRemote || event.source.getEntity() == p || !PlayerMelee.countersEnabled(p)) return;
            State state = meters.computeIfAbsent(p, State::new);
            if (state.before < 0) state.before = CombatRules.vitality(p);
        }

        @SubscribeEvent
        public void tick(TickEvent.PlayerTickEvent event) {
            if (event.side.isClient() || event.phase != TickEvent.Phase.END || !(event.player instanceof EntityPlayerMP)) return;
            EntityPlayerMP p = (EntityPlayerMP)event.player;
            boolean active = PlayerMelee.countersEnabled(p) && p.isEntityAlive();
            State state = active ? meters.computeIfAbsent(p, State::new) : meters.get(p);
            if (state == null) return;
            state.energy.tick();
            // DBC can settle damage outside LivingHurtEvent. Count real loss only.
            if (active && state.before > 0 && CombatRules.vitality(p) < state.before) state.energy.hurt();
            state.before = -1;
            state.publish(p, active);
        }
    }

    @Override public void toBytes(ByteBuf out) {
        out.writeInt(playerId).writeInt(dimension).writeShort(value).writeBoolean(ready);
    }
    @Override public void fromBytes(ByteBuf in) {
        playerId = in.readInt();
        dimension = in.readInt();
        value = in.readShort();
        ready = in.readBoolean();
    }
    public static CounterMeter poll() { return pending.getAndSet(null); }
    public static final class Handler implements IMessageHandler<CounterMeter, IMessage> {
        @Override public IMessage onMessage(CounterMeter message, MessageContext ctx) {
            pending.set(message);
            return null;
        }
    }
}
