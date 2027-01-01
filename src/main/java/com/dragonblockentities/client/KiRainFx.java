package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.SkillRegistry;
import javax.vecmath.Vector4f;
import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** Two palm lights merge into one overhead source. All phases share the cast
 * clock, including the short time after the server has stopped charging. */
final class KiRainFx {
    private static final KiPalette BLUE = new KiPalette(0xFFFFFF, 0x139AFF, true, 1, 1);
    private static final int AFTERGLOW = 7;

    private KiRainFx() {}

    static boolean releasing(DbeMobEntity mob) {
        return mob.releasedKiSkill() == SkillRegistry.KI_RAIN && mob.kiReleaseAge() >= 0
                && mob.kiReleaseAge() < AFTERGLOW;
    }

    static void draw(Vector4f right, Vector4f left, float height, float reach, float yaw, float tick) {
        float age = tick - SkillRegistry.KI_RAIN.castTicks;
        float lit = smooth(8, 11, tick);
        if (lit <= 0 || age >= AFTERGLOW) return;
        float merge = smooth(10.5F, 14.5F, tick);
        float build = smooth(12, 24, tick);
        float thrust = smooth(-3, 0, age);
        float flash = smooth(-1.5F, .4F, age) * (1 - smooth(.4F, 4, age));
        float drain = 1 - smooth(.5F, AFTERGLOW, age);
        // Both tips move with the rig. Blend to the authoritative muzzle over the
        // forward press so long-armed variants send the rays from the same point.
        float x = (right.x + left.x)*.5F;
        float y = (right.y + left.y)*.5F + .33F;
        float z = (right.z + left.z)*.5F - .15F;
        x *= 1 - thrust;
        y += (height - y)*thrust;
        z += (-reach - z)*thrust;
        if (merge < 1) {
            float seed = lit * (1 - smooth(.68F, 1, merge));
            light(right, x, y, z, merge, seed, yaw);
            light(left, x, y, z, merge, seed, yaw);
        }
        if (merge == 0) return;
        float spark = merge*(.58F+.32F*build)*drain*(1-smooth(2,4,age));
        if (spark > .01F) {
            palm(right,x,y,z,spark,yaw);
            palm(left,x,y,z,spark,yaw);
        }
        GL11.glPushMatrix();
        GL11.glTranslatef(x,y,z);
        float squeeze = smooth(21,25,tick) * (1 - thrust);
        float radius = (.115F + .24F*build - .071F*squeeze + .117F*flash
                + .012F*(float)Math.sin(tick*1.33F)) * merge * drain;
        float draw = merge * (1 - smooth(-1.3F, .65F, age));
        if (draw > .005F) feed(tick, radius, draw, build, squeeze);
        if (age > -.5F) wave(age, flash, drain);
        // Ribbons are in the character's frame. Only the core faces the camera.
        GL11.glRotatef(yaw - 180,0,1,0);
        KiLight.draw(0,0,0, radius*(4.4F + 1.55F*flash), .025F,.31F,1,
                (.48F + .14F*flash)*merge*drain);
        KiOrbCard.drawRound(radius, BLUE, build);
        GL11.glPopMatrix();
    }

    private static void palm(Vector4f p,float x,float y,float z,float power,float yaw) {
        GL11.glPushMatrix();
        GL11.glTranslatef(.8F*p.x+.2F*x,.8F*p.y+.2F*y,.8F*p.z+.2F*z);
        GL11.glRotatef(yaw-180,0,1,0);
        KiLight.draw(0,0,0,.365F,.06F,.47F,1,power*.92F);
        GL11.glPopMatrix();
    }

    private static void light(Vector4f p, float x, float y, float z, float f, float power, float yaw) {
        GL11.glPushMatrix();
        GL11.glTranslatef(p.x+(x-p.x)*f, p.y+.08F+(y-p.y-.08F)*f, p.z+(z-p.z)*f);
        GL11.glRotatef(yaw-180,0,1,0);
        KiLight.draw(0,0,0,.51F*power,.02F,.51F,1,.76F*power);
        KiOrbCard.drawRound(.095F*power, BLUE, power);
        GL11.glPopMatrix();
    }

