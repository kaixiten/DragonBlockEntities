package com.dragonblockentities.client;

import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/** Pull vertices on the leading side of the actual projectile into the contact point.
 * The unchanged back half retains its round silhouette, surface colours and markings. */
final class KiContraction {
    private final float x,y,invRadius,stretch,narrow,drop;
    private final boolean disc;

    private KiContraction(double u,double v,double h,float radius,float distance,boolean disc) {
        this.disc=disc;
        double projection=Math.hypot(u,v);
        x=(float)(u/Math.max(1.e-5,projection));
        y=(float)(v/Math.max(1.e-5,projection));
        invRadius=1/Math.max(.001f,radius);
        stretch=Math.max(0,(float)projection*distance-radius);
        narrow=.94f*KiOrbCard.smooth(.05f,.8f,stretch*invRadius);
        drop=distance*(float)h*KiOrbCard.smooth(.1f,.58f,(float)projection);
    }

    static KiContraction ball(Vec3 out,float radius,float distance) {
        // Inverse of KiLight.faceCamera, including the view pitch.
        double yaw=Math.toRadians(RenderManager.instance.playerViewY);
        double pitch=Math.toRadians(RenderManager.instance.playerViewX);
        double u=out.xCoord*Math.cos(yaw)+out.zCoord*Math.sin(yaw);
        double z=out.zCoord*Math.cos(yaw)-out.xCoord*Math.sin(yaw);
        return new KiContraction(u,out.yCoord*Math.cos(pitch)+z*Math.sin(pitch),
                z*Math.cos(pitch)-out.yCoord*Math.sin(pitch),radius,distance,false);
    }

    static KiContraction disc(Vec3 axis,float radius,float distance,float spin) {
        double angle=Math.toRadians(spin);
        return new KiContraction(axis.xCoord*Math.cos(angle)-axis.zCoord*Math.sin(angle),
                axis.zCoord*Math.cos(angle)+axis.xCoord*Math.sin(angle),axis.yCoord,radius,distance,true);
    }

    void emit(float px,float py,float pz) {
        float a=px,b=disc?pz:py,h=disc?py:pz;
        float along=a*x+b*y;
        if (along>=0) { GL11.glVertex3f(px,py,pz);return; }
        float u=Math.min(1,-along*invRadius);
        float pull=u*u;
        float across=(b*x-a*y)*(1-narrow*pull*(3-2*u));
        along-=stretch*pull;
        h=h*(1-pull)-drop*pull;
        float s=along*x-across*y,t=along*y+across*x;
        if(disc) GL11.glVertex3f(s,h,t);
        else GL11.glVertex3f(s,t,h);
    }
}
