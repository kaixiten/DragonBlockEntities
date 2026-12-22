package com.dragonblockentities.client;

import com.dragonblockentities.entity.AuraStyle;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** DBC swoop. The head leads along -Z, the open wake trails along +Z. */
final class FlightAura {
    private static final ResourceLocation FLAME = new ResourceLocation("jinryuudragonbc", "aura.png");
    private static final int SIDES = 8, ROWS = 7, COLS = 6;
    // Reuse two rows of a curved 20x20 flame face on the client render thread.
    private static final Row A = new Row(), B = new Row();

    private FlightAura() {}

    static void draw(DbeMobEntity mob, float partial, float power) {
        double time = mob.ticksExisted + partial;
        int tint = mob.currentAuraColor(), light = mob.currentAuraColor2();
        if (mob.auraStyle() == AuraStyle.BASE) {
            // Base flight uses the lighter accent. Preserve each fighter's hue.
            tint = light;
            light = ((light & 0xFEFEFE) >> 1) + 0x277F7F;
        }
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(0, 1.20, -.18);
            GL11.glRotatef((float)Math.toDegrees(mob.flightSlope()), 1, 0, 0);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            Minecraft.getMinecraft().getTextureManager().bindTexture(FLAME);
            int mag = GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER);
            try {
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                // Keep the saturated outer layer readable against daytime sky.
                sweep(time, tint, power, false);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                sweep(time, light, power, true);
            } finally {
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, mag);
            }
        }
    }

    // DBC RenderAura2 alternates four axial and four diagonal faces, offset
    // by four ticks. Stagger successive emissions so no solid rim is needed.
    private static void sweep(double time, int color, float power, boolean inner) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i=0; i<SIDES; ++i) {
            double clock = time + (i & 1)*4 + (inner ? 2 : 0) + 1.1*Math.sin(i*5.1);
            for (double age=clock%3.5; age<15; age+=3.5) {
                double life = age/15;
                double angle = i*Math.PI/4 + age*(inner ? -.12 : .15) + (inner ? .36 : 0);
                double strength = power * (inner ? 33 : 50) * Math.sin(Math.PI*life);
                face(t, angle, life, strength, color, inner);
            }
        }
        t.draw();
    }

    private static void face(Tessellator t, double angle, double life, double power, int color, boolean inner) {
        double variation = Math.sin(3*angle+life*3);
        double radius = (inner ? .95 : 1.11) + .15*variation + .48*(life-.48);
        double drift = .09*Math.cos(7*angle-life*17);
        double left = (inner ? 20.5 : .5)/64;
        Row prev=A, next=B;
        for (int row=0; row<=ROWS; row++) {
            double f = (double)row/ROWS;
            // Follow the bow around the head, then flatten and flare aft.
            double s = life*1.38 + f*.93 - .49;
            double arc = Math.max(0, Math.min(Math.PI/2, s*(inner ? 1.54 : 1.8)));
            double r = radius*Math.sin(arc) + Math.max(0,s-.78)*(.46+.21*variation);
            double z = -(1.40+drift)*Math.cos(arc) + 2.1*Math.max(0,s-.88) + (inner ? .14 : 0);
            double fade = Math.min(1, Math.max(0, s*3.8)) * Math.min(1, Math.max(0, (1.76-s)*1.2));
            double bend = angle + .12*Math.sin(f*4+life*8);
            next.z = z;
            next.v = (19.5-19*f)/32;
            for (int col=0; col<=COLS; col++) {
                double u = (double)col/COLS, a = bend+(u-.5)*1.43;
                double ripple = r*(1 + .04*Math.sin(5*a+life*4) + .025*Math.cos(9*a-f*6));
                next.x[col]=ripple*Math.cos(a);
                next.y[col]=ripple*Math.sin(a);
                next.u[col]=left + 19*u/64;
                next.alpha[col]=(int)(power*fade*Math.sin(f*Math.PI)*Math.sin(u*Math.PI));
            }
            if (row>0) {
                for (int k=0; k<COLS; k++) {
                    prev.vertex(t,k,color);
                    prev.vertex(t,k+1,color);
                    next.vertex(t,k+1,color);
                    next.vertex(t,k,color);
                }
            }
            Row temp=prev;
            prev=next;
            next=temp;
        }
    }

    private static final class Row {
        final double[] x = new double[COLS+1], y = new double[COLS+1], u = new double[COLS+1];
        final int[] alpha = new int[COLS+1];
        double v, z;
        void vertex(Tessellator t, int i, int color) {
            t.setColorRGBA_I(color,alpha[i]);
            t.addVertexWithUV(x[i],y[i],z,u[i],v);
        }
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
