package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.player.EntityPlayer;

/** Only the tenth light action may earn a single rear strike. Flight cannot earn another. */
final class LightPursuit {
    private enum Phase { IDLE, LAUNCH, REAR, RETURN }
    private final DbeMobEntity mob;
    private Phase phase = Phase.IDLE;
    private int since;
    private double x, z, dx, dz, previous, minimum, launchY;
    private boolean grounded;

    LightPursuit(DbeMobEntity mob) { this.mob = mob; }
    void clear() { phase = Phase.IDLE; }
    boolean active() { return phase != Phase.IDLE; }
    boolean rear() { return phase == Phase.REAR; }
    boolean groundLaunch() { return grounded && phase == Phase.LAUNCH; }
    boolean returning() { return phase == Phase.RETURN; }

    void hit(EntityPlayer p) {
        boolean last = rear();
        phase = last ? Phase.RETURN : Phase.LAUNCH;
        since = mob.ticksExisted;
        x = p.posX;
        z = p.posZ;
        grounded = !mob.air.active() && !mob.isFlightActive();
        launchY = mob.posY;
        double distance = Math.max(.1, Math.hypot(x - mob.posX, z - mob.posZ));
        dx = (x - mob.posX) / distance;
        dz = (z - mob.posZ) / distance;
        previous = 0;
        minimum = KickLaunch.turbo(p) ? 10 : 15;
        mob.kickLaunch.begin(p);
    }

    boolean behind(EntityPlayer p) {
        double yaw = Math.toRadians(p.rotationYaw);
        return rear() && (mob.posX - p.posX) * Math.sin(yaw) - (mob.posZ - p.posZ) * Math.cos(yaw) > .55;
    }

    boolean tick(EntityPlayer p) {
        int age = mob.ticksExisted - since;
        if (age > 40 || !CombatRules.canHit(mob, p) || !mob.canEntityBeSeen(p)
                || mob.reaction.occupied() || mob.scriptedMode() != 0 || mob.isSkillSuppressed()
                || mob.isAiFrozenForTest() || mob.getDistanceSqToEntity(p) > 32 * 32) {
            clear();
            return false;
        }
        if (rear()) {
            if (!mob.strikeCommitted()) clear();
            return active();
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
        previous = along;
        if (step < -.15 || step > 6.5 || Math.abs((p.posX - x) * dz - (p.posZ - z) * dx) > 1.25
                || Math.abs(p.posY - mob.posY) > 2.5) {
            clear();
            return false;
        }
        // Wait for the actual displacement and for the kick to finish.
        // A wall or an evasion never causes a teleport through the opponent.
        // A long kick itself can satisfy the sustained-flight heuristic.
        // Compare to the plane at takeoff, even if the leg lasted ten ticks.
        boolean elevated = grounded && p.posY > launchY + .38;
        // Allow two extra position samples if a delayed kick is still sliding.
        // Keep the original deadline for a wall or a stationary target.
        int deadline = along >= minimum - 1 && step > .05 ? 18 : 16;
        if (age < 10 || mob.isActionLocked() || age < deadline && (elevated || step > .32 || along < minimum)) return true;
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
        } else {
            phase = Phase.RETURN;
        }
        return true;
    }

    // This is movement only. Sweep short segments and stop on solid terrain.
    void fly(EntityPlayer p) {
        double vx = p.posX - mob.posX, vz = p.posZ - mob.posZ;
        double flat = Math.hypot(vx, vz);
        double speed = Math.min(1.42, Math.max(0, flat - 1.65));
        double scale = speed / Math.max(.01, flat);
        double lift = p.posY - mob.posY + (p.onGround && flat > 4 ? .72 : 0);
        double vy = Math.max(-.6, Math.min(.6, lift));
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
