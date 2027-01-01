package com.dragonblockentities.command;

import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.command.CommandException;
import net.minecraft.entity.SharedMonsterAttributes;

/** Trailing arguments are optional. "-" preserves a roster default. */
final class SpawnOptions {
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
