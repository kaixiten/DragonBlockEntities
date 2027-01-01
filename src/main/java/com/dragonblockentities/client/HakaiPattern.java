package com.dragonblockentities.client;

/** One timeline, in server ticks, for the palm, the skin and the drifting pieces. */
final class HakaiPattern {
    private HakaiPattern() {}
    static final int FINISH = com.dragonblockentities.entity.Hakai.TICKS;
    static final int BURNT = 30;
    static final int END = FINISH + 14;

    static final class Size {
        final float base, w, h;
        Size(float base, float width, float height) { this.base = base; w = width; h = height; }
    }

    private static float bound(float v, float fallback) {
        return Float.isFinite(v) && v > 0 ? Math.min(v, 768F) : fallback;
    }

    static Size size(float width, float height, float eye) {
        float w = bound(width, 1), h = bound(height, 2), e = bound(eye, h * .8F);
        // The Omega model is 416 blocks across, with eyes at 380.8. Its hitbox is only
        // 48 blocks high. Use the live eye height (including form changes), never the name.
        if (e > 2 * h) return new Size(-.16F * e, Math.max(w, 1.12F * e), 1.21F * e);
        return new Size(-.04F * h, w, Math.max(1.13F * h, 1.14F * e));
    }

    static float smooth(float a, float b, float f) {
        float x = Math.max(0, Math.min(1, (f-a)/(b-a)));
        return x*x*(3-2*x);
    }

    static float palm(float t) {
        return smooth(.5F, 9, t) * (1 - .55F * smooth(14, 20, t)) * (1 - smooth(27, FINISH, t));
    }

    static float tint(float t) { return .965F * smooth(4, 13, t); }

    static float ash(float t) { return smooth(12, 16, t) * (1 - smooth(31, END, t)); }

    // The Titan renderer emits rays hundreds of blocks away in the same model pass.
    // Attenuate only distant fragments so the sky does not become a second copy
    // of the two-dimensional skin mask. Keep the entire three-headed silhouette.
    static float localOpacity(float depth, float level, float age) {
        float wide = smooth(.225F, .325F, Math.abs(depth));
        float tall = smooth(.503F, .585F, Math.abs(level-.5F));
        return 1 - Math.max(wide,tall) * smooth(4F, 11F, age);
    }

    static float front(double lateral, double level) {
        double y = (level - .32) * (level > .32 ? 22.5 : 31);
        double x = lateral * 10;
        return Math.min(29.7F, 12.8F + (float)Math.sqrt(x*x + y*y));
    }

    // RGBA. Fully transparent pixels have zero RGB too: additive armor uses ONE, ONE.
    static int pixel(float arrival, float age, int noise) {
        return pixel(arrival, age, noise, false);
    }

    static int pixel(float arrival, float age, int noise, boolean layered) {
        float left = arrival - age;
        if (left <= 0) return 0;
        // Omega adds the armor pass to an already luminous body. Keep that rim violet.
        if (left < .26F) return layered ? 0x993fbfff : 0xffc2ffff;
        if (left < .83F) return layered ? 0x6c1897ff : 0xe357ffff;
        if (left < 1.49F) return layered ? 0x410983ff : 0x8a20edff;
        if (left < 2.3F || (noise & 31) == 0 && left < 4F) return layered ? 0x300455ff : 0x6013a8ff;
        if (left < 3.1F) return layered ? 0x280341ff : 0x37075aff;
        // Leave some of the underlying face visible through the violet shadow.
        return 0x160429ff + (noise & 15) * 0x01000200;
    }
}
