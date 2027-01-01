// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import org.lwjgl.opengl.GL11;

/** Thin spinning blade. The luminous edge has real thickness so it survives a grazing view. */
final class KiDiscFx {
    private static final int N = 96;
    private static final float[] X = new float[N + 1], Z = new float[N + 1], EDGE = new float[N + 1];
    private static final float[] BANDS = {0, .27F, .52F, .75F, .91F, .97F, 1};
    private static final float[] HEAT = {1, .96F, .38F, .10F, .24F, .91F, 1};

    static {
        for (int i = 0; i <= N; i++) {
            double angle = i * Math.PI * 2 / N;
            X[i] = (float) Math.cos(angle);
            Z[i] = (float) Math.sin(angle);
            EDGE[i] = 1 + .038F * ((i + 7) % 8) / 7F + .012F * (float) Math.sin(angle * 5);
        }
    }

    private KiDiscFx() {}

    static void draw(float radius, float thickness, KiPalette p, float alpha, float age) {
        draw(radius,thickness,p,alpha,age,null);
    }

    static void draw(float radius,float thickness,KiPalette p,float alpha,float age,KiContraction pull) {
        float half = Math.min(radius * .08F, Math.max(radius * .022F, thickness * .5F));
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int side = -1; side <= 1; side += 2) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= N; i++) {
                vertex(i, radius * EDGE[i], side * half, p, .35F, p.glowAlpha * alpha * .55F,pull);
                vertex(i, radius * 1.35F, side * half * 3, p, 0, 0,pull);
            }
            GL11.glEnd();
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(true);
        for (int j = 1; j < BANDS.length; j++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= N; i++) {
                for (int k = j - 1; k <= j; k++) {
                    float heat = HEAT[k];
                    float r = radius * BANDS[k] * (k >= 4 ? EDGE[i] : 1);
                    float opacity = k < 3 ? p.innerAlpha : p.edgeAlpha;
                    vertex(i, r, 0, p, heat, alpha * opacity,pull);
                }
            }
            GL11.glEnd();
        }
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= N; i++) {
            vertex(i, radius * EDGE[i], -half, p, .84F, alpha * p.edgeAlpha,pull);
            vertex(i, radius * EDGE[i], half, p, .98F, alpha * p.edgeAlpha,pull);
        }
        GL11.glEnd();

        GL11.glDepthMask(false);
        // Broken, tapered arcs sweep out towards the teeth at different speeds.
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int arc = 0; arc < 7; arc++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= 18; i++) {
                float t = i / 18F;
                double angle = arc * 2.40 - age * (.11 + (arc % 3) * .02) + 1.45 * t;
                float dx = (float) Math.cos(angle), dz = (float) Math.sin(angle);
                float r = radius * (.39F + (arc % 4) * .112F + .19F * t);
                float w = radius * .048F * (1 - t);
                GL11.glColor4f(p.core[0], p.core[1], p.core[2], alpha * p.edgeAlpha * (1 - t) * .65F);
                if(pull==null) GL11.glVertex3f(dx * r, 0, dz * r);
                else pull.emit(dx * r, 0, dz * r);
                if(pull==null) GL11.glVertex3f(dx * (r + w), 0, dz * (r + w));
                else pull.emit(dx * (r + w), 0, dz * (r + w));
            }
            GL11.glEnd();
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static void vertex(int i, float r, float y, KiPalette p, float heat, float alpha, KiContraction pull) {
        float[] c = p.core, b = p.rim;
        GL11.glColor4f(b[0] + heat * (c[0] - b[0]), b[1] + heat * (c[1] - b[1]),
            b[2] + heat * (c[2] - b[2]), alpha);
        if(pull==null) GL11.glVertex3f(X[i] * r, y, Z[i] * r);
        else pull.emit(X[i] * r, y, Z[i] * r);
    }
}
