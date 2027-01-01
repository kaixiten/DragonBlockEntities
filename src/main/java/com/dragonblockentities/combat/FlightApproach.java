package com.dragonblockentities.combat;

/** A flight request. Only a distant cruise must wait for the flight cooldown. */
public enum FlightApproach {
    RUN, RISE, CRUISE;

    public static FlightApproach ground(double y, double targetY, double distance, boolean running) {
        // Do not abandon a fast runner on the same runway to start a slower cruise.
        if (running && Math.abs(targetY - y) <= .55D) return RUN;
        if (targetY > y + 1.1D) return RISE;
        return distance > 12D ? CRUISE : RUN;
    }

    public static FlightApproach air(double y, double targetY, double distance, boolean player, boolean grounded) {
        // A jumping player has more headroom than a flying mob. Keep the sum
        // in world coordinates so comparisons at large altitudes stay identical.
        if (player ? targetY > y + 1.6D : targetY > y + 1.1D || !grounded) return RISE;
        return distance > 12D ? CRUISE : RUN;
    }
}
