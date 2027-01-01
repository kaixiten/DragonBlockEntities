package com.dragonblockentities.entity;

import java.util.Map;
import java.util.WeakHashMap;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.*;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import net.minecraft.command.CommandException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

/** A bounded mailbox for each connected player. No entity, inventory or world access on Netty threads. */
public final class PartyChannel {
    public static final int CHECK=14, RECRUIT=15, SUMMON=16, WITHDRAW=17;
    private static final PartyInbox party=new PartyInbox(), recruitment=new PartyInbox();
    private static SimpleNetworkWrapper channel;
    private static final Map<EntityPlayerMP,Pending> requests=new WeakHashMap<>();
    private static volatile boolean numbered;
    public static void openParty() { party.open(""); }
    public static void closeParty() { party.close(); }
    public static void openRecruitment(String key) { recruitment.open(key); }
    public static void closeRecruitment() { recruitment.close(); }
    public static boolean busy() { return party.busy(); }
    public static NBTTagCompound poll() { return party.poll(); }
    public static NBTTagCompound pollRecruitment() { return recruitment.poll(); }
    static void disconnect() {
        party.close();
        recruitment.close();
        numbered=false;
    }
    static void logout(EntityPlayerMP player) {
        synchronized(requests) { requests.remove(player); }
    }
    static void install() {
        channel=NetworkRegistry.INSTANCE.newSimpleChannel("DBE|Party");
        channel.registerMessage(Inbound.class,Request.class,0,Side.SERVER);
        channel.registerMessage(Outbound.class,Update.class,1,Side.CLIENT);
    }
    public static void send(int action,int slot,String id) {
        Request r=new Request();
        r.action=action; r.slot=slot; r.id=id;
        PartyInbox inbox=r.recruitment()?recruitment:party;
        int ticket=inbox.begin(!r.refresh());
        if(ticket==0) return;
        // Legacy servers reject strings plus trailing bytes over 38 bytes. A short
        // read negotiates the extension before any UUID-bearing command is sent.
        if(numbered || r.refresh() && id.length()<=33) r.serial=ticket;
        channel.sendToServer(r);
    }
    public static final class Request implements IMessage {
        int action,slot,serial;
        String id;
        boolean recruitment() { return action==CHECK || action==RECRUIT; }
        boolean refresh() { return action==0 || action==CHECK; }
        public void toBytes(ByteBuf b) {
            b.writeByte(action); b.writeByte(slot); ByteBufUtils.writeUTF8String(b,id);
            if(serial!=0) b.writeInt(serial);
        }
        public void fromBytes(ByteBuf b) {
            action=b.readUnsignedByte(); slot=b.readUnsignedByte();
            if(b.readableBytes()>69) { action=-1; return; }
            id=ByteBufUtils.readUTF8String(b);
            if(b.readableBytes()==4) serial=b.readInt();
            if(b.isReadable() || serial<0 || id.length()>64) action=-1;
        }
        Update reply(NBTTagCompound data) {
            data.setInteger("dbeRequest",serial);
            Update update=new Update();
            update.data=data;
            return update;
        }
    }
    public static final class Update implements IMessage {
        NBTTagCompound data;
        public void toBytes(ByteBuf b){ ByteBufUtils.writeTag(b,data); }
        public void fromBytes(ByteBuf b){ data=ByteBufUtils.readTag(b); }
    }
    // A later refresh can coalesce with another read, never with a mutation.
    static final class Pending {
        private Request command,refresh;
        private int lastSerial;
        Update offer(Request r) {
            if(r.action<0 || r.action>WITHDRAW) return null;
            if(r.serial!=0) {
                if(r.serial==lastSerial || r.serial<lastSerial && lastSerial-r.serial<Integer.MAX_VALUE/2)
                    return null;
                lastSerial=r.serial;
            }
            if(r.refresh()) refresh=r;
            else if(command==null) command=r;
            else {
                NBTTagCompound busy=new NBTTagCompound();
                if(r.recruitment()) busy.setString("recruitKey",r.id);
                busy.setString("message","dbe.party.busy");
                busy.setBoolean("dbeBusy",true);
                return r.reply(busy);
            }
            return null;
        }
        Request next() {
            Request r=command;
            if(r!=null) command=null;
            else { r=refresh; refresh=null; }
            return r;
        }
    }
    public static final class Inbound implements IMessageHandler<Request,Update> {
        public Update onMessage(Request r,MessageContext ctx) {
            EntityPlayerMP p=ctx.getServerHandler().playerEntity;
            synchronized(requests) {
                return requests.computeIfAbsent(p,ignored -> new Pending()).offer(r);
            }
        }
    }
    public static final class Outbound implements IMessageHandler<Update,IMessage> {
        public IMessage onMessage(Update u,MessageContext ctx){
            if(u.data==null) return null;
            if(u.data.hasKey("dbeRequest")) numbered=true;
            PartyInbox inbox=u.data.hasKey("recruitKey")?recruitment:party;
            inbox.receive(u.data);
            return null;
        }
    }
    static void drain(EntityPlayerMP p) {
        Request r;
        synchronized(requests) {
            Pending pending=requests.get(p);
            r=pending==null?null:pending.next();
        }
        if(r==null || p.playerNetServerHandler==null || !p.isEntityAlive()) return;
        if(r.recruitment()) {
            channel.sendTo(r.reply(Recruitment.evaluate(p,r.id,r.action==RECRUIT,r.slot)),p);
            return;
        }
        String note="";
        try {
            // PartyOrders scopes these controls to the sender's own roster.
            // Keep retired wire IDs 6, 7 and 9..13 inert for older clients.
            if((r.action==SUMMON || r.action==WITHDRAW) && r.slot>0 && r.slot<=PartyBook.SIZE)
                note=PartyOrders.orderFeedback(p,r.action==SUMMON?"summon":"withdraw",r.slot,r.id);
            else if(r.action==8 && r.slot>0 && r.slot<=PartyBook.SIZE)
                note=PartyOrders.orderFeedback(p,"revive",r.slot,r.id);
            else if(r.action>0 && r.action<=5 && r.slot<=PartyBook.SIZE
                    && (r.slot>0 || r.action<=3))
                note=PartyOrders.orderFeedback(p,PartyOrders.ACTIONS[r.action-1],r.slot,r.id);
        } catch(CommandException e) {
            // Keep the key until the receiving client knows its own language.
            note=e.getMessage();
        }
        NBTTagCompound data=PartyOrders.snapshot(p);
        data.setString("message",note);
        channel.sendTo(r.reply(data),p);
    }
}
