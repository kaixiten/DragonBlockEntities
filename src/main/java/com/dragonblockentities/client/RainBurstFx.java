package com.dragonblockentities.client;

import static com.dragonblockentities.client.KiOrbCard.smooth;

import org.lwjgl.opengl.GL11;

/** Small, short-lived fire and soot at a single Stardust Burst contact. */
final class RainBurstFx {
    private static final int N = 24;
    private static final float[] X = new float[N], Y = new float[N];

    static {
        for (int i = 0; i < N; i++) {
            X[i] = (float)Math.cos(i*2*Math.PI/N);
            Y[i] = (float)Math.sin(i*2*Math.PI/N);
        }
    }

    private RainBurstFx() {}

    static void draw(float yaw, float pitch, float radius, boolean guard, int seed, float t) {
        float spread = 1 - (1-t)*(1-t)*(1-t);
        float fire = 1 - smooth(.24F, .69F, t);
        float smoke = smooth(.01F, .17F, t) * (1 - smooth(.41F, 1, t));
        // The centre of a guard hit is just outside the sphere, on the
        // incoming side. Fire and smoke remain at the point of interception.
        double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
        double d = radius * (guard ? .49 : .16);
        GL11.glPushMatrix();
        GL11.glTranslated(d*Math.sin(a)*Math.cos(b), radius*t*t*.63 - d*Math.sin(b), d*Math.cos(a)*Math.cos(b));
        KiLight.draw(0,0,0,radius*1.86F, 1,.35F,.025F,fire*.8F);
        KiLight.faceCamera();
        GL11.glScalef(radius,radius,radius);
        int phase = (seed & 0x7fffffff) % N;
        // Stagger the hot pockets so they cool at different times. A low
        // opacity near the end keeps successive impacts from hiding a fighter.
        if (smoke > .01F) {
            puff(0,.08F*spread,-.03F,.62F*spread,smoke*.96F,fire,phase);
            for (int i = 0; i < 7; i++) {
                int j = (phase + i*3 + i/2) % N;
                float h = Y[(j*5 + 7) % N];
                float r = (.47F + .10F*h) * (.43F + spread*.68F);
                float move = (.61F + .14F*h)*spread;
                float x = X[j]*move, y = Y[j]*move + t*(.23F + .18F*h);
                float z = .11F*h;
                puff(x,y,z,r,smoke*(.77F+.13F*h), fire, j);
                float hot = 1 - smooth(.28F+.10F*h,.63F+.08F*h,t);
                if (h > -.24F && hot > .01F)
                    flame(x*.91F,y*.91F,z+.03F,r*.79F,hot,j);
            }
        }
        if (fire > .01F) {
            float r = (.36F + .52F*smooth(0,.21F,t)) * (.38F + .62F*fire);
            flame(-.13F*spread,.11F*spread,.19F,r*.92F,fire,phase);
            flame(.29F*spread,-.16F*spread,.21F,r*.54F,fire,(phase+8)%N);
        }
        GL11.glPopMatrix();
    }

    private static void puff(float x, float y, float z, float r, float alpha, float heat, int phase) {
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(.12F+.20F*heat,.07F+.08F*heat,.085F,alpha);
        GL11.glVertex3f(x,y,z);
        for (int i=0; i<=N; i++) {
            int j=i%N;
            float light=.5F+.5F*Y[j];
            GL11.glColor4f(.065F+.15F*light+.08F*heat,.043F+.078F*light,.06F+.04F*light,alpha);
            edge(x,y,z,r,j,phase,1);
        }
        GL11.glEnd();
    }

    private static void flame(float x, float y, float z, float r, float alpha, int phase) {
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(1,.99F,.22F,alpha);
        GL11.glVertex3f(x,y,z);
        GL11.glColor4f(1,.86F,.025F,alpha);
        for (int i=0;i<=N;i++) edge(x,y,z,r,i%N,phase,.64F);
        GL11.glEnd();
        for (int ring=0;ring<2;ring++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i=0;i<=N;i++) {
                GL11.glColor4f(1,ring==0?.86F:.47F,.025F,ring==0?alpha:alpha*.94F);
                edge(x,y,z,r,i%N,phase,ring==0?.64F:.92F);
                GL11.glColor4f(1,ring==0?.47F:.20F,.025F,ring==0?alpha*.94F:0);
                edge(x,y,z,r,i%N,phase,ring==0?.92F:1.29F);
            }
            GL11.glEnd();
        }
    }

    // Offset the contour of each billow, keeping the bands on a shared edge.
    private static void edge(float x, float y, float z, float r, int j, int phase, float band) {
        float reach = r*band*(1+.10F*X[(3*j+phase)%N]+.057F*Y[(5*j+phase)%N]);
        GL11.glVertex3f(x+X[j]*reach, y+Y[j]*reach, z);
    }
}
