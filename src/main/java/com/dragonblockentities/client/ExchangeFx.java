package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import org.lwjgl.opengl.GL11;

/** Each beat inherits its position, tangent, weight and colour from a confirmed exchange. */
final class ExchangeFx {
    private ExchangeFx() {}

    static void draw(DbeKiImpact hit, float age, float progress, float projected) {
        boolean heavy = hit.radius() > 1;
        boolean cold = hit.color() == 0x19bbff;
        int hot = cold ? 0x32dfff : 0xffac19;
        int rim = cold ? 0x1347cf : 0xda3308;
        int light = cold ? 0xc0fbff : 0xfff490;
        int seed = hit.getEntityId();
        double side = hit.rotationPitch > 0 ? 1 : -1;
        double snap = Math.max(0, 1 - age / (heavy ? 2.9 : 2.25));
        double tail = 1 - progress;
        double wave = 1 - tail * tail;
        double stretch = .38 + .62 * projected;
        double size = heavy ? 1.24 : 1;
        GL11.glScaled(size, size, size);

        // Two narrowing strokes trace the incoming forearm. A roundhouse sweeps
        // across a wider arc. The tail peels away from the guard after contact.
        double sweep = Math.abs(hit.rotationPitch) > 24 ? .80 : heavy ? .51 : .27;
        if (snap > 0) {
            trail(stretch, sweep*side, snap, 0, .135, rim, hot, light);
            trail(stretch, sweep*side, snap, -.135*side, .036, rim, hot, light);
        }

        // Fragments peel backwards along the outside of a hook. Leave a
        // gap in the wake for the striker's sleeve, especially on side views.
        double fade = Math.max(0, 1 - progress*1.7);
        if (fade > 0) {
            for (int i=0;i<(heavy ? 7 : 4);i++) {
                double sign = (i&1)==0 ? 1 : -1;
                double offset = .17 + .48*hash(seed, i+29);
                double end = .85 + hash(seed,i+55)*.92;
                double lift = sweep * (hash(seed,i+117)-.38);
                double width = (i<2 ? .062 : .026)*fade;
                for (int j=0;j<2;j++) {
                    GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                    for (int n=0;n<=14;n++) {
                        double u = n/14., d = (.18 + u*.82)*end + wave*.51;
                        double y = sign*offset*(1-(d-1)*(d-1)) + lift*d;
                        double x = -d*stretch;
                        double w = width*Math.sin(Math.PI*u);
                        double a = (1-u*u)*fade;
                        vertex(x,y-w, j==0?rim:hot, j==0?a*.69:a);
                        vertex(x,y+(j==0?2.2:.30)*w,j==0?hot:0xffffff, j==0?0:a);
                    }
                    GL11.glEnd();
                }
            }
        }

        // A foreshortened, broken crescent leaves the contact plane. The
        // lighter tangential cuts dissipate before the next heavy accent.
        double radius = .16 + wave * (heavy ? 1.38 : .90);
        double squash = 1 - .54 * projected;
        double offset = (.06 + wave*.28) * projected;
        arc(offset, radius, squash, -.39*side, heavy ? 3.2 : 2.46, .155*tail, rim, light, tail);
        if (heavy) {
            arc(-offset, radius*.89, squash, Math.PI+.30*side, 2.9, .111*tail, rim, light, tail);
            arc(offset, radius*1.13, squash, .94*side, 1.44, .037*tail, hot, 0xffffff, tail);
        }

        // The sparks keep their initial heading across the whole lifetime.
        // Give each fragment a different speed, drag, gravity and extinction.
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i=0; i<(heavy ? 30 : 16); i++) {
            double start = hash(seed,i)*.12;
            double phase = (progress-start) / (.46 + .44*hash(seed,i+61));
            if (phase < 0 || phase >= 1) continue;
            double angle = (hash(seed,i+99)-.5) * (i%4==0 ? 6.28 : 3.85);
            double reach = (.49 + 1.39*hash(seed,i+16)) * (heavy ? 1 : .83);
            double drag = phase*(1.84-.84*phase);
            double x = Math.cos(angle), y = Math.sin(angle);
            double length = (.15+.39*hash(seed,i+41)) * (1-phase);
            double width = (.014+.026*hash(seed,i+81)) * (1-phase);
            double r = .079+reach*drag;
            double cy = r*y - (heavy ? .43 : .28)*phase*phase;
            double cx = r*x;
            double vy = y - .42*phase;
            shard(cx,cy,x,vy,length,width*1.78,rim,rim,1-phase*phase);
            shard(cx,cy,x,vy,length*.81,width*.89,hot,light,1-phase*phase);
        }
        GL11.glEnd();

