// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/**
 * Dedicated Spirit Bomb (元气弹) look, separate from the Kamehameha charge
 * orb. Based on the two reference shots: a perfectly round sphere with a
 * large white-hot centre, a soft light-blue body, a cyan shell, a thin bright
 * rim and a broad outer halo. Surface light moves independently of the circular outline.
 */
final class KiSpiritBombFx {
    private static final float TAU = (float) (Math.PI * 2.0D);
    private static final int SEG = 96;

    private KiSpiritBombFx() {}

    static void draw(float radius, float age, float light) {
        draw(radius,age,light,null);
    }

    static void draw(float radius,float age,float light,KiContraction pull) {
        if (radius <= 0.01F) return;
        float breathe = 1.0F + 0.012F * (float) Math.sin(age * 0.17F);
        float r = radius * breathe;

        GL11.glPushMatrix();
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1.0F, 0.0F, 0.0F);
        GL11.glDisable(GL11.GL_CULL_FACE);

        // Broad cyan halo (additive). Starts at the orb edge and fades to zero
        // well outside it; generated geometry has no texture/square plateau.
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        drawHalo(r, light,pull);

        // The core and shell occlude any motes and terrain behind the sphere.
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        drawBody(r, age,pull);

        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        drawRim(r, age, light,pull);

        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }

    private static void drawBody(float r, float age,KiContraction pull) {
        // Radial stops. The final stop is beyond the disc edge so the edge
        // anti-aliases to transparent instead of ending as a hard polygon.
        float[] fs = {0.0F, 0.10F, 0.22F, 0.33F, 0.44F, 0.55F, 0.66F, 0.76F,
            0.84F, 0.90F, 0.945F, 0.975F, 1.0F, 1.04F};
        GL11.glDepthMask(true);
        for (int b = 0; b < fs.length - 1; b++) {
            if (b == fs.length - 2) GL11.glDepthMask(false);
            float f0 = fs[b], f1 = fs[b + 1];
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEG; i++) {
                float a = TAU * i / SEG;
                bodyVertex(r, a, f0, age,pull);
                bodyVertex(r, a, f1, age,pull);
            }
            GL11.glEnd();
        }
    }

    private static void bodyVertex(float r, float a, float f, float age,KiContraction pull) {
        // Three clear layers from the Dragon Ball Super reference:
        // (1) large pure-white core out to about 0.45R,
        // (2) a broad bright cyan/turquoise shell,
        // (3) a thin bright rim band hugging the edge (drawn again additively).
        float cyan = smooth(0.38F, 0.57F, f);
        float current = 0;
        if (f > .38F && f < .93F) {
            float swirl = (float) (Math.sin(4 * a + 9 * f - .14 * age)
                + .45 * Math.sin(7 * a - 5 * f + .19 * age));
            current = smooth(-1.25F, 1.32F, swirl) * (1 - smooth(.74F, .92F, f));
        }
        float rr = lerp(1.0F, .36F + .30F * current, cyan);
        float gg = lerp(1.0F, 0.92F, cyan);
        float bb = 1.0F;
        // Thin bright rim just inside the edge (white-cyan).
        float rim = smooth(0.81F, 0.91F, f) * (1.0F - smooth(0.955F, 1.0F, f));
        rr = lerp(rr, 0.92F, rim * 0.92F);
        gg = lerp(gg, 1.0F, rim * 0.92F);
        GL11.glColor4f(rr, gg, bb, f <= 1 ? 1 : 0);
        float x=(float)Math.cos(a)*r*f, y=(float)Math.sin(a)*r*f;
        if(pull==null) GL11.glVertex3f(x,y,0);
        else pull.emit(x,y,0);
    }

    private static void drawHalo(float r, float alpha,KiContraction pull) {
        float[] fs = {1.0F, 1.04F, 1.10F, 1.18F, 1.30F, 1.45F, 1.65F, 1.90F, 2.20F, 2.55F};
        for (int b = 0; b < fs.length - 1; b++) {
            float f0 = fs[b], f1 = fs[b + 1];
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEG; i++) {
                float a = TAU * i / SEG;
                haloVertex(r, a, f0, alpha,pull);
                haloVertex(r, a, f1, alpha,pull);
            }
            GL11.glEnd();
        }
    }

    private static void haloVertex(float r, float a, float f, float alpha,KiContraction pull) {
        float t = 1.0F - smooth(1.0F, 2.55F, f);
        float aa = 0.29F * alpha * t * t;
        GL11.glColor4f(0.25F, 0.70F, 1.0F, aa);
        float x=(float)Math.cos(a)*r*f, y=(float)Math.sin(a)*r*f;
        if(pull==null) GL11.glVertex3f(x,y,0);
        else pull.emit(x,y,0);
    }

    private static void drawRim(float r, float age, float alpha,KiContraction pull) {
        float[] fs = {0.88F, 0.90F, 0.925F, 0.95F, 0.97F, 0.99F, 1.005F};
        for (int b = 0; b < fs.length - 1; b++) {
            float f0 = fs[b], f1 = fs[b + 1];
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEG; i++) {
                float a = TAU * i / SEG;
                rimVertex(r, a, f0, age, alpha,pull);
                rimVertex(r, a, f1, age, alpha,pull);
            }
            GL11.glEnd();
        }
    }

    private static void rimVertex(float r, float a, float f, float age, float alpha,KiContraction pull) {
        float band = smooth(0.88F, 0.945F, f) * (1.0F - smooth(0.965F, 1.005F, f));
        float shimmer = 0.90F + 0.10F * (float) Math.sin(a * 5.0F + age * 0.45F);
        float aa = 0.42F * band * shimmer * alpha;
        GL11.glColor4f(0.86F, 0.98F, 1.0F, aa);
        float x=(float)Math.cos(a)*r*f, y=(float)Math.sin(a)*r*f;
        if(pull==null) GL11.glVertex3f(x,y,0);
        else pull.emit(x,y,0);
    }

    private static float smooth(float e0, float e1, float x) {
        float t = Math.max(0.0F, Math.min(1.0F, (x - e0) / (e1 - e0)));
        return t * t * (3.0F - 2.0F * t);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
