package com.dragonblockentities.client;

import org.lwjgl.opengl.GL11;

/** Small world-space pieces. No particle entities and no scene-wide color filter. */
final class HakaiAsh {
    private HakaiAsh() {}
    private static final double TAU = Math.PI * 2;
    private static final int COUNT = 1088;
    private static final class Chip {
        final double level, side, depth, phase, spin, spread, size;
        final float born;
        Chip(int i) {
            phase = i * 2.3999632297;
            level = (i+.5)/COUNT;
            double radius = .18 + .31 * HakaiPattern.smooth(.26F, .67F, (float)level);
            radius *= .60 + .40 * Math.sin(phase * 1.713);
            side = radius * Math.cos(phase);
            depth = Math.sin(phase) * (.047 + .079 * HakaiPattern.smooth(.32F,.79F,(float)level));
            spin = Math.sin(phase * 1.37);
            spread = .035 + .16 * Math.cos(phase * 2.13);
            size = (i%7==0 ? .016 : .007) * (1 + .65 * Math.sin(phase * 6.23));
            born = HakaiPattern.front(side,level) + (float)(.88 * Math.sin(phase * 3.24));
        }
    }
    private static final class Fragments {
        static final Chip[] CHIPS = new Chip[COUNT];
        static { for (int i=0; i<COUNT; ++i) CHIPS[i] = new Chip(i); }
    }

    private static void pigment(boolean hot, float alpha) {
        if (hot) GL11.glColor4f(1,.76F,1,alpha);
        else GL11.glColor4f(.40F,.025F,.85F,alpha);
    }

    // A tumbling, chipped facet. The pointed end catches the remaining light.
    private static void chip(double x, double y, double z, double sx, double sz, double size,
                             double tilt, float alpha, boolean hot) {
        double a = size * Math.cos(tilt), b = size * Math.sin(tilt);
        GL11.glColor4f(.21F,.004F,.40F,alpha);
        GL11.glVertex3d(x-a*sx,y-b,z-a*sz);
        pigment(hot,alpha);
        GL11.glVertex3d(x-b*sx*1.7,y+a*1.7,z-b*sz*1.7);
        GL11.glColor4f(.83F,.13F,1,alpha);
        GL11.glVertex3d(x+a*sx,y+b,z+a*sz);
        GL11.glColor4f(.41F,.025F,.70F,alpha*.76F);
        GL11.glVertex3d(x+b*sx*.7,y-a*.7,z+b*sz*.7);
    }

    // Caller is in the animated right palm's frame with model yaw removed.
    static void hand(float tick) {
        float power = HakaiPattern.palm(tick);
        if (power < .001F) return;
        float pulse = HakaiPattern.smooth(9.2F,12.6F,tick) * (1-HakaiPattern.smooth(13,17,tick));
        float radius = (.178F + .067F * pulse) * power * (1 + .055F * (float)Math.sin(tick*2.34));
        KiLight.draw(0,0,0, radius*4.56F, .49F,.02F,.95F,.83F*power);
        KiLight.draw(0,0,0, radius*2.5F, .90F,.13F,1,.76F*power);
        // Jagged fingers of light shrink into the palm rather than firing a projectile.
        GL11.glPushMatrix();
        KiLight.faceCamera();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(.14F,.008F,.30F,.96F*power);
        GL11.glVertex3f(0,0,.01F);
        for (int i=0; i<=48; ++i) {
            double a = TAU*i/48;
            double r = radius*(.86+.10*Math.cos(9*a+tick*.6)+.09*Math.sin(14*a-tick));
            GL11.glColor4f(.82F,.19F,1,.85F*power);
            GL11.glVertex3d(Math.cos(a)*r,Math.sin(a)*r,.01);
        }
        GL11.glEnd();
        GL11.glBegin(GL11.GL_QUADS);
        for(int i=0; i<36; ++i) {
            double f = (i*.61803398875+tick*.103)%1;
            double a = i*2.40+tick*.18+1.4*f;
            double r = radius*(1+3.65*(1-f)*(1-f));
            chip(Math.cos(a)*r,Math.sin(a)*r,.014,1,0,radius*(.052+.084*(i%3)),a-f,
                    (float)Math.sin(f*Math.PI)*power,(i&3)==0);
        }
        GL11.glEnd();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i=0; i<7; ++i) {
            double a=tick*.15+i*TAU/7;
            double x=Math.cos(a), y=Math.sin(a);
            double len=radius*(1.65+1.2*pulse+.46*Math.sin(tick*.85+i*13));
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for(int k=0;k<=8;++k) {
                double q=k/8D, r=len*q;
                double bend=radius*.13*Math.sin(k*39.2+tick*2+i*17.4);
                double w=radius*(.09+.06*pulse)*(1-q);
                GL11.glColor4f(.98F,.37F,1,(float)(1-q)*power);
                GL11.glVertex3d(x*r-y*(bend+w),y*r+x*(bend+w),.018);
                GL11.glVertex3d(x*r-y*(bend-w),y*r+x*(bend-w),.018);
            }
            GL11.glEnd();
        }
        GL11.glPopMatrix();
        KiLight.draw(0,0,0,radius*.84F,1,.70F,1,.97F*power);
        if(pulse>.001F)KiLight.draw(0,0,0,radius*1.42F,.86F,.53F,1,pulse);
    }

    static void pieces(float tick, HakaiPattern.Size s, double yaw, double x, double y, double z) {
        float cover = HakaiPattern.ash(tick);
        if (cover < .001F) return;
        double sx = Math.cos(yaw), sz = Math.sin(yaw);
        double scale = Math.sqrt(s.w*s.h);
        // Eye-facing depth offsets place the glow against the skin even on a very thick body.
        double front = Math.min(s.w*.25, Math.max(1.5, s.h*.12));
        float flash = 1-HakaiPattern.smooth(13,21,tick);
        if(flash>0) {
            KiLight.draw(x+sz*front,y+s.h*.32,z-sx*front,(float)(scale*.45),.69F,.02F,1,flash*cover*.52F);
        }
        float t=tick-12.8F;
        for(int side=-1; side<=1; side+=2) {
            double h=.32+t/(side>0?22.5:-31);
            if(h<0 || h>1)continue;
            KiLight.draw(x+sz*front,y+s.h*h,z-sx*front,(float)(scale*.20),.67F,.035F,1,cover*.44F);
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBegin(GL11.GL_QUADS);
        for(int i=0; i<COUNT; ++i) {
            Chip p=Fragments.CHIPS[i];
            double age=(tick-p.born)/(11.4+3*p.spin);
            if(age<=0 || age>=1)continue;
            double drift=age*(1.65-age*.65);
            double side=s.w*(p.side*(1+drift*.65)+p.spin*drift*.1);
            double depth=s.w*(p.depth-drift*p.spread);
            double dx=x+sx*side-sz*depth, dz=z+sz*side+sx*depth;
            double dy=y+s.h*(p.level+(p.level-.32)*drift*.21+age*(age*.09+.06*p.spin));
            double distance2=dx*dx+dy*dy+dz*dz;
            if(distance2<.16)continue;
            double r=Math.min(scale*p.size*(1-age*age),Math.sqrt(distance2)*.028);
            float alpha=(float)Math.sin(age*Math.PI)*cover;
            chip(dx,dy,dz,sx,sz,r,p.phase+p.spin*age*9,alpha,(i&3)!=0);
        }
        GL11.glEnd();
    }
}
