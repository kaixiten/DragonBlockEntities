// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import org.lwjgl.opengl.GL11;
import com.dragonblockentities.client.KiStream.Point;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** A swept, depth-writing surface. Only the light around it is blended. */
final class KiWaveFx {
    private static final int N = 52;
    private static final int CIRCLE = N * 4;
    private static final float[] COS = new float[CIRCLE + 1], SIN = new float[CIRCLE + 1];
    static {
        for (int i = 0; i <= CIRCLE; i++) {
            double a = 2 * Math.PI * (i % CIRCLE) / CIRCLE;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private final float[] deep = new float[3], bright = new float[3];
    private final float[] edge = new float[CIRCLE + 1], jag = new float[CIRCLE + 1];
    private final Ring[] rings = {new Ring(), new Ring()};
    private final Flare launch = new Flare(), headLight = new Flare();

    private void prepare(KiPalette palette) {
        float[] c = palette.rim;
        float peak = Math.max(c[0], Math.max(c[1], c[2]));
        float saturation = peak - Math.min(c[0], Math.min(c[1], c[2]));
        for (int i = 0; i < 3; i++) {
            float shade = i == 1 ? .92F - .38F * saturation : .93F;
            deep[i] = Math.max(0, (c[i] - .47F * (peak - c[i])) * shade);
            bright[i] = .72F * palette.glow[i] + .28F * palette.core[i];
        }
    }

    private static void beginSolid() {
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
    }

    // Return to the light pass. KiRenderState restores the caller's saved GL attributes.
    private static void endSolid() {
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    static float chargeRadius(float width, boolean firstPerson) {
        float radius = Math.max(.24F, Math.min(.91F, width * .94F));
        return firstPerson ? radius * .40F : radius;
    }

    void charge(KiPalette palette, float radius, float progress, float age, float light, int skill) {
        prepare(palette);
        float size = radius * (.12F + .88F * smooth(0, .60F, progress))
            * (1 + .026F * (float) Math.sin(age * .63)) * smooth(0, .10F, progress);
        if (size < .005F) return;
        float[] g = palette.glow;
        float halo = light * palette.glowAlpha;
        KiLight.draw(0, 0, 0, 1.82F * size, g[0], g[1], g[2], .82F * halo);
        GL11.glPushMatrix();
        KiLight.faceCamera();
        GL11.glScalef(size, size, size);
        for (int i = 0; i <= CIRCLE; i++) {
            edge[i] = 1 + .026F * (float) Math.sin(4 * Math.PI * i / CIRCLE + age * .24)
                + .014F * (float) Math.sin(12 * Math.PI * i / CIRCLE - age * .31);
        }
        circle(1.15F, .96F, g, 0, deep, halo);
        beginSolid();
        circle(.96F, .86F, deep, 1, deep, 1);
        circle(.86F, .82F, deep, 1, g, 1);
        circle(.82F, .61F, g, 1, bright, 1);
        circle(.61F, .51F, bright, 1, bright, 1);
        circle(.51F, .47F, bright, 1, palette.core, 1);
        circle(.47F, 0, palette.core, 1, palette.core, 1);
        endSolid();
        GL11.glPopMatrix();
        KiSpill.draw(skill, palette, size, light * KiSpill.charge(progress), age, true);
    }

    private void circle(float a, float b, float[] ca, float aa, float[] cb, float ab) {
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= CIRCLE; i++) {
            color(ca, aa);
            GL11.glVertex2f(COS[i] * edge[i] * a, SIN[i] * edge[i] * a);
            color(cb, ab);
            GL11.glVertex2f(COS[i] * edge[i] * b, SIN[i] * edge[i] * b);
        }
        GL11.glEnd();
    }

    private static float cap(float t) {
        return t >= 1 ? 1 : (float) Math.sqrt(Math.max(0, t * (2 - t)));
    }

    void draw(Point[] path, int last, double eyeX, double eyeY, double eyeZ,
              KiPalette palette, float width, float head, float age, boolean attached,
              KiWaveExit exit, boolean firstPerson, int skill) {
        prepare(palette);
        float length = (float) path[last].distance / width;
        float full = exit.length / width;
        float open = smooth(1, 10, full);
        float power = exit.power;
        float headScale = Math.max(.95F, Math.min(1.45F, head / (width * 3.1F)));
        float root = attached && !firstPerson ? exit.tailInset / width : 0;
        // The head is drawn on a plane facing the eye. A depth-writing shaft
        // extending to the collision point would punch through its far rim.
        int end = last - 1;
        while (end > last / 2 && path[last].distance - path[end].distance < width * 1.50F) end--;
        float tip = width * power * headScale * (firstPerson ? .3F : 1);
        float visibility = path[last].fade * (attached ? smooth(2.8F, 7, full) : 1);
        float inset = Math.min(exit.headInset, 2.25F * tip * (float) Math.sqrt(Math.max(0, visibility)));
        headLight.light(path[last], path[end], inset, eyeX, eyeY, eyeZ, tip * exit.endScale,
            visibility, palette, age, true);
        if (exit.merge >= 1) {
            flare(headLight, true, palette, age);
            return;
        }
        // Stop the solid surface inside the white part of the head. Keep the
        // complete rounded end when the flare is hidden near the camera.
        float cover = smooth(.05F, .45F, headLight.scale / tip);
        float stop = inset / width * cover;
        float capLength = Math.min(length * .45F, headScale * (2.45F - 1.35F * cover));
        for (int i = 0; i <= last; i++) {
            Point p = path[i];
            float u = (float) p.distance / width;
            float toTip = Math.max(0, length - u - stop);
            // Keep the width steady. Moving the entire cross section creates a train of beads.
            float join = attached && !firstPerson ? (1 - smooth(2, 7, u)) * open : 0;
            float nose = (1 - smooth(0, 4, toTip)) * open;
            float swell = 1.04F + .13F * join + .10F * nose * headScale;
            float profile = cap(Math.max(0, u - root) / Math.min(.90F, length * .34F))
                * cap(toTip / capLength);
            // A fading tail tapers geometrically. Never reveal background through
            // the energy or pass the owner's proximity fade into the material.
            float size = width * power * swell * profile * (float) Math.sqrt(p.fade);
            if (firstPerson) {
                // Bound the near radius by the camera's distance from the beam axis.
                double x = p.x - eyeX, y = p.y - eyeY, z = p.z - eyeZ;
                float clearance = (float) Math.sqrt(x * x + y * y + z * z) * p.side;
                size *= smooth(.15F, 3.4F, u) * (.14F + .86F * smooth(.01F, .30F, p.side));
                size = Math.min(size, .68F * clearance + .025F);
            }
            p.radius = size;
            // Fade the moving bands into both white cores, including the
            // raised highlights that sit closer to the eye than the shaft.
            float launchWhite = root > 0 ? 1 - smooth(1.9F, 3.8F, (u - root) / power) : 0;
            float headWhite = cover * (1 - smooth(1.25F, 2.65F, toTip / power / headScale));
            p.coreScale = Math.max(launchWhite, headWhite);
            p.heat = join;
            p.capTint = nose;
            p.halo = p.fade * smooth(.015F, .44F, p.side);
        }

        if (firstPerson && attached) {
            float[] g = palette.glow;
            KiLight.draw(0, 0, 0, .88F * width, g[0], g[1], g[2], .38F * palette.glowAlpha);
        }
        // Draw both halos behind the opaque surface. Adding light over only part
        // of the core leaves a visible disc where the launch flare meets the shaft.
        int start = 1;
        while (start < last / 2 && path[start].distance < width * 2.55F) start++;
        float size = width * power;
        if (attached && !firstPerson) {
            launch.light(path[0], path[start], exit.tailInset, eyeX, eyeY, eyeZ, size,
                path[0].fade, palette, age, false);
        }
        shaft(path,last,palette,width,age,eyeX,eyeY,eyeZ,!firstPerson);

        if (attached && !firstPerson) {
            flare(launch, false, palette, age);
            float glow = launch.alpha * (1 - smooth(2, 11, age));
            KiSpill.draw(skill, palette, 1.16F * launch.scale, glow, age, false);
        }
        flare(headLight, true, palette, age);
    }

    /** Same solid material and moving highlights as the incoming wave. Only
     * the cross-section and detached length change once a palm catches it. */
    void absorb(Point[] path,int last,KiPalette palette,float width,float age,
                double eyeX,double eyeY,double eyeZ) {
        prepare(palette);
        float total=(float)path[last].distance;
        float zone=Math.min(total*.92F,1.9F+width*3.1F);
        for(int i=0;i<=last;i++) {
            Point p=path[i];
            float back=(float)p.distance;
            float pull=smooth(0,zone,total-back);
            float tail=cap(back/Math.max(.001F,Math.min(width*1.3F,total*.14F)));
            p.radius=width*tail*(.065F+.935F*pull);
            p.heat=0;
            p.capTint=0;
            p.coreScale=1-pull;
            p.halo=p.fade*smooth(.015F,.44F,p.side);
        }
        // Only the incoming shaft contracts. Separate flank strokes on a
        // travelling wave would peel away from the shrinking surface.
        shaft(path,last,palette,width,age,eyeX,eyeY,eyeZ,false);
    }

    private void shaft(Point[] path,int last,KiPalette palette,float width,float age,
                       double eyeX,double eyeY,double eyeZ,boolean sideStrokes) {
        halo(path, last, palette);
        beginSolid();
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= last; i++) {
            Ring prev = rings[(i + 1) & 1], ring = rings[i & 1];
            Point p = path[i];
            ring.orient(p, path[Math.max(0, i - 1)], path[Math.min(last, i + 1)], i == 0 ? null : prev,
                eyeX - p.x, eyeY - p.y, eyeZ - p.z);
            surface(ring, p, (float) p.distance / width, age, palette);
            if (i == 0) continue;
            // The seam vertices coincide between strips, so no triangles bridge the rings.
            for (int j = 0; j <= N; j++) {
                int k = j % N;
                prev.emit(k);
                ring.emit(k);
            }
        }
        GL11.glEnd();
        if (sideStrokes) highlights(path, last, width, age, palette, eyeX, eyeY, eyeZ);
        endSolid();
    }

    // Long, asymmetric strokes on the two sides. Each samples the same path
    // as the surface. Neither flank can cross the centre or break the white core.
    private void highlights(Point[] path, int last, float width, float age,
                                   KiPalette colors, double eyeX, double eyeY, double eyeZ) {
        for (int sign = -1; sign <= 1; sign += 2) {
            for (int lane = 0; lane < 3; lane++) {
                float period = 7.3F + lane * 1.97F;
                float travel = age * (1.26F + lane * .25F) + sign * (1.3F + 2.69F * lane);
                // Separate the three surfaces slightly to avoid depth flicker where they overlap.
                float lift = 1.04F + .055F * lane;
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for (int i = 0; i <= last; i++) {
                    Point p = path[i];
                    float pos = ((float) p.distance / width - travel) / period;
                    int index = (int) Math.floor(pos);
                    float k = noise(index * 11 + lane * 197 + sign * 83);
                    float t = Math.min(1, (pos - index) / (.52F + .39F * k));
                    // Collapse the strip between highlights. Suppress sub-pixel details
                    // when the camera is aligned with the beam.
                    float taper = Math.max(0, Math.min(t * 6, 1 - t)) * smooth(.04F, .22F, p.side);
                    float r = lane == 0 ? .83F + .32F * t : lane == 1 ? .53F + .45F * t : .71F + .39F * t;
                    float half = taper * (.08F + .115F * k);
                    float reach = 1 - .64F * Math.max(p.heat, p.capTint);
                    half *= reach * (1 - p.coreScale);
                    float[] tint = lane == 0 ? colors.rim : lane == 1 ? colors.glow : colors.core;
                    color(tint, 1);
                    strokeEdge(p, sign * (r - half), lift, eyeX, eyeY, eyeZ);
                    color(lane == 0 ? deep : tint, 1);
                    strokeEdge(p, sign * (r + half), lift, eyeX, eyeY, eyeZ);
                    // Break this strip before the next stroke, including on sparsely
                    // sampled far sections where the gap is shorter than a sample.
                    if (i < last && path[i + 1].distance / width - travel >= (index + 1) * period) {
                        strokeEdge(p, sign * (r + half), lift, eyeX, eyeY, eyeZ);
                        Point next = path[i + 1];
                        strokeEdge(next, sign * .80F, lift, eyeX, eyeY, eyeZ);
                        strokeEdge(next, sign * .80F, lift, eyeX, eyeY, eyeZ);
                    }
                }
                GL11.glEnd();
            }
        }
    }

    private static void strokeEdge(Point p, double at, float lift, double ex, double ey, double ez) {
        double x = p.x - ex, y = p.y - ey, z = p.z - ez;
        double scale = 1 - Math.min(.36, p.radius / Math.sqrt(.0001 + x*x + y*y + z*z)) * lift;
        double d = at * p.radius;
        GL11.glVertex3d(ex + scale * (x + p.sx * d), ey + scale * (y + p.sy * d), ez + scale * (z + p.sz * d));
    }

    // Local X points into the shaft and local Y across it. This basis is recomputed
    // from the camera ray, including the third-person camera displacement.
    private double xx, xy, xz, yx, yy, yz;

    private static final class Flare {
        double cx, cy, cz, dx, dy, dz, vx, vy, vz;
        float scale, alpha;

        void light(Point tip, Point towards, float inset, double eyeX, double eyeY, double eyeZ,
                   float radius, float visibility, KiPalette colors, float time, boolean front) {
            scale = 0;
            if (radius <= .001F || visibility <= .003F) return;
            dx = towards.x - tip.x; dy = towards.y - tip.y; dz = towards.z - tip.z;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < .00001) return;
            dx /= len; dy /= len; dz /= len;
            cx = tip.x + inset * dx; cy = tip.y + inset * dy; cz = tip.z + inset * dz;
            vx = eyeX - cx; vy = eyeY - cy; vz = eyeZ - cz;
            double dist = Math.sqrt(vx * vx + vy * vy + vz * vz);
            alpha = visibility * smooth(1.08F, 3.45F, (float) (dist / radius));
            if (alpha < .004F) return;
            vx /= dist; vy /= dist; vz /= dist;
            float pulse = 1 + .057F * (float) Math.sin(time * .81F + (front ? 1 : 0));
            scale = radius * (float) Math.sqrt(alpha) * pulse;
            float[] g = colors.glow;
            KiLight.draw(cx, cy, cz, 3.9F * scale, g[0], g[1], g[2], alpha * colors.glowAlpha * .70F);
        }
    }

