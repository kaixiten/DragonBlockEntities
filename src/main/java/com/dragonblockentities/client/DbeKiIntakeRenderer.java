package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiIntake;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/** The incoming energy itself contracts. No separate surface surrounds the shot. */
public final class DbeKiIntakeRenderer extends Render {
    private final KiStream stream=new KiStream();
    private final KiWaveFx material=new KiWaveFx();

    @Override public void doRender(Entity e,double x,double y,double z,float yaw,float partial) {
        DbeKiIntake fx=(DbeKiIntake)e;
        Vec3 axis=fx.out();
        float t=fx.progress(partial);
        if (t>=1 || axis==null) return;
        net.minecraft.entity.EntityLivingBase body=fx.receiver();
        Vec3 a=fx.anchor(body,partial,fx.palm() && body!=null ? DbeChargeRenderer.intakeOffset(body) : null);
        double ox=x+a.xCoord-(e.lastTickPosX+(e.posX-e.lastTickPosX)*partial);
        double oy=y+a.yCoord-(e.lastTickPosY+(e.posY-e.lastTickPosY)*partial);
        double oz=z+a.zCoord-(e.lastTickPosZ+(e.posZ-e.lastTickPosZ)*partial);

        float age=fx.age(partial);
        KiPalette palette=new KiPalette(fx.core(),fx.tint(),true,1,1);
        try(KiRenderState ignored=new KiRenderState()) {
            GL11.glTranslated(ox,oy,oz);
            float[] g=fx.spirit()?SPIRIT:palette.glow;
            float contact=1-smooth(.74f,1,t);
            KiLight.draw(0,0,0,Math.min(.59f,.21f+fx.radius()*.26f)*contact,
                    g[0],g[1],g[2],.5f*contact);
            if(fx.trail().length>0) {
                drainBeam(fx,palette,a,axis,t,age,ActiveRenderInfo.objectX-ox,
                        ActiveRenderInfo.objectY-oy,ActiveRenderInfo.objectZ-oz);
                return;
            }
            float radius=fx.radius()*(1-smooth(.03f,.93f,t));
            if(radius<.008f)return;
            // Pull the front edge ahead while the back continues moving toward the hands.
            float d=radius+fx.approach()*(1-smooth(.08f,.96f,t));
            GL11.glTranslated(axis.xCoord*d,axis.yCoord*d,axis.zCoord*d);
            if(fx.disc()) {
                float spin=age*28;
                GL11.glRotatef(spin,0,1,0);
                KiDiscFx.draw(radius,.10f,palette,1,age,KiContraction.disc(axis,radius,d,spin));
            } else if(fx.spirit()) {
                KiSpiritBombFx.draw(radius,age,1,KiContraction.ball(axis,radius,d));
            } else {
                // Round cards emit unit coordinates under an existing uniform scale.
                KiOrbCard.drawRound(radius,palette,0,KiContraction.ball(axis,1,d/radius));
            }
        }
    }

    private static final float[] SPIRIT={.30f,.85f,1};

    private void drainBeam(DbeKiIntake fx,KiPalette palette,Vec3 a,Vec3 axis,float t,float age,
                           double cx,double cy,double cz) {
        Vec3[] path=fx.trail();
        int n=path.length;
        double neck=Math.min(1.5,a.distanceTo(path[0])*.6);
        Vec3 end=a.addVector(axis.xCoord*neck,axis.yCoord*neck,axis.zCoord*neck);
        while(n>1 && path[n-1].distanceTo(a)<neck) n--;
        double total=neck+path[n-1].distanceTo(end);
        for(int i=1;i<n;i++) total+=path[i-1].distanceTo(path[i]);
        double trim=total*smooth(0,1,t);
        stream.begin(cx,cy,cz);
        for(int i=0;i<=n;i++) {
            Vec3 p=i==n?end:path[i], q=i==n?a:i==n-1?end:path[i+1];
            double span=p.distanceTo(q);
            if(trim>=span || span<1.e-6) { trim=Math.max(0,trim-span); continue; }
            double f=trim/span;
            stream.add(p.xCoord+(q.xCoord-p.xCoord)*f-a.xCoord,p.yCoord+(q.yCoord-p.yCoord)*f-a.yCoord,
                    p.zCoord+(q.zCoord-p.zCoord)*f-a.zCoord,1);
            trim=0;
        }
        stream.add(0,0,0,1);
        float width=fx.radius()*(1-smooth(.23f,.99f,t));
        stream.drawIntake(material,palette,width,age+3*t);
    }

    private static float smooth(float a,float b,float t) {
        t=Math.min(1,Math.max(0,(t-a)/(b-a)));
        return t*t*(3-2*t);
    }

    @Override protected ResourceLocation getEntityTexture(Entity entity) { return null; }
}
