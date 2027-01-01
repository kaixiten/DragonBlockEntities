package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.Vec3;

/** Server positions, in blocks/tick. Never write to the opponent's movement. */
final class MovingTarget {
    // Shared speed envelope for approach and the running part of a strike.
    // The lunge and the attack's normal reach are still checked separately.
    private static final double GROUND_LIMIT = 5.4, AIR_LIMIT = 8.0;
    private final DbeMobEntity mob;
    private int samples = 1;
    private boolean extraAirGap;
    private int seen = -10, id = -1;
    private double x, y, z, lastX, lastY, lastZ, vx, vy, vz;
    private double turn, lastTurn, cosTurn, sinTurn;
    private int stepId = -1, stepTick;
    private double stepX, stepY, stepZ, expectedX, expectedY, expectedZ;
    private boolean inAir;
    private int arrived = -1;
    private final PursuitStride stride = new PursuitStride();
    private double strikeCarry;
    private boolean heldStride;
    private int escapeUntil = -1;
    private double lastRetreat;
    private int retreatUntil = -1;
    private int nextDash;
    private double flightX, flightY, flightZ;
    private int flightTick = -10, lastApproach = -20;

    // Acquire the rear with ordinary flight. A rear hit is only available
    // once the collision-resolved approach has actually brought us into reach.
    boolean interceptRunner(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer) || target != mob.getAttackTarget() || !mob.air.active()
                || mob.isActionLocked() || mob.isSkillSuppressed() || mob.evasion.active()
                || mob.companion.rescue.active() || mob.duel.launch.pursuing() || mob.duel.lights.active()
                || mob.contest != null || !chasingRunner(target) || !mob.air.aligned(target)
                || mob.getDistanceSqToEntity(target) > 1.85 * 1.85) return false;
        EntityPlayer runner = (EntityPlayer)target;
        return behind(runner) && mob.readyToIntercept(runner) && mob.strikeRunner(runner);
    }

    // During sustained flight, carry a bounded velocity vector instead of
    // adding the entire player packet delta to the NPC's current position.
    // Missing and coalesced movement packets still allow one NPC step per tick.
    private boolean fly(EntityLivingBase p, double pace) {
        if (!(p instanceof EntityPlayer) || p.onGround || p.getEntityId() != id || seen != mob.ticksExisted)
            return false;
        boolean carry = flightTick == seen - 1;
        if (!carry) flightX = flightY = flightZ = 0;
        double factor = samples == 0 ? 0 : 1;
        double dx = p.posX - mob.posX - vx * factor;
        double dy = p.posY - mob.posY - vy * factor;
        double dz = p.posZ - mob.posZ - vz * factor;
        double flat = Math.hypot(dx, dz);
        if (turn == 0 && dx*vx + dz*vz < -.16 * flat && flat < 3) return false;
        if (flat < .02) {
            if (Math.abs(dy) < .2 && pace < .21) return false;
            double bearing = Math.toRadians(p.rotationYaw);
            dx = -.02 * Math.sin(bearing);
            dz = .02 * Math.cos(bearing);
            flat = .02;
        }
        double boost = Math.max(0, pace - .8);
        double closing = Math.min(2.55, 1.10 + .25 * boost);
        double advance = Math.max(-.28, Math.min(closing, (flat - 1.4) * .37));
        double wantX = vx + dx * advance / flat, wantZ = vz + dz * advance / flat;
        double wantY = vy + Math.max(-closing, Math.min(closing, dy * .48));
        if (mob.onGround && wantY >= 0) wantY = Math.max(.12, wantY);
        double speed = norm(flightX, flightY, flightZ);
        double desired = norm(wantX, wantY, wantZ);
        double change = speed > desired ? .38 + .21 * Math.max(0, speed - 1.4) : .265 + .24 * boost;
        double scale = Math.min(1, change / Math.max(.001, norm(wantX-flightX, wantY-flightY, wantZ-flightZ)));
        double mx = flightX + (wantX-flightX)*scale;
        double my = flightY + (wantY-flightY)*scale;
        double mz = flightZ + (wantZ-flightZ)*scale;
        // Do not drift through a fighter who suddenly brakes or reverses.
        double rx = p.posX - mob.posX, rz = p.posZ - mob.posZ;
        double distance = Math.hypot(rx, rz);
        double excess = (mx*rx + mz*rz) - distance * Math.max(0, distance - .92);
        if (excess > 0 && distance > .01) {
            mx -= rx * excess / (distance*distance);
            mz -= rz * excess / (distance*distance);
        }
        double cap = Math.min(1, AIR_LIMIT / Math.max(.01, norm(mx,my,mz)));
        double x0 = mob.posX, y0 = mob.posY, z0 = mob.posZ;
        if (!walk(mx*cap, my*cap, mz*cap, true)) {
            flightTick = -10;
            return false;
        }
        flightTick = seen;
        flightX = mob.posX - x0;
        flightY = mob.posY - y0;
        flightZ = mob.posZ - z0;
        stride.record(seen, id, norm(flightX,flightY,flightZ));
        mob.motionX = mob.motionZ = 0;
        mob.getNavigator().clearPathEntity();
        arrived = seen;
        return true;
    }

    // A missed punch still locks the next attack. Once the opponent flies
    // clear, the recovery need not pin the fighter to a point in the sky.
    boolean coastDuringRecovery(EntityLivingBase p) {
        if (flightTick == mob.ticksExisted) return true; // The impact frame already advanced its committed path.
        String action = mob.getCurrentAction();
        boolean recovering = "recover".equals(action);
        if (!recovering && !"lead_jab".equals(action) && !"cross_punch".equals(action)
                && !mob.performingPair()) return false;
        NpcBrain.State state = mob.brain().state();
        return (state == NpcBrain.State.FLY || state == NpcBrain.State.MELEE) && inFlightApproach(p)
                && (mob.getDistanceSqToEntity(p) > 2.4 * 2.4 || (flightTick == seen-1 && speed(p) > .16))
                && !mob.footwork.active() && !mob.footwork.recoiling(p)
                && !mob.mind.holdsBack() && !mob.isSkillSuppressed() && !mob.evasion.active()
                && !mob.duel.launch.pursuing() && !mob.duel.lights.active() && mob.contest == null
                && CombatRules.canHit(mob,p) && mob.canEntityBeSeen(p) && fly(p, speed(p));
    }

    // Allow a few trailing samples for contact and braking. An unrelated
    // action or a target switch terminates the track immediately.
    boolean sendFlightSample(EntityLivingBase p, boolean advanced) {
        if (seen != mob.ticksExisted || id != p.getEntityId() || mob.onGround || p.onGround
                || mob.ki.charging() || mob.reaction.occupied() || !mob.usesFlightTrack()
                || mob.duel.lights.active() || mob.duel.launch.pursuing() || mob.scriptedMode()!=0) return false;
        // Footwork can take over from pursuit while the body is still moving.
        // Expiring the track here leaves its old spacing attached to the camera.
        if (advanced || flightTick == seen || movedThisTick()) lastApproach = seen;
        return seen-lastApproach <= 6;
    }

    // Keep the velocity already earned in this wind-up. Starting recoil
    // footwork here discards the player's flight samples and brakes to .42.
    boolean carriedInFlight(EntityLivingBase target) {
        return flightTick == mob.ticksExisted && inFlightApproach(target)
                && !target.onGround && speed(target) > .16;
    }

    boolean gainingInFlight(EntityLivingBase target) {
        if (flightTick < seen-1 || !inFlightApproach(target)) return false;
        double x = target.posX - mob.posX, y = target.posY - mob.posY, z = target.posZ - mob.posZ;
        return (flightX-vx)*x + (flightY-vy)*y + (flightZ-vz)*z > .20 * norm(x,y,z);
    }

    boolean inFlightApproach(EntityLivingBase target) {
        return target != null && mob.air.active() && target.getEntityId() == id && seen == mob.ticksExisted
            && (flightTick >= seen-2 || speed(target) > .16 || starting(target) || retreatSpeed(target) > .12);
    }

    // A successful evasive read keeps its own paid dash and cooldown.
    boolean beginReadDash(EntityPlayer p) {
        if (mob.ticksExisted < nextDash || mob.ki.amount() < CombatKi.BAR
                || !mob.readyToIntercept(p) || mob.isSkillSuppressed() || mob.companion.rescue.active()
                || mob.getDistanceSqToEntity(p)>16*16 || !mob.canEntityBeSeen(p)
                || !mob.air.active() && Math.abs(p.posY-mob.posY)>.75
                || !mob.skillExecutor().startReadDash()) return false;
        nextDash = mob.ticksExisted + 70;
        mob.ki.spendBar();
        mob.auraBurst(6);
        return true;
    }

    boolean stepReadDash(EntityPlayer p, int age) {
        boolean air=mob.air.active();
        if (age>6 || mob.isSkillSuppressed() || mob.reaction.holdingGround()
                || mob.companion.rescue.active() || mob.contest!=null) return false;
        double yaw=Math.toRadians(p.rotationYaw), fx=-Math.sin(yaw), fz=Math.cos(yaw);
        double x=p.posX-mob.posX, z=p.posZ-mob.posZ, y=p.posY-mob.posY;
        if (!air && Math.abs(y)>.75) return false;
        // A fast retreat can take several steps to overtake. Stay on the
        // open shoulder until past the player's box, even on the second tick.
        double flank=x*fz-z*fx;
        double clearance=Math.max(1.12,(p.width+mob.width)*.5+.42);
        double side=x*fx+z*fz<.55 ? (flank>0 ? -clearance : clearance) : 0;
        double dx=x-1.16*fx+side*fz, dz=z-1.16*fz-side*fx;
        double budget=air ? 4.5 : 3.6;
        double distance=norm(dx,y,dz);
        double step=Math.min(age==1 ? .72 : 1,budget/Math.max(.01,distance));
        if (!walk(dx*step,y*step,dz*step,air)) return false;
        if (side!=0 && step==1 && behind(p)) {
            double inward=Math.copySign(Math.min(clearance,budget-distance),side);
            if (!walk(-inward*fz,0,inward*fx,air)) return false;
        }
        mob.commitStrike(p);
        return true;
    }

    boolean behind(EntityPlayer player) {
        double yaw = Math.toRadians(player.rotationYaw);
        return (mob.posX-player.posX)*Math.sin(yaw) - (mob.posZ-player.posZ)*Math.cos(yaw) > .55;
    }

    // Reserve an approach for a confirmed runner, even if the fighter would
    // normally pause to refill. A late movement packet must not start a charge.
    boolean chasingRunner(EntityLivingBase target) {
        return target != null && target.getEntityId() == id && seen == mob.ticksExisted
            && escapeUntil >= seen && !mob.mind.holdsBack() && !mob.ki.ultimateReady();
    }

    MovingTarget(DbeMobEntity mob) { this.mob = mob; }

    void observe(EntityLivingBase p, boolean visible) {
        if (!(p instanceof EntityPlayer) || !visible) {
            escapeUntil = -1;
            seen = flightTick = -10;
            lastApproach = -20;
            stepId = -1;
            stride.reset();
            return;
        }
        if (seen == mob.ticksExisted && id == p.getEntityId()) return;
        double dx = p.posX-x, dy = p.posY-y, dz = p.posZ-z;
        double speed = norm(dx,dy,dz);
        double previous = norm(lastX,lastY,lastZ);
        boolean continuous = id == p.getEntityId() && mob.ticksExisted == seen+1;
        // A launched opponent can travel in a perfectly straight line for
        // several ticks. Their motion belongs to the launch/footwork controller,
        // never to the independent runner intercept or a new running strike.
        boolean displaced = mob.duel.launch.pursuing() || mob.duel.launch.kicking()
                || mob.duel.lights.active() || mob.footwork.active() || mob.footwork.recoiling(p);
        if (!continuous) lastApproach = -20;
        if (!continuous || displaced) {
            escapeUntil = retreatUntil = -1;
            flightTick = -10;
            stride.reset();
            if (displaced) continuous = false;
        }
        int preceding = continuous ? samples : 1;
        boolean delayed = preceding == 0;
        // One quiet tick is common. Only a previously observed triple in
        // flight pays for a second empty tick. Never advance the target.
        boolean bridge = !delayed || extraAirGap && !p.onGround;
        extraAirGap = false;
        samples = 1;
        if (continuous && bridge && speed < .001 && previous > .55) {
            extraAirGap = preceding == 3 && !p.onGround;
            samples = 0;
            seen = mob.ticksExisted;
            return;
        }
        // A stalled server can receive several already damped, collinear
        // steps at once. Two consecutive large steps instead confirm a boost.
        // The second position after takeoff may already include several
        // steps, before two ordinary positions have established a velocity.
        boolean flying = !p.onGround && mob.air.active();
        double known = norm(vx,vy,vz);
        if (continuous && previous > .55 && (delayed || flying || known > .55)
                && speed <= (p.onGround ? GROUND_LIMIT : AIR_LIMIT)
                && dx*lastX+dy*lastY+dz*lastZ > .98*speed*previous) {
            if (flying && delayed && known < .001 && Math.abs(speed-previous) < previous*.10) {
                // The first two equal spans were separated by a blank tick.
                // Average both over their two ticks, not just the new one.
                lastX *= .5; lastY *= .5; lastZ *= .5;
                previous *= .5;
                samples = 2;
            } else if (Math.abs(speed-2*previous) < Math.min(.45, previous*.20)) samples = 2;
            else if (!p.onGround && Math.abs(speed-3*previous) < previous*.38) samples = 3;
            if (samples > 1) {
                if (!p.onGround && samples == preceding) {
                    lastX *= preceding; lastY *= preceding; lastZ *= preceding;
                    previous *= preceding;
                    samples = 1;
                } else {
                    dx /= samples; dy /= samples; dz /= samples; speed /= samples;
                }
            }
        }
        if (!continuous || speed > (mob.air.active() ? AIR_LIMIT : GROUND_LIMIT)) {
            dx = dy = dz = speed = 0;
            stepId = -1;
        }
        // Two consistent packets distinguish running from a dodge, knockback or warp.
        double curve = 0;
        if (speed > .085 && previous > .085 && dx*lastX+dy*lastY+dz*lastZ > .78*speed*previous
                && Math.abs(previous-speed) < .18 + speed*.55) {
            vx = (dx+lastX)*.5;
            vy = mob.air.active() ? (dy+lastY)*.5 : 0;
            vz = (dz+lastZ)*.5;
            if (Math.hypot(dx,dz)>.12 && Math.hypot(lastX,lastZ)>.12)
                curve = Math.atan2(lastX*dz-lastZ*dx,lastX*dx+lastZ*dz);
        } else vx = vy = vz = 0;
        // Require two matching small turns before extrapolating a strafe arc.
        turn = curve*lastTurn > 0 && Math.abs(curve-lastTurn)<.055 && Math.abs(curve)<.22
                ? (curve+lastTurn)*.5 : 0;
        lastTurn = curve;
        lastX = dx; lastY = dy; lastZ = dz;
        x = p.posX; y = p.posY; z = p.posZ;
        seen = mob.ticksExisted;
        id = p.getEntityId();
        if (pullingAway(p)) escapeUntil = seen + 2;
        // Preserve the decision to wait out a rush when packets are missing,
        // never the movement. A confirmed turn immediately replaces the estimate.
        if (speed(p) > 0) {
            double rx = p.posX - mob.posX, rz = p.posZ - mob.posZ;
            lastRetreat = Math.max(0, (rx * vx + rz * vz) / Math.max(.01, Math.hypot(rx, rz)));
            retreatUntil = seen + 4;
        }
    }

    private static double norm(double x,double y,double z) { return Math.sqrt(x*x+y*y+z*z); }

    double speed(EntityLivingBase p) {
        return p != null && id == p.getEntityId() && seen == mob.ticksExisted ? norm(vx,vy,vz) : 0;
    }

    // A horizontal-only move can clear the vanilla flag on a solid runway.
    // Check only the sole; touching a wall or starting a jump is not support.
    static boolean grounded(EntityLivingBase actor) {
        if (actor.onGround) return true;
        if (actor.motionY > .001 || actor.isRiding() || actor.isInWater() || actor.isOnLadder()) return false;
        net.minecraft.util.AxisAlignedBB box = actor.boundingBox;
        double x = (box.minX + box.maxX) * .5, z = (box.minZ + box.maxZ) * .5;
        net.minecraft.util.AxisAlignedBB sole = net.minecraft.util.AxisAlignedBB.getBoundingBox(
                x-.05, box.minY-.08, z-.05, x+.05, box.minY, z+.05);
        return !actor.worldObj.getCollidingBoundingBoxes(actor, sole).isEmpty();
    }

    boolean pullingAway(EntityLivingBase p) {
        boolean running = !mob.air.active() && grounded(p);
        if (speed(p) <= (running ? .40 : .70) || samples == 0) return false;
        double outward = vx*(p.posX-mob.posX) + vy*(p.posY-mob.posY) + vz*(p.posZ-mob.posZ);
        return outward > (running ? .35 : .55)*mob.getDistanceToEntity(p);
    }

    // Only project a confirmed run. A single dodge should still beat a committed rush.
    double retreatSpeed(EntityLivingBase p) {
        return p.getEntityId() == id && seen == mob.ticksExisted && seen <= retreatUntil ? lastRetreat : 0;
    }

    // Don't spend an eight-tick flying punch on the first sample of a boost.
    boolean starting(EntityLivingBase p) {
        if (p == null || id != p.getEntityId() || seen != mob.ticksExisted) return false;
        // A single turn is not enough to commit to either a straight or a curved run.
        if (speed(p) > 0) return speed(p) > .55 && turn == 0 && Math.abs(lastTurn) > .055;
        double step = norm(lastX,lastY,lastZ);
        return step > .24 && (p.posX-mob.posX)*lastX
            + (p.posY-mob.posY)*lastY + (p.posZ-mob.posZ)*lastZ > 0;
    }

    // Pursue on a parallel track close to contact. At long range cut across
    // the player's path, with a capped advantage over sustained boost speed.
    boolean chase(EntityLivingBase p, boolean air) {
        double pace = speed(p);
        // The brain has already chosen to approach. Never hand an open lane
        // back to the host's slow walk merely because the player stops running.
        boolean press = p instanceof EntityPlayer
                && mob.getDistanceToEntity(p) > DbeMobEntity.MELEE_ENTER_DISTANCE;
        if ((!press && pace < .21) || mob.isActionLocked() || mob.strikeCommitted() || mob.reaction.occupied()
                || mob.reaction.holdingGround() || mob.scriptedMode()!=0 || mob.footwork.active()
                || mob.isCasting() || mob.skillExecutor().isWaveActive() || mob.ki.charging()
                || mob.mind.holdsBack() || !CombatRules.canHit(mob,p) || !mob.canEntityBeSeen(p)) return false;
        if (air) return fly(p, pace);
        // Keep running on the floor during an ordinary jump or low hover.
        double dx = p.posX-mob.posX-vx*samples, dy = p.posY-mob.posY, dz = p.posZ-mob.posZ-vz*samples;
        double flat = Math.hypot(dx,dz);
        boolean level = grounded(p);
        if (level ? Math.abs(dy) > .55 : flat < 2.75 || dy < -.2 || dy > 1.25
                || p.isInWater() || p.isOnLadder() || p.isRiding()) return false;
        if (flat < .1 || !mob.onGround && !EscapeRoute.safeStep(mob,0,0,0,true)) return false;
        if (turn == 0 && dx*vx+dz*vz < -.16*flat && flat < 3) return false;
        double closing = (mob.mind.wantsPressure() ? 1.06 : .96) + Math.min(1.25, Math.max(0,pace-.7)*.5);
        if (chasingRunner(p)) closing = Math.max(closing, 1.05);
        double advance = Math.min(closing, (flat-1.5)*.48);
        double sx = vx*samples + dx*advance/flat, sz = vz*samples + dz*advance/flat;
        double limit = Math.min(GROUND_LIMIT, stride.limit(mob.ticksExisted, p.getEntityId(), false, pace));
        double scale = Math.min(1,limit/Math.max(.01,Math.hypot(sx,sz)));
        double x0 = mob.posX, y0 = mob.posY, z0 = mob.posZ;
        if (!walk(sx*scale,0,sz*scale,false)) return false;
        double actual = norm(mob.posX-x0, mob.posY-y0, mob.posZ-z0);
        if (samples == 0) stride.coast(mob.ticksExisted, p.getEntityId(), actual);
        else stride.record(mob.ticksExisted, p.getEntityId(), actual);
        mob.motionX = mob.motionZ = 0;
        mob.getNavigator().clearPathEntity();
        arrived = mob.ticksExisted;
        return true;
    }

    boolean movedThisTick() { return arrived == mob.ticksExisted; }

    // NPC+ can use its flying move helper even with both feet planted. Follow
    // the driver's level waypoint at running pace, keeping steps and jumps
    // under the host's control whenever the route changes elevation.
    boolean runToWaypoint(Vec3 point) {
        EntityLivingBase p = mob.getAttackTarget();
        if (!(p instanceof EntityPlayer) || mob.brain().state() != NpcBrain.State.CHASE
                || !mob.onGround || mob.air.active() || Math.abs(point.yCoord - mob.posY) > .08
                || mob.getProfile().role.ordinary() || mob.mind.holdsBack() || mob.isActionLocked()
                || mob.strikeCommitted() || mob.reaction.occupied() || mob.reaction.holdingGround()
                || mob.footwork.active() || mob.isCasting() || mob.ki.charging()
                || mob.skillExecutor().isWaveActive() || movedThisTick()) return false;
        double dx = point.xCoord - mob.posX, dz = point.zCoord - mob.posZ;
        double flat = Math.hypot(dx, dz);
        if (flat < .01) return false;
        double step = Math.min(flat, Math.min(.78, stride.limit(mob.ticksExisted, p.getEntityId(), false, 0)));
        double sx = dx * step / flat, sz = dz * step / flat;
        double x0 = mob.posX, z0 = mob.posZ;
        if (!walk(sx, 0, sz, false)) {
            // The navigator can skip the point beside a corner. Take the
            // short side first, checking support and clearance all the way.
            sx = Math.abs(dx) < Math.abs(dz) ? Math.copySign(Math.min(step, Math.abs(dx)), dx) : 0;
            sz = Math.abs(dx) < Math.abs(dz) ? 0 : Math.copySign(Math.min(step, Math.abs(dz)), dz);
            if (Math.abs(sx) + Math.abs(sz) < .01 || !walk(sx, 0, sz, false)) return false;
        }
        mob.motionX = mob.motionZ = 0;
        stride.record(mob.ticksExisted, p.getEntityId(), Math.hypot(mob.posX-x0, mob.posZ-z0));
        arrived = mob.ticksExisted;
        return true;
    }

    private int lungeId = -1;
    private double reach, climb, yaw, turnLeft;

    boolean lunging() { return lungeId >= 0; }

    boolean followingStrike() { return lunging() || stepId >= 0; }

    boolean canLunge(EntityLivingBase p) {
        return !mob.getProfile().role.ordinary() && p instanceof EntityPlayer && p == mob.getAttackTarget()
                && mob.getDistanceToEntity(p) <= JAB_START && speed(p) <= .21
                && !mob.footwork.active() && !mob.duel.launch.pursuing() && !mob.duel.lights.active()
                && !mob.isSkillSuppressed() && mob.scriptedMode() == 0;
    }

    // Normal punches get a single planted step, not a second dash. These
    // bounds cover both the horizontal and vertical parts of an airborne jab.
    static final double JAB_START = 2.75;
    static final double STEP_LIMIT = .38;
    private static final double OPENER_REACH = .90;

    private double approachStep(EntityLivingBase p, double flat, double budget) {
        return Math.min(budget, Math.max(0, flat - (mob.width + p.width) * .5 - .6));
    }

    // Test the route before committing to an out-of-reach jab. Navigation
    // can take a step or detour that the straight attack itself cannot.
    boolean canApproachJab(EntityLivingBase p) {
        if (mob.reaction.underBeam() || retreatSpeed(p) > .07) return false;
        double dx = p.posX - mob.posX, dz = p.posZ - mob.posZ;
        double flat = Math.hypot(dx, dz);
        if (flat < .01) return false;
        double scale = approachStep(p, flat, OPENER_REACH) / flat;
        boolean air = mob.air.active();
        return laneClear(dx * scale, air ? p.posY - mob.posY : 0, dz * scale, air);
    }

    void beginStrike(EntityLivingBase p, boolean home, boolean opener) {
        stepId = -1;
        lungeId = -1;
        if (mob.getProfile().role.ordinary()) return;
        if (home) {
            lungeId = p.getEntityId();
            stepTick = mob.ticksExisted;
            inAir = mob.air.active();
            yaw = Math.atan2(mob.posX-p.posX, p.posZ-mob.posZ);
            turnLeft = Math.toRadians(opener ? 24 : 12);
            // Commit the length of the step here. Moving away after the tell
            // must not give the punch any additional forward or vertical travel.
            double budget = opener ? OPENER_REACH : .60;
            double distance = Math.hypot(mob.posX-p.posX, mob.posZ-p.posZ);
            climb = inAir ? Math.min(budget, Math.abs(p.posY-mob.posY)) : 0;
            reach = Math.min(budget, Math.hypot(approachStep(p, distance, budget), climb));
            expectedX = p.posX; expectedY = p.posY; expectedZ = p.posZ;
            mob.motionX = mob.motionZ = 0;
            mob.getNavigator().clearPathEntity();
            return;
        }
        // Keep the direction read at startup. Carry only a run that the
        // attacker has actually built up before committing to the strike.
        double pace = speed(p);
        if (pace < .09 || mob.footwork.active() || mob.footwork.recoiling(p)
                || mob.duel.launch.pursuing() || mob.duel.lights.active()) return;
        double forward = vx*(p.posX-mob.posX) + vz*(p.posZ-mob.posZ);
        if (turn == 0 && forward < -.12 * mob.getDistanceToEntity(p)) return;
        inAir = mob.air.active();
        if (!inAir && !grounded(p)) return;
        stepId = id;
        stepTick = seen;
        stepX = turn==0 ? vx : lastX;
        stepY = vy;
        stepZ = turn==0 ? vz : lastZ;
        strikeCarry = Math.min(stride.carry(mob.ticksExisted, id, inAir), norm(stepX, stepY, stepZ));
        heldStride = samples == 0;
        cosTurn = Math.cos(turn);
        sinTurn = Math.sin(turn);
        expectedX = p.posX; expectedY = p.posY; expectedZ = p.posZ;
    }

    private boolean lunge(EntityLivingBase p, int remaining) {
        if (stepTick == mob.ticksExisted) return false;
        if (remaining <= 0 || p == null || p != mob.getAttackTarget() || lungeId != p.getEntityId()
                || mob.reaction.occupied() || mob.reaction.holdingGround() || mob.reaction.underBeam()
                || mob.isSkillSuppressed() || mob.scriptedMode() != 0
                || inAir != mob.air.active() || mob.footwork.active() || !CombatRules.canHit(mob,p)
                || !mob.canEntityBeSeen(p) || p.getDistanceSq(expectedX,expectedY,expectedZ) > .85*.85) {
            lungeId = -1;
            return false;
        }
        stepTick = mob.ticksExisted;
        double dx = p.posX-mob.posX, dz = p.posZ-mob.posZ;
        double flat = Math.hypot(dx,dz), touching = (mob.width+p.width)*.5;
        double delta = flat <= touching ? 0 : Math.IEEEremainder(Math.atan2(-dx,dz)-yaw, 2*Math.PI);
        if (Math.abs(delta) > Math.toRadians(70)) {
            lungeId = -1;
            return false;
        }
        double share = 2.0/(remaining+1);
        double adjust = Math.copySign(Math.min(turnLeft, Math.abs(delta))*share, delta);
        double step = approachStep(p, flat, reach)*share;
        double lift = inAir ? Math.copySign(Math.min(climb, Math.abs(p.posY-mob.posY))*share, p.posY-mob.posY) : 0;
        double bound = Math.min(1, Math.min(reach, STEP_LIMIT) / Math.max(.001, Math.hypot(step, lift)));
        step *= bound;
        lift *= bound;
        // The feet obey the same limited turn as the shoulders. Stepping on
        // the live target vector here let a jab chase a sidestep sideways.
        double facing = yaw + adjust;
        if ((step > .001 || Math.abs(lift) > .001)
                && !walk(-Math.sin(facing)*step, lift, Math.cos(facing)*step, inAir)) {
            lungeId = -1;
            return false;
        }
        reach = Math.max(0, reach - Math.hypot(step, lift));
        climb -= Math.abs(lift);
        turnLeft -= Math.abs(adjust);
        yaw += adjust;
        mob.steerStrike(yaw);
        mob.motionX = mob.motionZ = 0;
        return true;
    }

    boolean follow(EntityLivingBase p, int remaining) {
        if (lunging()) return lunge(p, remaining);
        if (stepId < 0 || stepTick == mob.ticksExisted) return false;
        // This angle belongs to the tell. A new turn after startup cannot steer it.
        double oldX = stepX;
        stepX = oldX*cosTurn-stepZ*sinTurn;
        stepZ = oldX*sinTurn+stepZ*cosTurn;
        // Validate against the observed samples. The committed aerial path
        // advances exactly once even if the network delivers zero or two.
        expectedX += stepX*samples; expectedY += stepY*samples; expectedZ += stepZ*samples;
        int strides = inAir ? 1 : samples;
        double dx = stepX*strides, dy = stepY*strides, dz = stepZ*strides;
        // A confirmed double update can use the runner's unspent stride
        // from the preceding empty tick, never the opponent's extra speed.
        double available = !inAir && heldStride && samples == 2 ? strikeCarry * 2 : strikeCarry;
        heldStride = samples == 0;
        double scale = Math.min(1, available / Math.max(.001, norm(dx,dy,dz)));
        stepTick++;
        if (p == null || p != mob.getAttackTarget() || stepId != p.getEntityId() || stepTick != seen
                || seen != mob.ticksExisted || inAir != mob.air.active() || (inAir ? p.onGround : !grounded(p))
                || mob.isSkillSuppressed() || mob.reaction.occupied() || mob.reaction.holdingGround()
                || mob.scriptedMode()!=0 || !CombatRules.canHit(mob,p) || !mob.canEntityBeSeen(p)
                || p.getDistanceSq(expectedX,expectedY,expectedZ) > .55*.55
                || norm(dx,dy,dz) > (inAir ? AIR_LIMIT : GROUND_LIMIT) + 1e-6
                || (strides != 0 && !walk(dx*scale,dy*scale,dz*scale,inAir))) {
            stepId = -1;
            return false;
        }
        if (inAir) {
            flightTick = seen;
            flightX = dx*scale;
            flightY = dy*scale;
            flightZ = dz*scale;
        }
        return true;
    }

    boolean laneClear(double dx, double dy, double dz, boolean air) {
        int n = Math.max(1,(int)Math.ceil(norm(dx,dy,dz)/.32));
        for (int i=1;i<=n;i++)
            if (!EscapeRoute.safeStep(mob, dx*i/n,dy*i/n,dz*i/n,!air)) return false;
        return true;
    }

    private boolean walk(double dx,double dy,double dz,boolean air) {
        if (mob.reaction.underBeam() || !laneClear(dx, dy, dz, air)) return false;
        mob.moveInFlight(dx,air ? dy : -.001,dz);
        if (!air && mob.onGround) mob.motionY = -.08;
        return true;
    }

    // Solve |relativePosition + velocity*t| = projectileSpeed*t at release.
    // Each pellet then travels straight. No retargeting a projectile in flight.
    Vec3 aim(EntityLivingBase p,double ox,double oy,double oz,double speed) {
        double cy = p.posY+p.height*.55;
        double dx = p.posX-ox, dy = cy-oy, dz = p.posZ-oz;
        double pace = speed(p);
        double a = speed*speed-pace*pace;
        if (pace < .01 || a <= 0) return Vec3.createVectorHelper(p.posX,cy,p.posZ);
        double b = dx*vx + dy*vy + dz*vz;
        double t = Math.min(16,(b+Math.sqrt(b*b+a*(dx*dx+dy*dy+dz*dz)))/a);
        return Vec3.createVectorHelper(p.posX+vx*t,cy+vy*t,p.posZ+vz*t);
    }
}
