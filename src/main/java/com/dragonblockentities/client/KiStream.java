// Ported from TenKiVisuals 1.2.0-preview.7 (ten).
package com.dragonblockentities.client;

import com.dragonblockentities.entity.KiRain;
import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/**
 * Radius-space shading along a 3D path. The cross section is projected onto the plane
 * facing the eye at each sample, so its colour bands are continuous through bends.
 * Scratch storage belongs to the renderer, never to an entity or its trail list.
 */
final class KiStream {
    enum Kind { WAVE, LASER, COMET, SPIRAL }

    static final class Point {
        double x, y, z, distance;
        float fade;
        double sx, sy, sz;
        float radius, heat, ripple, side, halo, capTint, coreScale;
    }

    private static Point[] pool(int count) {
        Point[] points = new Point[count];
        for (int i = 0; i < count; i++) points[i] = new Point();
        return points;
    }

    private final Point[] path = pool(258);
    private final Point[] rows = pool(257);
    private int count;
    private double eyeX, eyeY, eyeZ;

    void begin(double camX, double camY, double camZ) {
        count = 0;
        eyeX = camX;
        eyeY = camY;
        eyeZ = camZ;
    }

    void add(double x, double y, double z, float fade) {
        if (count >= path.length || !Double.isFinite(x + y + z)) return;
        double distance = 0;
        if (count > 0) {
            Point a = path[count - 1];
            double dx = x - a.x, dy = y - a.y, dz = z - a.z;
            double step = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (step < .0001 || !Double.isFinite(step)) return;
            distance = a.distance + step;
        }
        Point p = path[count++];
        p.x = x;
        p.y = y;
        p.z = z;
        p.distance = distance;
        p.fade = fade;
    }

    double length() {
        return count < 2 ? 0 : path[count - 1].distance;
    }

    // Both wave styles consume the same interpolated NPC+ path. No extra entity history.
    private int sample(int i, int segment, double s, float width, float alpha) {
        while (segment < count - 1 && path[segment].distance < s) segment++;
        Point a = path[segment - 1], b = path[segment], p = rows[i];
        double t = (s - a.distance) / (b.distance - a.distance);
        p.x = a.x + t * (b.x - a.x);
        p.y = a.y + t * (b.y - a.y);
        p.z = a.z + t * (b.z - a.z);
        p.distance = s;
        p.radius = width;
        p.fade = alpha * (float) (a.fade + t * (b.fade - a.fade));
        return segment;
    }

    void drawWave(KiWaveFx wave, KiPalette colors, float width, float head, float age,
                  boolean attached, KiWaveExit exit, boolean firstPerson, int skill) {
        double length = length();
        if (width < .001F) return;
        // On release the interpolated head may still coincide with the hand for one frame.
        if (length < .001) {
            if (attached && count > 0 && exit.cut == 0) {
                wave.charge(colors, KiWaveFx.chargeRadius(width, firstPerson), 1, age, 1, skill);
            }
            return;
        }
        // Hold enough samples near both ends even on 200-block beams. The centre
        // can use wider spacing without stretching the shoulder or flattening the tip.
        int last = Math.max(12, Math.min(rows.length - 1, (int) Math.ceil(length / (width * .23))));
        double start = Math.min(length * .32, width * 18.0);
        double finish = Math.min(length * .12, width * 5.0);
        int first = Math.max(1, (int) Math.round(last * .32));
        int end = last - Math.max(1, (int) Math.round(last * .12));
        int segment = 1;
        for (int i = 0; i <= last; i++) {
            double s = i <= first ? start * i / first : i >= end ? length - finish * (last - i) / (last - end)
                : start + (length - start - finish) * (i - first) / (end - first);
            segment = sample(i, segment, s, width, 1);
        }
        for (int i = 0; i <= last; i++) {
            orient(rows[i], rows[Math.max(0, i - 1)], rows[Math.min(last, i + 1)], i);
        }
        wave.draw(rows, last, eyeX, eyeY, eyeZ, colors, width, head, age, attached, exit, firstPerson, skill);
    }

