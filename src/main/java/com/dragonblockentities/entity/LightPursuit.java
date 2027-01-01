package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.player.EntityPlayer;

/** A confirmed finisher can earn one rear strike. The return rush cannot loop. */
final class LightPursuit {
    private enum Phase { IDLE, LAUNCH, THROWN, REAR, CHASE_KICK, RETURN }
    private final DbeMobEntity mob;
    private Phase phase = Phase.IDLE;
    private int since;
    private double x, z, dx, dz, previous, minimum, launchY, lastThrowStep, throwSpeed;
    private double lastSide, lastHeight;
    private int stillTicks;
    private boolean grounded, highFinish;

    LightPursuit(DbeMobEntity mob) { this.mob = mob; }
    void clear() { phase = Phase.IDLE; }
    boolean active() { return phase != Phase.IDLE; }
    boolean rear() { return phase == Phase.REAR; }
    boolean groundLaunch() { return grounded && phase == Phase.LAUNCH; }
    boolean returning() { return phase == Phase.RETURN; }
    boolean chasingKick() { return phase == Phase.CHASE_KICK; }
    boolean closing() { return (returning() || chasingKick()
            || (phase == Phase.LAUNCH || phase == Phase.THROWN) && previous >= 1.1) && mob.hasFlightAbility(); }

    boolean afterThrow(EntityPlayer p, double vx, double vz) {
        mob.duel.shortenRecovery(p, 14);
        if (!mob.duel.ownsExchange(p) || mob.mind.holdsBack() || mob.reaction.underBeam()
                || mob.mind.underPressure() && mob.getHealth() < .35F * mob.getMaxHealth()
                || mob.ki.canSetUpPower() && mob.ki.amount() < CombatKi.BAR * 2 && mob.mind.needsKi()
                || !mob.getProfile().canTeleport || !mob.skillExecutor().ready(SkillRegistry.TELEPORT)
                || !mob.ki.canPay(SkillRegistry.TELEPORT)) return false;
        double speed = Math.hypot(vx, vz);
        if (speed < .1) return false;
        phase = Phase.THROWN;
        throwSpeed = speed;
        lastThrowStep = 0;
        since = mob.ticksExisted;
        previous = 0;
        x = p.posX;
        z = p.posZ;
        dx = vx / speed;
        dz = vz / speed;
        return true;
    }

    void afterKick(EntityPlayer p) {
        double vx = p.posX - mob.posX, vz = p.posZ - mob.posZ;
        double scale = 1.48 / Math.max(.1, Math.hypot(vx, vz));
        p.motionX = vx * scale;
        p.motionY = .92;
        p.motionZ = vz * scale;
        p.velocityChanged = true;
        phase = mob.hasFlightAbility() ? Phase.CHASE_KICK : Phase.IDLE;
        since = mob.ticksExisted;
    }

    private boolean followThrow(EntityPlayer p, int age) {
        double along = (p.posX-x)*dx + (p.posZ-z)*dz;
        double step = along - previous;
        double advance = (step + lastThrowStep) * .5;
        lastThrowStep = step;
        previous = along;
        // The player's packets can arrive together. Bound the whole throw
        // by its launch speed and air drag instead of capping one packet.
        double reach = throwSpeed * (1 - Math.pow(.91, age + 1)) / .09 + 1.25;
        boolean flying = AerialCombat.playerFlying(p);
        if (step < -.18 || along > reach || Math.abs((p.posX-x)*dz - (p.posZ-z)*dx) > 1.4
                || age >= 5 && along < 1.1 && p.onGround || !mob.duel.ownsExchange(p) || PlayerRead.blocking(p)) {
            clear();
            return false;
        }
        // One duplicate player packet is not the end of the throw. Wait
        // for the slide to slow so the victim cannot sail past the kick.
        // A late terrain packet can defer most of the slide. The absolute
        // pursuit timeout still applies, but never kick a stationary stale sample.
        // Horizontal air drag is .91. Estimate the remaining speed from the
        // distance already travelled so a missing packet cannot fake a stop.
        double coast = flying ? Math.max(0, throwSpeed - along * .09) : 0;
        if (mob.isActionLocked() || age < 12 || Math.max(coast, advance) > (flying ? .15 : .22)
                || !p.onGround && !flying || flying && along < 2.5)
            return true;
        if (along >= 2.5) {
            // Plan one landing for the four-tick kick. Never move the victim
            // or readjust the strike if they turn or evade after the blink.
            double yaw = Math.toRadians(p.rotationYaw);
            double facing = dz * Math.cos(yaw) - dx * Math.sin(yaw);
            double offset = Math.max(1.04, Math.min(1.75, 1.25 - facing * coast * 4));
            phase = Phase.REAR;
            if (mob.followThrow(p, offset)) return true;
        }
        clear();
        mob.duel.knockedBack();
        return false;
    }

