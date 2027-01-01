package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/** A shell around the fighter. Model forward is -Z, and the motion echo owns the wake. */
final class KaiokenFx {
    private KaiokenFx() {}

    static float age(DbeMobEntity mob,float partial) {
        return SkillRegistry.KAIOKEN_ATTACK.castTicks-mob.castTimerTicks()+partial;
    }

    private static float clamp(double n) { return (float)Math.max(0,Math.min(1,n)); }

    private static final int N=96;
    private static final float[] X=new float[N+1], Y=new float[N+1];
    static {
        for (int i=0;i<=N;i++) {
            X[i]=(float)Math.cos(i*Math.PI*2/N);
            Y[i]=(float)Math.sin(i*Math.PI*2/N);
        }
    }

    static void mantle(DbeMobEntity mob,float yaw,float partial) {
        boolean wave=mob.kaiokenWave();
        float t=mob.ticksExisted+partial;
        float age=age(mob,partial);
        double speed=Math.hypot(mob.posX-mob.prevPosX,mob.posZ-mob.prevPosZ);
        float drive=wave ? 0 : clamp(speed*1.6);
        float brake=wave ? 0 : clamp(1-Math.abs(age-9.8)/2.1);
        float power=wave ? (mob.isCasting() ? .96F : .82F) : clamp((age+1)/2.5)*(1-.30F*brake);
        try (KiRenderState ignored=new KiRenderState()) {
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            // Anchor at the chest in model space before projecting the fiery outline.
            // The opaque skin draws next, masking the inner glow over the face and fists.
            GL11.glTranslated(0,1.14-.11*drive,-.14-.26*drive);
            GL11.glRotatef(yaw-180,0,1,0);
            KiLight.faceCamera();
            float forward=(float)Math.sin(Math.toRadians(yaw-RenderManager.instance.playerViewY));
            GL11.glRotatef(-34*drive*forward,0,0,1);
            GL11.glScalef((.89F+.08F*drive)*(.94F+.06F*power),1.16F+.12F*drive,1);
            // Broken outer edge and a translucent inner band, never bars across the skin.
            for(int layer=0;layer<3;layer++) {
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA,layer==2 ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for(int i=0;i<=N;i++) {
                    float x=X[i], y=Y[i];
                    double flow=y*9-t*.91+x*3;
                    float noise=(float)(.063*Math.sin(flow)+.041*Math.cos(flow*2.3+x*5)+.028*Math.sin(i*Math.PI*5/12+t));
                    float edge=.93F+noise+.045F*y;
                    float glow=power*(.79F+.21F*(float)Math.sin(flow*1.56));
                    if(layer==0) {
                        rim(x,y,.42F,.05F*power);
                        rim(x,y,edge,.76F*glow);
                    } else if(layer==1) {
                        rim(x,y,edge,.76F*glow);
                        rim(x,y,edge+.22F+noise,0);
                    } else {
                        rim(x,y,edge-.15F,0);
                        rim(x,y,edge,.48F*glow);
                    }
                }
                GL11.glEnd();
            }
            // Small flame tongues flow up both flanks, curling out and then inward.
            for(int side=-1;side<=1;side+=2) for(int i=0;i<22;i++) {
                float p=(float)((i*.618034+t*.042+side*.17)%1);
                float a=-1.20F+2.68F*p;
                float r=.88F+.14F*(float)Math.cos(i*23.4+side+t*.45);
                float length=.18F+.20F*(float)(.5+.5*Math.sin(i*5.72+side));
                float alpha=power*clamp(p*5)*clamp((1-p)*8);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for(int j=0;j<=4;j++) {
                    float f=j*.25F, curve=a+.24F*f;
                    float x=(float)Math.cos(curve)*r+f*.05F+.032F*(float)Math.sin(f*5+i+t);
                    float y=(float)Math.sin(a)*r+length*f;
                    GL11.glColor4f(1,.035F,.16F,.81F*alpha*(1-f*f));
                    GL11.glVertex3f(side*(x-.096F*(1-f)),y,0);
                    GL11.glColor4f(1,.12F,.33F,.46F*alpha*(1-f));
                    GL11.glVertex3f(side*(x+.08F*(1-f)),y,0);
                }
                GL11.glEnd();
            }
        }
    }

    private static void rim(float x,float y,float radius,float alpha) {
        GL11.glColor4f(1,.012F,.115F,alpha);
        GL11.glVertex3f(x*radius,y*radius,0);
    }

    static void fist() {
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        KiLight.draw(0,0,0,.325F,1,.04F,.07F,.86F);
        KiLight.draw(0,0,0,.135F,1,.69F,.64F,.93F);
    }
}
