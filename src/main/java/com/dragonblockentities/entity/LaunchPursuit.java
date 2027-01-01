package com.dragonblockentities.entity;

import net.minecraft.entity.player.EntityPlayer;

/** Decide whether this NPC should follow a finisher. Only the NPC's actions change. */
final class LaunchPursuit {
    private final DbeMobEntity mob;
    private double startX, startY, startZ, dx, dz;
    private double stepX, stepY, stepZ;
    private int climb;
    private boolean uppercut, rising;
    private int age;
    private boolean waiting, dashing, kicking, flanking;
    private final FlankFlight flank;

    LaunchPursuit(DbeMobEntity mob) { this.mob = mob; flank = new FlankFlight(mob); }

    void begin(EntityPlayer p) { begin(p, false); }

    void begin(EntityPlayer p, boolean uppercut) {
        clear();
        if (p != mob.getAttackTarget() || !mob.mind.wantsPursuit() || !CombatRules.canHit(mob, p)) return;
        this.uppercut = uppercut;
        startX = p.posX;
        startY = p.posY;
        startZ = p.posZ;
        double length = Math.max(.01, Math.hypot(p.posX - mob.posX, p.posZ - mob.posZ));
        dx = (p.posX - mob.posX) / length;
        dz = (p.posZ - mob.posZ) / length;
        age = 0;
        waiting = true;
    }

    void clear() {
        waiting = dashing = kicking = rising = uppercut = flanking = false;
        climb = 0;
    }
    boolean flanking() { return flanking; }
    boolean hammering() { return kicking && rising; }
    boolean pursuing() { return waiting || dashing; }
    // Observation owns the next attack choice. Only the dash owns displacement.
    boolean dashing() { return dashing; }
    boolean kicking() { return kicking; }

    void observe(EntityPlayer p) {
        if (!pursuing() && !kicking) return;
        if (++age > 41 || !CombatRules.canHit(mob, p) || mob.reaction.occupied()
                || mob.isSkillSuppressed() || !mob.canEntityBeSeen(p)
                || mob.getDistanceSqToEntity(p) > (waiting ? 32 * 32 : 144)) {
            clear();
            return;
        }
        // Only follow actual movement. An uppercut does not guarantee a launch.
        double x = p.posX - startX, z = p.posZ - startZ;
        if (waiting && age >= 7 && x*dx + z*dz >= 1.1 && Math.abs(x*dz-z*dx) <= 1.25
                && !lifted(p) && mob.getDistanceSqToEntity(p) >= 81) {
            clear();
            mob.duel.afterLaunch(p);
            return;
        }
        if (waiting && (!mob.mind.wantsPursuit() || mob.duel.read.approaching() || Math.abs(x * dz - z * dx) > 1.25
                || age > 29 || (age > 7 && x * dx + z * dz < 1.1 && !lifted(p)))) clear();
    }

    private boolean lifted(EntityPlayer p) {
        return uppercut && !p.onGround && p.posY - startY >= .85;
    }

    private boolean beginClimb(EntityPlayer p) {
        if (!mob.air.active() || !lifted(p)) return false;
        // Aim slightly above the observed position. Never tow or reposition the target.
        double x = p.posX - mob.posX - dx * 1.35 + mob.duel.read.leadX();
        double y = p.posY - mob.posY + .48 + Math.max(-.35, Math.min(.75, mob.duel.read.leadY()));
        double z = p.posZ - mob.posZ - dz * 1.35 + mob.duel.read.leadZ();
        double length = Math.sqrt(x*x + y*y + z*z);
        if (length > 4.5 || y < .8) return false;
        for (int i = 1; i <= 12; i++) {
            if (!EscapeRoute.safeStep(mob, x*i/12, y*i/12, z*i/12, false)) return false;
        }
        if (!mob.skillExecutor().startPursuitDash("lift_dash")) return false;
        stepX = x / 5;
        stepY = y / 5;
        stepZ = z / 5;
        climb = 5;
        rising = dashing = true;
        return true;
    }

    // Preserve the player's ordinary recovery window. Only movement may start before it closes.
    boolean pursue(EntityPlayer p, int ticksToOpening) {
        if (flanking && dashing && flank.moving()) {
            if (!flank.advance(p)) {
                clear();
                mob.duel.recover(p, 12);
            }
            return true;
        }
        if (rising && dashing && climb > 0) {
            if (!lifted(p) || !mob.air.active() || !EscapeRoute.safeStep(mob, stepX, stepY, stepZ, false)) {
                clear();
                mob.duel.recover(p, 12);
                return true;
            }
            mob.moveInFlight(stepX, stepY, stepZ);
            climb--;
            return true;
        }
        if (mob.isActionLocked() || mob.scriptedMode() != 0) return true;
        if (dashing) {
            if (ticksToOpening > (rising ? 6 : 0)) return true;
            dashing = false;
            kicking = true;
            double lateral = (p.posX - startX) * dz - (p.posZ - startZ) * dx;
            boolean committed = flanking ? mob.mind.wantsPressure() && flank.behind(p) : mob.mind.wantsPursuit();
            if (!committed || Math.abs(lateral) > 1.25
                    || (rising && (!lifted(p) || !mob.air.canHammer(p))) || !mob.attackEntityAsMob(p)) {
                clear();
                mob.duel.recover(p, 12);
            }
            return true;
        }
        // Don't park in PURSUIT while waiting for a dash to be legal.
        // Keep the launch observation, but allow normal approach and guard.
        if (!waiting || ticksToOpening > (lifted(p) ? 13 : 7)) return false;
        waiting = false;
        if (lifted(p)) return beginClimb(p);
        double gap = mob.getDistanceToEntity(p);
        if (flank.begin(p, gap)) {
            flanking = dashing = true;
            return true;
        }
        if (gap < 3.3 || gap > 7.1 || (!mob.air.active() && Math.abs(p.posY - mob.posY) > 1)) return false;
        dashing = mob.skillExecutor().tryRush(gap, p, true);
        return dashing;
    }
}
