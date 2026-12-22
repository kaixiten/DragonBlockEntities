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
    private static boolean fromCompanion(DamageSource source) {
        Entity attacker = source.getEntity();
        if (attacker instanceof DbeMobEntity && ((DbeMobEntity) attacker).companion.bound()) return true;
        Entity direct = source.getSourceOfDamage();
        if (direct instanceof DbeKiWave) direct = ((DbeKiWave) direct).ownerLiving();
        if (direct instanceof DbeKiBlast) direct = ((DbeKiBlast) direct).ownerLiving();
        return direct instanceof DbeMobEntity && ((DbeMobEntity) direct).companion.bound();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttack(LivingAttackEvent event) {
        if (event.entityLiving instanceof EntityPlayer && fromCompanion(event.source)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onHurt(LivingHurtEvent event) {
        if (event.entityLiving instanceof EntityPlayer && fromCompanion(event.source)) event.setCanceled(true);
    }
}
