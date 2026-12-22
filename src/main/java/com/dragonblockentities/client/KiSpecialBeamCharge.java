// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** Special Beam Cannon windup. The hand anchor and release are controlled by NPC+. */
final class KiSpecialBeamCharge {
    private static final int RAYS = 40;
    private static final int N = RAYS * 4;
    private static final float[] COS = new float[N + 1], SIN = new float[N + 1];

    // Radius, fraction of the moving fringe, green, blue, opacity. Red is always full.
    private static final float[][] STOPS = {
        {0,     0,    1,    .97F, 1},
        {.55F,  0,    1,    .91F, 1},
        {.84F,  .18F, 1,    .81F, 1},
        {.922F, .80F, 1,    .74F, 1},
        {.951F, 1,    1,    .48F, 1},
        {.984F, 1,    .99F, .12F, 1},
        {1.04F, .85F, .98F, .01F, .74F},
        {1.13F, .48F, .98F, 0,    .39F},
        {1.27F, .18F, 1,    .02F, .12F},
        {1.52F, 0,    1,    .04F, 0}
    };

    static {
        for (int i = 0; i < N; i++) {
            double angle = Math.PI * 2 * i / N;
            COS[i] = (float) Math.cos(angle);
            SIN[i] = (float) Math.sin(angle);
        }
        COS[N] = COS[0];
        SIN[N] = SIN[0];
    }

    // Scratch geometry reused by the client renderer.
    private final float[] fringe = new float[N + 1];
    private final float[] x = new float[13], y = new float[13];
    private final float[] nx = new float[13], ny = new float[13];

    void draw(float radius, float progress, float age, int seed, float light) {
        if (radius < .006F) return;
        float pulse = (float) Math.sin(age * .94F + (seed & 255));
        radius *= 1 + .018F * pulse;
        GL11.glPushMatrix();
        // Draw at unit radius so the glow keeps its smooth profile even
        // while the initial spark is small in world space but close to the eye.
        GL11.glScalef(radius, radius, radius);
        KiLight.draw(0, 0, 0, 2.65F, 1, .98F, .04F,
            light * (.63F + .38F * progress + .07F * pulse));
        KiLight.faceCamera();
        float power = smooth(.22F, .86F, progress);
        if (power * light > .005F) arcs(age, seed, power * light);
        updateFringe(age, seed, power);
        drawCore(light);
        GL11.glPopMatrix();
    }

    // Each small point has its own height and lean. Blend adjacent drawings
    // in tick time so the contour shimmers without rotating like a gear.
    private void updateFringe(float age, int seed, float power) {
        float time = age * .60F;
        int frame = (int) time;
        float mix = smooth(0, 1, time - frame);
        for (int i = 0; i < RAYS; i++) {
            int key = seed * 493 + i * 131 + frame;
            float h = noise(key) * (1 - mix) + noise(key + 1) * mix;
            float peak = (.024F + .16F * h * h) * (.35F + .65F * power);
            int offset = i * 4;
            float lean = noise(seed + i * 17);
            fringe[offset] = .034F * (noise(key + 81) * (1 - mix) + noise(key + 82) * mix - .5F);
            fringe[offset + 1] = peak * (lean < .22F ? 1 : .24F);
            fringe[offset + 2] = peak * (lean < .22F || lean > .78F ? .54F : 1);
            fringe[offset + 3] = peak * (lean > .78F ? 1 : .21F);
        }
        fringe[N] = fringe[0];
    }

    private void drawCore(float light) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(true);
        for (int band = 1; band < STOPS.length; band++) {
            float[] inner = STOPS[band - 1], outer = STOPS[band];
            if (inner[4] == 1 && outer[4] < 1) GL11.glDepthMask(false);
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= N; i++) {
                vertex(i, inner, light);
                vertex(i, outer, light);
            }
            GL11.glEnd();
        }
    }

    private void vertex(int i, float[] stop, float light) {
        float r = stop[0] + stop[1] * fringe[i];
        GL11.glColor4f(1, stop[2], stop[3], stop[4] == 1 ? 1 : stop[4] * light);
        GL11.glVertex3f(r * COS[i], r * SIN[i], 0);
    }

    // Stagger the strikes. Each keeps its own shape until it fades, even
    // when several display frames fall within the same simulation tick.
    private void arcs(float age, int seed, float power) {
        for (int i = 0; i < 5; i++) {
            float clock = age * .24F + i * .39F;
            int cycle = (int) clock;
            float t = clock - cycle;
            float alpha = power * smooth(0, .12F, t) * (1 - smooth(.36F, .86F, t));
            if (alpha < .012F) continue;
            int key = seed * 197 + cycle * 173 + i * 47;
            double start = i * (Math.PI * 2 / 5) + noise(key) * 1.13;
            double sweep = (.40 + .62 * noise(key + 1)) * (i % 2 == 0 ? 1 : -1);
            float reach = .34F + .52F * noise(key + 2);
            for (int j = 0; j <= 12; j++) {
                float f = j / 12F;
                double a = start + f * sweep + .115 * (noise(key + j + 3) - .5);
                float r = .98F + (float) Math.sin(f * 2.65F) * reach
                    + .245F * (noise(key + j + 17) - .5F);
                x[j] = (float) Math.cos(a) * r;
                y[j] = (float) Math.sin(a) * r;
            }
            bolt(12, alpha, 1);
            int fork = 4 + (int) (4 * noise(key + 31));
            float rootX = x[fork], rootY = y[fork];
            for (int j = 0; j <= 5; j++) {
                float side = j == 0 ? 0 : .034F * j + .11F * (noise(key + 32 + j) - .5F);
                if (sweep > 0) side = -side;
                x[j] = rootX * (1 + j * .052F) - rootY * side;
                y[j] = rootY * (1 + j * .052F) + rootX * side;
            }
            bolt(5, alpha * .82F, .68F);
        }
    }

    private void bolt(int steps, float alpha, float scale) {
        // One normal per bend keeps both sides of the tapered light joined.
        for (int j = 0; j <= steps; j++) {
            int prev = Math.max(0, j - 1), next = Math.min(steps, j + 1);
            float dx = x[next] - x[prev], dy = y[next] - y[prev];
            float taper = 1 - smooth(.45F, 1, j / (float) steps);
            float w = scale * taper / (float) Math.sqrt(dx * dx + dy * dy + .00001F);
            nx[j] = -dy * w;
            ny[j] = dx * w;
        }
        for (int side = -1; side <= 1; side += 2) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int j = 0; j <= steps; j++) {
                GL11.glColor4f(.07F, .49F, 1, 0);
                GL11.glVertex3f(x[j] + side * nx[j] * .094F, y[j] + side * ny[j] * .094F, 0);
                GL11.glColor4f(.16F, .65F, 1, .76F * alpha);
                GL11.glVertex3f(x[j], y[j], 0);
            }
            GL11.glEnd();
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int j = 0; j <= steps; j++) {
                GL11.glColor4f(.28F, .83F, 1, 0);
                GL11.glVertex3f(x[j] + side * nx[j] * .024F, y[j] + side * ny[j] * .024F, 0);
                GL11.glColor4f(.96F, 1, 1, alpha);
                GL11.glVertex3f(x[j], y[j], 0);
            }
            GL11.glEnd();
        }
    }

    private static float noise(int key) {
        int h = key * 0x9e3779b9;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        return ((h ^ (h >>> 15)) & 0xffffff) / 16777216F;
    }
}
