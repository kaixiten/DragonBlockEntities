package com.dragonblockentities.command;

import com.dragonblockentities.entity.DbeMobEntity;
import java.util.List;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

public final class CommandDbeForm extends CommandBase {
    @Override public String getCommandName() { return "dbeform"; }
    @Override public String getCommandUsage(ICommandSender sender) { return "command.dbeform.usage"; }
    @Override public int getRequiredPermissionLevel() { return 2; }
    @Override @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender,String[] args) {
        return args.length==1 ? getListOfStringsMatchingLastWord(args,"next","prev","base","chain","auto","off") : null;
    }
    @Override public void processCommand(ICommandSender sender,String[] args) {
        if(args.length<1 || args.length>2) throw new WrongUsageException(getCommandUsage(sender));
        Entity target=args.length==2 ? sender.getEntityWorld().getEntityByID(parseInt(sender,args[1]))
                : pointed(getCommandSenderAsPlayer(sender));
        if(!(target instanceof DbeMobEntity)) throw new CommandException("command.dbeform.target");
        DbeMobEntity mob=(DbeMobEntity)target;
        if(!mob.forms.request(args[0])) throw new CommandException("command.dbeform.busy");
        sender.addChatMessage(new ChatComponentText("DBE #"+mob.getEntityId()+"  "+mob.forms.key()+" > "+args[0]));
    }
    private static Entity pointed(EntityPlayerMP player) {
        Vec3 eye=Vec3.createVectorHelper(player.posX,player.posY+player.getEyeHeight(),player.posZ);
        Vec3 dir=player.getLookVec(),end=eye.addVector(dir.xCoord*32,dir.yCoord*32,dir.zCoord*32);
        MovingObjectPosition block=player.worldObj.rayTraceBlocks(eye,end);
        double distance=block==null?32:eye.distanceTo(block.hitVec);
        Entity best=null;
        for(Object obj:player.worldObj.getEntitiesWithinAABB(DbeMobEntity.class,player.boundingBox.expand(33,33,33))) {
            Entity mob=(Entity)obj;
            MovingObjectPosition hit=mob.boundingBox.expand(.18,.18,.18).calculateIntercept(eye,end);
            if(hit!=null && eye.distanceTo(hit.hitVec)<distance) {
                distance=eye.distanceTo(hit.hitVec);
                best=mob;
            }
        }
        return best;
    }
}