    void hit(EntityPlayer p, boolean earned) {
        boolean last = rear();
        highFinish = earned && !AerialCombat.playerFlying(p);
        mob.kickLaunch.beginCombo(p, earned);
        if (last && !mob.hasFlightAbility()) {
            clear();
            return;
        }
        phase = last ? Phase.RETURN : Phase.LAUNCH;
        since = mob.ticksExisted;
        x = p.posX;
        z = p.posZ;
        grounded = !mob.air.active() && !mob.isFlightActive();
        launchY = mob.posY;
        double distance = Math.hypot(x - mob.posX, z - mob.posZ);
        if (distance < .1) {
            double facing = Math.toRadians(mob.rotationYaw);
            dx = -Math.sin(facing);
            dz = Math.cos(facing);
        } else {
            dx = (x - mob.posX) / distance;
            dz = (z - mob.posZ) / distance;
        }
        previous = 0;
        lastSide = 0;
        lastHeight = p.posY;
        stillTicks = 0;
        minimum = KickLaunch.turbo(p) || earned && AerialCombat.playerFlying(p) ? 10 : 15;
    }

    boolean behind(EntityPlayer p) {
        double yaw = Math.toRadians(p.rotationYaw);
        return rear() && (mob.posX - p.posX) * Math.sin(yaw) - (mob.posZ - p.posZ) * Math.cos(yaw) > .55;
    }

