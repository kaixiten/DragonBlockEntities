package com.dragonblockentities.command;

import java.util.List;
import com.dragonblockentities.entity.PartyOrders;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentText;
import com.dragonblockentities.DbeText;
import com.dragonblockentities.entity.PartyMessages;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.SelectedRoster;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;

/** Orders only apply to the issuing player's own companion across worlds. */
public final class CommandDbeAlly extends CommandBase {
    @Override public String getCommandName() { return "dbeally"; }
    @Override public int getRequiredPermissionLevel() { return 2; }
    @Override public String getCommandUsage(ICommandSender sender) { return "command.dbeally.usage"; }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if(args.length==2 && ("summon".equals(args[0]) || "withdraw".equals(args[0])))
            return getListOfStringsMatchingLastWord(args,"1","2","3","4");
        if(args.length==2 && java.util.Arrays.asList(PartyOrders.ACTIONS).contains(args[0]))
            return getListOfStringsMatchingLastWord(args,"1","2","3","4","all");
        if (args.length != 1) return null;
        java.util.ArrayList<String> choices = new java.util.ArrayList<>();
        choices.addAll(SelectedRoster.keys());
        choices.add("list");
        java.util.Collections.addAll(choices,PartyOrders.ACTIONS);
        return getListOfStringsMatchingLastWord(args, choices.toArray(new String[0]));
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        EntityPlayerMP player=getCommandSenderAsPlayer(sender);
        String order=args.length==0?"list":args[0];
        if("list".equals(order) && args.length<=1) {
            NBTTagCompound data=PartyOrders.snapshot(player);
            player.addChatMessage(new ChatComponentTranslation("command.dbeally.title"));
            for(int i=1;i<=4;i++) {
                NBTTagCompound entry=data.getCompoundTag(""+i);
                SelectedRoster.Look look=SelectedRoster.get(entry.getString("key"));
                if(look!=null) player.addChatMessage(new ChatComponentText(i+"  ").appendSibling(DbeText.fighter(look.key))
                        .appendText("  ").appendSibling(DbeText.component(entry.getString("state"))));
            }
            return;
        }
        if(java.util.Arrays.asList(PartyOrders.ACTIONS).contains(order) && args.length<=2) {
            if("dismiss".equals(order) && args.length==1) {
                NBTTagCompound roster=PartyOrders.snapshot(player);
                int count=0;
                for(int i=1;i<=4;i++) if(roster.hasKey(""+i)) count++;
                if(count>1) throw new WrongUsageException("command.dbeally.dismiss_all");
            }
            int slot=args.length==1 || "all".equals(args[1])?0:parseIntBounded(sender,args[1],1,4);
            player.addChatMessage(PartyMessages.feedback(PartyOrders.orderFeedback(player,order,slot,null)));
            return;
        }
        if(args.length!=1 && args.length!=5) throw new WrongUsageException(getCommandUsage(sender));
        DbeMobEntity ally=SelectedRoster.create(order,player.worldObj);
        if(ally==null || ally.getProfile().trainer) throw new WrongUsageException(getCommandUsage(sender));
        if(args.length==5) SpawnOptions.apply(ally,args,1);
        PartyOrders.summon(player,ally);
        sender.addChatMessage(new ChatComponentTranslation("command.dbeally.summoned"));
    }
}
