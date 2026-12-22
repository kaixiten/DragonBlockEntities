package com.dragonblockentities.entity;

import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerUseItemEvent;

/** The live grab is authoritative. Never store a timer or a flag on the player. */
public final class ThrowControl {
    public static DbeMobEntity holderOf(EntityPlayer player) {
        if (player.worldObj == null || !player.isEntityAlive()) return null;
        // The physical grip stays one arm's length away, even during the visual spin.
        for (Object nearby : player.worldObj.getEntitiesWithinAABB(DbeMobEntity.class,
                player.boundingBox.expand(4, 2, 4))) {
            DbeMobEntity mob = (DbeMobEntity) nearby;
            if (mob.grab.holding(player)) return mob;
        }
        return null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void attack(AttackEntityEvent event) {
        if (holderOf(event.entityPlayer) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent event) {
        if (holderOf(event.entityPlayer) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void interactEntity(EntityInteractEvent event) {
        if (holderOf(event.entityPlayer) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void start(PlayerUseItemEvent.Start event) {
        if (holderOf(event.entityPlayer) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void stop(PlayerUseItemEvent.Stop event) {
        // DBC Senzu and bows execute on release, including a late release from the client.
        if (holderOf(event.entityPlayer) != null) event.setCanceled(true);
    }

    private static boolean held(Entity actor) {
        return actor instanceof EntityPlayer && holderOf((EntityPlayer) actor) != null
                || actor instanceof DbeMobEntity && ((DbeMobEntity) actor).grab.held();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void fireKi(EntityJoinWorldEvent event) {
        // JRMCore fires from its own packet handler. Only veto a new attack on the server.
        if (!event.world.isRemote && event.entity instanceof EntityEnergyAtt && event.entity.ticksExisted == 0
                && held(((EntityEnergyAtt) event.entity).shootingEntity)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void directHit(LivingAttackEvent event) {
        // Some melee paths skip AttackEntityEvent. Only check the attacker so another
        // fighter can still break the grab and previously launched projectiles can land.
        DamageSource source = event.source;
        Entity attacker = source.getEntity();
        if (attacker == null || attacker != source.getSourceOfDamage() || source.isProjectile()
                || source.isExplosion() || source.isMagicDamage()) return;
        if (held(attacker)) event.setCanceled(true);
    }
}
