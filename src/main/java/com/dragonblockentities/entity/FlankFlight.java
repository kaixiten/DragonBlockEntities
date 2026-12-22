package com.dragonblockentities.entity;

import net.minecraft.entity.player.EntityPlayer;

/** Six fixed flight segments around a launched opponent. No teleport or homing. */
final class FlankFlight {
    private static final int STEPS = 6;
    private final DbeMobEntity mob;
    private final double[] x = new double[STEPS], y = new double[STEPS], z = new double[STEPS];
    private double anchorX, anchorY, anchorZ;
    private int step, readyAt;

    FlankFlight(DbeMobEntity mob) { this.mob = mob; }

    boolean begin(EntityPlayer p, double gap) {
        if (gap < 4 || gap > 8.5 || !mob.air.active() || mob.onGround || p.onGround
                || mob.ticksExisted < readyAt || Math.abs(p.posY - mob.posY) > 1.8
                || !mob.mind.wantsPursuit() || mob.duel.read.crossing()
                || mob.duel.read.approaching() || PlayerRead.blocking(p)) return false;
        double yaw = Math.toRadians(p.rotationYaw);
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double dx = mob.posX - p.posX, dz = mob.posZ - p.posZ;
        if (dx*fx + dz*fz < .80 * Math.hypot(dx,dz)) return false;
        anchorX = p.posX;
        anchorY = p.posY;
        anchorZ = p.posZ;
        // Prefer the near shoulder. Only change sides before the first step.
        int side = dz*fx - dx*fz > 0 ? 1 : -1;
        if (!plan(fx, fz, side) && !plan(fx, fz, -side)) return false;
        if (!mob.skillExecutor().startPursuitDash("flank_dash")) return false;
        step = 0;
        readyAt = mob.ticksExisted + 140;
        mob.ki.spendBar();
        mob.auraBurst(5);
        return true;
    }

    private boolean plan(double fx, double fz, int side) {
        double sx = -fz*side, sz = fx*side;
        double throughX = anchorX + 1.82*sx, throughZ = anchorZ + 1.82*sz;
        for (int i=0; i<STEPS; i++) {
            // Accelerate past the shoulder, bank around it and brake behind the target.
            double t = i == 0 ? .16 : i == 1 ? .49 : i == 2 ? .82 : 1;
            double behind = i == 4 ? 1.18 : i == 5 ? 1.26 : 0;
            double across = i == 4 ? 1.23 : i == 5 ? 0 : 1.82;
            x[i] = i < 4 ? mob.posX + t*(throughX - mob.posX) : anchorX - behind*fx + across*sx;
            z[i] = i < 4 ? mob.posZ + t*(throughZ - mob.posZ) : anchorZ - behind*fz + across*sz;
            y[i] = mob.posY + t*(anchorY - mob.posY) + (i == 5 ? 0 : .34*Math.sin((i+1)*Math.PI/STEPS));
            double px = i == 0 ? mob.posX : x[i-1], py = i == 0 ? mob.posY : y[i-1], pz = i == 0 ? mob.posZ : z[i-1];
            if (!clear(px,py,pz,i)) return false;
        }
        return true;
    }

    private boolean clear(double fromX, double fromY, double fromZ, int i) {
        double dx=x[i]-fromX, dy=y[i]-fromY, dz=z[i]-fromZ;
        int n=Math.max(1,(int)Math.ceil(Math.sqrt(dx*dx+dy*dy+dz*dz)/.24));
        for (int j=1; j<=n; j++) {
            double t=(double)j/n;
            if (!EscapeRoute.safeStep(mob, fromX-mob.posX+dx*t, fromY-mob.posY+dy*t, fromZ-mob.posZ+dz*t, false))
                return false;
        }
        return true;
    }

    boolean moving() { return step < STEPS; }

    boolean onLine(EntityPlayer p) {
        return !p.onGround && mob.air.active() && !mob.onGround
            && p.getDistanceSq(anchorX,anchorY,anchorZ) <= 1.0;
    }

    boolean advance(EntityPlayer p) {
        if (!onLine(p) || !mob.isActionLocked() || !"flank_dash".equals(mob.getCurrentAction())
                || !clear(mob.posX,mob.posY,mob.posZ,step)) return false;
        double dx=x[step]-mob.posX, dy=y[step]-mob.posY, dz=z[step]-mob.posZ;
        mob.moveInFlight(dx,dy,dz);
        if (mob.getDistanceSq(x[step],y[step],z[step]) > .001) return false;
        step++;
        if (step == STEPS) mob.commitStrike(p);
        else mob.renderYawOffset = mob.rotationYawHead = mob.rotationYaw = (float)Math.toDegrees(Math.atan2(-dx,dz));
        return true;
    }

    boolean behind(EntityPlayer p) {
        double yaw = Math.toRadians(p.rotationYaw);
        return onLine(p) && !PlayerRead.blocking(p)
            && (mob.posX-p.posX)*Math.sin(yaw) - (mob.posZ-p.posZ)*Math.cos(yaw) > .65;
    }
}
