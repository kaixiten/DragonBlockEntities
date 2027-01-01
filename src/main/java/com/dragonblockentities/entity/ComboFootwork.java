package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/** Recover the space lost to a confirmed light hit, before the next windup. */
final class ComboFootwork {
    private final DbeMobEntity mob;
    private int victim = -1, remaining;
    private double dirX, dirZ, prevX, prevZ, budget, airDrop;
    private boolean airborne;
    private double floorY, bounceHeight, stepFloor;
    private int recoilUntil, lastHeightTick, stalledUntil;
    private double lastHeight;

    ComboFootwork(DbeMobEntity mob) { this.mob = mob; }

    void clear() { remaining = recoilUntil = stalledUntil = lastHeightTick = 0; }

    boolean waitingOnSample(EntityLivingBase p) {
        return stalledUntil > 0 && stalledUntil >= mob.ticksExisted && p.getEntityId() == victim;
    }

    // Repeated ground hits can catch the feet just before landing. Allow
    // the resulting higher arc only for aim prediction. The actual punch
    // still has to connect within its usual arc on the contact tick.
    boolean recoiling(EntityLivingBase p) {
        return (mob.ticksExisted < recoilUntil || waitingOnSample(p)) && p.getEntityId() == victim && !airborne
                && p.hurtResistantTime > 0 && !mob.air.active()
                && p.posY >= floorY && p.posY - floorY <= bounceHeight;
    }

    boolean settling(EntityLivingBase p, int windup) {
        if (!recoiling(p)) return false;
        // A late movement packet can still show the apex at tick nine.
        // Do not stack another launch on top of it. A kick has a longer tell.
        double height = p.posY - floorY;
        // During a save the last airborne position can be repeated for
        // many server ticks. Wait for descent instead of launching it again.
        int now = mob.ticksExisted;
        if (now >= recoilUntil - 5 && height > .3 && lastHeightTick > 0 && height > lastHeight + .01)
            stalledUntil = recoilUntil + 8;
        if (lastHeightTick == 0 || Math.abs(height - lastHeight) > .001) {
            lastHeightTick = now;
            lastHeight = height;
        } else if (height > .3 && now - lastHeightTick >= 3) {
            stalledUntil = recoilUntil + 8;
        }
        if (waitingOnSample(p)) return height > .35 && now + windup < stalledUntil;
        // Even a reported zero height can be the sample from before the hit.
        int contact = height > .32 ? 14 : 12;
        return mob.ticksExisted + windup < recoilUntil - (14 - contact);
    }

    double aimY(EntityLivingBase p) { return recoiling(p) ? floorY : p.posY; }
    boolean active() { return remaining > 0; }

    void start(EntityPlayer p, int ticks) { start(p, ticks, false); }

    void start(EntityLivingBase p, int ticks, boolean secondPunch) {
        // The hit has already passed its committed aim and reach tests.
        // A late packet may leave the feet above .78 on that contact tick.
        boolean followBounce = recoiling(p);
        clear();
        // Only follow an actual hurt reaction. A finisher uses LaunchPursuit instead.
        double dx = p.posX - mob.posX, dz = p.posZ - mob.posZ;
        double distance = Math.hypot(dx, dz);
        if (p.hurtResistantTime <= 0 || distance < .4 || mob.getAttackTarget() != p) return;
        dirX = dx / distance;
        dirZ = dz / distance;
        prevX = p.posX;
        prevZ = p.posZ;
        victim = p.getEntityId();
        airborne = mob.air.active();
        // Only this strike may follow one block down. The fallback is relative
        // to the impact plane, never a fresh block per tick while falling.
        stepFloor = mob.posY - (secondPunch && !airborne && mob.performingPair() && p instanceof EntityPlayer ? 1 : 0);
        airDrop = airborne && secondPunch && p instanceof EntityPlayer ? .72 : 0;
        if (p instanceof EntityPlayer && !airborne && (followBounce || Math.abs(p.posY - mob.posY) < (secondPunch ? .8 : .35))) {
            floorY = mob.posY;
            // A late packet can confirm the hit partway up the next arc.
            // Count only the lift since contact, with the same two-hit cap.
            double liftAtContact = secondPunch ? Math.max(0, p.posY - floorY) : 0;
            bounceHeight = followBounce ? 2.2 : Math.min(2.2, 1.45 + liftAtContact);
            recoilUntil = mob.ticksExisted + 14;
        }
        remaining = ticks;
        // Consecutive blows can catch a player before landing, producing
        // a longer slide. Turbo stops it early. Never spend unused distance.
        budget = secondPunch ? ticks * stepLimit(p) : 1.35;
    }

