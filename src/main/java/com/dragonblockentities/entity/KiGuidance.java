package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

/** Finite, committed corrections in 3D. A turn spends one charge, never one charge per axis. */
final class KiGuidance {
    static final int LIMIT = 3, DURATION = 4;
    static final double ARC = Math.toRadians(35);
    private int remaining, phase;
    private Vec3 initial, goal;

    KiGuidance(int count) { remaining = Math.min(LIMIT, Math.max(0, count)); }

    static boolean valid(EntityLivingBase owner, EntityLivingBase target) {
        if (!CombatRules.canHit(owner, target)) return false;
        // A hosted attack is owned by the real NPC, whose fight may have ended.
        return !(owner instanceof EntityLiving) || owner instanceof DbeMobEntity
                || ((EntityLiving)owner).getAttackTarget() == target;
    }

    static Vec3 aim(Vec3 at, EntityLivingBase victim, double speed, Vec3 heading) {
        double dx = victim.posX - at.xCoord, dz = victim.posZ - at.zCoord;
        double dy = victim.boundingBox.minY + victim.height * .60 - at.yCoord;
        double lead = Math.min(2.5, Math.sqrt(dx*dx + dy*dy + dz*dz) / Math.max(.1, speed));
        // Players send position packets, not reliable server-side flight velocities.
        double vx = victim.posX - victim.prevPosX, vy = victim.posY - victim.prevPosY, vz = victim.posZ - victim.prevPosZ;
        if (vx*vx + vy*vy + vz*vz > 4 || victim.ticksExisted < 2) lead = 0;
        Vec3 delta=Vec3.createVectorHelper(dx+vx*lead, dy+vy*lead, dz+vz*lead);
        if (heading!=null) {
            // A symmetric 4-step eased turn still travels 1.5 steps along the
            // incoming heading. Aim from that pivot so thin beams don't always
            // trail a sidestep. Never turn around after passing the target.
            double advance=Math.min(speed*(DURATION-1)*.5, Math.max(0,delta.dotProduct(heading)*.7));
            delta=delta.addVector(-advance*heading.xCoord,-advance*heading.yCoord,-advance*heading.zCoord);
        }
        return delta.normalize();
    }

    static double angle(Vec3 a, Vec3 b) {
        return Math.acos(Math.max(-1, Math.min(1, a.dotProduct(b))));
    }

    static Vec3 toward(Vec3 a, Vec3 b, double limit) {
        if (b.lengthVector() < .5) return a;
        double dot = Math.max(-1, Math.min(1, a.dotProduct(b)));
        double angle = Math.acos(dot);
        if (angle <= limit || angle < 1.e-8) return b;
        // Resolve even a perfectly opposite direction without a zero-length axis.
        Vec3 normal = Vec3.createVectorHelper(b.xCoord-dot*a.xCoord, b.yCoord-dot*a.yCoord, b.zCoord-dot*a.zCoord);
        if (normal.lengthVector() < 1.e-4)
            normal = Math.abs(a.yCoord) < .8 ? Vec3.createVectorHelper(-a.zCoord,0,a.xCoord)
                    : Vec3.createVectorHelper(a.yCoord,-a.xCoord,0);
        normal = normal.normalize();
        double c = Math.cos(limit), s = Math.sin(limit);
        return Vec3.createVectorHelper(a.xCoord*c+normal.xCoord*s, a.yCoord*c+normal.yCoord*s, a.zCoord*c+normal.zCoord*s).normalize();
    }

    static boolean needsTurn(Vec3 current, Vec3 desired) {
        double dot = current.dotProduct(desired);
        return dot > 0 && dot < .9999; // ignore sub-degree jitter and never reverse a passed shot
    }

    static Vec3 sample(Vec3 from, Vec3 to, int step) {
        double f = Math.min(1, (double)step/DURATION);
        return toward(from, to, Math.min(ARC, angle(from,to)) * f*f*(3-2*f));
    }

    Vec3 steer(Vec3 current, Vec3 desired) {
        if (phase == 0) {
            if (remaining == 0 || !needsTurn(current,desired)) return current;
            remaining--;
            initial = current;
            goal = desired;
        }
        Vec3 result = sample(initial,goal,++phase);
        if (phase >= DURATION) phase = 0;
        return result;
    }

    int turnsLeft() { return remaining; }
}
