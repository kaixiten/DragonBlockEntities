package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

/** One fixed aim, three staggered fans. Each fan can hit several distinct
 * opponents, but a large body or barrier never pays for overlapping lanes. */
final class KiRain {
    static final int BLUE = 0x199BFF;
    static final int LANES = 7;
    private final int[] contacts = new int[LANES];
    private int hits;

    private KiRain() {}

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
        // Local right palm at extension. launchOrigin still sweeps from the chest
        // to this point so an obstruction next to the caster is not bypassed.
        double x = mob.posX - mob.height * (.49*Math.sin(angle) + .25*Math.cos(angle));
        double y = mob.posY + mob.height * .75;
        double z = mob.posZ + mob.height * (.49*Math.cos(angle) - .25*Math.sin(angle));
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
        if (fired) CombatSounds.fire(mob, skill);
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
            ticks = Math.max(5, (int)Math.ceil(d/speed));
            double flat = Math.hypot(dx, dz);
            double sx = flat > 1e-6 ? dz/flat : 1, sz = flat > 1e-6 ? -dx/flat : 0;
            double ux = dy*sz/d, uy = (dz*sx-dx*sz)/d, uz = -dy*sx/d;
            // Offset the second and third pulses to either side of the original
            // lane. Leave a readable way out, even after the target changes course.
            double lane = (index - 3) / 3.0;
            double offset = (pulse - 2) * .24;
            double width = Math.min(3.9, d*.19) * lane + offset;
            double arch = 1 - lane*lane;
            double rise = Math.min(3.6, .13*d) * (.60 + arch*.40 + offset*lane);
            double sweep = Math.min(3.2, .125*d) * lane;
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
