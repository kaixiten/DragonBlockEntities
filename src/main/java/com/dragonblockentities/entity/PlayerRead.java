package com.dragonblockentities.entity;

import JinRyuu.JRMCore.i.ExtendedPlayer;
import net.minecraft.entity.player.EntityPlayer;

/** Short server-side memory for one foe. No player capabilities or NBT are changed. */
final class PlayerRead {
    enum Recovery { NONE, HEALTH, KI, STAMINA }
    private Recovery recovery = Recovery.NONE;
    private final DbeMobEntity mob;
    private final Habit side = new Habit(), back = new Habit(), up = new Habit();
    private final Habit block = new Habit(), interrupt = new Habit();
    private final Gauge health = new Gauge(.04, 1), ki = new Gauge(.12, 3), stamina = new Gauge(.15, 3);
    private int nextSample, reactAt, pressureUntil, nextPressure, nextAdjustment;
    private int nextBlock, lastSeen = -1, moving, retreating, lowStamina, chargedUntil, pressInsideUntil;
    private boolean usingBody;
    private int lastParry = -100, clinchUntil;
    private double approach, separation;
    private double x, y, z, vx, vy, vz, closing;

    PlayerRead(DbeMobEntity mob) { this.mob = mob; }

    // Two separate exchanges within eight seconds, not two frames of one dodge.
    private static final class Habit {
        int last = -1000, until;
        void record(int now) { record(now, 8); }
        void record(int now, int interval) {
            if (now - last < interval) return;
            if (now - last <= 160) until = now + 140;
            last = now;
        }
        void reset() { last = -1000; until = 0; }
    }

    // Five ticks between observations. Also notice a sustained two-second refill
    // when none of the individual gains alone would have crossed the threshold.
    private static final class Gauge {
        final double ratio, minimum;
        double high, previous = -1, older = -1, baseline;
        int samples, gains;
        Gauge(double ratio, double minimum) { this.ratio = ratio; this.minimum = minimum; }
        void reset() { high = samples = gains = 0; previous = older = -1; }
        boolean rose(double value) {
            if (value < 0) { reset(); return false; }
            high = Math.max(value, high);
            double base = older < 0 ? previous : Math.min(older, previous);
            double threshold = Math.max(minimum, ratio * high);
            boolean change = base >= 0 && value > previous && value - base >= threshold;
            if (previous < 0 || value < previous) {
                samples = gains = 0;
                baseline = value;
            } else {
                if (value > previous) gains++;
                if (++samples >= 8) {
                    change |= gains >= 3 && value - baseline >= 1.5 * threshold;
                    baseline = value;
                    samples = gains = 0;
                }
            }
            older = previous;
            previous = value;
            return change;
        }
    }

    void reset() {
        side.reset(); back.reset(); up.reset(); block.reset(); interrupt.reset();
        nextBlock = nextAdjustment = nextPressure = 0;
        lostSight();
    }

    private void lostSight() {
        lastSeen = -1;
        clearParries();
        moving = retreating = lowStamina = chargedUntil = pressInsideUntil = 0;
        recovery = Recovery.NONE;
        nextSample = reactAt = pressureUntil = 0;
        vx = vy = vz = closing = approach = separation = 0;
        health.reset(); ki.reset(); stamina.reset();
    }

    // PlayerCombat's empty-hand guard is independent of DBC's blocking
    // flag. Learn from paid blocks, never from a queued input or immunity.
    void parried(EntityPlayer p) {
        if (p != mob.getAttackTarget() || mob.getProfile().role.ordinary()) return;
        int now = mob.ticksExisted;
        if (now - lastParry < 8) return;
        if (now - lastParry <= 64) clinchUntil = now + 32;
        lastParry = now;
    }

    void clearParries() {
        lastParry = -100;
        clinchUntil = 0;
    }

    boolean expectsGuard() {
        return mob.ticksExisted < clinchUntil && canAdjust();
    }

    static boolean blocking(EntityPlayer p) {
        if (p.isBlocking()) return true;
        ExtendedPlayer props = ExtendedPlayer.get(p);
        return props != null && props.getBlocking() == 1;
    }

