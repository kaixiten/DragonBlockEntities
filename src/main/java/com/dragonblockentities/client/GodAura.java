package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.lib.ModVars;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** Continuous red and gold fire. The combat state selects size and visibility. */
final class GodAura {
    private static final ResourceLocation FIRE = new ResourceLocation(ModVars.MOD_ID, "textures/effect/god_flame.png");
    private static final int FRAMES = 64;
    private static final double TAU = 2*Math.PI;

    private GodAura() {}

    // Called in the upright, scaled aura frame before the opaque model pass.
    static void draw(DbeMobEntity mob, float time, float power, boolean ground) {
        float strength = Math.min(1, power);
        Tessellator t = Tessellator.instance;
        if (ground) {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            t.startDrawing(GL11.GL_TRIANGLE_FAN);
            t.setColorRGBA_I(0xFF7442, (int)(strength*106));
            t.addVertex(0,.018,0);
            t.setColorRGBA_I(0xFF0D4A, 0);
            for (int i=0;i<=40;i++) {
                double a=i*TAU/40;
                t.addVertex(2.25*Math.cos(a),.018,2.25*Math.sin(a));
            }
            t.draw();
            groundRim(t,time,strength);
        }
        GL11.glEnable(GL11.GL_TEXTURE_2D);

        // Bank the mantle towards steep cameras around its centre. Keep the
        // base planted in normal views and the upper plume visible from above.
        GL11.glRotatef(-RenderManager.instance.playerViewY,0,1,0);
        float pitch = RenderManager.instance.playerViewX;
        GL11.glTranslatef(0,1.4f,0);
        GL11.glRotatef(Math.signum(pitch)*Math.max(0,Math.abs(pitch)-22),1,0,0);
        GL11.glTranslatef(0,-1.4f,0);
        float clock = time + (mob.getEntityId() & 63);
        if (GodAuraShader.begin(clock, strength, mob.gatheringKi())) {
            try {
                // The shader folds the additive underglow into premultiplied RGB.
                GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
                plume(t);
            } finally {
                GodAuraShader.end();
            }
            return;
        }
        // Fixed-function compatibility path. The atlas opts into linear
        // minification and magnification via its own texture metadata.
        Minecraft.getMinecraft().getTextureManager().bindTexture(FIRE);
        double frame = clock*1.2;
        int age = (int)frame;
        double fraction = frame-age;
        // Match the shader's layer order. Both expanded copies light the
        // background before the translucent red mantle goes over them.
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        t.startDrawingQuads();
        fire(t, age+13, 2.82, 3.14, .39, .19*strength);
        fire(t, age+3, 2.82, 3.54, .06, .16*strength);
        t.draw();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        t.startDrawingQuads();
        // The next frame covers part of the first. Compensate for the mean
        // core opacity so overlapping frames don't flash brighter mid-blend.
        double next = fraction*strength;
        fire(t, age, 2.58, 3.29, .08, (strength-next)/(1-.63*next));
        fire(t, age+1, 2.58, 3.29, .08, next);
        t.draw();
    }

    // Small spill from the surrounding fire onto the skin. Keep the face
    // readable, respect terrain depth and never draw over another entity pass.
    static void reflectedLight(DbeMobEntity mob, float yaw, float partial, float weight) {
        float power = weight * (1 - mob.rushGlow(partial));
        if (power <= .01f) return;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glRotatef(yaw - 180 - RenderManager.instance.playerViewY,0,1,0);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            float light = power*(.92f+.08f*(float)Math.sin((mob.ticksExisted+partial)*.45));
            for (int side=-1;side<=1;side+=2) {
                glow(.53*side,1.67,.73,.82,0xFF7938,(int)(light*42));
                glow(.46*side,.29,.61,.63,0xFF9146,(int)(light*46));
            }
        }
    }

    private static void glow(double x,double y,double w,double h,int tint,int alpha) {
        Tessellator t = Tessellator.instance;
        t.startDrawing(GL11.GL_TRIANGLE_FAN);
        t.setColorRGBA_I(tint,alpha);
        t.addVertex(x,y,-.47);
        t.setColorRGBA_I(tint,0);
        for (int i=0;i<=24;i++) {
            double a=i*TAU/24;
            t.addVertex(x+w*Math.cos(a),y+h*Math.sin(a),-.47);
        }
        t.draw();
    }

    // The lower edge embraces both flanks, with the centre at the heels.
    // Break the curvature into strips so the base follows the ground in perspective.
    private static void plume(Tessellator t) {
        t.startDrawing(GL11.GL_QUAD_STRIP);
        for (int i=0;i<=48;i++) {
            double x=i/24.0-1;
            double wrap=Math.sin(Math.min(1,Math.abs(x)*1.84)*Math.PI);
            t.addVertexWithUV(x*3.23,-.30,.06-.42*wrap*wrap,x,-.09);
            t.addVertexWithUV(x*3.23,3.96,.08-.11*wrap*wrap,x,1.20);
        }
        t.draw();
    }

    // Fade on both sides of a broken, flickering band at the foot of the fire.
    private static void groundRim(Tessellator t, float time, float strength) {
        for (int side=-1;side<=1;side+=2) {
            t.startDrawing(GL11.GL_QUAD_STRIP);
            for (int i=0;i<=80;i++) {
                double a=i*TAU/80, x=Math.cos(a), z=Math.sin(a);
                double pulse=Math.sin(a*7-time*.38)+.6*Math.sin(a*11+time*.27);
                double r=.90+.027*pulse+.023*Math.cos(a*4-time*.19);
                double edge=r+side*(side>0 ? .14 : .08);
                t.setColorRGBA_I(0xFF842F,(int)(strength*Math.max(0,18+20*pulse)));
                t.addVertex(x*r,.025,z*r);
                t.setColorRGBA_I(0xFF4112,0);
                t.addVertex(x*edge,.025,z*edge);
            }
            t.draw();
        }
    }

    // Map the flame over a shallow arc wrapping the two flanks. The atlas has
    // a transparent gutter on every tile, including the first and last frame.
    private static void fire(Tessellator t, int frame, double width, double height, double depth, double opacity) {
        frame %= FRAMES;
        double u=(frame%8)/8.0, v=(frame/8)/8.0;
        t.setColorRGBA_I(0xFFFFFF,(int)(255*opacity));
        for (int i=0;i<12;i++) {
            double x=i/6.0-1, y=(i+1)/6.0-1;
            double z0=depth-.72*x*x, z1=depth-.72*y*y;
            double u0=u+i/96.0, u1=u+(i+1)/96.0;
            t.addVertexWithUV(width*x,-.10*height,z0,u0,v+.125);
            t.addVertexWithUV(width*y,-.10*height,z1,u1,v+.125);
            t.addVertexWithUV(width*y,1.14*height,z1,u1,v);
            t.addVertexWithUV(width*x,1.14*height,z0,u0,v);
        }
    }
}
