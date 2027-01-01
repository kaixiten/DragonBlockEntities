package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

/** One overhead release with three layers. Each layer can hit several distinct
 * opponents, but a large body or barrier never pays for overlapping lanes. */
public final class KiRain {
    // Relative to the standing height. The charge renderer meets this point at release.
    public static final float HEIGHT = 1.205F;
    public static final float REACH = .433F;
    static final int BLUE = 0x199BFF;
    static final int LANES = 7;
    private final int[] contacts = new int[LANES];
    private int hits;

    private KiRain() {}

    /** Client tick history, independent of frame rate and camera culling.
     * A discontinuity such as a teleport must never draw a beam across the map. */
    public static final class Trace {
        private static final int SIZE = 16;
        private final double[] x = new double[SIZE], y = new double[SIZE], z = new double[SIZE];
        private int next, count;

        public int size() { return count; }
        private int offset(int i) { return (next - count + i) & (SIZE-1); }
        public double x(int i) { return x[offset(i)]; }
        public double y(int i) { return y[offset(i)]; }
        public double z(int i) { return z[offset(i)]; }

        public void observe(double px, double py, double pz) {
            if (!Double.isFinite(px + py + pz)) { count = 0; return; }
            if (count != 0) {
                double dx = px - x(count-1), dy = py - y(count-1), dz = pz - z(count-1);
                double step = dx*dx + dy*dy + dz*dz;
                if (step < .000004) return;
                if (step > 64) count = 0;
            }
            x[next] = px;
            y[next] = py;
            z[next] = pz;
            next = (next + 1) & (SIZE-1);
            if (count < SIZE) count++;
        }
    }

    boolean firstContact(EntityLivingBase target) {
        int id = target.getEntityId();
        for (int i = 0; i < hits; i++) if (contacts[i] == id) return false;
        contacts[hits++] = id;
        return true;
    }

    static boolean release(DbeMobEntity mob, EntityLivingBase target, Vec3 aim, float damage, int pulse) {
        if (aim == null || !CombatRules.canHit(mob, target)) return false;
        Skill skill = SkillRegistry.KI_RAIN;
        EntityLivingBase owner = mob.combatHost == null ? mob : mob.combatHost;
        double angle = Math.toRadians(mob.renderYawOffset);
        // The existing chest-to-origin sweep also checks the ceiling above the hands.
        double x = mob.posX - mob.height * REACH * Math.sin(angle);
        double y = mob.posY + mob.height * HEIGHT;
        double z = mob.posZ + mob.height * REACH * Math.cos(angle);
        Vec3 origin = Vec3.createVectorHelper(x, y, z);
        double distance = aim.distanceTo(origin);
        if (!(distance > .1) || !Double.isFinite(distance)) return false;
        KiRain fan = new KiRain();
        boolean fired = false;
        for (int i = 0; i < LANES; i++) {
            DbeKiBlast bolt = new DbeKiBlast(mob.worldObj);
            bolt.setup(owner, target, x, y, z, skill.orbSize, BLUE, 0xFFFFFF, damage, skill.orbSpeed,
                    .14F, false, 0, 0, aim);
            bolt.scatter(new Lane(fan, origin, aim, skill.orbSpeed, i, pulse));
            if (mob.worldObj.spawnEntityInWorld(bolt)) fired = true;
        }
        if (fired && pulse == 1) CombatSounds.fire(mob, skill);
        return fired;
    }

    /** Constant acceleration in a plane normal to aim. Sample the actual arc
     * by successive chords. The normal projectile sweep handles every chord. */
    static final class Lane {
        final KiRain fan;
        final int ticks;
        private final double vx, vy, vz, ax, ay, az;

        Lane(KiRain fan, Vec3 origin, Vec3 aim, float speed, int index, int pulse) {
            this.fan = fan;
            double dx = aim.xCoord-origin.xCoord, dy = aim.yCoord-origin.yCoord, dz = aim.zCoord-origin.zCoord;
            double d = Math.sqrt(dx*dx + dy*dy + dz*dz);
            double flat = Math.hypot(dx, dz);
            double sx = flat > 1e-6 ? dz/flat : 1, sz = flat > 1e-6 ? -dx/flat : 0;
            double ux = dy*sz/d, uy = (dz*sx-dx*sz)/d, uz = -dy*sx/d;
            // The crown goes first, then the middle and the low, wide skirt.
            // Only the locked plane is shared. No turn toward a moving target.
            double lane = (index - 3) / 3.0;
            double row = pulse - 2;
            double phase = (pulse*LANES + index)*2.399963;
            double width = Math.min(4.25, .22*d) * lane + row*.19;
            double rise = Math.min(7.8, d*(.174 - .071*row))
                    * (1 - .28*lane*lane + .071*lane*row + .126*Math.sin(phase));
            double sweep = Math.min(6.25, d*(.206 + .035*row)) * (lane+.09*Math.cos(phase));
            // Bound each flight chord by the vanilla velocity packet limit, even
            // when aiming steeply up or down. Orthogonal basis: aim, side, up.
            double lateral = Math.abs(width) + 4*Math.abs(sweep);
            double peak = Math.sqrt(d*d + lateral*lateral + 16*rise*rise);
            double flight = d / (speed * (1 + .146*Math.sin(phase+.72)));
            ticks = Math.max(5, (int)Math.ceil(Math.max(flight, peak/3.85)));
            double bend = 4.0 / (ticks*ticks);
            ax = (sx*sweep + ux*rise)*bend;
            ay = uy*rise*bend;
            az = (sz*sweep + uz*rise)*bend;
            vx = (dx + sx*width)/ticks;
            vy = dy/ticks;
            vz = (dz + sz*width)/ticks;
        }

        void steer(DbeKiBlast bolt, int step) {
            // p(t) = t*v + t*(n-t)*a. After the aim plane keep the last tangent.
            double delta = ticks + 1 - 2*Math.min(ticks, step);
            bolt.motionX = vx + delta*ax;
            bolt.motionY = vy + delta*ay;
            bolt.motionZ = vz + delta*az;
        }
    }
}
