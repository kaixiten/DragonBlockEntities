package com.dragonblockentities.compat;

import kamkeel.npcs.entity.EntityAbilityBeam;
import kamkeel.npcs.entity.EntityAbilityDisc;
import kamkeel.npcs.entity.EntityAbilityLaser;
import kamkeel.npcs.entity.EntityAbilityOrb;
import kamkeel.npcs.entity.EntityEnergyProjectile;
import kamkeel.npcs.entity.EntityEnergySlicer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

/** Distinguish detached shots and rays that expand in place at the muzzle. */
final class CnpcProjectiles {
    private CnpcProjectiles() {}

    static boolean attack(Entity entity) { return entity instanceof EntityEnergyProjectile; }

    static Entity owner(Entity entity) {
        return attack(entity) ? ((EntityEnergyProjectile)entity).getOwnerEntity() : null;
    }

    static <T extends CnpcIntegration.Ray> T read(Entity entity, CnpcIntegration.ProjectileFactory<T> factory) {
        if (!attack(entity)) return null;
        EntityEnergyProjectile shot = (EntityEnergyProjectile)entity;
        if (shot.isPreviewMode() || shot.isCharging()) return null;
        Entity owner = shot.getOwnerEntity();
        if (!(owner instanceof EntityLivingBase)) return null;
        int type;
        float size = shot.getSize() * .5f;
        if (shot instanceof EntityAbilityBeam) {
            type = 0;
            size = ((EntityAbilityBeam)shot).getBeamWidth();
        } else if (shot instanceof EntityAbilityLaser) {
            type = 3;
            size = ((EntityAbilityLaser)shot).getLaserWidth();
        } else if (shot instanceof EntityAbilityDisc || shot instanceof EntityEnergySlicer) {
            type = 2;
        } else if (shot instanceof EntityAbilityOrb) {
            type = 1;
        } else return null;
        T rival = factory.create(entity, (EntityLivingBase)owner, type, size,
                shot.getDamage() * shot.getDamageMultiplier(),
                shot.isOuterColorEnabled() ? shot.getOuterColor() : shot.getInnerColor());
        if (type == 3) {
            EntityAbilityLaser ray = (EntityAbilityLaser)shot;
            rival.setRay(Vec3.createVectorHelper(ray.getStartX(), ray.getStartY(), ray.getStartZ()),
                    Vec3.createVectorHelper(ray.getEndX(), ray.getEndY(), ray.getEndZ()),
                    Vec3.createVectorHelper(ray.getDirX(), ray.getDirY(), ray.getDirZ()),
                    ray.getCurrentLength(), ray.getExpansionSpeed(), ray.getMaxLength());
        }
        return rival;
    }
}
