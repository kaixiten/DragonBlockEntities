package com.dragonblockentities.entity;

/** Speed carried by the fighter's own collision-resolved approach, in blocks/tick. */
final class PursuitStride {
    private int tick = -2, target = -1;
    private double distance;

    private double previous(int now, int id) {
        return target == id && tick >= now - 1 && tick <= now ? distance : 0;
    }

    // Start on the fighter's own feet, even if the first two samples came
    // from a very fast player. Sustained DBC boost still needs a faster ramp.
    double limit(int now, int id, boolean air, double pace) {
        double acceleration = (air ? .46 : .32) + .34 * Math.max(0, pace - .8);
        return Math.max(.14, previous(now, id)) + acceleration;
    }

    // A punch may carry an established run. It cannot acquire the victim's
    // entire speed from a standing start or from a different opponent.
    double carry(int now, int id, boolean air) {
        return Math.max(air ? .50 : .38, previous(now, id) + .08);
    }

    void record(int now, int id, double actual) {
        tick = now;
        target = id;
        distance = actual;
    }

    // Waiting one tick for a position update should not reset a run to
    // standing speed. Keep only speed the fighter already demonstrated.
    void coast(int now, int id, double actual) {
        record(now, id, Math.max(previous(now, id), actual));
    }

    void reset() {
        target = -1;
        distance = 0;
    }
}
