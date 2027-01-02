package com.dragonblockentities.entity;

import JinRyuu.JRMCore.JRMCoreH;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

/** Server-side flight and descent. The normal combat brain still decides when to attack. */
final class AerialCombat {
    private final DbeMobEntity mob;
    private int tracked = -1, airborne, hidden;
    private boolean flying;
    private double lastX, lastY, lastZ, leadX, leadY, leadZ;
    private int rushTicks;
    private double rushX, rushY, rushZ, rushSpeed;
    private double punchX, punchY, punchZ;
    private boolean kickFollowup;
    private static final double SPACING = 1.55;
    private static final double DIVE_SPEED = 1.60, ACCELERATION = .24, BRAKE = .28;
    private int descentTick = -2, descentTarget = -1;
    private double previousHeight, destinationHeight;

    AerialCombat(DbeMobEntity mob) { this.mob = mob; }

    boolean active() { return flying && mob.hasFlightAbility(); }

    private boolean descendingTo(EntityLivingBase target) {
        return descentTick == mob.ticksExisted - 1 && descentTarget == target.getEntityId();
    }

    // A landing is still flight inside the twelve-block cruising cutoff.
    // Switching to ground navigation there discards all downward speed and
    // leaves a zero-gravity display host suspended above its opponent.
    boolean landing(EntityLivingBase target) {
        if (mob.onGround || mob.posY <= target.posY || mob.isRiding() || mob.isInWater()
                || mob.posY - target.posY <= DbeMobEntity.MELEE_ENTER_DISTANCE && !descendingTo(target)
                || !mob.canUseFlight()) return false;
        // A horizontal packet can clear the player's ground flag. Match
        // landCombatHost's support test without grounding a flying player.
        return target.onGround || mob.combatHost != null && target instanceof EntityPlayer
                && !playerFlying((EntityPlayer)target) && MovingTarget.grounded(target);
    }

    // Positive distances in blocks. Accelerate from the previous collision-
    // resolved displacement, and reserve the steps needed for a smooth stop.
    // Sample the falling destination separately so a launched enemy does not
    // outrun us. Never descend past its current height.
    double descend(EntityLivingBase target, double drop, double ordinary) {
        boolean continuing = descendingTo(target);
        if (drop <= 1.5 && !continuing) return ordinary;
        double speed = continuing ? Math.max(0, previousHeight - mob.posY) : 0;
        double falling = continuing ? Math.max(0, destinationHeight - target.posY) : 0;
        double safe = .5 * (Math.sqrt(BRAKE * BRAKE + 8 * BRAKE * drop) - BRAKE);
        double step = Math.min(DIVE_SPEED, Math.min(Math.max(.48, speed + ACCELERATION), safe + falling));
        descentTick = mob.ticksExisted;
        descentTarget = target.getEntityId();
        previousHeight = mob.posY;
        destinationHeight = target.posY;
        return Math.min(drop, Math.max(ordinary, step));
    }

