package com.dragonblockentities.command;

import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;
import net.minecraft.entity.SharedMonsterAttributes;

/** Trailing arguments are optional. "-" preserves a roster default. */
final class SpawnOptions {
    static ChunkCoordinates center(ICommandSender sender, World world) {
        // In 1.7.10 the server console always reports (0,0,0), even on a flat
        // world. Only the console needs a location. Preserve command blocks,
        // players and other senders that supply their own coordinates.
        if (!(sender instanceof MinecraftServer)) return sender.getPlayerCoordinates();
        ChunkCoordinates spawn = world.getSpawnPoint();
        int top = world.getTopSolidOrLiquidBlock(spawn.posX, spawn.posZ);
        return new ChunkCoordinates(spawn.posX, top > 0 ? top : spawn.posY, spawn.posZ);
    }

    private static double number(String text,double max) {
        if("-".equals(text)) return 0;
        try {
            double v=Double.parseDouble(text);
            if(v>=1 && v<=max) return v;
        } catch(NumberFormatException ignored) {}
        throw new CommandException("command.dbeform.stats");
    }

    static void apply(DbeMobEntity mob,String[] args,int offset) {
        String team=args[offset];
        if(!team.matches("[A-Za-z0-9_-]{1,24}")) throw new CommandException("command.dbeform.stats");
        double hp=number(args[offset+1],10000000), attack=number(args[offset+2],1000000);
        int size;
        try { size=Integer.parseInt(args[offset+3]); }
        catch(NumberFormatException e) { throw new CommandException("command.dbeform.stats"); }
        if(size<50 || size>200 || size%5!=0) throw new CommandException("command.dbeform.stats");
        if(hp>0) {
            mob.getEntityAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(hp);
            mob.setHealth(mob.getMaxHealth());
        }
        if(attack>0) mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).setBaseValue(attack);
        mob.forms.scale(size/100F);
        mob.setCombatTeam("-".equals(team)?"":team);
    }
}
