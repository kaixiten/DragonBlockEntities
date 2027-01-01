package com.dragonblockentities.combat;

/** Packet timing rules only. Snapping and movement remain on the owning entity. */
public final class MotionTiming {
    private MotionTiming() {}

    public static boolean impact(String action, int hurtTime, int duration) {
        return hurtTime > 0 && hurtTime >= duration - 1 && action != null
                && (action.startsWith("hit_") || "stagger".equals(action) || "guard_hit".equals(action));
    }

    /** Keep one tick in reserve on a steady short glide. An impact, throw or rush cancels the reserve. */
    public static int steps(int ticks, double gapSquared, boolean gliding, boolean disrupted,
                            boolean flyingOrPaired, String action) {
        if (ticks <= 1) return ticks;
        if (gliding && !disrupted && gapSquared < 36) return 2;
        return disrupted || flyingOrPaired || shortStep(action) ? 1 : ticks;
    }

    private static boolean shortStep(String action) {
        return action != null && ("dash_front".equals(action) || action.startsWith("evade_")
                || "drive_punch".equals(action) || "body_hook".equals(action)
                || "burst_hook".equals(action) || "flight_punch".equals(action));
    }
}