    private boolean followingLaunch(EntityLivingBase target) {
        return target instanceof DbeMobEntity && ((DbeMobEntity)target).reaction.launched();
    }

    private double stepLimit(EntityLivingBase target) {
        return followingLaunch(target) ? .6 : .42;
    }

    private boolean clearStep(double x, double z, boolean flying) {
        EntityLivingBase target = mob.getAttackTarget();
        double depth = .15;
        if (!flying && target instanceof EntityPlayer && mob.posY > stepFloor
                && target.posY < mob.posY - .18 && target.posY >= stepFloor - .05
                && !AerialCombat.playerFlying((EntityPlayer)target)) {
            depth = Math.min(1.02, mob.posY - stepFloor + .02);
        }
        return EscapeRoute.safeStep(mob, x * .5, 0, z * .5, !flying, depth)
                && EscapeRoute.safeStep(mob, x, 0, z, !flying, depth);
    }

    void tick() {
        if (!active()) return;
        // A linked strike starts during recoil. Continue the original straight
        // follow step, with the same budget and the same sidestep checks.
        if (mob.strikeCommitted() && !mob.performingPair()) {
            remaining = 0;
            return;
        }
        EntityLivingBase p = mob.getAttackTarget();
        if (p == null || p.getEntityId() != victim || p.hurtResistantTime <= 0
                || mob.scriptedMode() != 0 || mob.reaction.occupied()
                || mob.reaction.holdingGround() || mob.air.active() != airborne
                || !CombatRules.canHit(mob, p) || !mob.canEntityBeSeen(p)) {
            clear();
            return;
        }
        // Follow displacement along the original blow only. Don't steer into a
        // sidestep, a teleport, a reversal or a player flying out of the string.
        double dx = p.posX - mob.posX, dz = p.posZ - mob.posZ;
        // Rescue knocks the enemy away from the player, across the helper's
        // line. Turn with that short displacement only until the next tell.
        if (p instanceof DbeMobEntity && !mob.strikeCommitted() && Math.hypot(dx, dz) > .4
                && Math.hypot(p.posX - prevX, p.posZ - prevZ) <= 1.1) {
            double length = Math.hypot(dx, dz);
            dirX = dx / length;
            dirZ = dz / length;
        }
        double advance = (p.posX - prevX) * dirX + (p.posZ - prevZ) * dirZ;
        prevX = p.posX;
        prevZ = p.posZ;
        if (advance < (p instanceof EntityPlayer ? -.08 : -.85) || advance > 1.1 || Math.abs(dx * dirZ - dz * dirX) > .42
                || Math.abs(p.posY - mob.posY) > (followingLaunch(p) ? 2.25 : 1.45) && !recoiling(p)) {
            clear();
            return;
        }
        // DBC can report a short drop one packet after the next windup
        // starts. Lower the attacker along the same lane, never the victim.
        if (airDrop > 0 && mob.performingPair() && mob.strikeCommitted() && !p.onGround
                && mob.posY - p.posY > .42 && p.hurtResistantTime > 10) {
            double down = Math.min(Math.min(.18, airDrop), mob.posY - p.posY - .32);
            if (EscapeRoute.safeStep(mob, 0, -down, 0, false)) {
                mob.lowerAirStrike(p, down);
                airDrop -= down;
            }
        }
        double gap = dx * dirX + dz * dirZ - (mob.width + p.width) * .5 - .6;
        // As in DMZ's lunge, spend a fraction of the gap left to contact.
        double step = Math.min(Math.min(stepLimit(p), budget), gap * 2 / (Math.min(3, remaining) + 1));
        remaining--;
        if (step < .01) return;
        double x = dirX * step, z = dirZ * step;
        // NPC pursuit uses the hover timer, independently of player aerial combat.
        // When already flying, a horizontal step still checks its entire lane.
        boolean flying = airborne || p instanceof DbeMobEntity && mob.isFlightActive();
        if (!clearStep(x, z, flying)) {
            // When knockback runs nearly parallel to a wall, discard only
            // the blocked component. Never pick a new heading from the player.
            if (p instanceof EntityPlayer && Math.abs(dirX) >= .94 && z != 0 && clearStep(x, 0, flying)) z = 0;
            else if (p instanceof EntityPlayer && Math.abs(dirZ) >= .94 && x != 0 && clearStep(0, z, flying)) x = 0;
            else {
                clear();
                return;
            }
        }
        mob.moveInFlight(x, flying ? 0 : -.001, z);
        budget -= Math.hypot(x, z);
    }
}
