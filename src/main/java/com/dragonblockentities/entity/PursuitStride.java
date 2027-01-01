package com.dragonblockentities.entity;

/** One collision-resolved velocity per fighter, in blocks per server tick. */
final class PursuitStride {
    private static final double BRAKE = .17;
    private int tick = -2, target = -1;
    private boolean ground;
    private double distance, lastX, lastZ, lastGap;
    double stepX, stepZ;

    // The roster uses roughly 30 for an early invader, 200 for a base
    // fighter, 500 for a god form. Saturate gradually even for giant stats.
    static double topSpeed(double strength) {
        return .36 + 1.54 * strength / (320 + strength);
    }

    private boolean continuous(int now, int id) {
        return target == id && tick >= now - 1 && tick <= now;
    }

    // Do not import a player's packet delta. Our own form sets the entire
    // acceleration curve. A shrinking gap can only ask us to brake earlier.
    void plan(int now, int id, double dx, double dz, double gap, double top, boolean waypoint) {
        boolean running = ground && continuous(now, id);
        double vx = running ? lastX : 0, vz = running ? lastZ : 0;
        double speed = running ? distance : 0;
        double acceleration = .072 + .05 * top;
        double change = acceleration * (.65 + .35 * Math.min(1, speed / .26));
        double desired = Math.min(top, speed + change);
        if (top - speed < .20 && speed < top) desired = Math.min(desired, speed + (top - speed) * .55 + .005);
        if (waypoint) {
            desired = Math.min(desired, gap);
        } else {
            // Discrete stopping distance for a linear deceleration. Only
            // spend the closing part of the stride, not the full running pace.
            double room = Math.max(0, gap - 2.02);
            double closing = running && lastGap > 0 ? Math.max(0, lastGap - gap) : speed;
            double safe = .5 * (Math.sqrt(BRAKE * BRAKE + 8 * BRAKE * room) - BRAKE);
            desired = Math.min(desired, Math.max(0, speed + safe - closing));
        }

        // Bound the change of the whole vector. A cut or reversal must spend
        // momentum, and cannot rotate a full-speed stride in a single tick.
        double aimX = dx / gap, aimZ = dz / gap;
        double ax = aimX * desired - vx, az = aimZ * desired - vz;
        double budget = (ax*vx + az*vz < 0) ? BRAKE : change;
        double scale = Math.min(1, budget / Math.max(.001, Math.hypot(ax, az)));
        stepX = vx + ax*scale;
        stepZ = vz + az*scale;
        // Avoid moving through the other fighter on a sudden stop.
        double room = waypoint ? gap : Math.max(0, gap - 1.48);
        double excess = stepX*aimX + stepZ*aimZ - room;
        if (excess > 0) {
            stepX -= excess * aimX;
            stepZ -= excess * aimZ;
        }
    }

    // A punch may carry an established run. It cannot acquire the victim's
    // entire speed from a standing start or from a different opponent.
    double carry(int now, int id, boolean air) {
        double prior = continuous(now, id) && ground != air ? distance : 0;
        return air ? Math.max(.50, prior + .08) : Math.max(.38, prior);
    }

    void record(int now, int id, double actual) {
        tick = now;
        target = id;
        distance = actual;
        ground = false;
    }

    void landed(int now, int id, double dx, double dz, double gap) {
        record(now, id, Math.hypot(dx, dz));
        lastX = dx;
        lastZ = dz;
        lastGap = gap;
        ground = true;
    }

    void reset() {
        target = -1;
        ground = false;
        distance = 0;
    }
}
