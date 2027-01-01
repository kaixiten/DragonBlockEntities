package com.dragonblockentities.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import com.dragonblockentities.DbeText;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;

/** Transfer on the next server tick, ahead of world unloads and outside entity iteration. */
public final class PartyEvents {
    private final Map<UUID,Integer> transfers=new HashMap<>();

    public static void install() {
        PartyEvents events=new PartyEvents();
        FMLCommonHandler.instance().bus().register(events);
        MinecraftForge.EVENT_BUS.register(events);
        PartyChannel.install();
    }

    @SubscribeEvent public void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(!event.player.worldObj.isRemote) PartyOrders.cancelArrival(event.player);
        if(!event.player.worldObj.isRemote) transfers.put(event.player.getUniqueID(),1);
    }
    @SubscribeEvent public void disconnected(cpw.mods.fml.common.network.FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        PartyChannel.disconnect();
    }
    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.player instanceof EntityPlayerMP) PartyChannel.logout((EntityPlayerMP)event.player);
        if(!event.player.worldObj.isRemote) PartyOrders.cancelArrival(event.player);
        if(!event.player.worldObj.isRemote) transfers.remove(event.player.getUniqueID());
    }
    @SubscribeEvent(priority=EventPriority.HIGH)
    public void arrivals(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || !PartyOrders.hasArrivals()) return;
        for(Object p:net.minecraft.server.MinecraftServer.getServer().getConfigurationManager().playerEntityList)
            if(p instanceof EntityPlayerMP) PartyOrders.tickArrival((EntityPlayerMP)p);
    }
    @SubscribeEvent public void tick(TickEvent.PlayerTickEvent event) {
        if(!event.side.isServer() || event.phase!=TickEvent.Phase.END || !(event.player instanceof EntityPlayerMP)) return;
        EntityPlayerMP player=(EntityPlayerMP)event.player;
        PartyChannel.drain(player);
        if(player.ticksExisted%20==0 && player.isEntityAlive()) {
            PartyBook book=PartyBook.get();
            if(book!=null) book.refundLegacyArmor(player);
        }
    }
    @SubscribeEvent public void beforeWorlds(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.START || transfers.isEmpty()) return;
        for(Object online:net.minecraft.server.MinecraftServer.getServer().getConfigurationManager().playerEntityList)
            if(online instanceof EntityPlayerMP) transfer((EntityPlayerMP)online);
    }
    private void transfer(EntityPlayerMP player) {
        UUID owner=player.getUniqueID();
        Integer wait=transfers.get(owner);
        if(wait==null) return;
        if(!player.isEntityAlive()) { transfers.remove(owner); return; }
        if(wait%10!=1) { transfers.put(owner,wait+1); return; }
        NBTTagCompound row=PartyBook.get().row(owner);
        boolean pending=false;
        for(int i=1;i<=PartyBook.SIZE;i++) {
            NBTTagCompound entry=row.getCompoundTag(""+i);
            if(!entry.hasKey("id") || entry.getBoolean("pending") || entry.getBoolean("stay") || entry.getInteger("dim")==player.dimension) continue;
            // A delayed landing may have let the source chunk unload since the first attempt.
            DbeMobEntity original=PartyBook.resolve(owner,entry,wait%20==1);
            if(original!=null && original.companion.holdingPosition()) continue;
            if(!PartyOrders.bring(player,original,true)) pending=true;
        }
        if(pending && wait<80) transfers.put(owner,wait+1);
        else {
            transfers.remove(owner);
            if(pending) player.addChatMessage(new ChatComponentTranslation("dbe.party.lost_allies"));
        }
    }

    @SubscribeEvent public void interact(EntityInteractEvent event) {
        if(!(event.target instanceof DbeMobEntity) || event.entityPlayer.worldObj.isRemote
                || event.entityPlayer.getCurrentEquippedItem()!=null) return;
        EntityPlayer player=event.entityPlayer;
        DbeMobEntity mob=(DbeMobEntity)event.target;
        if(!mob.companion.belongsTo(player) || !mob.companion.party.downed() && !player.isSneaking()
                || mob.getDistanceSqToEntity(player)>16 || !player.canEntityBeSeen(mob)) return;
        event.setCanceled(true);
        if(mob.companion.party.downed()) {
            mob.companion.party.recover(true);
            player.addChatMessage(new ChatComponentText("§a").appendSibling(
                    new ChatComponentTranslation("dbe.party.rescued",DbeText.fighter(mob.currentModelKey()))));
        } else player.addChatMessage(DbeText.fighter(mob.currentModelKey()).appendText("  ")
                .appendSibling(DbeText.component(mob.companion.party.talk(player))));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void defeated(LivingDeathEvent event) {
        if(event.entityLiving.worldObj.isRemote) return;
        if(event.entityLiving instanceof DbeMobEntity) {
            DbeMobEntity victim=(DbeMobEntity)event.entityLiving;
            if(victim.companion.bound()) {
                PartyBook.get().forget(victim);
                return;
            }
            if(!victim.getProfile().aggressive || victim.getProfile().trainer) return;
        } else if(!(event.entityLiving instanceof IMob)) return;
        Entity killer=event.source.getEntity();
        EntityPlayer owner=killer instanceof EntityPlayer?(EntityPlayer)killer:
            killer instanceof DbeMobEntity?((DbeMobEntity)killer).companion.owner():null;
        if(owner==null) return;
        NBTTagCompound row=PartyBook.get().row(owner.getUniqueID());
        for(int i=1;i<=PartyBook.SIZE;i++) {
            DbeMobEntity mob=PartyBook.resolve(owner.getUniqueID(),row.getCompoundTag(""+i),false);
            if(mob!=null && !mob.companion.waiting() && mob.worldObj==owner.worldObj
                    && mob.getDistanceSqToEntity(owner)<=32*32 && mob.getDistanceSqToEntity(event.entityLiving)<=32*32)
                mob.companion.party.train(mob==killer?40:20);
        }
    }

}
