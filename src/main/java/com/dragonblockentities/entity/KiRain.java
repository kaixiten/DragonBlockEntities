package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.Vec3;

/** One contact ledger for seven consecutive rays. Multiple opponents may
 * be hit, but a large body or barrier never pays for overlapping lanes. */
public final class KiRain {
    // Palm convergence in the two-handed forward press, in body heights.
    public static final float HEIGHT = .665F;
    public static final float REACH = .552F;
    static final int BLUE = 0x199BFF;
    static final int LANES = 7;
    private final int[] contacts = new int[LANES];
    private int hits;

    private KiRain() {}

    public static float poseTick(DbeMobEntity mob, float partial) {
        int age = mob.kiReleaseAge();
        if (age >= 0) return SkillRegistry.RAIN_WINDUP + age + partial;
        return SkillRegistry.RAIN_WINDUP * mob.castProgress(partial);
    }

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

    /** Keep the palm source lit for the whole cast. Seven lanes arrive
     * over four consecutive ticks instead of all appearing on one frame. */
    static final class Channel {
        private static final int GROUP_TICKS = 4;
        private static final int[] ORDER = {3, 0, 6, 2, 1, 5, 4};
        private final Vec3 aim;
        private KiRain group;
        private int age;
        private boolean sounded;

        Channel(Vec3 start) {
            aim = Vec3.createVectorHelper(start.xCoord, start.yCoord, start.zCoord);
        }

        // A sidestep beats the opening. Later rays can sweep toward the same
        // opponent, but already airborne rays always keep their original path.
        private void track(EntityLivingBase target) {
            if (age < 12) return;
            double dx = target.posX - aim.xCoord;
            double dy = target.posY + target.height * .6 - aim.yCoord;
            double dz = target.posZ - aim.zCoord;
            double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
            double step = Math.min(1, .30 / Math.max(.001, distance));
            aim.xCoord += step*dx;
            aim.yCoord += step*dy;
            aim.zCoord += step*dz;
        }

        private void turn(DbeMobEntity mob) {
            double x = aim.xCoord - mob.posX, z = aim.zCoord - mob.posZ;
            if (x*x + z*z < .01) return;
            float yaw = (float)Math.toDegrees(Math.atan2(-x, z));
            float diff = net.minecraft.util.MathHelper.wrapAngleTo180_float(yaw - mob.renderYawOffset);
            mob.renderYawOffset += Math.max(-2, Math.min(2, diff));
            mob.rotationYaw = mob.rotationYawHead = mob.renderYawOffset;
        }

        boolean emit(DbeMobEntity mob, EntityLivingBase target, float damage) {
            if (!CombatRules.canHit(mob, target)) return false;
            Skill skill = SkillRegistry.KI_RAIN;
            track(target);
            turn(mob);
            EntityLivingBase owner = mob.combatHost == null ? mob : mob.combatHost;
            double angle = Math.toRadians(mob.renderYawOffset);
            double forwardX = -Math.sin(angle), forwardZ = Math.cos(angle);
            double reach = mob.height * REACH;
            double x = mob.posX + reach * forwardX;
            double y = mob.posY + mob.height * HEIGHT;
            double z = mob.posZ + reach * forwardZ;
            Vec3 origin = Vec3.createVectorHelper(x, y, z);
            // A dash behind the caster can move the aim point through his palms.
            // Keep tracking it, but only fire down the direction he has turned to.
            double range = Math.max(reach + 1, Math.hypot(aim.xCoord - mob.posX, aim.zCoord - mob.posZ));
            Vec3 endpoint = Vec3.createVectorHelper(mob.posX + forwardX*range, aim.yCoord, mob.posZ + forwardZ*range);
            if (!Double.isFinite(endpoint.distanceTo(origin))) return false;
            int slot = age % GROUP_TICKS;
            int pulse = age / GROUP_TICKS + 1;
            if (slot == 0) group = new KiRain();
            age++;
            boolean fired = false;
            // Preserve the old three volleys' total budget. A wide guard
            // cannot spend it faster by intercepting every lane in a fan.
            float perGroup = damage * (3F * GROUP_TICKS / SkillRegistry.RAIN_FIRE);
            for (int i = 2*slot; i < Math.min(2*slot + 2, LANES); i++) {
                DbeKiBlast bolt = new DbeKiBlast(mob.worldObj);
                bolt.setup(owner, target, x, y, z, skill.orbSize, BLUE, 0xFFFFFF, perGroup, skill.orbSpeed,
                        .14F, false, 0, 0, endpoint);
                bolt.scatter(new Lane(group, origin, endpoint, skill.orbSpeed, ORDER[i], pulse, target.getEntityId()));
                if (mob.worldObj.spawnEntityInWorld(bolt)) fired = true;
            }
            if (fired && !sounded) {
                sounded = true;
                CombatSounds.fire(mob, skill);
            }
            return fired;
        }
    }

    /** Seven independent straight shots. The center is aimed at the opponent.
     * Six outer shots land around it in the plane perpendicular to the shot.
     * Spread is fixed before launch. There is no lift or mid-flight steering. */
    static final class Lane {
        final KiRain fan;
        final int ticks, target;
        private final double vx, vy, vz;

        Lane(KiRain fan, Vec3 origin, Vec3 aim, float speed, int index, int pulse, int target) {
            this.fan = fan;
            this.target = target;
            double dx = aim.xCoord-origin.xCoord, dy = aim.yCoord-origin.yCoord, dz = aim.zCoord-origin.zCoord;
            double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
            double phase = (pulse*LANES + index)*2.399963;
            if (index != LANES/2) {
                double flat = Math.hypot(dx, dz);
                double sx = flat > 1.e-6 ? dz/flat : 1, sz = flat > 1.e-6 ? -dx/flat : 0;
                double ux = dy*sz/distance, uy = flat/distance, uz = -dy*sx/distance;
                int outer = index < LANES/2 ? index : index-1;
                double angle = outer*(Math.PI/3) + pulse*2.399963;
                double spread = Math.min(1.31, distance*.069)*(.855 + .145*Math.cos(phase));
                double side = spread*Math.cos(angle), up = spread*.78*Math.sin(angle);
                dx += sx*side + ux*up;
                dy += uy*up;
                dz += sz*side + uz*up;
            }
            double length = Math.sqrt(dx*dx + dy*dy + dz*dz);
            double travel = Math.max(2, length / (speed*(1 + .117*Math.sin(phase))));
            ticks = (int)Math.ceil(travel);
            vx = dx/travel;
            vy = dy/travel;
            vz = dz/travel;
        }

        // A late tracker reconstructs the same line without accumulating
        // the rounding of vanilla relative moves. Only the server deals damage.
        static final int WIRE_BYTES = 4 + 3*4;

        void write(ByteBuf out) {
            out.writeInt(target);
            out.writeFloat((float)vx).writeFloat((float)vy).writeFloat((float)vz);
        }

        Lane(ByteBuf in) {
            fan = null;
            ticks = 0; // Lifetime is server-only.
            target = in.readInt();
            vx = in.readFloat(); vy = in.readFloat(); vz = in.readFloat();
        }

        void sample(DbeKiBlast bolt, int age, double x, double y, double z) {
            bolt.prevPosX = bolt.lastTickPosX = x + age*vx;
            bolt.prevPosY = bolt.lastTickPosY = y + age*vy;
            bolt.prevPosZ = bolt.lastTickPosZ = z + age*vz;
            velocity(bolt);
        }

        void velocity(DbeKiBlast bolt) {
            bolt.motionX = vx;
            bolt.motionY = vy;
            bolt.motionZ = vz;
        }
    }
}
