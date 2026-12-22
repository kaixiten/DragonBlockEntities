package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

/** Server-side flight against a player. The normal combat brain still decides when to attack. */
final class AerialCombat {
    private final DbeMobEntity mob;
    private int tracked = -1, airborne, hidden;
    private boolean flying;
    private double lastX, lastY, lastZ, leadX, leadY, leadZ;
    private int rushTicks;
    private double rushX, rushY, rushZ, rushSpeed;
    private double punchX, punchY, punchZ;
    private static final double SPACING = 1.55;

    AerialCombat(DbeMobEntity mob) { this.mob = mob; }

    boolean active() { return flying; }

    // Sample the player's server positions. Client-only DBC motion fields aren't
    // reliable on dedicated servers. A vanilla jump alone must not start a flight.
    void observe(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer) || mob.isAiFrozenForTest() || !CombatRules.canHit(mob, target)) {
            reset();
            return;
        }
        EntityPlayer p = (EntityPlayer)target;
        if (tracked != p.getEntityId()) {
            reset();
            tracked = p.getEntityId();
        } else {
            leadX = smooth(leadX, p.posX - lastX);
            leadY = smooth(leadY, p.posY - lastY);
            leadZ = smooth(leadZ, p.posZ - lastZ);
        }
        lastX = p.posX;
        lastY = p.posY;
        lastZ = p.posZ;
        boolean aloft = !p.onGround && !p.isInWater() && !p.isOnLadder() && p.ridingEntity == null;
        airborne = aloft ? airborne + 1 : 0;
        if (aloft && !flying) {
            boolean explicit = p.capabilities.isFlying || p.getEntityData()
                    .getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG).getBoolean("DBCisFlying");
            // Consecutive ground hits can keep the feet off the floor for
            // multiple swings. Explicit flight still takes priority.
            if (!explicit && (mob.footwork.recoiling(p) || mob.duel.lights.groundLaunch())) {
                airborne = 0;
                return;
            }
            boolean sustained = airborne >= 14 || (airborne >= 10 && leadY >= -.12);
            // The server can report onGround=false even with solid support. Do
            // not convert a grounded knockback into a hover on that basis alone.
            if (explicit || ((sustained || p.posY - mob.posY > 1.6)
                    && mob.worldObj.getCollidingBoundingBoxes(p,
                        p.boundingBox.getOffsetBoundingBox(0, -.08, 0)).isEmpty())) {
                flying = mob.canEntityBeSeen(p);
            }
        }
        if (!flying) return;
        hidden = mob.canEntityBeSeen(p) ? 0 : hidden + 1;
        // Brief cover cancels the approach. Longer occlusion hands control back to navigation.
        if (hidden > 8 || !aloft && (mob.onGround || mob.posY <= p.posY)) reset();
    }

    boolean canHammer(EntityLivingBase target) {
        return flying && target.getEntityId() == tracked && !target.onGround && aligned(target)
                && mob.posY - target.posY >= .2;
    }

    private void reset() {
        flying = false;
        airborne = hidden = rushTicks = 0;
        tracked = -1;
        leadX = leadY = leadZ = 0;
    }

    private static double smooth(double old, double delta) {
        return Math.abs(delta) > 2 ? 0 : old * .5 + MathHelper.clamp_double(delta, -.65, .65) * .5;
    }

    boolean aligned(EntityLivingBase target) {
        if (!flying || target.getEntityId() != tracked) return true;
        // Finish descending before a new windup can lock us just above the ground.
        if (target.onGround) return false;
        double dx = target.posX - mob.posX, dz = target.posZ - mob.posZ;
        return Math.abs(target.posY - mob.posY) <= 1 && dx * dx + dz * dz >= .16;
    }

    // Commit to a point 1.35 blocks in front of the opponent, never to their future position.
    boolean preparePunch(EntityLivingBase target) {
        if (!flying || hidden > 0 || target.getEntityId() != tracked || target.onGround || mob.onGround) return false;
        double x = target.posX - mob.posX, z = target.posZ - mob.posZ;
        double flat = Math.hypot(x, z), yaw = Math.toRadians(mob.rotationYaw);
        double y = target.posY - mob.posY;
        if (flat < 3.6 || Math.abs(y) > 1.85 || z*Math.cos(yaw) - x*Math.sin(yaw) < .78*flat) return false;
        double scale = (flat - 1.35) / flat;
        punchX = x * scale;
        punchY = y;
        punchZ = z * scale;
        return openPath(punchX, punchY, punchZ);
    }

    private boolean openPath(double x, double y, double z) {
        int steps = Math.max(1, (int)Math.ceil(Math.sqrt(x*x + y*y + z*z) / .32));
        for (int n = 1; n <= steps; n++)
            if (!EscapeRoute.safeStep(mob, x*n/steps, y*n/steps, z*n/steps, false)) return false;
        return true;
    }

    // One windup tick, six accelerating/braking steps, then one contact check.
    private static final double[] PUNCH_STEPS = {0, .08, .17, .25, .25, .17, .08, 0};

    boolean punchStep(EntityLivingBase target, int elapsed) {
        if (!flying || target.onGround || target.getEntityId() != tracked || mob.reaction.occupied()
                || !mob.isActionLocked() || !"flight_punch".equals(mob.getCurrentAction())) return false;
        double weight = PUNCH_STEPS[elapsed];
        if (weight == 0) return true;
        double x = punchX * weight, y = punchY * weight, z = punchZ * weight;
        double flat = Math.hypot(x, z);
        double forward = (target.posX - mob.posX) * x + (target.posZ - mob.posZ) * z;
        if (forward < flat * (flat + .75) || !openPath(x, y, z)) return false;
        mob.moveInFlight(x, y, z);
        if (elapsed == 1) mob.soundRush(false);
        return true;
    }

    // A burst is committed to the original 3D line. It cannot turn with a dodge.
    boolean rush(EntityLivingBase target, double distance) { return rush(target, distance, false); }

    boolean rush(EntityLivingBase target, double distance, boolean intercept) {
        if (!flying || hidden > 0 || target.getEntityId() != tracked || distance < 3.3
                || mob.mind.holdsBack() || !mob.startAction("dash_front", 8)) return false;
        double x = target.posX - mob.posX, y = target.posY - mob.posY, z = target.posZ - mob.posZ;
        if (intercept) {
            x += mob.duel.read.leadX();
            y += mob.duel.read.leadY();
            z += mob.duel.read.leadZ();
            distance = Math.sqrt(x*x + y*y + z*z);
        }
        rushSpeed = intercept && mob.duel.read.recovery() == PlayerRead.Recovery.HEALTH ? 1.32 : 1.12;
        rushX = x / distance;
        rushY = y / distance;
        rushZ = z / distance;
        rushTicks = 5;
        return true;
    }

    // Cancel gravity without cancelling the upward impulse from a real launch.
    boolean holdHeight() {
        return flying && !mob.chargingSpiritBomb()
                && !(mob.reaction.launched() && mob.motionY > 0);
    }

    void tick(EntityLivingBase target) {
        if (target == null || tracked != target.getEntityId()) {
            reset();
            return;
        }
        mob.fallDistance = 0;
        mob.motionX = mob.motionZ = 0;
        if (holdHeight()) mob.motionY = 0;
        if (hidden > 0 || mob.reaction.holdingGround() || mob.reaction.occupied() || mob.scriptedMode() != 0
                || mob.isCasting() || mob.skillExecutor().isWaveActive() || mob.ki.charging()) {
            rushTicks = 0;
            return;
        }
        double dx = target.posX - mob.posX, dy = target.posY - mob.posY, dz = target.posZ - mob.posZ;
        if (rushTicks > 0 && mob.isActionLocked() && "dash_front".equals(mob.getCurrentAction())) {
            double forward = dx * rushX + dy * rushY + dz * rushZ;
            double step = Math.min(rushSpeed, forward - SPACING);
            if (step > .01) mob.moveInFlight(step * rushX, step * rushY, step * rushZ);
            if (step <= .01 || mob.isCollidedHorizontally || mob.isCollidedVertically) rushTicks = 0;
            else rushTicks--;
            return;
        }
        rushTicks = 0;
        // A committed tell, recovery or block stays put. Allow players to dodge vertically.
        if (mob.isActionLocked() || mob.strikeCommitted() || mob.skillExecutor().inPlayerCombo()) return;
        NpcBrain.State state = mob.brain().state();
        if (state != NpcBrain.State.FLY && state != NpcBrain.State.MELEE && state != NpcBrain.State.CHASE) return;
        // Do the last step with collision resolution. Easing toward zero would leave the
        // fighter suspended, and handing off early can lock a punch above the floor.
        if (target.onGround && dy < 0 && dy >= -.72) {
            mob.moveInFlight(0, dy - .01, 0);
            // Flight cancels gravity after vanilla physics. Restore its downward step
            // so next tick's floor contact survives the handoff to ground movement.
            if (mob.onGround) mob.motionY = -.08;
            reset();
            return;
        }
        // A fighter giving the player space may still match their altitude.
        if (mob.mind.holdsBack()) {
            if (Math.abs(dy) > .2) mob.moveInFlight(0, MathHelper.clamp_double(dy * .38, -.72, .72), 0);
            else mob.duel.keepDistance(target);
            return;
        }
        if (!target.onGround && mob.duel.keepDistance(target)) return;

        // Lead only during free approach. Slow into punching range, then match height.
        double flat = Math.hypot(dx, dz);
        double lead = MathHelper.clamp_double((flat - 2) * .25, 0, 2);
        PlayerRead read = mob.duel.read;
        // Cut across sustained strafing or climbs while free to steer. Fade the
        // lead near contact, and never adjust a dash or attack already in progress.
        if (read.crossing() && flat > 2) {
            double weight = Math.min(1, (flat - 2) / 2);
            dx += read.leadX() * weight;
            dy += read.leadY() * weight;
            dz += read.leadZ() * weight;
            lead = 0;
        } else {
            dx += leadX * lead;
            dz += leadZ * lead;
        }
        flat = Math.hypot(dx, dz);
        if (flat < .02) {
            // A target straight overhead still needs horizontal room for a punch.
            double yaw = Math.toRadians(target.rotationYaw);
            dx = Math.sin(yaw);
            dz = -Math.cos(yaw);
        } else {
            dx /= flat;
            dz /= flat;
        }
        double speed = MathHelper.clamp_double((flat - SPACING - read.brakingDistance()) * .27, -.23, .86);
        if (read.headOn()) speed = Math.min(.18, speed);
        double lift = MathHelper.clamp_double((dy + leadY * lead) * .38, -.72, .72);
        // For low hovering players lift just clear of the floor.
        if (mob.onGround && airborne > 0 && lift >= 0) lift = Math.max(.12, lift);
        if (Math.abs(speed) + Math.abs(lift) > .012)
            mob.moveInFlight(dx * speed, lift, dz * speed);
    }
}
