package com.dragonblockentities.entity;

/** Physical response after damage has been settled. Does not modify actual damage. */
final class LightImpact {
    private LightImpact() {}

    static double releaseFactor(int percent, boolean defending) {
        double output = Math.max(0, percent) * .01;
        // Lowering release weakens a punch more than it weakens the body.
        return defending && output < 1 ? .40 + .60 * output : output;
    }

    static double damageScale(double lost, double maximum) {
        if (!(lost > 0) || !(maximum > 0)) return 0;
        return smooth((lost / maximum - .001) / .009);
    }

    static double scale(double attack, double resistance, double lost, double maximum) {
        if (!(lost > 0) || !(maximum > 0)) return 0;
        double damage = damageScale(lost, maximum);
        // Uninitialised DBC characters still use the old health-based fallback.
        if (!(attack > 0) || !Double.isFinite(attack) || !(resistance > 0) || !Double.isFinite(resistance))
            return damage <= .20 ? 0 : damage;
        // Compare strength on a log scale so doubling and halving are symmetric.
        // The loss fraction can soften an impact but never override a large power gap.
        double force = smooth((Math.log(attack / resistance) / Math.log(2) + 1.5) / 2.5);
        double response = force * (.60 + .40 * damage);
        return response <= .20 ? 0 : response;
    }

    private static double smooth(double t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        return t * t * (3 - 2 * t);
    }
}
