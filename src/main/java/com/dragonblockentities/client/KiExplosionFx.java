// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/**
 * Ki impact look translated from dragonminez-dev KiImpactRenderer / KiImpactTimeline.
 * A white flash, a soft orb fireball whose flame edge dies down, two expanding shock
 * rings with a white frontier, outward sparks and dark smoke puffs. The effect is
 * visual only; DBE handles damage separately.
 */
final class KiExplosionFx {
    private static final float TAU = (float) (Math.PI * 2.0D);
    private static final int RING_SEGMENTS = 48;
    private static final int FLASH_SEGMENTS = 32;

    private static final float[] START = {.04f, .20f};
    private static final float[] END = {.94f, .98f};

    private KiExplosionFx() {}

    static void draw(float maxRadius, float age, float duration, int innerRgb, int outerRgb,
                     boolean outerEnabled, int seed) {
        if (maxRadius <= 0.01F || duration <= 0.0F) return;
        float life = Math.max(0.0F, Math.min(1.0F, age / duration));
        float[] inner = rgb(innerRgb);
        float[] outer = rgb(outerEnabled ? outerRgb : innerRgb);
        float[] core = KiOrbCard.hotCore(inner);
        float[] rim = outer;
        if (isNearWhite(rim) && isNearWhite(inner)) {
            rim = new float[]{0.16F, 0.67F, 1.0F};
        }
        float[] glow = saturated(rim);
        float grow = Math.min(1.0F, life / 0.42F);
        float peak = (maxRadius < 1 ? .73F : .92F) * maxRadius;
        float fireRadius;
        if (life < 0.42F) {
            fireRadius = peak * (0.35F + 0.65F * easeOutCubic(grow));
        } else if (life < 0.62F) {
            fireRadius = peak;
        } else {
            float u = Math.min(1.0F, (life - 0.62F) / 0.38F);
            fireRadius = peak * (1.0F + 0.12F * easeOutCubic(u));
        }
        float fireAlpha = life < 0.68F ? 1.0F : 1.0F - smoothstep((life - 0.68F) / 0.32F);

        // 1. Keep the centre white throughout the expansion, after the initial flash.
        if (fireAlpha > 0.004F) {
            drawFireball(fireRadius, rim, glow, age, fireAlpha);
        }

        // 2. Two expanding shock rings. A wide soft colour trail is followed by
        // the thin near-white front so the expanding shell reads sharply.
        for (int i = 0; i < START.length; i++) {
            float u = (life - START[i]) / (END[i] - START[i]);
            if (u < 0.0F || u >= 1.0F) continue;
            float alpha = 0.9F * (1.0F - u * u) * 0.85F;
            float start = 0.6F * maxRadius;
            float end = Math.min(1.75F * maxRadius, maxRadius + 40.0F);
            float ringR = start + (end - start) * (i == 0 ? easeOutCubic(u) : u * (2 - u) * .86F);
            float width = Math.max(0.14F, 0.10F * Math.min(maxRadius, 40.0F)) * (1.0F - 0.7F * u);
            GL11.glPushMatrix();
            // Slightly different planes keep both shock fronts legible at eye level.
            GL11.glRotatef(i == 0 ? 8 : -13 - 20 * u, 1, 0, 0);
            drawRing(ringR, width, rim, alpha);
            GL11.glPopMatrix();
        }

        // 3. Early sparks thrown out of the fireball.
        drawSparks(maxRadius, life, glow, core, seed);

        // KiSmokeFx owns smoke after the entity dies. Keep the flash to the first two ticks.
        float flashTicks = Math.min(2.2F, duration * 0.28F);
        float ageTicks = life * duration;
        if (ageTicks < flashTicks) {
            float ft = ageTicks / flashTicks;
            float fa = (1.0F - ft) * 0.9F;
            float flashR = Math.min(1.45F * maxRadius, 40.0F) * (1.0F + 0.18F * ft);
            float tint = clamp01((ageTicks - (flashTicks - 1.0F)));
            drawFlash(flashR, core, glow, fa, tint);
        }
    }