    // Move the electric/spiral filaments onto the same arc as the beam.
    // Rotate their radial offsets into the local normal plane, including vertical bends.
    void follow(com.dragonblockentities.entity.DbeKiWave wave,net.minecraft.util.Vec3 dir,
                double cut,double length) {
        net.minecraft.util.Vec3 start=wave.offset(cut);
        for(int i=0;i<count;i++) {
            Point p=path[i];
            double s=Math.max(0,Math.min(length,dir.xCoord*p.x+dir.yCoord*p.y+dir.zCoord*p.z));
            net.minecraft.util.Vec3 center=wave.offset(cut+s), b=wave.tangent(cut+s);
            double x=p.x-s*dir.xCoord, y=p.y-s*dir.yCoord, z=p.z-s*dir.zCoord;
            double k=(x*b.xCoord+y*b.yCoord+z*b.zCoord)/Math.max(.01,1+dir.dotProduct(b));
            p.x=center.xCoord-start.xCoord+x-k*(dir.xCoord+b.xCoord);
            p.y=center.yCoord-start.yCoord+y-k*(dir.yCoord+b.yCoord);
            p.z=center.zCoord-start.zCoord+z-k*(dir.zCoord+b.zCoord);
            if(i>0){
                Point a=path[i-1];
                x=p.x-a.x;y=p.y-a.y;z=p.z-a.z;
                p.distance=a.distance+Math.sqrt(x*x+y*y+z*z);
            }
        }
    }

    void drawIntake(KiWaveFx material, KiPalette palette,float width,float age) {
        double length=length();
        if(length<.02 || width<.009f)return;
        int last=Math.max(30,Math.min(rows.length-1,(int)Math.ceil(length/(width*.24))));
        double tail=Math.min(length*.17,width*1.6), tip=Math.min(length*.6,2+width*4);
        int from=last/8, to=last*2/3, segment=1;
        for(int i=0;i<=last;i++) {
            double s=i<=from ? tail*i/from : i>=to ? length-tip*(last-i)/(last-to)
                    : tail+(length-tail-tip)*(i-from)/(to-from);
            segment=sample(i,segment,s,width,1);
        }
        for(int i=0;i<=last;i++)
            orient(rows[i],rows[Math.max(0,i-1)],rows[Math.min(last,i+1)],i);
        material.absorb(rows,last,palette,width,age,eyeX,eyeY,eyeZ);
    }

    // Hermite interpolation by travel distance. The tip and every recorded
    // world position stay fixed. This only smooths the rendered tail.
    private void arcSample(Point p, int segment) {
        if (count < 3) return;
        Point a = path[segment - 1], b = path[segment];
        Point prev = path[Math.max(0, segment - 2)], next = path[Math.min(count - 1, segment + 1)];
        double span = b.distance - a.distance, u = (p.distance - a.distance) / span;
        double start = u*(1-u)*(1-u), end = u*u*(u-1);
        double va = start * span / (b.distance - prev.distance);
        double vb = end * span / (next.distance - a.distance);
        p.x += va*(b.x-prev.x) + vb*(next.x-a.x) - (start+end)*(b.x-a.x);
        p.y += va*(b.y-prev.y) + vb*(next.y-a.y) - (start+end)*(b.y-a.y);
        p.z += va*(b.z-prev.z) + vb*(next.z-a.z) - (start+end)*(b.z-a.z);
    }