    private void flare(Flare f, boolean front, KiPalette colors, float time) {
        if (f.scale == 0) return;
        int frame = (int) Math.floor(time * .60F);
        float alpha = f.alpha;
        double vx = f.vx, vy = f.vy, vz = f.vz, dx = f.dx, dy = f.dy, dz = f.dz;
        double dot = vx * dx + vy * dy + vz * dz;
        xx = dx - dot * vx; xy = dy - dot * vy; xz = dz - dot * vz;
        double projected = Math.sqrt(xx * xx + xy * xy + xz * xz);
        if (projected < .0001) {
            // An exactly end-on shot still has a visible circular front.
            if (Math.abs(vy) < .9) { xx = vz; xy = 0; xz = -vx; }
            else { xx = 0; xy = -vz; xz = vy; }
        }
        double norm = Math.sqrt(xx * xx + xy * xy + xz * xz);
        xx /= norm; xy /= norm; xz /= norm;
        yx = vy * xz - vz * xy;
        yy = vz * xx - vx * xz;
        yz = vx * xy - vy * xx;
        float side = smooth(0, 1, (float) projected);
        GL11.glPushMatrix();
        GL11.glTranslated(f.cx, f.cy, f.cz);
        GL11.glScalef(f.scale, f.scale, f.scale);

        int seed = (front ? 811 : 299) + frame * 541;
        float gain = alpha * colors.glowAlpha;
        float[] g = colors.glow;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        for (int i = 0; i <= CIRCLE; i++) {
            float a = 6.2831853F * i / CIRCLE;
            edge[i] = 1 + .100F * (float) Math.sin(a * 3 + time * .43F)
                + .058F * (float) Math.sin(a * 6 - time * .51F)
                + .021F * (float) Math.cos(a * 11 - time * .48F);
            jag[i] = noise(seed + (i % CIRCLE) * 97);
        }
        // Only the outer glow and rays blend. The solid beam already owns the depth here.
        // Keep the leading orb round and wider than the travelling tail.
        // Enlarge the shell only, without scaling the streaks or moving the tip.
        float orb = front ? 1.42F : 1;
        float taper = front ? 0 : side;
        shell(1.85F * orb, taper, g, .33F * gain);
        shell(1.68F * orb, taper, bright, .75F * gain);
        shell(1.53F * orb, taper, deep, 1);
        shell(1.31F * orb, taper, bright, 1);
        shell(1.06F * orb, taper, colors.core, 1);

        // Each triangular stroke starts inside the white mass. The tips point down
        // the path at the emitter, back towards the emitter at the travelling head.
        for (int layer = 0; layer < 3; layer++) {
            GL11.glBegin(GL11.GL_TRIANGLES);
            for (int i = 0; i < CIRCLE; i++) {
                float x = COS[i], y = SIN[i];
                float forward = 1 - side * (1 - smooth(-.82F, .22F, x));
                float k = jag[i], h = jag[(i + 37) % CIRCLE];
                float span = 2.15F + 1.37F * k * k + 1.65F * k * k * k * k;
                float scale = layer == 0 ? 1 : layer == 1 ? .87F : .68F;
                float r = 1 + (span * scale - 1) * forward;
                float dir = x * (1 - .42F * side) + .62F * side;
                float ty = y * r * (.99F + .20F * h);
                float tx = dir * r + .67F * side * (h - .5F);
                float w = (.104F + .15F * h) * (layer == 2 ? .94F : 1);
                float a = forward * alpha;
                if (a <= .025F) continue;
                float[] shade = layer == 0 ? deep : layer == 1 ? g : colors.core;
                color(shade, a);
                vertex((x - y * w) * orb, (y + x * w) * orb);
                vertex((x + y * w) * orb, (y - x * w) * orb);
                color(shade, a * (layer == 0 ? .32F : layer == 1 ? .58F : .96F));
                vertex(tx, ty);
            }
            GL11.glEnd();
        }
        // Two broken arcs wrap the bright shoulder rather than rotating as a solid ring.
        for (int arc = 0; arc < 2; arc++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= 42; i++) {
                float t = i / 42F;
                double a = t * 2.6 + time * .38 + arc * Math.PI;
                float c = (float) Math.cos(a), s = (float) Math.sin(a);
                float wave = (float) Math.sin(t * Math.PI);
                float x = .65F * side;
                float r = 1.55F + .16F * (float) Math.cos(a * 3 - time * .27);
                float u = c * (1 - side * .40F);
                color(g, gain * wave * .95F);
                vertex(x + u * r, s * r);
                color(bright, gain * wave * .72F);
                vertex(x + u * (r + .36F * wave), s * (r + .25F * wave));
            }
            GL11.glEnd();
        }
        GL11.glPopMatrix();
    }

    private void shell(float radius, float side, float[] c, float alpha) {
        color(c, alpha);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        vertex(0, 0);
        for (int i = 0; i <= CIRCLE; i++) {
            float x = COS[i], y = SIN[i];
            float back = Math.max(0, -x) * side;
            float r = radius * edge[i] * (1 + .026F * jag[i]);
            vertex(r * x * (1 + .47F * back), r * y * (1 - .55F * back * back));
        }
        GL11.glEnd();
    }

    private void vertex(float x, float y) {
        GL11.glVertex3d(x * xx + y * yx, x * xy + y * yy, x * xz + y * yz);
    }

    private static float noise(int seed) {
        seed ^= seed >>> 16;
        seed *= 0x7feb352d;
        seed ^= seed >>> 15;
        seed *= 0x846ca68b;
        return ((seed ^ (seed >>> 16)) & 65535) / 65535F;
    }

    private static void halo(Point[] path, int last, KiPalette colors) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int sign = -1; sign <= 1; sign += 2) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= last; i++) {
                Point p = path[i];
                color(colors.glow, p.halo * colors.glowAlpha * .61F);
                offset(p, sign * .85F);
                color(colors.glow, 0);
                offset(p, sign * 1.75F);
            }
            GL11.glEnd();
        }
    }

    private static void offset(Point p, float scale) {
        double d = scale * p.radius;
        GL11.glVertex3d(p.x + d * p.sx, p.y + d * p.sy, p.z + d * p.sz);
    }

    private static void color(float[] c, float a) {
        GL11.glColor4f(c[0], c[1], c[2], a);
    }

    // The core is continuous. Each flank carries its own set of long, tapered
    // highlights, advected by distance along the path rather than sample index.
    private void surface(Ring ring, Point p, float u, float age, KiPalette colors) {
        float upper = flow(u - age * .94F);
        float lower = flow(u - age * 1.10F + 43.2F);
        float join = Math.max(p.heat, p.capTint);
        for (int j = 0; j < N; j++) {
            float x = COS[j * 4], y = SIN[j * 4];
            float streak = x > 0 ? upper : lower;
            float face = Math.max(ring.facing(y, p.radius), Math.abs(y));
            float hot = smooth(.73F, .81F, face + .13F * streak + .15F * join);
            hot += (1 - hot) * p.coreScale;
            float shade = (1 - smooth(.13F, .44F, face)) * (1 - p.coreScale);
            ring.vertex(j, p, x, y, 1 + .028F * streak * x * x);
            ring.paint(j, colors.glow, colors.core, deep, hot, shade);
        }
    }

    private static float flow(float s) {
        double a = Math.sin(.54 * s + .75 * Math.sin(.19 * s));
        double b = Math.sin(.87 * s + .55 * Math.sin(.41 * s));
        return (float) (.57 * a + .32 * b + .11 * Math.sin(1.55 * s));
    }

    /** Only two cross sections are live at once, including for long homing beams. */
    private static final class Ring {
        final double[] x = new double[N], y = new double[N], z = new double[N];
        final float[] r = new float[N], g = new float[N], b = new float[N];
        double sx, sy, sz, bx, by, bz;
        double axial, across, dist2, slope, norm;

        void orient(Point p, Point a, Point b, Ring prev, double vx, double vy, double vz) {
            double tx = b.x - a.x, ty = b.y - a.y, tz = b.z - a.z;
            double len = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (len < 1e-7) {
                tx = p.x - a.x; ty = p.y - a.y; tz = p.z - a.z;
                len = Math.sqrt(tx * tx + ty * ty + tz * tz);
                if (len < 1e-7) { tx = ty = 0; tz = len = 1; }
            }
            tx /= len; ty /= len; tz /= len;
            sx = p.sx; sy = p.sy; sz = p.sz;
            if (sx * sx + sy * sy + sz * sz < .5) {
                // The cross product in KiStream vanishes when viewed exactly end-on.
                if (Math.abs(ty) < .9) { sx = tz; sy = 0; sz = -tx; }
                else { sx = 0; sy = -tz; sz = ty; }
                double n = Math.sqrt(sx * sx + sy * sy + sz * sz);
                sx /= n; sy /= n; sz /= n;
            }
            if (prev != null && sx * prev.sx + sy * prev.sy + sz * prev.sz < 0) {
                sx = -sx; sy = -sy; sz = -sz;
            }
            bx = sy * tz - sz * ty;
            by = sz * tx - sx * tz;
            bz = sx * ty - sy * tx;
            axial = tx * vx + ty * vy + tz * vz;
            across = bx * vx + by * vy + bz * vz;
            dist2 = vx * vx + vy * vy + vz * vz;
            slope = (b.radius - a.radius) / len;
            norm = 1 / Math.sqrt(1 + slope * slope);
        }

        // Include the changing radius in the normal so the rim wraps around the curved ends.
        float facing(float y, float radius) {
            double radial = y * across;
            double distance = Math.sqrt(Math.max(.00001, dist2 + radius * (radius - 2 * radial)));
            return (float) Math.max(0, Math.min(1, (radial - radius - slope * axial) * norm / distance));
        }

        void vertex(int j, Point p, float c, float s, float scale) {
            double radius = p.radius * scale;
            x[j] = p.x + radius * (c * sx + s * bx);
            y[j] = p.y + radius * (c * sy + s * by);
            z[j] = p.z + radius * (c * sz + s * bz);
        }

        void paint(int j, float[] glow, float[] core, float[] deep, float hot, float shade) {
            float light = hot * (1 - shade), mid = (1 - hot) * (1 - shade);
            r[j] = mid * glow[0] + light * core[0] + shade * deep[0];
            g[j] = mid * glow[1] + light * core[1] + shade * deep[1];
            b[j] = mid * glow[2] + light * core[2] + shade * deep[2];
        }

        void emit(int j) {
            GL11.glColor4f(r[j], g[j], b[j], 1);
            GL11.glVertex3d(x[j], y[j], z[j]);
        }
    }
}
