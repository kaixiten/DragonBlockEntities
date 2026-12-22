// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

/** NPC+ has two colours. Separate the bright centre, coloured shoulder and emitted light. */
final class KiPalette {
    final float[] core, rim, glow;
    final float innerAlpha, edgeAlpha, glowAlpha;

    KiPalette(int inner, int outer, boolean enabled, float alpha, float outerAlpha) {
        innerAlpha = clamp(alpha);
        float strength = enabled ? clamp(outerAlpha) : 0;
        edgeAlpha = enabled ? strength : innerAlpha;
        glowAlpha = enabled ? strength : 0.38F * innerAlpha;

        float[] base = rgb(inner);
        core = KiOrbCard.hotCore(base);
        rim = enabled ? rgb(outer) : base;
        float high = Math.max(rim[0], Math.max(rim[1], rim[2]));
        boolean same = !enabled || inner == outer;
        glow = new float[3];
        for (int i = 0; i < 3; i++) {
            float gap = high - rim[i];
            // Deepen a single-colour technique without introducing another hue.
            if (same) rim[i] = Math.max(0, 0.90F * high - 1.12F * gap);
            glow[i] = high < 0.001F ? 0 : clamp(1 - 1.28F * gap / high);
        }
    }

    private static float[] rgb(int color) {
        return new float[] { (color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F };
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }
}
