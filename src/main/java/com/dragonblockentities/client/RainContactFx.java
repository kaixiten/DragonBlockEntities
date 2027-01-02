package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** A short, directional splash on the surface actually struck by the rain. */
final class RainContactFx {
    private RainContactFx() {}

    static void draw(float yaw, float pitch, float radius, int color, int seed, float t) {
        if (t >= 1) return;
        boolean guard = color == DbeKiImpact.RAIN_GUARD;
        if (guard || color == DbeKiImpact.RAIN_BODY) {
            if (guard && t < .55F) ripple(yaw, pitch, .97F, color, seed, t/.55F, true);
            RainBurstFx.draw(yaw, pitch, radius, guard, seed, t);
            return;
        }
        ripple(yaw, pitch, radius, color, seed, t, false);
    }

    private static void ripple(float yaw, float pitch, float radius, int color, int seed, float t, boolean guard) {
        float r=(color >> 16 & 255)/255F, g=(color >> 8 & 255)/255F, b=(color & 255)/255F;
        float fade=1-smooth(.12F,1,t);
        float hot=1-smooth(0,guard ? .76F : .58F,t);
        if (!guard) {
            KiLight.draw(0,0,0,radius*(.64F+.33F*hot),r,g,b,.72F*hot);
            KiLight.draw(0,0,0,radius*.42F*hot,.86F,1,1,hot);
        }
        GL11.glPushMatrix();
        GL11.glRotatef(yaw,0,1,0);
        GL11.glRotatef(pitch,1,0,0);
        GL11.glScalef(radius,radius,radius);
        float front = .17F + .82F*(float)Math.sqrt(t);
        float width = .026F+.106F*hot;
        // The outer ripple thins and opens into arcs as it leaves the strike.
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int k=0;k<=48;k++) {
            double a=k*(Math.PI/24);
            float x=(float)Math.cos(a), y=(float)Math.sin(a);
            float arc=(float)Math.cos(a*3+seed*1.17);
            float opacity=fade*(1-t*.65F)*smooth(-1.1F,.45F,arc+hot);
            GL11.glColor4f(r,g,b,0);
            GL11.glVertex3f((front-width)*x,(front-width)*y,.025F);
            GL11.glColor4f(.45F+.55F*r,.45F+.55F*g,.45F+.55F*b,opacity);
            GL11.glVertex3f(front*x,front*y,.045F);
        }
        GL11.glEnd();
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int n=0;n<11;n++) {
            double a=(seed+n)*2.399963;
            float x=(float)Math.cos(a), y=(float)Math.sin(a);
            float bias=.5F+.5F*(float)Math.sin(a*4.73);
            float d=front*(.66F+.82F*bias), z=d*(.05F+.35F*bias);
            float tail=d*smooth(-.1F,1.16F,t);
            float w=fade*(.015F+.047F*bias);
            GL11.glColor4f(.86F,1,1,.94F*fade);
            GL11.glVertex3f(tail*x-w*y,tail*y+w*x,z*.3F);
            GL11.glVertex3f(tail*x+w*y,tail*y-w*x,z*.3F);
            if (guard) GL11.glColor4f(1,.7F,.22F,fade*.9F);
            else GL11.glColor4f(r,g,b,fade*.54F);
            GL11.glVertex3f(d*x,d*y,z);
        }
        GL11.glEnd();
        GL11.glPopMatrix();
    }
}
