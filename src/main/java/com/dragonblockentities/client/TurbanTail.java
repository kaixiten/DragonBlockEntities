package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.internal.gecko.util.MatrixStack;
import java.util.Map;
import java.util.WeakHashMap;
import javax.vecmath.Matrix3f;

/** Drag for the two jointed tails behind the turban knot. Does not mutate the cached rig. */
final class TurbanTail {
    private static final Map<DbeMobEntity, TurbanTail> TAILS = new WeakHashMap<>();
    private int tick = Integer.MIN_VALUE;
    private float previous, current, speed;

    private float drag(DbeMobEntity mob, float partial) {
        int now = mob.ticksExisted;
        if (now != tick) {
            double dx = mob.posX - mob.prevPosX;
            double dz = mob.posZ - mob.prevPosZ;
            double distance = Math.hypot(dx, dz);
            if (now != tick + 1 || distance > 3.0) {
                previous = current = speed = 0;
            } else {
                previous = current;
                float target = (float)Math.min(1.14, distance * 2.25);
                speed = .54F * speed + .19F * (target - current);
                current = Math.max(0, Math.min(1.21F, current + speed));
            }
            tick = now;
        }
        return previous + (current - previous) * partial;
    }

    static void orient(MatrixStack stack, Matrix3f parent, DbeMobEntity mob, float partial, boolean icon) {
        // Express gravity in head space. Looking down should not lift the ribbons.
        float pitch = (float)Math.atan2(-parent.m12, parent.m11);
        float roll = (float)Math.atan2(parent.m10, Math.hypot(parent.m11, parent.m12));
        float drag = icon ? 0 : TAILS.computeIfAbsent(mob, m -> new TurbanTail()).drag(mob, partial);
        stack.rotateX(-Math.max(-1.2F, Math.min(1.2F, pitch)));
        stack.rotateZ(-roll);
        stack.rotateX(-drag);
    }
}
