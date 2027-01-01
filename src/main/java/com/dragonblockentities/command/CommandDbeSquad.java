package com.dragonblockentities.command;

import java.util.ArrayList;
import java.util.List;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.SelectedRoster;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import com.dragonblockentities.DbeText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;

/** /dbesquad raid goku vegeta [piccolo] [trunks]. The owner scopes commands, not the combat target. */
public final class CommandDbeSquad extends CommandBase {
    @Override public String getCommandName(){return "dbesquad";}
    @Override public int getRequiredPermissionLevel(){return 2;}
    @Override public String getCommandUsage(ICommandSender s){
        return "command.dbesquad.usage";
    }
    @Override @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender s,String[] args){
        if(args.length==1) return getListOfStringsMatchingLastWord(args,"raid","add","status","dismiss");
        if(args.length>=2 && args.length<=5 && (!"add".equals(args[0]) || args.length==3))
            return getListOfStringsMatchingLastWord(args,SelectedRoster.keys().toArray(new String[0]));
        return null;
    }
    @Override public void processCommand(ICommandSender sender,String[] args) {
        if(args.length<2) throw new WrongUsageException(getCommandUsage(sender));
        boolean status="status".equals(args[0]),dismiss="dismiss".equals(args[0]),add="add".equals(args[0]);
        String name=args[status||dismiss||add?1:0];
        if(!name.matches("[a-zA-Z0-9_-]{1,16}") || (status||dismiss?args.length!=2:add?args.length!=3 && args.length!=6:
                args.length<3 || args.length>5)) throw new WrongUsageException(getCommandUsage(sender));
        String id=(sender instanceof EntityPlayer?((EntityPlayer)sender).getUniqueID().toString():"server")+"/"+name;
        World w=sender.getEntityWorld();
        List<DbeMobEntity> team=new ArrayList<>();
        for(Object o:w.loadedEntityList) if(o instanceof DbeMobEntity && ((DbeMobEntity)o).isEntityAlive()
                && id.equals(((DbeMobEntity)o).squad.id())) team.add((DbeMobEntity)o);
        if(status||dismiss) {
            sender.addChatMessage(new ChatComponentTranslation(dismiss?"command.dbesquad.dismissed":"command.dbesquad.loaded",name,team.size()));
            for(DbeMobEntity m:team) {
                if(dismiss) { m.setDead(); continue; }
                sender.addChatMessage(new ChatComponentText(m.currentModelKey()+"  ")
                    .appendSibling(DbeText.component(m.squad.role())).appendText("  ")
                    .appendSibling(m.getAttackTarget() instanceof DbeMobEntity && !((DbeMobEntity)m.getAttackTarget()).hasCustomNameTag()
                            ? DbeText.fighter(((DbeMobEntity)m.getAttackTarget()).currentModelKey())
                            : new ChatComponentText(m.getAttackTarget()==null?"-":m.getAttackTarget().getCommandSenderName())));
            }
            return;
        }
        int n=add?1:args.length-1;
        if(!add && !team.isEmpty() || team.size()+n>4) throw new CommandException("command.dbesquad.exists");
        ChunkCoordinates center=SpawnOptions.center(sender, w);
        List<DbeMobEntity> plan=new ArrayList<>();
        for(int i=0;i<n;i++) {
            String key=args[add?2:i+1];
            DbeMobEntity m=SelectedRoster.create(key,w);
            if(m==null || m.getProfile().trainer || !m.getProfile().aggressive)
                throw new CommandException("command.dbesquad.invalid",key);
            if(add && args.length==6) SpawnOptions.apply(m,new String[]{"-",args[3],args[4],args[5]},0);
            m.squad.join(id);
            boolean placed=false;
            for(int j=0;j<24 && !placed;j++) {
                double a=2*Math.PI*(i/(double)n+j/24.);
                int r=6+(j%3)*2;
                double x=center.posX+.5+Math.cos(a)*r,z=center.posZ+.5+Math.sin(a)*r;
                for(int dy:new int[]{0,1,-1,2,-2,3,-3}) {
                    int y=center.posY+dy;
                    if(!w.blockExists((int)Math.floor(x),y,(int)Math.floor(z)) ||
                        !World.doesBlockHaveSolidTopSurface(w,(int)Math.floor(x),y-1,(int)Math.floor(z))) continue;
                    m.setPosition(x,y,z);
                    if(!w.checkNoEntityCollision(m.boundingBox) || !w.getCollidingBoundingBoxes(m,m.boundingBox).isEmpty()
                            || w.isAnyLiquid(m.boundingBox) || w.func_147470_e(m.boundingBox)) continue;
                    placed=true;
                    for(DbeMobEntity member:plan) if(m.boundingBox.intersectsWith(member.boundingBox)) placed=false;
                    if(placed)break;
                }
            }
            if(!placed) throw new CommandException("command.dbesquad.space");
            plan.add(m);
        }
        for(DbeMobEntity m:plan) if(!w.spawnEntityInWorld(m)) {
            for(DbeMobEntity spawned:plan) spawned.setDead();
            throw new CommandException("command.dbesquad.failed");
        }
        sender.addChatMessage(new ChatComponentTranslation("command.dbesquad.created",name,n+team.size()));
    }
}
