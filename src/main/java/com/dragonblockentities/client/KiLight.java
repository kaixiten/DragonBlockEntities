// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/** Neutral radial light for the untextured, smooth-shaded RenderEnergy pass. */
public final class KiLight {
    private static final int N = 40;
    private static final float[] X = new float[N + 1], Y = new float[N + 1];
    private static final float[] RADII = {0, .16F, .32F, .48F, .65F, .82F, 1};
    private static final float[] WEIGHTS = {1, .90F, .65F, .37F, .15F, .036F, 0};

    static {
        for (int i = 0; i <= N; i++) {
            X[i] = (float) Math.cos(Math.PI * 2 * i / N);
            Y[i] = (float) Math.sin(Math.PI * 2 * i / N);
        }
    }

    private KiLight() {}

    static void faceCamera() {
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0, 1, 0);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1, 0, 0);
    }

    public static void draw(double x, double y, double z, float size, float r, float g, float b, float alpha) {
        if (size <= 0 || alpha < .004F) return;
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        faceCamera();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        if (size <= .18F) {
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glColor4f(r, g, b, alpha);
            GL11.glVertex3f(0, 0, 0);
            GL11.glColor4f(r, g, b, 0);
            for (int i = 0; i <= N; i += 4) GL11.glVertex3f(X[i] * size, Y[i] * size, 0);
            GL11.glEnd();
        } else {
            for (int j = 1; j < RADII.length; j++) {
                float a = size * RADII[j - 1], c = size * RADII[j];
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for (int i = 0; i <= N; i++) {
                    GL11.glColor4f(r, g, b, alpha * WEIGHTS[j - 1]);
                    GL11.glVertex3f(X[i] * a, Y[i] * a, 0);
                    GL11.glColor4f(r, g, b, alpha * WEIGHTS[j]);
                    GL11.glVertex3f(X[i] * c, Y[i] * c, 0);
                }
                GL11.glEnd();
            }
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }
}
