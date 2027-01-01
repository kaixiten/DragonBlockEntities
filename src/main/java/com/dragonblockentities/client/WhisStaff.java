package com.dragonblockentities.client;

import javax.vecmath.Matrix4f;
import javax.vecmath.Point3f;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/** The Whis HD rig has no weapon bone. Keep the rod vertical through the moving fist. */
final class WhisStaff {
    private boolean enabled,ready;
    private final Point3f hand=new Point3f();
    void clear() { enabled=ready=false; }
    void enable() { enabled=true; }
    void grip(Matrix4f transform) {
        if(!enabled) return;
        hand.set(5.4F/16,15.55F/16,.2F/16);
        transform.transform(hand);
        ready=true;
    }

    void draw() {
        if(!ready) return;
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glTranslated(hand.x,hand.y,hand.z);
            GL11.glScalef(1F/16,1F/16,1F/16);
            Tessellator t=Tessellator.instance;
            t.startDrawingQuads();
            box(t,0,-1,0,.82F,32,.82F,0xedaa37);
            box(t,0,-16.2F,0,1.05F,1.4F,1.05F,0x713a34);
            box(t,0,12,0,.94F,4,.94F,0x642955);
            box(t,0,14.5F,0,1.4F,1.2F,1.4F,0xf8cf61);
            box(t,0,15.15F,0,2.2F,.66F,1.25F,0xb6772b);
            for(int i=0;i<24;i++) {
                double angle=i*Math.PI/12;
                box(t,(float)Math.cos(angle)*3,18.4F+(float)Math.sin(angle)*3,0,
                        .84F,.84F,.65F,0x9ce8ff);
            }
            box(t,0,18.4F,0,3.35F,3.35F,3.35F,0x171b30);
            box(t,.69F,19.13F,-1.69F,.8F,.74F,.08F,0xc6e2ff);
            t.draw();
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void box(Tessellator t,float x,float y,float z,float w,float h,float d,int rgb) {
        for(int axis=0;axis<3;axis++) for(int sign=-1;sign<=1;sign+=2) {
            float shade=axis==0?.78F:axis==1?(sign>0?1:.56F):.92F;
            t.setColorOpaque_F((rgb>>16)*shade/255,((rgb>>8)&255)*shade/255,(rgb&255)*shade/255);
            for(int j=0;j<4;j++) {
                float a=(j==0||j==3)?-1:1, b=j<2?-1:1;
                t.addVertex(x+w*.5*(axis==0?sign:a),y+h*.5*(axis==1?sign:axis==0?a:b),z+d*.5*(axis==2?sign:b));
            }
        }
    }
}
