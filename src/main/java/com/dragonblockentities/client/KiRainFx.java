package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.KiRain;
import com.dragonblockentities.skill.SkillRegistry;
import javax.vecmath.Vector4f;
import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** The two palms feed one source. The muzzle stays lit for the full channel. */
final class KiRainFx {
    private static final KiPalette BLUE = new KiPalette(0xFFFFFF, 0x139AFF, true, 1, 1);
    private static final KiWaveFx CORE = new KiWaveFx();
    private static final int AFTERGLOW = SkillRegistry.RAIN_FIRE + 6;

    private KiRainFx() {}

    static float thrust(float tick) {
        float age = tick - SkillRegistry.RAIN_WINDUP;
        return smooth(-6, -1, age) * (1-smooth(SkillRegistry.RAIN_FIRE, SkillRegistry.RAIN_FIRE+10, age));
    }

    static boolean releasing(DbeMobEntity mob) {
        return mob.releasedKiSkill() == SkillRegistry.KI_RAIN && mob.kiReleaseAge() >= 0
                && mob.kiReleaseAge() < AFTERGLOW;
    }

    static void draw(Vector4f right, Vector4f left, float height, float reach, float yaw, float tick) {
        float age = tick - SkillRegistry.KI_RAIN.castTicks;
        float lit = smooth(11, 16, tick);
        if (lit <= 0 || age >= AFTERGLOW) return;
        float merge = smooth(15, 21, tick);
        float build = smooth(16, 36, tick);
        float thrust = thrust(tick);
        float flash = smooth(-1.5F, .4F, age) * (1 - smooth(.4F, 4, age));
        float drain = 1 - smooth(SkillRegistry.RAIN_FIRE - 1, AFTERGLOW, age);
        // Both tips move with the rig. Blend to the authoritative muzzle over the
        // forward press so long-armed variants send the rays from the same point.
        float x = (right.x + left.x)*.5F;
        float y = (right.y + left.y)*.5F + .42F;
        float z = (right.z + left.z)*.5F - .15F;
        x *= 1 - thrust;
        // Guide the light past the forehead before the downward press.
        y += (height - y)*thrust;
        z += (-reach - z)*thrust - .2F*(float)Math.sin(Math.PI*thrust);
        if (merge < 1) {
            float seed = lit * (1 - smooth(.68F, 1, merge));
            light(right, x, y, z, merge, seed, yaw);
            light(left, x, y, z, merge, seed, yaw);
        }
        if (merge == 0) return;
        float held = smooth(.5F, 5, age);
        float spark = merge*(.58F+.32F*build)*drain*(1-.58F*held);
        if (spark > .01F) {
            palm(right,x,y,z,spark,yaw);
            palm(left,x,y,z,spark,yaw);
        }
        GL11.glPushMatrix();
        GL11.glTranslatef(x,y,z);
        float squeeze = smooth(30, 36, tick) * (1 - thrust);
        float radius = (.39F - .054F*squeeze + .115F*flash - .065F*held
                + held*.010F*(float)Math.cos(age*2*Math.PI/KiRain.VOLLEY_TICKS)) * merge * drain;
        if (age > -.5F) wave(age, flash, drain);
        // Use the same straight light shafts and white core as Kamehameha.
        GL11.glRotatef(yaw - 180,0,1,0);
        CORE.charge(BLUE, radius, .22F + .78F*build, tick,
                (1 - .8F*held)*drain, SkillRegistry.KI_RAIN.id);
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

    static void ray(KiStream.Point[] path, int last) {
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
        band(path,last,1.86F,.025F,.28F,1,.41F);
        band(path,last,1.19F,.08F,.72F,1,.94F);
        band(path,last,.61F,.91F,1,1,.99F);
        KiStream.Point tip=path[last-3];
        KiLight.draw(tip.x,tip.y,tip.z,tip.radius*4.1F,.14F,.66F,1,tip.fade*.59F);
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