    /** The recorded path owns the white core. Two shorter, finer threads flare
     * out in world space then taper back toward it without adding hitboxes. */
    void drawRain(KiRain.Trace trace, double hx, double hy, double hz, float radius, int seed, float partial) {
        if (trace == null || trace.size() == 0) return;
        int n = trace.size();
        double dx = hx-trace.x(n-1), dy = hy-trace.y(n-1), dz = hz-trace.z(n-1);
        if (dx*dx+dy*dy+dz*dz > 64) return;
        for (int i=0; i<n; i++) add(trace.x(i)-hx,trace.y(i)-hy,trace.z(i)-hz,1);
        add(0,0,0,1);
        double total = length();
        if (total < .56) return;
        // The core collapses after the throw. Let the tail travel down the
        // recorded curve rather than leaving a fixed point behind the caster.
        double age = n - 1 + partial;
        double start = total*.71*smooth(2.8F,10.6F,(float)age);
        float gain = smooth(.56F,1.63F,(float)total);

        Point base = path[0];
        double flat = Math.hypot(base.x,base.z);
        double sideX = flat > 1e-6 ? -base.z/flat : 1;
        double sideZ = flat > 1e-6 ? base.x/flat : 0;
        float flow = (seed & 255) * 2.399963F;
        // Keep even nearly head-on paths visible. The two glints stop short of
        // the actual target, so the white tip remains the only point of contact.
        for (int ray=-1; ray<=1; ray++) {
            boolean main = ray==0;
            double a = flow + (ray > 0 ? 2.72 : 0);
            double wave = Math.sin(a);
            double end = main ? total : total-(total-start)*(.16-.118*wave);
            double length = end-start;
            double side = main ? 0 : Math.cos(a)*.82;
            double lift = main ? 0 : wave*.85;
            float width = radius*(main ? .44F : .174F) * (1+.12F*(float)wave);
            int steps = Math.max(6, Math.min(main ? 44 : 30, (int)Math.ceil(length*2.2)));
            int segment = 1;
            double cap = Math.min(length*.26, main ? 1.04 : .58);
            int last = steps + 4;
            for (int i=0; i<=last; i++) {
                double s = i<=steps ? start+(length-cap)*i/steps : end - (last-i)*cap*.25;
                segment = sample(i,segment,s,width,1);
                Point p = rows[i];
                arcSample(p, segment);
                float u = (float)((s-start)/length);
                double offset = Math.min(1,s*.16)*(.36 + .64*Math.sin(2.95*s/total));
                p.x += sideX*side*offset;
                p.y += lift*offset;
                p.z += sideZ*side*offset;
                float tail = smooth(0,.41F,u);
                float tip = (float)Math.min(1,(end-s)/cap);
                float front = 1 - smooth(.5F,3.5F,(float)(end-s));
                p.radius *= (.08F+.92F*tail) * (.48F+.52F*u+.47F*front) * tip;
                p.fade = gain*tail*(main ? 1 : .82F) * (.88F+.12F*front);
            }
            for (int i=0; i<=last; i++) {
                Point p=rows[i];
                orient(p, rows[Math.max(0,i-1)], rows[Math.min(last,i+1)], i);
                p.fade *= .23F+.77F*smooth(.03F,.36F,p.side);
            }
            KiRainFx.ray(rows,last,main);
        }
    }

