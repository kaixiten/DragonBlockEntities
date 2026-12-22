package com.dragonblockentities.command;

import java.util.List;

import com.dragonblockentities.entity.DbeEntities;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.SelectedRoster;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;

/** Orders only apply to the issuing player's own companion in the current world. */
public final class CommandDbeAlly extends CommandBase {
    @Override public String getCommandName() { return "dbeally"; }
    @Override public int getRequiredPermissionLevel() { return 2; }
    @Override public String getCommandUsage(ICommandSender sender) { return "command.dbeally.usage"; }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length != 1) return null;
        java.util.ArrayList<String> choices = new java.util.ArrayList<>();
        choices.addAll(SelectedRoster.keys());
        java.util.Collections.addAll(choices, "follow", "stay", "recall", "dismiss");
        return getListOfStringsMatchingLastWord(args, choices.toArray(new String[0]));
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length != 1) throw new WrongUsageException(getCommandUsage(sender));
        EntityPlayerMP player = getCommandSenderAsPlayer(sender);
        DbeMobEntity ally = null;
        for (Object obj : player.worldObj.loadedEntityList) {
            if (!(obj instanceof DbeMobEntity)) continue;
            DbeMobEntity mob = (DbeMobEntity) obj;
            if (mob.isEntityAlive() && mob.companion.belongsTo(player)) {
                ally = mob;
                break;
            }
        }
        String order = args[0];
        if ("follow".equals(order) || "stay".equals(order) || "recall".equals(order) || "dismiss".equals(order)) {
            if (ally == null) throw new CommandException("command.dbeally.none");
            if ("recall".equals(order) && !ally.companion.placeNear(player))
                throw new CommandException("command.dbeally.blocked");
            ally.companion.setWaiting("stay".equals(order) || "dismiss".equals(order));
            if ("dismiss".equals(order)) ally.setDead();
        } else {
            boolean found = SelectedRoster.isVariant(order);
            for (DbeEntities.Entry e : DbeEntities.entries()) {
                if (e.profile.registryName.equals(order) && !e.profile.trainer) found = true;
            }
            if (!found) throw new WrongUsageException(getCommandUsage(sender));
            if (ally != null) throw new CommandException("command.dbeally.exists");
            ally = SelectedRoster.create(order,player.worldObj);
            if (ally==null) throw new WrongUsageException(getCommandUsage(sender));
            ally.companion.bind(player);
            if (!ally.companion.placeNear(player) || !player.worldObj.spawnEntityInWorld(ally))
                throw new CommandException("command.dbeally.blocked");
            order = "summoned";
        }
        sender.addChatMessage(new ChatComponentTranslation("command.dbeally." + order));
    }
}
