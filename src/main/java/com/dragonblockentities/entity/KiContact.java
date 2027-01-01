package com.dragonblockentities.entity;

import java.util.List;
import java.util.ArrayList;
import net.minecraft.entity.player.EntityPlayer;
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
        return trace(shot, owner, from, to, radius, null);
    }

    static KiContact predict(Entity shot, EntityLivingBase owner, Vec3 from, Vec3 to, double radius) {
        return sweep(shot,owner,from,to,radius,null,null);
    }

    // A piercing channel visits bodies in travel order. Absorption ends the
    // channel before anything behind the receiver is added to the ledger.
    static KiContact trace(Entity shot, EntityLivingBase owner, Vec3 from, Vec3 to, double radius,
                           List<EntityLivingBase> pierced) {
        // Only a real first contact rolls. Continue the same segment past an
        // evading target so neither an impact nor a beam lock appears on it.
        List<EntityLivingBase> skipped = null;
        while (true) {
            KiContact hit = sweep(shot,owner,from,to,radius,pierced,skipped);
            if (pierced != null || hit == null || !(owner instanceof EntityPlayer) || !(hit.victim instanceof DbeMobEntity)
                    || KiBarrier.remaining((DbeMobEntity)hit.victim) > 0
                    || !((DbeMobEntity)hit.victim).evasion.avoidsShot((EntityPlayer)owner,shot)) return hit;
            if (skipped == null) skipped = new ArrayList<>();
            skipped.add(hit.victim);
        }
    }

    private static KiContact sweep(Entity shot, EntityLivingBase owner, Vec3 from, Vec3 to, double radius,
                                   List<EntityLivingBase> pierced, List<EntityLivingBase> skipped) {
        // World.rayTraceBlocks in 1.7.10 moves its first Vec3 from cell to cell.
        // Keep both the original origin and the selected impact point immutable.
        MovingObjectPosition wall = CombatRules.obstruction(shot.worldObj, from, to);
        Vec3 end = wall == null ? to : wall.hitVec;
        double nearest = wall == null ? Double.POSITIVE_INFINITY : from.squareDistanceTo(end);
        KiContact result = wall == null ? null : new KiContact(end, null);
        double margin = radius + KiBarrier.MAX_RADIUS;
        AxisAlignedBB sweep = AxisAlignedBB.getBoundingBox(
            Math.min(from.xCoord, end.xCoord), Math.min(from.yCoord, end.yCoord), Math.min(from.zCoord, end.zCoord),
            Math.max(from.xCoord, end.xCoord), Math.max(from.yCoord, end.yCoord), Math.max(from.zCoord, end.zCoord))
            .expand(margin, margin, margin);
        for (Object obj : shot.worldObj.getEntitiesWithinAABBExcludingEntity(shot, sweep)) {
            if (!(obj instanceof EntityLivingBase)) continue;
            EntityLivingBase candidate = (EntityLivingBase) obj;
            if (skipped != null && skipped.contains(candidate)) continue;
            if (pierced != null && pierced.contains(candidate)) continue;
            // Native DBE casters have their own team policy. A hosted shot uses the real
            // NPC as owner and must respect its current target, including a cancelled fight.
            if (owner instanceof net.minecraft.entity.EntityLiving && !(owner instanceof DbeMobEntity)
                    && ((net.minecraft.entity.EntityLiving)owner).getAttackTarget() != candidate) continue;
            if ((!candidate.canBeCollidedWith() && !TitanBattle.match(owner, candidate)) || !CombatRules.canHit(owner, candidate)
                    || !DbeKiBlast.permits(shot, candidate)) continue;
            Vec3 point = KiBarrier.intersection(candidate, from, end, radius);
            if (point == null) {
                AxisAlignedBB box = candidate.boundingBox.expand(radius, radius, radius);
                point = from;
                if (!box.isVecInside(from)) {
                    MovingObjectPosition hit = box.calculateIntercept(from, end);
                    if (hit == null) continue;
                    point = hit.hitVec;
                }
            }
            double distance = from.squareDistanceTo(point);
            if (distance >= nearest) continue;
            // A large expansion must not collect a victim through a thin wall.
            Vec3 centre = Vec3.createVectorHelper(candidate.posX, candidate.posY + candidate.height * .5, candidate.posZ);
            if (CombatRules.obstruction(shot.worldObj, point, centre) != null) continue;
            nearest = distance;
            result = new KiContact(point, candidate);
        }
        return result;
    }
}
