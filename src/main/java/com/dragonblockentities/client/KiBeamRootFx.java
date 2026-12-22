// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** Compact light at the hands, fading as the eye moves inside the emitter. */
final class KiBeamRootFx {
    private KiBeamRootFx() {}

    static void draw(double dx, double dy, double dz, float width, KiPalette p, float age, float alpha,
                     double cameraDistance) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < .0001 || width <= .01F) return;
        float visibility = smooth(.15F, Math.max(.95F, width * 2.15F), (float) cameraDistance);
        float bloom = alpha * visibility * (.92F + .08F * (float) Math.sin(age * .81F));
        double step = width / length;
        float[] g = p.glow, c = p.core;
        KiLight.draw(0, 0, 0, width * 2.40F, g[0], g[1], g[2], bloom * p.glowAlpha * .95F);
        KiLight.draw(0, 0, 0, width * 1.54F, c[0], c[1], c[2], bloom * p.innerAlpha * .90F);
        KiLight.draw(dx * step * .47, dy * step * .47, dz * step * .47, width * .96F,
            c[0], c[1], c[2], bloom * p.innerAlpha * .61F);
    }
}