        // Short, bright contact cross. It collapses in place instead of
        // expanding over both faces as a large opaque sprite.
        if (snap <= 0) return;
        double core = Math.sqrt(snap);
        GL11.glRotated((hash(seed,9)-.5)*37,0,0,1);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i=0; i<4; i++) {
            double x = i==0 ? 1 : i==1 ? -1 : 0;
            double y = i==2 ? 1 : i==3 ? -1 : 0;
            double length = (i<2 ? .72 : .32)*core;
            shard(0,0,x,y,length,.18*core,hot,light,snap);
            shard(0,0,x,y,length*1.54,.034*core,light,0xffffff,core);
        }
        GL11.glEnd();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static void trail(double stretch, double sweep, double snap, double shift,
                              double width, int rim, int hot, int light) {
        for (int band=-1;band<=1;band++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i=0;i<=18;i++) {
                double u=i/18., a=(1-u)*snap;
                double d = (1-snap)*.12 + u * 1.30;
                double x = -stretch*d;
                double y = shift*(.25+u)+sweep*d*(.78-d);
                double w = width * (.13+Math.sin(Math.PI*u)) * snap;
                vertex(x,y+w*(band-.42),band==0?light:rim,band==0?a:a*.46);
                vertex(x,y+w*(band+.42),band==0?0xffffff:hot,band==0?a:a*.84);
            }
            GL11.glEnd();
        }
    }

    private static void arc(double x, double radius, double aspect, double center, double span,
                            double width, int rim, int light, double opacity) {
        for (int j=0;j<2;j++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i=0;i<=32;i++) {
                double s = i/32., angle = center + (s-.5)*span;
                double u = Math.cos(angle)*aspect, v = Math.sin(angle);
                double amount = Math.sin(s*Math.PI);
                double inside = radius - amount*width*(j==0 ? 2.3 : .41);
                double outside = radius + amount*width*(j==0 ? .73 : .26);
                vertex(x+inside*u,inside*v,j==0?rim:light,j==0?0:opacity*amount);
                vertex(x+outside*u,outside*v,j==0?rim:0xffffff,(j==0?.96:1)*opacity*amount);
            }
            GL11.glEnd();
        }
    }

    private static void shard(double x, double y, double dx, double dy, double length,
                              double width, int color, int tip, double alpha) {
        vertex(x+dx*.05,y+dy*.05,tip,alpha);
        vertex(x-dy*width,y+dx*width,tip,alpha);
        vertex(x-dx*length,y-dy*length,color,0);
        vertex(x+dx*.05,y+dy*.05,tip,alpha);
        vertex(x+dy*width,y-dx*width,tip,alpha);
        vertex(x-dx*length,y-dy*length,color,0);
    }

    private static void vertex(double x, double y, int rgb, double alpha) {
        GL11.glColor4d((rgb>>16)/255., ((rgb>>8)&255)/255., (rgb&255)/255., alpha);
        GL11.glVertex2d(x,y);
    }

    private static double hash(int seed, int k) {
        int value = seed*1664525 + k*1013904223;
        value = (value ^ (value >>> 16)) * 0x7feb352d;
        return (value >>> 8) / 16777216.;
    }
}
