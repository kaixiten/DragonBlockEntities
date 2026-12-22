package com.dragonblockentities.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** Sweep a segment in travel order. A broad-phase box alone can hit bystanders or skip the first victim. */
final class KiContact {
    final Vec3 point;
    final EntityLivingBase victim;

    private KiContact(Vec3 point, EntityLivingBase victim) {
        this.point = point;
        this.victim = victim;
    }

    static KiContact trace(Entity shot, EntityLivingBase owner, Vec3 from, Vec3 to, double radius) {
        // World.rayTraceBlocks in 1.7.10 moves its first Vec3 from cell to cell.
        // Keep both the original origin and the selected impact point immutable.
        MovingObjectPosition wall = shot.worldObj.rayTraceBlocks(from.addVector(0, 0, 0), to);
        Vec3 end = wall == null ? to : wall.hitVec;
        double nearest = wall == null ? Double.POSITIVE_INFINITY : from.squareDistanceTo(end);
        KiContact result = wall == null ? null : new KiContact(end, null);
        AxisAlignedBB sweep = AxisAlignedBB.getBoundingBox(
            Math.min(from.xCoord, end.xCoord), Math.min(from.yCoord, end.yCoord), Math.min(from.zCoord, end.zCoord),
            Math.max(from.xCoord, end.xCoord), Math.max(from.yCoord, end.yCoord), Math.max(from.zCoord, end.zCoord))
            .expand(radius, radius, radius);
        for (Object obj : shot.worldObj.getEntitiesWithinAABBExcludingEntity(shot, sweep)) {
            if (!(obj instanceof EntityLivingBase)) continue;
            EntityLivingBase candidate = (EntityLivingBase) obj;
            if (!candidate.canBeCollidedWith() || !CombatRules.canHit(owner, candidate)) continue;
            AxisAlignedBB box = candidate.boundingBox.expand(radius, radius, radius);
            Vec3 point = from;
            if (!box.isVecInside(from)) {
                MovingObjectPosition hit = box.calculateIntercept(from, end);
                if (hit == null) continue;
                point = hit.hitVec;
            }
            double distance = from.squareDistanceTo(point);
            if (distance >= nearest) continue;
            // A large expansion must not collect a victim through a thin wall.
            Vec3 centre = Vec3.createVectorHelper(candidate.posX, candidate.posY + candidate.height * .5, candidate.posZ);
            if (shot.worldObj.rayTraceBlocks(point.addVector(0, 0, 0), centre) != null) continue;
            nearest = distance;
            result = new KiContact(point, candidate);
        }
        return result;
    }
}
