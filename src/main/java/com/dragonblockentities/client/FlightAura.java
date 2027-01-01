package com.dragonblockentities.client;

import com.dragonblockentities.entity.AuraStyle;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/** The head leads along -Z. Flame tips travel aft along +Z in the fighter's local frame. */
final class FlightAura {
    private static final int SIDES = 10, BOW_ROWS = 5, ROWS = 11, COLS = 4;
    private static final double TAU = 2 * Math.PI, RADIUS = 1.22, NOSE = 1.63;
    private static final int RIM_STEPS = 144;
    private static final Rim PREV = new Rim(), NEXT = new Rim();
    private static final Row A = new Row(), B = new Row();

    private static final double[] FALLOFF = new double[COLS + 1];

    private static final Arc[] ARC = new Arc[ROWS + 1];

    static {
        for (int i = 0; i <= ROWS; i++) ARC[i] = new Arc(i);
        for (int col = 0; col <= COLS; col++) {
            double u = (double) col / COLS;
            FALLOFF[col] = Math.sin(Math.PI * u);
        }
    }

    private FlightAura() {}

    static void draw(DbeMobEntity mob, float yaw, float partial, float power, FormAura aura) {
        double time = mob.ticksExisted + partial + (mob.getEntityId() & 31);
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(0, 1.16, -.15);
            GL11.glRotatef((float)Math.toDegrees(mob.flightSlope(partial)), 1, 0, 0);
            aimRim(RenderManager.renderPosX - mob.lastTickPosX - (mob.posX - mob.lastTickPosX) * partial,
                RenderManager.renderPosY - mob.lastTickPosY - (mob.posY - mob.lastTickPosY) * partial - mob.height * .6,
                RenderManager.renderPosZ - mob.lastTickPosZ - (mob.posZ - mob.lastTickPosZ) * partial,
                yaw, mob.flightSlope(partial));
            if (aura.sizeFactor != 1) GL11.glScalef(aura.sizeFactor, aura.sizeFactor, aura.sizeFactor);
            // Keep the same cross-fade as the upright power-up, even on a form change.
            float cool = aura.coolCore();
            if (aura.mix < 1) drawStyle(aura.tint, aura.core, aura.from, time, power, 1 - aura.mix, aura.white, cool);
            if (aura.mix > 0) drawStyle(aura.tint, aura.core, aura.to, time, power, aura.mix, aura.white, cool);
        }
    }

    static void drawPlayer(double x, double y, double z, float yaw, double slope, double time,
                           AuraStyle style, int tint, int core) {
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
            GL11.glRotatef(180 - yaw, 0, 1, 0);
            GL11.glRotatef((float)Math.toDegrees(slope), 1, 0, 0);
            // The local player's interpolated position is also the scene origin.
            // Use the camera offset to keep the rim facing the third-person view.
            double cx = ActiveRenderInfo.objectX - x, cy = ActiveRenderInfo.objectY - y;
            double cz = ActiveRenderInfo.objectZ - z;
            double rear = aimRim(cx, cy, cz, yaw, slope);
            // In the chase camera a full-length wake would run through the
            // lens. Foreshorten only as the viewer enters the wake.
            double distance = Math.sqrt(cx*cx + cy*cy + cz*cz);
            double near = Math.min(1, Math.max(0, (7 - distance) / 3));
            double overlap = near * Math.min(1, Math.max(0, (rear / Math.max(.01, distance) - .48) * 2));
            GL11.glScaled(1 - .12*overlap, 1 - .12*overlap, 1 - .58*overlap);
            drawStyle(tint, core, style, time, 1, (float)(1 - .25*overlap), 0, 0);
        }
    }

    private static void drawStyle(int primary, int secondary, AuraStyle style,
                                  double time, float power, float weight, float white, float cool) {
        if (power * weight < .005f) return;
        int tint = style == AuraStyle.BASE ? primary : style.color;
        int light = style == AuraStyle.BASE ? secondary : style.accent;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        boolean instinct = style == AuraStyle.ULTRA_INSTINCT || style == AuraStyle.SIGN;
        float pearl = style != AuraStyle.BASE ? 0 : tint == 0xFFFFFF && light == 0xFFFFFF ? 1 : white;
        float body = weight * (1 - .46f * pearl);
        sweep(time, tint, power, body * (instinct ? 1.46f : 1), false);
        float opaque = style == AuraStyle.BASE ? Math.max(pearl, cool) : 1;
        if (opaque > 0) {
            sweep(time, light, power, body * opaque, true);
        }
        if (opaque < 1) {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            sweep(time, light, power, body * .57f * (1 - opaque), true);
        }

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        int edge = style == AuraStyle.BASE ? tint : style.color;
        int accent = style == AuraStyle.BASE ? light : style.accent;
        int hot = style == AuraStyle.FRIEZA_BLACK ? accent : FormAura.blendRGB(accent, 0xFFFFFF, .84);
        // Keep negative space between white streaks, even over a bright sky.
        drawWake(time, power, body, edge, accent, hot);
        drawRim(time, power * weight, FormAura.blendRGB(edge, 0xC9C9C9, pearl), accent, hot);
    }

    private static void sweep(double time, int color, float power, float weight, boolean inner) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i = 0; i < SIDES; i++) {
            double angle = i * TAU / SIDES + (inner ? .24 : 0);
            double phase = i * 2.4 + (inner ? 1.2 : 0);
            double wave = Math.sin(.44 * time + phase);
            double length = (inner ? 2.82 : 3.76) + .50 * wave + .32 * Math.cos(phase * 4);
            double radius = (inner ? .91 : 1.15) + .056 * Math.sin(phase * 3 - .42 * time);
            double strength = (inner ? 121 : 175) * power * weight;
            face(t, angle, radius, length * (.61 + .39 * power), time, phase, color, strength);
        }
        t.draw();
    }

    // A short curved bow opens around the shoulders. Each flame has its own moving
    // tip and a wave of light travelling from the shoulders into the wake.
    private static void face(Tessellator t, double angle, double radius, double length, double time,
                             double phase, int color, double strength) {
        Row prev = A, next = B;
        for (int row = 0; row <= ROWS; row++) {
            Arc arc = ARC[row];
            double pulse = Math.cos(arc.f * 12 - time * .90 + phase);
            double r = radius * arc.radius * (1 + arc.tail * (.28 + .14 * pulse));
            double bend = angle + arc.bend * Math.sin(arc.f * 6 - time * .41 + phase);
            double opacity = strength * arc.rise * arc.fade * (.82 + .18 * pulse);
            next.z = arc.depth + length * arc.tail;
            for (int col = 0; col <= COLS; col++) {
                double a = bend + arc.offset[col];
                next.x[col] = r * Math.cos(a);
                next.y[col] = r * Math.sin(a);
                next.alpha[col] = (int)(opacity * FALLOFF[col]);
            }
            if (row > 0) {
                for (int k = 0; k < COLS; k++) {
                    prev.vertex(t, k, color);
                    prev.vertex(t, k + 1, color);
                    next.vertex(t, k + 1, color);
                    next.vertex(t, k, color);
                }
            }
            Row temp = prev;
            prev = next;
            next = temp;
        }
    }

    /** Only the rest shape is static. Pulse, length and camera-facing motion stay continuous. */
    private static final class Arc {
        final double tail, f, radius, bend, rise, fade, depth;
        final double[] offset = new double[COLS + 1];

        Arc(int row) {
            double bow = Math.min(1, (double) row / BOW_ROWS);
            tail = Math.max(0, (double)(row - BOW_ROWS) / (ROWS - BOW_ROWS));
            f = .30 * bow + .70 * tail;
            radius = Math.sin(bow * Math.PI / 2);
            bend = .065 + .105 * tail;
            rise = Math.min(1, 4 * f);
            fade = 1 - tail * tail;
            depth = -NOSE * Math.cos(bow * Math.PI / 2);
            double width = 1.12 - 1.07 * tail * tail;
            for (int col = 0; col <= COLS; col++) offset[col] = ((double)col / COLS - .5) * width;
        }
    }

    private static final class Row {
        final double[] x = new double[COLS + 1], y = new double[COLS + 1];
        final int[] alpha = new int[COLS + 1];
        double z;

        void vertex(Tessellator t, int i, int color) {
            t.setColorRGBA_I(color, alpha[i]);
            t.addVertex(x[i], y[i], z);
        }
    }

    // Work in the ellipsoid's unit sphere. Its visible edge is the circle normal to
    // the local sight line. This keeps the centre open even when seen head on.
    private static double ax, ay, bx, by, bz;

    private static double aimRim(double dx, double dy, double dz, float yaw, double pitch) {
        double a = Math.toRadians(yaw);
        double x = -dx * Math.cos(a) - dz * Math.sin(a);
        double forward = dx * Math.sin(a) - dz * Math.cos(a);
        double y = dy * Math.cos(pitch) + forward * Math.sin(pitch);
        double rear = forward * Math.cos(pitch) - dy * Math.sin(pitch);
        double z = rear * RADIUS / NOSE;
        double side = Math.sqrt(x*x + y*y);
        double len = Math.max(.001, Math.sqrt(side*side + z*z));
        ax = side < .001 ? 1 : -y / side;
        ay = side < .001 ? 0 : x / side;
        bx = ay * z / len;
        by = -ax * z / len;
        bz = -side / len;
        return rear;
    }

    private static final class Rim {
        final double[] x = new double[7], y = new double[7], z = new double[7];
        final int[] rgb = new int[7], alpha = new int[7];

        void set(int k, double u, double v, double w, double radius, double drift, int color, double opacity) {
            x[k] = u * radius * RADIUS;
            y[k] = v * radius * RADIUS;
            z[k] = w * radius * NOSE + drift;
            rgb[k] = color;
            alpha[k] = (int) opacity;
        }

        void vertex(Tessellator t, int k) {
            t.setColorRGBA_I(rgb[k], alpha[k]);
            t.addVertex(x[k], y[k], z[k]);
        }
    }

    private static void drawRim(double time, double strength, int edge, int accent, int hot) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        Rim prev = PREV, next = NEXT;
        for (int i = 0; i <= RIM_STEPS; i++) {
            double a = i * TAU / RIM_STEPS;
            double cos = Math.cos(a), sin = Math.sin(a);
            double x = ax * cos + bx * sin;
            double y = ay * cos + by * sin;
            double z = bz * sin;
            double wave = Math.sin(17*x + 11*y + 23*z - .74*time);
            double curl = Math.sin(9*x - 13*y - 8*z + .46*time);
            double tooth = Math.max(0, Math.sin(38*x - 29*y + 34*z - 1.13*time + 2*curl));
            double spike = tooth * tooth * (.18 + .08*wave + .064*curl) * (1 + .54*z);
            double eddy = Math.sin(66*x + 53*y + 73*z - 1.21*time);
            double r = 1.01 + .029*wave + .033*curl + .034*tooth + .021*eddy;
            double fade = Math.max(0, Math.min(1, 1.04 - 1.55*z + .19*wave + .18*curl));
            double opacity = strength * fade;
            double drift = spike * (2.10 + .86*curl) * (1 + .86*z) + Math.max(0,z) * .66;
            next.set(0,x,y,z,.28,0,edge,0);
            next.set(1,x,y,z,r-.31,0,edge,112*opacity);
            next.set(2,x,y,z,r-.19-.08*wave,0,accent,211*opacity);
            next.set(3,x,y,z,r-.068-.048*curl-.038*eddy,.03,hot,255*opacity);
            next.set(4,x,y,z,r+.46*spike,.69*drift,hot,241*opacity);
            next.set(5,x,y,z,r+.064+.88*spike,drift,accent,189*opacity);
            next.set(6,x,y,z,r+.30+spike,drift+.14,edge,0);
            if (i > 0) {
                for (int k = 0; k < 6; k++) {
                    prev.vertex(t,k);
                    next.vertex(t,k);
                    next.vertex(t,k+1);
                    prev.vertex(t,k+1);
                }
            }
            Rim swap = prev;
            prev = next;
            next = swap;
        }
        t.draw();
    }

    // Three-dimensional vanes start at the shoulders and break into a few detached sparks.
    private static void drawWake(double time, float power, float weight, int edge, int accent, int hot) {
        Tessellator t = Tessellator.instance;
        t.startDrawing(GL11.GL_TRIANGLES);
        double fade = power * weight;
        for (int i = 0; i < 20; i++) {
            double phase = 2.4 * i;
            double pulse = Math.sin(time * .61 + phase);
            double angle = TAU * i / 20 + .058 * pulse;
            double x = Math.cos(angle), y = Math.sin(angle);
            double radius = 1.04 + .20 * Math.cos(phase * 5 - time * .48);
            double reach = (2.75 + .82*pulse + .68*Math.sin(phase*3)) * (.48 + .52*power);
            double width = .14 + .06*pulse;
            double tip = radius + .22 + .44 * Math.cos(phase - time * .54);
            double offset = .45 * Math.sin(phase * 3 - .56*time);
            for (int side = -1; side <= 1; side += 2) {
                double wx = side * (x * width - y * .14), wy = side * (y * width + x * .14);
                t.setColorRGBA_I(edge, 0);
                t.addVertex(x*.82, y*.82, -.86);
                t.setColorRGBA_I(edge, (int)(105*fade));
                t.addVertex(x*radius+wx, y*radius+wy, .62);
                t.setColorRGBA_I(accent, (int)(170*fade));
                t.addVertex(x*radius, y*radius, .35);
                t.addVertex(x*radius, y*radius, .35);
                t.setColorRGBA_I(edge, (int)(118*fade));
                t.addVertex(x*radius+wx, y*radius+wy, .62);
                t.setColorRGBA_I(edge, (int)(30*fade));
                t.addVertex(x*tip-y*offset, y*tip+x*offset, reach);
            }
            ribbon(t, x*radius, y*radius, .73+.29*pulse, x*.094-y*.055, y*.094+x*.055,
                    .52, reach*.72, hot, (int)(224*fade));
            double age = (time*(.091 + .009*(i%4)) + i*.618) % 1;
            double r = .78 + .31*(i%5) + age * .62;
            double z = -.7 + 4.83*age*power;
            double w = .044 + .019 * (i%3);
            int alpha = (int)(255 * power * Math.sin(age*Math.PI) * Math.min(1, weight*1.5));
            double wx = x*w - y*w, wy = y*w + x*w;
            // A hot sliver with a short wake, carried outwards by the flow.
            double length = .26 + .12*pulse;
            t.setColorRGBA_I(hot,alpha);
            t.addVertex(x*r-wx*.45,y*r-wy*.45,z);
            t.addVertex(x*r+wx*.45,y*r+wy*.45,z);
            t.setColorRGBA_I(accent,alpha/2);
            t.addVertex(x*(r+.14),y*(r+.14),z+length);
            ribbon(t,x*r,y*r,z,wx,wy,.12,length*1.8,hot,alpha);
        }
        // Ragged streamers fold back over the lip. Their wide face is radial, so
        // they turn into fine lines across the middle of a side view.
        for (int i = 0; i < 13; i++) {
            double phase = 2.4 * i;
            double a = i * TAU / 13 + .09*Math.sin(phase - .29*time);
            double x = Math.cos(a), y = Math.sin(a);
            double pulse = Math.sin(phase*3 + .53*time);
            double knee = .61 + .27*pulse;
            double r = 1.23 + .17*Math.cos(phase + .62*time);
            double mid = 1.76 + .48*pulse;
            double flare = r + .01 + .176*Math.sin(phase - .51*time);
            double reach = (3.57 + .90*pulse + .56*Math.cos(phase))*(.63 + .37*power);
            double tip = flare + .16 + .39*Math.sin(phase + .44*time);
            double skew = .29*Math.cos(phase - .56*time);
            for (int s = -1; s <= 1; s += 2) {
                double w = .17*s, v = .079*s;
                int tint = s < 0 ? edge : accent;
                t.setColorRGBA_I(accent, 0);
                t.addVertex(x*.96,y*.96,-.61);
                t.setColorRGBA_I(tint,(int)(115*fade));
                t.addVertex(x*(r+w),y*(r+w),knee);
                t.setColorRGBA_I(hot,(int)(249*fade));
                t.addVertex(x*r,y*r,knee);
                t.addVertex(x*r,y*r,knee);
                t.setColorRGBA_I(tint,(int)(115*fade));
                t.addVertex(x*(r+w),y*(r+w),knee);
                t.setColorRGBA_I(edge,(int)(178*fade));
                t.addVertex(x*(flare+v),y*(flare+v),mid);
                t.addVertex(x*(flare+v),y*(flare+v),mid);
                t.setColorRGBA_I(hot,(int)(249*fade));
                t.addVertex(x*r,y*r,knee);
                t.setColorRGBA_I(accent,(int)(238*fade));
                t.addVertex(x*flare,y*flare,mid);
                t.addVertex(x*flare,y*flare,mid);
                t.setColorRGBA_I(edge,(int)(178*fade));
                t.addVertex(x*(flare+v),y*(flare+v),mid);
                t.setColorRGBA_I(accent,(int)(102*fade));
                t.addVertex(x*tip-y*skew,y*tip+x*skew,reach);
            }
        }
        t.draw();
    }

    // Each side falls off from a luminous spine, with a short leading taper.
    static void ribbon(Tessellator t, double x, double y, double z, double wx, double wy,
                               double lead, double length, int color, int alpha) {
        for (int sign=-1; sign<=1; sign+=2) {
            double ex=x+sign*wx, ey=y+sign*wy;
            t.setColorRGBA_I(color,alpha);
            t.addVertex(x,y,z);
            t.setColorRGBA_I(color,0);
            t.addVertex(x,y,z-lead);
            t.addVertex(ex,ey,z);
            t.addVertex(ex,ey,z);
            t.addVertex(x,y,z+length);
            t.setColorRGBA_I(color,alpha);
            t.addVertex(x,y,z);
        }
    }
}
