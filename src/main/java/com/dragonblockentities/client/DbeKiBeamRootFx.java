package com.dragonblockentities.client;

import net.minecraft.util.Vec3;

/**
 * Soft additive root bloom for DbeKiWave, matching the KiVisuals beam look:
 * a white-hot knot at the muzzle with a cyan aura and short forward lobe
 * that pours into the beam. Always anchored at the local origin.
 */
final class DbeKiBeamRootFx {

    private DbeKiBeamRootFx() {}

    static void draw(Vec3[] pts, float width, float mr, float mg, float mb, float alpha) {
        if (pts == null || pts.length < 2 || width <= 0.01F || alpha <= 0.01F) return;
        double dx = 0.0D, dy = 0.0D, dz = 1.0D;
        for (int i = 0; i < pts.length; i++) {
            dx = pts[i].xCoord;
            dy = pts[i].yCoord;
            dz = pts[i].zCoord;
            if (dx * dx + dy * dy + dz * dz > 1.0E-6D) break;
        }
        double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dl < 1.0E-4D) return;
        dx /= dl; dy /= dl; dz /= dl;

        KiGlow.draw(0.0D, 0.0D, 0.0D, width * 2.05F, mr, mg, mb, alpha * 0.22F);
        KiGlow.draw(dx * width * 0.08D, dy * width * 0.08D, dz * width * 0.08D,
            width * 1.30F, 1.0F, 1.0F, 1.0F, alpha * 0.85F);
        KiGlow.draw(0.0D, 0.0D, 0.0D, width * 0.55F, 1.0F, 1.0F, 1.0F, alpha * 0.80F);

        float[] dist = {0.32F, 0.68F, 1.08F, 1.45F};
        float[] size = {0.70F, 0.56F, 0.43F, 0.32F};
        float[] amt = {0.62F, 0.48F, 0.30F, 0.16F};
        for (int i = 0; i < dist.length; i++) {
            double off = width * dist[i];
            KiGlow.draw(dx * off, dy * off, dz * off,
                width * size[i], 1.0F, 1.0F, 1.0F, alpha * amt[i]);
        }
    }
}
