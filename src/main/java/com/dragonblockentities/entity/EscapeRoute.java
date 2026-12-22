package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;

/** Probe a short dodge before spending a cooldown. Movement still uses normal block collision. */
final class EscapeRoute {
    private EscapeRoute() {}

    static Vec3 choose(DbeMobEntity fighter, EntityLivingBase opponent) {
        double dx = fighter.posX - opponent.posX, dz = fighter.posZ - opponent.posZ;
        double len = Math.hypot(dx, dz);
        if (len < .01) {
            double yaw = Math.toRadians(opponent.rotationYaw);
            dx = -Math.sin(yaw);
            dz = Math.cos(yaw);
        } else {
            dx /= len;
            dz /= len;
        }
        // Break away from a high/low attacker. At equal altitude alternate the
        // available planes instead of always stepping sideways in mid-air.
        boolean flight = fighter.isFlightActive();
        double gap = fighter.posY - opponent.posY;
        boolean vertical = flight && (Math.abs(gap) > .22 || fighter.getRNG().nextBoolean());
        double lift = !flight ? 0 : Math.abs(gap) > .22 ? Math.signum(gap)
                : fighter.getRNG().nextBoolean() ? 1 : -1;
        if (vertical && clear(fighter, 0, lift, 0)) return Vec3.createVectorHelper(0, lift, 0);
        double sign = fighter.getRNG().nextBoolean() ? 1 : -1;
        double sx = -dz * sign, sz = dx * sign;
        if (clear(fighter, sx, 0, sz)) return Vec3.createVectorHelper(sx, 0, sz);
        if (clear(fighter, -sx, 0, -sz)) return Vec3.createVectorHelper(-sx, 0, -sz);
        if (flight && !vertical && clear(fighter, 0, lift, 0)) return Vec3.createVectorHelper(0, lift, 0);
        if (clear(fighter, dx, 0, dz)) return Vec3.createVectorHelper(dx, 0, dz);
        if (flight && Math.abs(gap) < .5 && clear(fighter, 0, -lift, 0))
            return Vec3.createVectorHelper(0, -lift, 0);
        return null;
    }

    private static boolean clear(DbeMobEntity fighter, double x, double y, double z) {
        for (int i = 1; i <= 4; i++) {
            if (!safeStep(fighter, x*i*.4, y*i*.4, z*i*.4, !fighter.isFlightActive())) return false;
        }
        return true;
    }

    // Test the bounding box again during the move. A player, block or fluid can
    // enter an initially clear route before the sixth tick.
    static boolean safeStep(DbeMobEntity fighter, double x, double y, double z, boolean needsFloor) {
        AxisAlignedBB box = fighter.boundingBox.getOffsetBoundingBox(x, y, z);
        if (box.minY < 0 || box.maxY > fighter.worldObj.getHeight()
                || !fighter.worldObj.getCollidingBoundingBoxes(fighter, box).isEmpty()
                || fighter.worldObj.isAnyLiquid(box) || !fighter.worldObj.checkNoEntityCollision(box, fighter)) return false;
        if (!needsFloor) return true;
        // A knockback step can clear onGround for a tick on a completely flat floor.
        // Require support under the centre of the feet, not just the trailing heel.
        double cx = (box.minX + box.maxX) * .5, cz = (box.minZ + box.maxZ) * .5;
        AxisAlignedBB sole = AxisAlignedBB.getBoundingBox(cx-.05, box.minY-.15, cz-.05, cx+.05, box.minY, cz+.05);
        return !fighter.worldObj.getCollidingBoundingBoxes(fighter, sole).isEmpty();
    }
}
