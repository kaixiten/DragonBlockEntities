package com.dragonblockentities.client;

/** A single visual clock for the moving tail and the final collapse at the hit point. */
final class KiWaveExit {
    private static final float TRAVEL = 6F, COLLAPSE = 2.5F;
    float length, cut, endScale, merge, power, headInset, tailInset;

    boolean attached;

    // Detach the hand effect in one frame. Only the shaft travels to the stationary tip.
    void sample(float reach, float width, float remaining, boolean spiral) {
        length = reach;
        attached = remaining > TRAVEL + COLLAPSE;
        float t = ease((TRAVEL + COLLAPSE - remaining) / TRAVEL);
        endScale = ease(remaining / COLLAPSE);
        power = .42F + .58F * ease((reach / width - 1) / 9);
        headInset = spiral ? 0 : Math.min(2.25F * power * width, reach * .25F);
        tailInset = spiral ? 0 : Math.min(2.28F * power * width, reach * .28F);
        float span = reach - headInset - tailInset;
        cut = attached ? 0 : tailInset + span * t;
        merge = t * ease(1 - span * (1 - t) / (3 * width));
    }

    private static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