    // Opposing arcs are longest just before the hands compress the charge.
    // The bright front of each strand travels inward along its own curve.
    private static void feed(float tick, float radius, float draw, float build, float squeeze) {
        float extent = (1.04F + 2.16F*build - 1.21F*squeeze) * (.4F+.6F*draw);
        GL11.glBegin(GL11.GL_QUADS);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 5; i++) {
                float phase = tick*(.134F + .018F*i) + i*.61F + side*.119F;
                float tail = 1 - (phase - (float)Math.floor(phase));
                float lift = (i-2)*.105F + .07F*(float)Math.sin(phase*4);
                float length = extent*(1 - .116F*Math.abs(i-2)) * (1 + .078F*(float)Math.sin(phase*3));
                float width = (i == 2 ? .066F : i%2 == 0 ? .017F : .032F) * (.66F + .34F*build);
                float px=0,py=0,pz=0,pw=0,pa=0;
                for (int k = 0; k <= 18; k++) {
                    float t = k/18F;
                    float front = 1 - smooth(0,.3F,Math.abs(t-tail));
                    float curl = (float)Math.sin(t*3.141593F);
                    float x = side*(radius*.57F + length*t);
                    float y = lift*(t + .72F*curl) + .038F*curl*(float)Math.sin(t*9 + phase*5);
                    float z = (.18F*i-.27F)*t*side + .17F*curl*(float)Math.cos(phase*3);
                    float w = width*(.88F+.85F*front)*(1-t*t);
                    float a = draw*((i==2?.79F:.31F)+.67F*front)*(1-smooth(.55F,1,t));
                    if (k > 0) {
                        strip(px,py,pz,pw,pa,x,y,z,w,a,3.15F,.03F,.25F,1,.19F);
                        strip(px,py,pz,pw,pa,x,y,z,w,a,1.22F,.025F,.56F,1,.94F);
                        strip(px,py,pz,pw,pa,x,y,z,w,a,.48F,.79F,1,1,.98F);
                    }
                    px=x;py=y;pz=z;pw=w;pa=a;
                }
            }
        }
        GL11.glEnd();
    }

    private static void strip(float x0,float y0,float z0,float w0,float a0,
                              float x1,float y1,float z1,float w1,float a1,
                              float scale,float r,float g,float b,float alpha) {
        GL11.glColor4f(r,g,b,a0*alpha);
        GL11.glVertex3f(x0,y0-w0*scale,z0);
        GL11.glVertex3f(x0,y0+w0*scale,z0);
        GL11.glColor4f(r,g,b,a1*alpha);
        GL11.glVertex3f(x1,y1+w1*scale,z1);
        GL11.glVertex3f(x1,y1-w1*scale,z1);
    }

    // A single outward pressure ring following the throw, never a looping pulse.
    private static void wave(float age, float flash, float fade) {
        float t = smooth(-.5F,5,age);
        if (t >= 1) return;
        float size = .31F + 1.4F*(float)Math.sqrt(t);
        float w = .064F * (1-t);
        GL11.glPushMatrix();
        GL11.glTranslatef(0, .24F*t, -.18F - 1.35F*t);
        GL11.glRotatef(18,1,0,0);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int i=0;i<=64;i++) {
            double a = i*Math.PI/32;
            float x=(float)Math.cos(a), y=(float)Math.sin(a);
            GL11.glColor4f(.58F,.92F,1,(.2F+.7F*flash)*fade*(1-t));
            GL11.glVertex3f(x*(size-w),y*(size-w),0);
            GL11.glColor4f(.09F,.44F,1,0);
            GL11.glVertex3f(x*(size+3*w),y*(size+3*w),0);
        }
        GL11.glEnd();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }

    static void ray(KiStream.Point[] path, int last, boolean main) {
        // Blue outer edge holds contrast against a daylight sky. The thinner
        // filaments share the same palette and skip the broad glow.
        if (main) {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
            for (int d=-1;d<=1;d+=2) {
                GL11.glBegin(GL11.GL_QUAD_STRIP);
                for (int i=0;i<=last;i++) {
                    KiStream.Point p=path[i];
                    float r=d*p.radius;
                    GL11.glColor4f(.03F,.38F,1,.45F*p.fade);
                    GL11.glVertex3d(p.x+p.sx*r,p.y+p.sy*r,p.z+p.sz*r);
                    GL11.glColor4f(.02F,.12F,1,0);
                    GL11.glVertex3d(p.x+4*p.sx*r,p.y+4*p.sy*r,p.z+4*p.sz*r);
                }
                GL11.glEnd();
            }
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
        band(path,last,1.86F,.025F,.28F,1,.41F);
        band(path,last,1.19F,.08F,.72F,1,.94F);
        band(path,last,.61F,.91F,1,1,.99F);
        if (main) {
            KiStream.Point tip=path[last-3];
            KiLight.draw(tip.x,tip.y,tip.z,tip.radius*4.1F,.14F,.66F,1,tip.fade*.59F);
        }
    }

    private static void band(KiStream.Point[] path, int last, float scale, float r, float g, float b, float alpha) {
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int i=0; i<=last; i++) {
            KiStream.Point p=path[i];
            GL11.glColor4f(r,g,b,p.fade*alpha);
            float width = scale*p.radius;
            GL11.glVertex3d(p.x-p.sx*width,p.y-p.sy*width,p.z-p.sz*width);
            GL11.glVertex3d(p.x+p.sx*width,p.y+p.sy*width,p.z+p.sz*width);
        }
        GL11.glEnd();
    }
}
