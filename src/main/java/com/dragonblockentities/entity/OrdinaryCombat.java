package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;

/** Ground movement and single punches. Damage and hit reactions use the normal combat code. */
final class OrdinaryCombat {
    private OrdinaryCombat() {}

    static NpcBrain.State choose(DbeMobEntity mob, EntityLivingBase target, boolean visible) {
        if (mob.strikeCommitted() || mob.skillExecutor().castingMelee()) return NpcBrain.State.MELEE;
        boolean flee = mob.getProfile().role == CombatRole.CIVILIAN;
        if (visible && mob.onGround && inReach(mob, target)
                && (!flee || (mob.ticksExisted + mob.getEntityId()) % 36 < 4)) return NpcBrain.State.MELEE;
        // A civilian stops once clear. Keep the same opponent and normal loss-of-sight timer.
        if (flee && (!visible || mob.getDistanceSqToEntity(target) >= 100)) return NpcBrain.State.ALERT;
        if (!flee && visible && !target.onGround && target.boundingBox.minY > mob.boundingBox.minY + 1) {
            // Wait near an unreachable flyer. Leave a little slack so packet
            // jitter cannot repeatedly restart a path under the same target.
            double radius = mob.brain().state() == NpcBrain.State.ALERT ? 3.5 : 2.5;
            if (Math.hypot(target.posX - mob.posX, target.posZ - mob.posZ) <= radius)
                return NpcBrain.State.ALERT;
        }
        return NpcBrain.State.CHASE;
    }

    static boolean inReach(DbeMobEntity mob, EntityLivingBase target) {
        double reach = mob.getProfile().role == CombatRole.CIVILIAN ? 1.55 : 1.95;
        return mob.getDistanceSqToEntity(target) <= reach * reach && Math.abs(target.posY - mob.posY) <= 1;
    }

    static int interval(DbeMobEntity mob) {
        return mob.getProfile().role == CombatRole.CIVILIAN ? 32 : 16 + mob.getRNG().nextInt(5);
    }

    // Ask the same navigator used by companions to walk away. If the route is
    // blocked, try both diagonals, never dash over a ledge or through a wall.
    static void retreat(DbeMobEntity mob, EntityLivingBase target) {
        double dx = mob.posX - target.posX, dz = mob.posZ - target.posZ;
        double length = Math.hypot(dx, dz);
        if (length < .01) { dx = 1; dz = 0; }
        else { dx /= length; dz /= length; }
        mob.getNavigator().clearPathEntity();
        for (int side = 0; side < 3; side++) {
            double scale = side == 0 ? 1 : .6;
            double turn = side == 0 ? 0 : side == 1 ? .8 : -.8;
            double x = dx * scale - dz * turn, z = dz * scale + dx * turn;
            int n = 0;
            while (n < 5 && EscapeRoute.safeStep(mob, x * (n + 1), 0, z * (n + 1), true)) n++;
            if (n >= 2 && mob.getNavigator().tryMoveToXYZ(mob.posX + x*n, mob.boundingBox.minY, mob.posZ + z*n, 1)) {
                // Plant the first step away from the threat, even if the
                // previous alert or short punch ended facing it directly.
                mob.rotationYawHead = mob.renderYawOffset = mob.rotationYaw = (float)Math.toDegrees(Math.atan2(-x, z));
                return;
            }
        }
    }
}
