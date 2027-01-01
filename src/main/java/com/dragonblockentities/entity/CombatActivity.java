package com.dragonblockentities.entity;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.EntityEvent;

/** A distant chunk behind a fighter can leave it stuck in its last attack frame. */
public final class CombatActivity {
    // Forge only asks when the full 32-block halo is unavailable. Use a
    // smaller loaded margin on the actual fight, including the space between
    // both participants. Never keep a chunk resident or retrieve a new one.
    @SubscribeEvent
    public void canUpdate(EntityEvent.CanUpdate event) {
        Entity body = event.entity;
        if (event.canUpdate || body.worldObj == null || body.worldObj.isRemote || body.isDead
                || !body.addedToChunk) return;
        Entity owner = body instanceof DbeKiWave ? ((DbeKiWave)body).ownerLiving() : body;
        if (!(owner instanceof EntityLiving) || owner.isDead || !owner.addedToChunk) return;
        EntityLiving fighter = (EntityLiving)owner;
        EntityLivingBase target = fighter.getAttackTarget();
        World world = body.worldObj;
        if (!(target instanceof EntityPlayerMP) || target.worldObj != world || fighter.worldObj != world
                || !target.isEntityAlive() || !fighter.isEntityAlive()
                || fighter.getDistanceSqToEntity(target) > DbeKiWave.MAX_RANGE * DbeKiWave.MAX_RANGE
                || world.getEntityByID(fighter.getEntityId()) != fighter
                || !world.playerEntities.contains(target) || PlayerMelee.driver(fighter) == null) return;
        if (body != owner && (body.getDistanceSqToEntity(fighter) > 64 || !((DbeKiWave)body).aimedAt(target))) return;
        int x = MathHelper.floor_double(fighter.posX), z = MathHelper.floor_double(fighter.posZ);
        int tx = MathHelper.floor_double(target.posX), tz = MathHelper.floor_double(target.posZ);
        int margin = 8;
        if (world.checkChunksExist(Math.min(x, tx) - margin, 0, Math.min(z, tz) - margin,
                Math.max(x, tx) + margin, 0, Math.max(z, tz) + margin)) event.canUpdate = true;
    }
}