    boolean tick(EntityPlayer p) {
        int age = mob.ticksExisted - since;
        boolean canFly = mob.hasFlightAbility();
        if ((!canFly && (returning() || chasingKick()))
                || age > 40 || !CombatRules.canHit(mob, p) || !mob.canEntityBeSeen(p)
                || mob.reaction.occupied() || mob.scriptedMode() != 0 || mob.isSkillSuppressed()
                || mob.getDistanceSqToEntity(p) > 32 * 32) {
            clear();
            return false;
        }
        if (rear()) {
            if (!mob.strikeCommitted()) clear();
            return active();
        }
        // Keep sampling a ground launch for a safe rear strike, but leave
        // navigation to ordinary pursuit until the strike actually starts.
        if (phase == Phase.THROWN) return followThrow(p, age) && (canFly || rear());
        if (chasingKick()) {
            double gap = mob.getDistanceToEntity(p);
            // A launch position can arrive after the kick animation unlocks. Wait until
            // the first possible punch startup before reading a close gap as a failed launch.
            boolean canStart = age >= 10 && !mob.isActionLocked();
            if (age > 24 || !mob.duel.ownsExchange(p) || PlayerRead.blocking(p)
                    || canStart && gap < 2.1 || mob.isCollidedHorizontally && age > 9) {
                clear();
                return false;
            }
            if (canStart && gap <= SkillRegistry.FLIGHT_PUNCH.maxRange
                    && gap >= SkillRegistry.FLIGHT_PUNCH.minRange && mob.skillExecutor().use(SkillRegistry.FLIGHT_PUNCH))
                clear();
            return true;
        }
        if (returning()) {
            if (mob.isActionLocked()) return true;
            // End the approach at striking distance. The next exchange must
            // wait for the group opening and start from an ordinary first hit.
            if (mob.getDistanceToEntity(p) <= 2.05 || mob.isCollidedHorizontally) clear();
            return active();
        }
        double along = (p.posX - x) * dx + (p.posZ - z) * dz;
        double step = along - previous;
        double side = (p.posX - x) * dz - (p.posZ - z) * dx;
        previous = along;
        if (step < -.15 || step > 6.5 || Math.abs(side) > 1.25
                || Math.abs(p.posY - mob.posY) > (highFinish ? 4.2 : 2.5)) {
            clear();
            return false;
        }
        // A short launch can stop beyond the wall check, leaving the fighter
        // parked at the 3.5-block tracking distance. Hand movement back to
        // ordinary pursuit after three settled samples, without unlocking a hit.
        boolean still = Math.abs(step) < .05 && Math.abs(side - lastSide) < .05
                && Math.abs(p.posY - lastHeight) < .05;
        stillTicks = still ? stillTicks + 1 : 0;
        lastSide = side;
        lastHeight = p.posY;
        if (stillTicks >= 3 && along >= 1.1 && along < minimum - 1 && !mob.isActionLocked()
                && (!grounded || p.onGround || p.capabilities.isFlying)) {
            clear();
            return false;
        }
        // A wall can stop the victim at arm's length. Give the server a
        // few samples, then return the decision to normal melee immediately.
        if (age >= 4 && !mob.isActionLocked() && along < 1.1 && step < .05) {
            mob.duel.shortenRecovery(p, 13 - age);
            clear();
            return false;
        }
        // Approach during the slide. Only a confirmed long launch can
        // lead to a blink, still measured from the original impact point.
        // A long kick itself can satisfy the sustained-flight heuristic.
        // Compare to the plane at takeoff, even if the leg lasted ten ticks.
        boolean elevated = grounded && p.posY > launchY + .38;
        // Allow two extra position samples if a delayed kick is still sliding.
        // Keep the original deadline for a wall or a stationary target.
        int deadline = highFinish && elevated ? 22 : along >= minimum - 1 && step > .05 ? 18 : 16;
        if (!canFly && !mob.getProfile().canTeleport && age >= 4 && along >= 1.1) {
            clear();
            return false;
        }
        if (age < 10 || mob.isActionLocked() || age < deadline && (elevated || step > .32 || along < minimum)) return canFly;
        if (along < minimum || step > .55 || elevated) {
            clear();
            return false;
        }
        if (!PlayerRead.blocking(p) && !mob.mind.underPressure()
                && mob.ki.canPay(SkillRegistry.TELEPORT) && mob.skillExecutor().ready(SkillRegistry.TELEPORT)
                // Leave room for the last fraction of a block of slide.
                && mob.moveBehind(p, true, 1.72)) {
            CombatSounds.blink(mob);
            phase = Phase.REAR;
            mob.skillExecutor().payForPursuit();
            if (mob.attackEntityAsMob(p)) {
                mob.markRearStrikeBlink();
            } else {
                clear();
                mob.duel.recover(p, 12);
            }
        } else if (canFly) {
            phase = Phase.RETURN;
        } else {
            clear();
            return false;
        }
        return true;
    }

    // This is movement only. Sweep short segments and stop on solid terrain.
    void fly(EntityPlayer p) {
        if (!mob.hasFlightAbility()) {
            clear();
            return;
        }
        double vx = p.posX - mob.posX, vz = p.posZ - mob.posZ;
        double flat = Math.hypot(vx, vz);
        boolean tracking = phase == Phase.LAUNCH || phase == Phase.THROWN;
        double stop = tracking ? 3.5 : chasingKick() && mob.ticksExisted - since <= 12 ? 4.5 : 1.65;
        double speed = Math.min(tracking ? 1.16 : 1.66, Math.max(0, flat - stop));
        double scale = speed / Math.max(.01, flat);
        double lift = p.posY - mob.posY + (p.onGround && flat > 4 ? .72 : 0);
        double vy = Math.max(-.8, Math.min(.88, lift));
        vx *= scale;
        vz *= scale;
        for (int j = 1; j <= 4; j++) {
            if (!EscapeRoute.safeStep(mob, vx*j/4, vy*j/4, vz*j/4, false)) {
                clear();
                return;
            }
        }
        mob.motionX = mob.motionY = mob.motionZ = mob.fallDistance = 0;
        mob.moveInFlight(vx, vy, vz);
    }
}