    void draw(Kind kind, KiPalette palette, float width, float headRadius, float age,
              float alpha, boolean anchored) {
        double length = length();
        if (length < .001 || width <= .001F || alpha <= .004F) return;
        boolean wave = kind == Kind.WAVE, comet = kind == Kind.COMET, spiral = kind == Kind.SPIRAL;
        boolean laser = kind == Kind.LASER;
        float swell = wave ? smooth(.3F, 1.8F, (float) length) : 0;
        float head = width * (1 + swell * (Math.max(1.30F, Math.min(1.6F, headRadius / width)) - 1));
        // Reserve samples for the rounded front even on a very long, thin wave.
        double cap = wave ? Math.min(length * .8, head * 2.6) : 0;
        int extra = wave ? 18 : 0;
        int steps = comet ? 16 : spiral ? Math.min(rows.length - 1, count - 1) :
            Math.max(4, Math.min(wave ? 192 : 96, (int) Math.ceil((length - cap) / (width * .54))));
        int last = steps + extra;
        int segment = 1;
        for (int i = 0; i <= last; i++) {
            double s = i <= steps ? (length - cap) * i / steps
                : length - cap + cap * Math.sin((i - steps) * Math.PI * .5 / extra);
            if (spiral) s = path[i * (count - 1) / steps].distance;
            segment = sample(i, segment, s, width, alpha);
            Point p = rows[i];
            float axis = (float) (s / width);
            float flow = axis - age * (wave ? .64F : 1.06F);
            float pulse = smooth(.36F, 1, (float) Math.cos(flow * .50F));
            float root = anchored && wave ? 1 - smooth(0, 2.2F, axis) : 0;
            p.ripple = (float) Math.sin(flow * .91F + .6F * Math.sin(flow * .35F));
            p.heat = .55F * root + .23F * pulse;
            p.radius = width;
            p.capTint = 0;
            p.coreScale = 1;
            p.halo = 1;
            if (wave) {
                float back = (float) Math.max(0, (length - s) / cap);
                float h = 1 - smooth(.38F, 1, back);
                float r = width + (head - width) * h;
                if (back < .38F) {
                    float d = 1 - back / .38F;
                    r *= (float) Math.sqrt(Math.max(0, 1 - d * d));
                }
                p.radius = r * (1 + (.11F * pulse + .038F * p.ripple) * (1 - h) - .18F * root);
                p.heat += .16F * h;
                float front = 1 - smooth(.10F, .36F, back);
                p.coreScale = (float) Math.sqrt(1 - front * front);
                p.capTint = 1 - smooth(.065F, .155F, back);
                p.halo = smooth(0, .90F, axis) * smooth(0, .58F, back);
                if (anchored) p.fade *= smooth(0, .90F, axis);
                if (!anchored) p.radius *= .35F + .65F * smooth(0, .35F, (float) (s / length));
            } else if (comet) {
                float u = (float) (s / length);
                p.radius *= .98F * (float) Math.pow(u, .72);
                // Finish inside the opaque core so a trail cannot leave a cut across a translucent rim.
                p.radius *= 1 - .60F * smooth(.77F, 1, u);
                p.fade *= u * .84F * (1 - smooth(.83F, 1, u));
                p.halo = 1 - smooth(.62F, 1, u);
            } else if (!spiral) {
                p.fade *= smooth(0, 1.35F, axis);
            }
        }

        for (int i = 0; i <= last; i++) {
            orient(rows[i], rows[Math.max(0, i - 1)], rows[Math.min(last, i + 1)], i);
        }
        // Foreshortened ribbons need less light. The laser has its own solid
        // cylinder below, so these fades apply only to its halo.
        float tipAlpha = rows[last].fade;
        if (!spiral) {
            for (int i = 0; i <= last; i++) {
                Point p = rows[i];
                float view = smooth(.035F, .63F, p.side);
                p.fade *= .055F + .945F * view;
                p.halo *= view;
            }
        }
        if (wave) {
            Point capCenter = rows[last - 10];
            float[] g = palette.glow;
            KiLight.draw(capCenter.x, capCenter.y, capCenter.z, head * 2.15F,
                g[0], g[1], g[2], capCenter.fade * palette.glowAlpha * .79F * swell);
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        // A continuous halo with its peak at the edge of the coloured mantle.
        for (int side = -1; side <= 1; side += 2) {
            band(last, side, .45F, 1, .13F, .56F, palette.glow, palette.glowAlpha);
            band(last, side, 1, 1.45F, .56F, .17F, palette.glow, palette.glowAlpha);
            band(last, side, 1.45F, wave ? 2.25F : 2.5F, .17F, 0, palette.glow, palette.glowAlpha);
        }
        if (laser && count==2) {
            laserBody(rows[0], rows[last], width, palette);
            return;
        }
        if (wave || laser) GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        float core = wave ? .48F : comet ? .26F : .57F;
        for (int side = -1; side <= 1; side += 2) {
            for (int layer = 0; layer < 4; layer++) {
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for (int i = 0; i <= last; i++) {
                    Point p = rows[i];
                    body(p, palette, side, core, layer);
                    body(p, palette, side, core, layer + 1);
                }
                GL11.glEnd();
            }
        }
        if (wave) {
            // Narrow filaments ride the pulse, breaking at its trough. Both sides move forward.
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            for (int side = -1; side <= 1; side += 2) {
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for (int i = 0; i <= last; i++) {
                    Point p = rows[i];
                    float f = smooth(-.2F, .85F, side * p.ripple) * p.coreScale;
                    float d = .72F + .07F * p.ripple;
                    color(palette.core, p.fade * f * .48F * palette.edgeAlpha);
                    vertex(p, side * d);
                    color(palette.glow, 0);
                    vertex(p, side * (d + .17F * f));
                }
                GL11.glEnd();
            }
            Point tip = rows[last];
            float endOn = 1 - smooth(.10F, .68F, tip.side);
            if (endOn > .01F && swell > 0) {
                // End-on, the projected cross sections collapse. Fill only that missing cap.
                GL11.glPushMatrix();
                GL11.glTranslated(tip.x, tip.y, tip.z);
                KiOrbCard.draw(head, palette, age, tipAlpha * endOn * swell, 0, 0, false, 0);
                GL11.glPopMatrix();
            }
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    // A straight shot needs only two rings. The central line stays lit even when
    // the projected ribbon has zero width and the camera looks straight down it.
    private static void laserBody(Point a, Point b, float width, KiPalette colors) {
        double tx = b.x - a.x, ty = b.y - a.y, tz = b.z - a.z;
        double length = Math.sqrt(tx * tx + ty * ty + tz * tz);
        tx /= length; ty /= length; tz /= length;
        double sx = a.sx, sy = a.sy, sz = a.sz;
        if (sx * sx + sy * sy + sz * sz < .5) {
            if (Math.abs(ty) < .9) { sx = tz; sy = 0; sz = -tx; }
            else { sx = 0; sy = -tz; sz = ty; }
            double norm = Math.sqrt(sx * sx + sy * sy + sz * sz);
            sx /= norm; sy /= norm; sz /= norm;
        }
        double bx = sy * tz - sz * ty, by = sz * tx - sx * tz, bz = sx * ty - sy * tx;
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        final int sides = 32;
        // The first pass draws the shaft. The two fans close it at the emitter and tip.
        for (int pass = 0; pass < 3; pass++) {
            GL11.glBegin(pass == 0 ? GL11.GL_TRIANGLE_STRIP : GL11.GL_TRIANGLE_FAN);
            if (pass != 0) {
                Point center = pass == 1 ? a : b;
                color(colors.core, 1);
                GL11.glVertex3d(center.x, center.y, center.z);
            }
            for (int i = 0; i <= sides; i++) {
                double angle = (i % sides) * (2 * Math.PI / sides);
                float u = (float) Math.cos(angle), v = (float) Math.sin(angle);
                double x = width * (sx * u + bx * v);
                double y = width * (sy * u + by * v);
                double z = width * (sz * u + bz * v);
                float edge = pass == 0 ? smooth(.62F, .96F, Math.abs(u)) : .55F;
                float[] c = colors.core, r = colors.rim;
                GL11.glColor4f(c[0] + (r[0] - c[0]) * edge,
                    c[1] + (r[1] - c[1]) * edge, c[2] + (r[2] - c[2]) * edge, 1);
                if (pass != 2) GL11.glVertex3d(a.x + x, a.y + y, a.z + z);
                if (pass != 1) GL11.glVertex3d(b.x + x, b.y + y, b.z + z);
            }
            GL11.glEnd();
        }
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDepthMask(false);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void orient(Point p, Point a, Point b, int index) {
        double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
        double vx = eyeX - p.x, vy = eyeY - p.y, vz = eyeZ - p.z;
        double sx = dy * vz - dz * vy, sy = dz * vx - dx * vz, sz = dx * vy - dy * vx;
        double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
        double dist = Math.sqrt(vx * vx + vy * vy + vz * vz);
        double scale = dist * Math.sqrt(dx * dx + dy * dy + dz * dz);
        p.side = (float) Math.min(1, len / Math.max(.000001, scale));
        p.fade *= smooth(.15F, Math.max(.65F, 1.65F * p.radius), (float) dist);
        if (len < 1e-7) {
            p.sx = p.sy = p.sz = 0;
            return;
        }
        // Keep corners on the same side when the curve crosses the line of sight.
        if (index > 0 && a.sx * sx + a.sy * sy + a.sz * sz < 0) len = -len;
        p.sx = sx / len;
        p.sy = sy / len;
        p.sz = sz / len;
    }

    private void band(int last, int side, float from, float to, float a, float b, float[] color, float gain) {
        if (gain <= .001F) return;
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= last; i++) {
            Point p = rows[i];
            float brightness = gain * p.fade * p.halo * (.84F + .16F * p.ripple);
            color(color, brightness * a);
            vertex(p, side * from);
            color(color, brightness * b);
            vertex(p, side * to);
        }
        GL11.glEnd();
    }

    private static void body(Point p, KiPalette palette, int side, float core, int layer) {
        float[] c = palette.core, r = palette.rim;
        if (layer <= 1) {
            float f = p.capTint;
            GL11.glColor4f(c[0] + (r[0] - c[0]) * f, c[1] + (r[1] - c[1]) * f,
                c[2] + (r[2] - c[2]) * f, (palette.innerAlpha + (palette.edgeAlpha - palette.innerAlpha) * f) * p.fade);
            vertex(p, layer * side * (core + .045F * p.ripple) * p.coreScale);
            return;
        }
        float heat = layer == 2 ? .24F + .70F * p.heat : .18F * p.heat;
        heat *= 1 - p.capTint;
        float opacity = layer == 2 ? .97F : layer == 3 ? .81F : 0;
        float alpha = palette.edgeAlpha;
        if (layer == 2) alpha += .45F * (palette.innerAlpha - alpha);
        GL11.glColor4f(r[0] + (c[0] - r[0]) * heat, r[1] + (c[1] - r[1]) * heat,
            r[2] + (c[2] - r[2]) * heat, opacity * p.fade * alpha);
        vertex(p, side * (layer == 2 ? core * p.coreScale + .15F : layer == 3 ? .93F : 1.06F));
    }

    private static void color(float[] c, float alpha) {
        GL11.glColor4f(c[0], c[1], c[2], alpha);
    }

    private static void vertex(Point p, float offset) {
        double d = p.radius * offset;
        GL11.glVertex3d(p.x + d * p.sx, p.y + d * p.sy, p.z + d * p.sz);
    }
}
