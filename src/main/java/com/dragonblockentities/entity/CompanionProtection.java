package com.dragonblockentities.entity;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/** Also cover damage emitted by inherited DBC mechanics or another mod on a companion's behalf. */
public final class CompanionProtection {
    private static boolean protectedFrom(EntityPlayer player,DamageSource source) {
        Entity attacker=source.getEntity();
        if(!(attacker instanceof DbeMobEntity)) {
            attacker=source.getSourceOfDamage();
            if(attacker instanceof DbeKiWave) attacker=((DbeKiWave)attacker).ownerLiving();
            if(attacker instanceof DbeKiBlast) attacker=((DbeKiBlast)attacker).ownerLiving();
        }
        if(!(attacker instanceof DbeMobEntity)) return false;
        DbeMobEntity mob=(DbeMobEntity)attacker;
        return mob.companion.bound() && !CombatRules.canHit(mob,player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttack(LivingAttackEvent event) {
        if (event.entityLiving instanceof EntityPlayer && protectedFrom((EntityPlayer)event.entityLiving,event.source)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onHurt(LivingHurtEvent event) {
        if (event.entityLiving instanceof EntityPlayer && protectedFrom((EntityPlayer)event.entityLiving,event.source)) event.setCanceled(true);
    }
}