    static boolean playerFlying(EntityPlayer p) {
        return !p.onGround && p.ridingEntity == null && !p.isInWater() && !p.isOnLadder()
            && (p.capabilities.isFlying || p.getEntityData()
                .getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG).getBoolean("DBCisFlying"));
    }

    // The server simulates gravity even when the DBC client is hovering. Sending
    // its accumulated motionY back on each light hit pulls the player out of the air.
    double flightY(EntityPlayer p, double fallback) {
        return active() && tracked == p.getEntityId() && playerFlying(p) ? leadY : fallback;
    }

    // Sample the player's server positions. Client-only DBC motion fields aren't
    // reliable on dedicated servers. A vanilla jump alone must not start a flight.
    void observe(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer) || !mob.hasFlightAbility()
                || !CombatRules.canHit(mob, target)) {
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
            boolean explicit = playerFlying(p);
            // Consecutive ground hits can keep the feet off the floor for
            // multiple swings. Explicit flight still takes priority.
            if (!explicit && (mob.footwork.recoiling(p) || mob.duel.lights.groundLaunch())) {
                airborne = 0;
                return;
            }
            // DBC swoop has a dedicated server flag. Waiting for the usual jump
            // timeout can leave the fighter outside the ticking chunks at low view distance.
            boolean swoop = JRMCoreH.StusEfcts(7, JRMCoreH.getString(p, "jrmcStatusEff"));
            boolean sustained = swoop || airborne >= 14 || (airborne >= 10 && leadY >= -.12);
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
        return active() && target.getEntityId() == tracked && !target.onGround && aligned(target)
                && mob.posY - target.posY >= .2;
    }

    private void reset() {
        flying = false;
        airborne = hidden = rushTicks = 0;
        rushY = 0;
        tracked = -1;
        leadX = leadY = leadZ = 0;
    }

    private static double smooth(double old, double delta) {
        return Math.abs(delta) > 2 ? 0 : old * .5 + MathHelper.clamp_double(delta, -.65, .65) * .5;
    }

    // A player can descend almost half a block per tick while the two
    // bodies are still nearly aligned. A fresh fixed-height jab would
    // miss on landing. Keep advancing until level, using the tracked
    // vertical speed instead of the remote player's motion fields.
    boolean descendingPastStrike(EntityLivingBase target) {
        return !mob.onGround && tracked == target.getEntityId()
                && (target.onGround ? mob.posY > target.posY + .22 : leadY < -.09);
    }

    boolean aligned(EntityLivingBase target) {
        if (!mob.hasFlightAbility()) return Math.abs(target.boundingBox.minY - mob.boundingBox.minY) <= 1.1;
        if (!flying || target.getEntityId() != tracked) return true;
        // Finish descending before a new windup can lock us just above the ground.
        if (target.onGround) return false;
        double dx = target.posX - mob.posX, dz = target.posZ - mob.posZ;
        return Math.abs(target.posY - mob.posY) <= 1 && dx * dx + dz * dz >= .16;
    }

    // Lunge 1.35 blocks short of contact. The precommitted running step is separate.
    boolean preparePunch(EntityLivingBase target) {
        if (!active() || hidden > 0 || target.getEntityId() != tracked || target.onGround || mob.onGround) return false;
        double x = target.posX - mob.posX, z = target.posZ - mob.posZ;
        double flat = Math.hypot(x, z), yaw = Math.toRadians(mob.rotationYaw);
        double y = target.posY - mob.posY;
        if (flat < 3.6 || Math.abs(y) > 1.85 || z*Math.cos(yaw) - x*Math.sin(yaw) < .78*flat) return false;
        double scale = (flat - 1.35) / flat;
        punchX = x * scale;
        punchY = y;
        punchZ = z * scale;
        kickFollowup = mob.duel.lights.chasingKick();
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
        if (!active() || target.onGround || target.getEntityId() != tracked || mob.reaction.occupied()
                || !mob.isActionLocked() || !"flight_punch".equals(mob.getCurrentAction())) return false;
        double weight = PUNCH_STEPS[elapsed];
        if (kickFollowup) {
            // Track the falling target along the committed line only. A sidestep
            // can still beat this rush, and a wall stops it before contact.
            double length = Math.hypot(punchX, punchZ);
            double nx = punchX / length, nz = punchZ / length;
            double along = (target.posX - mob.posX)*nx + (target.posZ - mob.posZ)*nz;
            if (along < .65 || Math.abs(target.posY - mob.posY) > 1.9) return false;
            double remaining = 0;
            for (int i = elapsed; i < PUNCH_STEPS.length; i++) remaining += PUNCH_STEPS[i];
            double fraction = remaining > 0 ? weight / remaining : 1;
            double step = Math.min(1.62, Math.max(0, along - 1.13) * fraction);
            double lift = Math.max(-.86, Math.min(.86, target.posY - mob.posY));
            if (!openPath(step * nx, lift, step * nz)) return false;
            mob.moveInFlight(step * nx, lift, step * nz);
            if (elapsed == 1) mob.soundRush(true);
            return true;
        }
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
        if (!active() || hidden > 0 || target.getEntityId() != tracked || distance < 3.3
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
        return active() && !mob.chargingSpiritBomb()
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
            // Stop short horizontally, but do not leave the last fraction of
            // a downward dash hanging above a grounded target's feet.
            if (step > .01) {
                double y = target.onGround && rushY < 0 && dy < 0 ? Math.max(-.96, dy - .01) : step * rushY;
                mob.moveInFlight(step * rushX, y, step * rushZ);
                if (target.onGround && mob.onGround) {
                    mob.motionY = -.08;
                    reset();
                    return;
                }
            }
            if (step <= .01 || mob.isCollidedHorizontally || mob.isCollidedVertically) rushTicks = 0;
            else rushTicks--;
            return;
        }
        rushTicks = 0;
        // Do not steer a live strike, a grab, guard, cast or evade. Once the
        // contact check is over, a recovery may descend without tracking X/Z.
        if (mob.strikeCommitted() || mob.skillExecutor().inPlayerCombo()) return;
        if (mob.brain().state() != NpcBrain.State.CHARGE && mob.pursuit.interceptRunner(target)) return;
        boolean locked = mob.isActionLocked();
        String action = mob.getCurrentAction();
        boolean landingDash = target.onGround && "dash_front".equals(action) && rushY < 0;
        if (locked && !target.onGround && mob.pursuit.coastDuringRecovery(target)) return;
        if (locked && !"recover".equals(action) && !"air_recover".equals(action) && !landingDash) return;
        boolean dropping = leadY < -.08 && dy < -.16;
        if (dy < 0 && (target.onGround || dropping) && (locked || dx * dx + dz * dz < 16)) {
            double fall = descend(target, -dy, Math.min(.96, .34 - dy * .30 - Math.min(0, leadY) * .65));
            boolean touch = target.onGround && -dy <= fall;
            mob.moveInFlight(0, touch ? dy - .01 : Math.max(dy, -fall), 0);
            if (mob.onGround) {
                mob.motionY = -.08;
                reset();
            }
            return;
        }
        if (locked) return;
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
            if (Math.abs(dy) > .2) mob.moveInFlight(0, dy < 0
                    ? -descend(target, -dy, Math.min(-dy * .38, .72)) : Math.min(dy * .38, .72), 0);
            else mob.duel.keepDistance(target);
            return;
        }
        if (!target.onGround && mob.duel.keepDistance(target)) return;
        if (!target.onGround && mob.pursuit.chase(target, true)) return;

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
        if (lift < 0 && mob.posY > target.posY) lift = -descend(target, mob.posY - target.posY, -lift);
        // For low hovering players lift just clear of the floor.
        if (mob.onGround && airborne > 0 && lift >= 0) lift = Math.max(.12, lift);
        if (Math.abs(speed) + Math.abs(lift) > .012)
            mob.moveInFlight(dx * speed, lift, dz * speed);
    }
}
