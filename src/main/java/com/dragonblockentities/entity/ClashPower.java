package com.dragonblockentities.entity;

/** Compare damage before visual width, tap bonuses, or the clash cooldown. */
final class ClashPower {
    private static final double RATIO = 4.0;

    static int compare(double first, double second) {
        // Some shield entities do not report damage. Never delete them on missing data.
        if (!(first > 0 && second > 0) || !Double.isFinite(first) || !Double.isFinite(second)) return 0;
        return first >= RATIO * second ? 1 : second >= RATIO * first ? -1 : 0;
    }

    private ClashPower() {}
}
