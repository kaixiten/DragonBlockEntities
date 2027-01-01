package com.dragonblockentities.entity;

import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import JinRyuu.JRMCore.i.ExtendedPlayer;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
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
    public static boolean justDodged(EntityPlayer player) {
        // DBC and NPC+DBC start at 15 on a successful dodge (0/1) and may
        // replace it with the matching counter (2/3) in the very same hit.
        // Allow for entity update order and the skipped melee startup tick,
        // without granting immunity for the old animation's recovery tail.
        ExtendedPlayer data = ExtendedPlayer.get(player);
        if (data == null) return false;
        int remaining = data.getUIAnim();
        if (remaining < 13 || remaining > 15) return false;
        int id = data.getUIAnimID();
        return id >= 0 && id <= 3;
    }

    public static DbeMobEntity holderOf(EntityPlayer player) {
        if (player.worldObj == null || !player.isEntityAlive()) return null;
        // The physical grip stays one arm's length away, even during the visual spin.
        // For an NPC+ fighter only its host lives in the chunk. The grip and
        // cast clock are still on the DBE driver, including on the client.
        for (Object nearby : player.worldObj.getEntitiesWithinAABB(EntityLiving.class,
                player.boundingBox.expand(4, 2, 4))) {
            EntityLiving body = (EntityLiving)nearby;
            DbeMobEntity mob = PlayerMelee.driver(body);
            if (mob == null || !mob.grab.holding(player)) continue;
            if (body != mob && player.worldObj.isRemote) {
                // NPC+ normally copies these on update, but a replacement
                // display can receive a grip frame before its first copy.
                // The victim may also be rendered before the NPC.
                mob.lastTickPosX = body.lastTickPosX;
                mob.lastTickPosY = body.lastTickPosY;
                mob.lastTickPosZ = body.lastTickPosZ;
                if (mob.posX != body.posX || mob.posY != body.posY || mob.posZ != body.posZ)
                    mob.setPosition(body.posX, body.posY, body.posZ);
            }
            return mob;
        }
        return null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void attack(AttackEntityEvent event) {
        if (TimeSkip.frozen(event.entityPlayer) || holderOf(event.entityPlayer) != null) event.setCanceled(true);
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

    // A local pause for the selected defender, never a world/timer change.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void skip(net.minecraftforge.event.entity.living.LivingEvent.LivingUpdateEvent event) {
        if (!(event.entityLiving instanceof EntityPlayer) && TimeSkip.frozen(event.entityLiving))
            event.setCanceled(true);
    }

    private static boolean held(Entity actor) {
        return TimeSkip.frozen(actor) || actor instanceof EntityPlayer && holderOf((EntityPlayer) actor) != null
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
