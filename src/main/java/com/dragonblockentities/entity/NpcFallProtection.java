package com.dragonblockentities.entity;

import JinRyuu.DragonBC.common.Npcs.EntityDBC;
import JinRyuu.DragonBC.common.Npcs.EntityDBCWildlife;
import com.dragonblockentities.compat.CnpcIntegration;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.DamageSource;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;

/** Flight capability persists while stunned, in recovery or on cooldown. */
public final class NpcFallProtection {
    private boolean canFly(EntityLivingBase entity) {
        // The legacy DBC flag is off even for DBE flyers. Action locks do not remove flight.
        if (entity instanceof DbeMobEntity) return ((DbeMobEntity)entity).hasFlightAbility();
        if (entity instanceof EntityDBC)
            return ((EntityDBC)entity).canFly && !(entity instanceof EntityDBCWildlife);
        return CnpcIntegration.hooks().hasFlight(entity);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void landing(LivingFallEvent event) {
        if (!canFly(event.entityLiving)) return;
        // Canceling LivingFallEvent also skips vanilla's landing sound. Keep the
        // heavy impact on DBE flyers without reintroducing fall damage.
        if (event.entityLiving instanceof DbeMobEntity && !event.entityLiving.worldObj.isRemote)
            ((DbeMobEntity)event.entityLiving).protectedLanding(event.distance);
        event.setCanceled(true);
    }

    // Direct fall damage from other mods can bypass the vanilla landing hook.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void damage(LivingAttackEvent event) {
        if (event.source == DamageSource.fall && canFly(event.entityLiving)) event.setCanceled(true);
    }
}