    void observe(EntityPlayer p, boolean visible, double distance) {
        int now = mob.ticksExisted;
        if (!visible || distance > 32) {
            if (lastSeen >= 0) lostSight();
            return;
        }
        if (lastSeen == now) return;
        if (lastSeen >= 0 && (now - lastSeen > 2 || p.getDistanceSq(x,y,z) > 9)) lostSight();
        if (lastSeen >= 0) {
            double dx = p.posX - x, dy = p.posY - y, dz = p.posZ - z;
            // Backpedalling can be slower than a strafe. Count actual outward steps
            // so our own recoil and a stationary player never look like a retreat.
            double rx = p.posX - mob.posX, rz = p.posZ - mob.posZ;
            double flat = Math.hypot(rx, rz);
            retreating = dx*rx + dz*rz > .12 * flat && Math.abs(dx*rz - dz*rx) < .20 * flat
                ? Math.min(3, retreating + 1) : 0;
            double speed2 = dx*dx + dy*dy + dz*dz;
            if (speed2 < .058) moving = 0;
            else if (dx*vx + dy*vy + dz*vz <= 0) {
                moving = 1;
                vx = vy = vz = 0;
            } else moving = Math.min(6, moving + 1);
            vx = .5 * (vx + p.posX - x);
            vy = .5 * (vy + p.posY - y);
            vz = .5 * (vz + p.posZ - z);
            closing = (vx*(mob.posX-p.posX) + vy*(mob.posY-p.posY) + vz*(mob.posZ-p.posZ)) / Math.max(.1, distance);
            // Distinguish the opponent's movement from the distance we closed ourselves.
            // Use the latest direction on a reversal, not the preceding smoothed lead.
            approach = -(dx*rx + dz*rz + dy*(p.posY - mob.posY)) / Math.max(.1, distance);
            if (approach > .16) pressureUntil = 0;
        }
        separation = distance;
        lastSeen = now;
        x = p.posX; y = p.posY; z = p.posZ;
        if (distance <= 3 && now >= nextBlock && blocking(p)) {
            block.record(now);
            nextBlock = now + 20;
        }
        if (now < nextSample) return;
        nextSample = now + 5;
        int body = CombatRules.stat(p, "jrmcBdy");
        if (usingBody != (body >= 0)) health.reset();
        usingBody = body >= 0;
        boolean healing = health.rose(usingBody ? body : p.getHealth());
        boolean refilling = ki.rose(CombatRules.stat(p, "jrmcEnrgy"));
        boolean resting = stamina.rose(CombatRules.stat(p, "jrmcStamina"));
        if (refilling) chargedUntil = now + 60;
        boolean exhausted = stamina.high >= 10 && stamina.previous >= 0 && stamina.previous <= .2 * stamina.high;
        lowStamina = exhausted ? Math.min(2, lowStamina + 1) : 0;
        Recovery change = healing ? Recovery.HEALTH : refilling ? Recovery.KI
                : resting ? Recovery.STAMINA : Recovery.NONE;
        if (change != Recovery.NONE && now >= nextPressure && closing < .1
                && (now >= pressureUntil || change.ordinal() < recovery.ordinal())) {
            recovery = change;
            reactAt = now + (healing ? 5 : refilling ? 7 : 9);
            pressureUntil = reactAt + 24;
        }
    }

    Recovery recovery() {
        int now = mob.ticksExisted;
        return lastSeen == now && now >= reactAt && now < pressureUntil && now >= nextPressure
                ? recovery : Recovery.NONE;
    }

    boolean fatigued() { return lowStamina >= 2 || recovery() == Recovery.STAMINA || mob.ticksExisted < pressInsideUntil; }
    boolean incoming() {
        return lastSeen == mob.ticksExisted && closing > .20 && moving >= 2
            && chargedUntil > mob.ticksExisted && ki.previous >= .8 * ki.high;
    }

    boolean approaching() {
        return lastSeen == mob.ticksExisted && approach > .16;
    }

    boolean headOn() {
        return approaching() && mob.air.active() && separation <= 9 && approach >= .32;
    }

    // Close only what will remain after about two ticks of inbound flight.
    double brakingDistance() { return headOn() ? Math.min(2.2, approach * 2) : 0; }

    boolean backingAway() {
        return lastSeen == mob.ticksExisted && retreating >= 3;
    }

    // Three consistent samples before a cut across the flight path. Ignore a
    // straight charge and normal jumping. Rush direction is fixed at takeoff.
    boolean crossing() {
        if (lastSeen != mob.ticksExisted || moving < 3 || closing > .15 || approaching()) return false;
        double speed2 = vx*vx + vz*vz + (mob.air.active() ? vy*vy : 0);
        return speed2 - closing*closing >= .055;
    }

    private double lead() {
        double speed = Math.max(.01, Math.sqrt(vx*vx+vy*vy+vz*vz));
        if (!crossing()) return Math.min(2, .72 / speed);
        double distance = Math.sqrt(mob.getDistanceSq(x,y,z));
        return Math.min(Math.min(5, distance * .72), 2.4 / speed);
    }
    double leadX() { return vx * lead(); }
    double leadY() { return vy * lead(); }
    double leadZ() { return vz * lead(); }

    void missed(EntityPlayer p, double axisX, double axisZ, double initialY) {
        if (p != mob.getAttackTarget() || !mob.canEntityBeSeen(p)) return;
        int now = mob.ticksExisted;
        double len = Math.hypot(axisX, axisZ);
        if (len < .1) return;
        double dx = p.posX - mob.posX, dz = p.posZ - mob.posZ;
        // Only completed swings reach this path. Two real fighter jabs may
        // miss seven ticks apart, sooner than repeated guard/beam samples.
        int interval = Math.min(8, MeleeTiming.forMove(mob.currentModelKey(), mob.getCurrentAction()).interval);
        if (p.posY - initialY > .55) up.record(now, interval);
        else if (Math.abs(axisX*dz - axisZ*dx) > len*.52) side.record(now, interval);
        else if ((dx*axisX + dz*axisZ) / len > 2.2) back.record(now, interval);
    }

    void interrupted() { interrupt.record(mob.ticksExisted); }
    boolean sidesteps() { return mob.ticksExisted < side.until; }
    boolean climbs() { return mob.ticksExisted < up.until; }
    boolean guards() { return mob.ticksExisted < block.until; }
    boolean trades() { return mob.ticksExisted < interrupt.until; }
    boolean canAdjust() { return mob.ticksExisted >= nextAdjustment && mob.mind.wantsPursuit(); }
    void adjusted() { nextAdjustment = mob.ticksExisted + 68; }

    boolean pressure(double gap) {
        int now = mob.ticksExisted;
        if (lastSeen != now || approaching() || now < nextPressure || gap < 3.3 || gap > 14
                || !mob.mind.wantsPursuit() || mob.ki.charging() || mob.isSkillSuppressed()) return false;
        return recovery() != Recovery.NONE || (now < back.until && closing < -.10)
            || (gap <= 10 && crossing());
    }
    void pressed() {
        // Stamina pressure changes the next close-range choice after the dash.
        if (recovery() == Recovery.STAMINA) pressInsideUntil = mob.ticksExisted + 32;
        pressureUntil = 0;
        nextPressure = mob.ticksExisted + 100;
    }
}