    private static void drawFireball(float radius, float[] rim, float[] glow, float age, float alpha) {
        if (radius <= 0.01F || alpha <= 0.004F) return;
        // The broad halo follows the technique colour. A shorter, pale bloom
        // carries the white core across the outer lip, even against bright terrain.
        KiLight.draw(0, 0, 0, radius * 2.52F, glow[0], glow[1], glow[2], alpha * .96F);
        KiLight.draw(0, 0, 0, radius * 1.60F, 1, 1, 1, alpha * .68F);
        GL11.glPushMatrix();
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1.0F, 0.0F, 0.0F);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        float[] rf = {0.0F, 0.18F, 0.36F, 0.50F, 0.60F, 0.70F, 0.79F, 0.87F, 0.93F, 0.97F, 1.0F, 1.035F};
        float kc = 0.66F;
        int seg = 96;
        GL11.glDepthMask(alpha >= 1);
        for (int band = 0; band < rf.length - 1; band++) {
            float f0 = rf[band], f1 = rf[band + 1];
            if (band == rf.length - 2) GL11.glDepthMask(false);
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= seg; i++) {
                float a = TAU * i / seg;
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                float reach = 1.0F + 0.012F * (float) Math.sin(a * 2.0F + age * 0.19F) + 0.008F * (float) Math.sin(a * 3.0F - age * 0.13F);
                fireballVertex(radius, ca, sa, a, f0, reach, rim, age, alpha, kc);
                fireballVertex(radius, ca, sa, a, f1, reach, rim, age, alpha, kc);
            }
            GL11.glEnd();
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }

    private static void fireballVertex(float radius, float ca, float sa, float a, float f, float reach,
                                       float[] rim, float age, float alpha, float kc) {
        float d = f * reach;
        float mantle = smoothstep((d - (kc - .09F)) / .27F);
        float swirl = Math.max(0, (float) Math.sin(a * 4 - age * .43F + d * 3) - .55F);
        float lip = smoothstep((f - .87F) / .10F);
        float tint = mantle * (.85F - .30F * swirl - .67F * lip);
        float r = lerp(1, rim[0], tint);
        float g = lerp(1, rim[1], tint);
        float b = lerp(1, rim[2], tint);
        // Whole body opaque; the last thin band is only a soft anti-aliased edge.
        float va = (f >= 1.035F) ? 0.0F : alpha;
        GL11.glColor4f(r, g, b, va);
        GL11.glVertex3f(ca * radius * d, sa * radius * d, 0.0F);
    }

    private static void drawRing(float radius, float width, float[] rim, float alpha) {
        if (radius <= 0.0F || width <= 0.0F || alpha <= 0.004F) return;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        float inner = Math.max(0.0F, radius - width);
        for (int i = 0; i <= RING_SEGMENTS; i++) {
            double a = TAU * i / RING_SEGMENTS;
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            // Soft trail inside the ring, then its edge colour at the outer lip.
            GL11.glColor4f(rim[0], rim[1], rim[2], 0.0F);
            GL11.glVertex3f(ca * inner, 0.0F, sa * inner);
            GL11.glColor4f(rim[0], rim[1], rim[2], alpha);
            GL11.glVertex3f(ca * radius, 0.0F, sa * radius);
        }
        GL11.glEnd();

        float front = Math.max(0.06F, width * 0.18F);
        float r0 = Math.max(0.0F, radius - front);
        float wr = rim[0] + (1.0F - rim[0]) * 0.6F;
        float wg = rim[1] + (1.0F - rim[1]) * 0.6F;
        float wb = rim[2] + (1.0F - rim[2]) * 0.6F;
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= RING_SEGMENTS; i++) {
            double a = TAU * i / RING_SEGMENTS;
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            GL11.glColor4f(wr, wg, wb, alpha);
            GL11.glVertex3f(ca * r0, 0.0F, sa * r0);
            GL11.glVertex3f(ca * radius, 0.0F, sa * radius);
        }
        GL11.glEnd();
    }

    private static void drawSparks(float radius, float life, float[] glow, float[] core, int seed) {
        if (life >= 0.62F) return;
        float u = life / 0.62F;
        float alpha = (1.0F - u) * 0.8F;
        int count = 10 + (seed & 3);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        // Soft round motes instead of angular quads. This keeps the silhouette
        // clean and avoids the "triangle shards" look of polygon sparks.
        for (int i = 0; i < count; i++) {
            float h = hash(i * 9.7F + (seed & 1023) * 0.19F);
            float a = i * 2.39996F + h * 0.7F;
            float speed = 1.05F + 0.75F * h;
            float d = radius * (0.4F + speed * easeOutCubic(u));
            float size = Math.max(0.022F, radius * (0.026F + 0.020F * h)) * (1.0F - 0.55F * u);
            float x = (float) Math.cos(a) * d;
            float z = (float) Math.sin(a) * d;
            float y = (float) Math.sin(a * 1.7F + i * 1.3F) * d * .65F;
            drawSoftDot(x, y, z, size, core, glow, alpha);
        }
    }

    /** Additive camera-facing dot with a white centre and a fading halo. */
    private static void drawSoftDot(float x, float y, float z, float size, float[] core, float[] glow, float alpha) {
        GL11.glPushMatrix();
        GL11.glTranslatef(x, y, z);
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1.0F, 0.0F, 0.0F);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(core[0], core[1], core[2], alpha);
        GL11.glVertex3f(0.0F, 0.0F, 0.0F);
        for (int i = 0; i <= 10; i++) {
            double a = TAU * i / 10.0D;
            GL11.glColor4f(glow[0], glow[1], glow[2], 0.0F);
            GL11.glVertex3f((float) Math.cos(a) * size, (float) Math.sin(a) * size, 0.0F);
        }
        GL11.glEnd();
        GL11.glPopMatrix();
    }

    private static void drawFlash(float radius, float[] core, float[] glow, float alpha, float tint) {
        if (radius <= 0.0F || alpha <= 0.004F) return;
        float r = lerp(1.0F, glow[0], tint), g = lerp(1.0F, glow[1], tint), b = lerp(1.0F, glow[2], tint);
        float hr = lerp(1.0F, glow[0], 0.5F + 0.5F * tint);
        float hg = lerp(1.0F, glow[1], 0.5F + 0.5F * tint);
        float hb = lerp(1.0F, glow[2], 0.5F + 0.5F * tint);
        float cr = radius * 0.22F;
        GL11.glPushMatrix();
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1.0F, 0.0F, 0.0F);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(r, g, b, alpha);
        GL11.glVertex3f(0.0F, 0.0F, 0.0F);
        for (int i = 0; i <= FLASH_SEGMENTS; i++) {
            double a = TAU * i / FLASH_SEGMENTS;
            GL11.glColor4f(r, g, b, alpha);
            GL11.glVertex3f((float) Math.cos(a) * cr, (float) Math.sin(a) * cr, 0.0F);
        }
        GL11.glEnd();
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= FLASH_SEGMENTS; i++) {
            double a = TAU * i / FLASH_SEGMENTS;
            GL11.glColor4f(hr, hg, hb, alpha * 0.60F);
            GL11.glVertex3f((float) Math.cos(a) * cr, (float) Math.sin(a) * cr, 0.0F);
            GL11.glColor4f(hr, hg, hb, 0.0F);
            GL11.glVertex3f((float) Math.cos(a) * radius, (float) Math.sin(a) * radius, 0.0F);
        }
        GL11.glEnd();
        GL11.glPopMatrix();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static float easeOutCubic(float x) {
        float u = 1.0F - clamp01(x);
        return 1.0F - u * u * u;
    }

    private static float smoothstep(float x) {
        float t = clamp01(x);
        return t * t * (3.0F - 2.0F * t);
    }

    private static float clamp01(float x) { return Math.max(0.0F, Math.min(1.0F, x)); }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static float hash(float x) {
        float s = (float) Math.sin(x * 12.9898F) * 43758.5453F;
        return s - (float) Math.floor(s);
    }

    private static float[] rgb(int c) {
        return new float[]{((c >> 16) & 255) / 255.0F, ((c >> 8) & 255) / 255.0F, (c & 255) / 255.0F};
    }

    private static boolean isNearWhite(float[] c) {
        return Math.min(c[0], Math.min(c[1], c[2])) > 0.78F;
    }

    private static float[] saturated(float[] c) {
        return new float[]{Math.min(1.0F, c[0] * 1.35F + 0.04F), Math.min(1.0F, c[1] * 1.35F + 0.04F), Math.min(1.0F, c[2] * 1.35F + 0.04F)};
    }
}
