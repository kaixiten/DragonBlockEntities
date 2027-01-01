// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import org.lwjgl.opengl.GL11;

/**
 * Procedural DragonMineZ-style ki orb card. The design follows the softOrb
 * shape from dragonminez-dev: a white-hot core, a soft wobbling painted rim,
 * flame tongues and a pulsing core. It uses immediate-mode vertex colours and
 * works on Minecraft 1.7.10 without shaders or a framebuffer.
 */
final class KiOrbCard {
    private static final float TAU = (float) (Math.PI * 2.0D);
    private static final int SEGMENTS = 96;
    private static final float EDGE = .965F;
    private static final float[] RADIAL = {
        0.0F, 0.24F, 0.43F, 0.54F, 0.63F, 0.72F, 0.80F, 0.87F, 0.925F, EDGE, 1.0F, 1.035F
    };

    private KiOrbCard() {}

    /** Smooth 0..1 ramp used by the flame and core transitions. */
    static float smooth(float e0, float e1, float x) {
        if (e0 == e1) return x < e0 ? 0.0F : 1.0F;
        float t = Math.max(0.0F, Math.min(1.0F, (x - e0) / (e1 - e0)));
        return t * t * (3.0F - 2.0F * t);
    }

    // Reuse one angular sample across all bands. The immediate-mode pass is render-thread only.
    private static final float[] COS = new float[SEGMENTS + 1], SIN = new float[SEGMENTS + 1];
    private static final float[] REACH = new float[SEGMENTS + 1];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            COS[i] = (float) Math.cos(TAU * i / SEGMENTS);
            SIN[i] = (float) Math.sin(TAU * i / SEGMENTS);
        }
    }

    static float swell(float charge) {
        return 1 + .20F * smooth(.5F, 1, charge);
    }

    /** Palm charges and projectiles use a rotationally symmetric, opaque orb.
     * Only the surrounding light and edge antialiasing blend into the scene. */
    static void drawRound(float radius, KiPalette p, float charge) {
        drawRound(radius,p,charge,null);
    }

    static void drawRound(float radius, KiPalette p, float charge, KiContraction pull) {
        if (radius <= .01F) return;
        float[] g = p.glow;
        KiLight.draw(0, 0, 0, radius * 2.8F, g[0], g[1], g[2], p.glowAlpha * (.64F + .28F * charge));
        GL11.glPushMatrix();
        KiLight.faceCamera();
        GL11.glScalef(radius, radius, radius);
        GL11.glDepthMask(true);
        roundBand(0, .54F, p, 0, 0, 1, pull);
        roundBand(.54F, .65F, p, 0, .12F, 1, pull);
        roundBand(.65F, .80F, p, .12F, .63F, 1, pull);
        roundBand(.80F, .94F, p, .63F, .95F, 1, pull);
        roundBand(.94F, 1, p, .95F, 1, 1, pull);
        GL11.glDepthMask(false);
        roundBand(1, 1.035F, p, 1, 1, 0, pull);
        GL11.glPopMatrix();
    }

    private static void roundBand(float inner, float outer, KiPalette p, float tint0, float tint1, float alpha1, KiContraction pull) {
        float[] c = p.core, r = p.rim;
        float r0 = lerp(c[0], r[0], tint0), g0 = lerp(c[1], r[1], tint0), b0 = lerp(c[2], r[2], tint0);
        float r1 = lerp(c[0], r[0], tint1), g1 = lerp(c[1], r[1], tint1), b1 = lerp(c[2], r[2], tint1);
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= SEGMENTS; i++) {
            GL11.glColor4f(r0, g0, b0, 1);
            if(pull==null) GL11.glVertex2f(COS[i] * inner, SIN[i] * inner);
            else pull.emit(COS[i]*inner,SIN[i]*inner,0);
            GL11.glColor4f(r1, g1, b1, alpha1);
            if(pull==null) GL11.glVertex2f(COS[i] * outer, SIN[i] * outer);
            else pull.emit(COS[i]*outer,SIN[i]*outer,0);
        }
        GL11.glEnd();
    }

    static void draw(float radius, KiPalette p, float age, float alpha,
                     float flame, float charge, boolean giant, int seed) {
        if (radius <= .01F || alpha <= .004F) return;
        float[] glow = p.glow;
        float phase = (seed & 1023) * .137F;
        KiLight.draw(0, 0, 0, radius * (giant ? 3.2F : 2.8F), glow[0], glow[1], glow[2],
            alpha * p.glowAlpha * (.64F + .28F * charge + (giant ? .16F : 0)));
        GL11.glPushMatrix();
        KiLight.faceCamera();
        drawBody(radius, p, age + phase, alpha, flame, charge, giant);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }

    private static void drawBody(float radius, KiPalette p, float age, float alpha,
                                 float flame, float charge, boolean giant) {
        float drawing = (float) Math.floor(age * .6F) / .6F;
        float[] glow = p.glow;
        for (int i = 0; i <= SEGMENTS; i++) {
            REACH[i] = edgeReach(TAU * i / SEGMENTS, age, flame, drawing, giant);
        }
        float kc = (giant ? 0.50F : 0.62F) + 0.04F * charge;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        // One triangle strip per radial band. Do not make one strip over all
        // radial columns: wrapping from the rim to the next angle's centre
        // would create long stray triangles across the orb.
        // Write depth for the opaque body only. Alpha on NPC+ colours controls
        // the emitted light, so a half-strength halo never exposes the background.
        GL11.glDepthMask(alpha >= 1);
        for (int band = 0; band < RADIAL.length - 1; band++) {
            float f0 = RADIAL[band], f1 = RADIAL[band + 1];
            if (f0 == EDGE) GL11.glDepthMask(false);
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEGMENTS; i++) {
                float a = TAU * i / SEGMENTS;
                float ca = COS[i], sa = SIN[i], reach = REACH[i];
                bodyVertex(radius, a, ca, sa, f0, reach, p, age, alpha, giant, kc);
                bodyVertex(radius, a, ca, sa, f1, reach, p, age, alpha, giant, kc);
            }
            GL11.glEnd();
        }

        // A soft, narrow moving lip with no hard stripe at either edge.
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int band = 0; band < 2; band++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEGMENTS; i++) {
                float r = radius * REACH[i];
                float bright = .27F + .22F * (float) Math.sin(TAU * i * 5 / SEGMENTS - age * .42F);
                GL11.glColor4f(glow[0], glow[1], glow[2], 0);
                float fade = band == 0 ? .87F : 1.06F;
                GL11.glVertex3f(COS[i] * r * fade, SIN[i] * r * fade, 0);
                GL11.glColor4f(.55F + .45F * glow[0], .55F + .45F * glow[1], .55F + .45F * glow[2],
                    alpha * p.edgeAlpha * bright);
                GL11.glVertex3f(COS[i] * r * .96F, SIN[i] * r * .96F, 0);
            }
            GL11.glEnd();
        }
    }

    private static float edgeReach(float a, float age, float flame, float drawing, boolean giant) {
        float wobble = (float) (Math.sin(a * 2.0F + age * 0.31F) * 0.5F
            + Math.sin(a * 4.0F - age * 0.57F) * 0.25F
            + Math.sin(a * 7.0F + age * 0.19F) * 0.15F);
        float reach = 1.0F + wobble * (giant ? 0.035F : 0.050F);
        if (flame > 0.001F) {
            float broad = 0.5F + 0.5F * (float) Math.sin(a * 3.0F + drawing * 0.17F
                + (float) Math.sin(a * 5.0F - drawing * 0.11F) * 1.15F);
            float curl = 0.5F + 0.5F * (float) Math.sin(a * 8.0F - drawing * 0.33F
                + (float) Math.sin(a * 13.0F + drawing * 0.07F) * 0.8F);
            float lick = broad * .70F + curl * .30F;
            reach += flame * (.018F + .54F * lick * lick * lick);
        }
        return reach;
    }

    private static void bodyVertex(float radius, float a, float ca, float sa, float f, float reach,
                                   KiPalette p, float age, float alpha, boolean giant, float kc) {
        float[] core = p.core, rim = p.rim;
        // Deform the flame fringe only. Stretching all rings also pulled the core into spikes.
        float d = f + (reach - 1) * smooth(.70F, 1, f);
        float toRim = smooth(kc - .05F, kc + .16F, f);
        float r = lerp(core[0], rim[0], toRim);
        float g = lerp(core[1], rim[1], toRim);
        float b = lerp(core[2], rim[2], toRim);
        if (giant) {
            float cells = 0.5F + 0.5F * (float) Math.sin(a * 11.0F - d * 25.0F + age * 0.19F);
            float pour = smooth(0.45F, 0.85F, cells) * toRim;
            r = lerp(r, core[0], pour * .45F);
            g = lerp(g, core[1], pour * .45F);
            b = lerp(b, core[2], pour * .45F);
        } else if (toRim > 0) {
            float swirl = Math.max(0, (float) Math.sin(a * 4 - age * .43F + d * 6) - .45F);
            r = lerp(r, core[0], swirl * .42F * toRim);
            g = lerp(g, core[1], swirl * .42F * toRim);
            b = lerp(b, core[2], swirl * .42F * toRim);
        }
        float va = alpha * (1 - smooth(EDGE, 1.035F, f));
        GL11.glColor4f(r, g, b, va);
        GL11.glVertex3f(ca * radius * d, sa * radius * d, 0.0F);
    }

    static float[] hotCore(float[] c) {
        float max = Math.max(c[0], Math.max(c[1], c[2]));
        float min = Math.min(c[0], Math.min(c[1], c[2]));
        if (max <= 0.001F) return new float[]{1.0F, 1.0F, 1.0F};
        float sat = (max - min) / max;
        if (max >= 0.95F && sat <= 0.15F) return new float[]{c[0], c[1], c[2]};
        float ts = Math.min(sat, 0.15F);
        float tv = Math.max(max, 0.95F);
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            float f = max == min ? 0.0F : (max - c[i]) / (max - min);
            out[i] = tv * (1.0F - ts * f);
        }
        return out;
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
