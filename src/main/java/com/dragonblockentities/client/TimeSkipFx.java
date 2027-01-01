package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/** Two paused ticks of blue glass. Facets split at the contact frame and fall away. */
final class TimeSkipFx {
    private static final double TAU = 2*Math.PI;
    private static final int WHITE = 0xe5ffff, ICE = 0x72efff, VIOLET = 0x896dff;
    private TimeSkipFx() {}

    static void draw(DbeKiImpact fx, float partial) {
        float t = fx.ticksExisted + partial, size = fx.radius();
        Tessellator b = Tessellator.instance;
        GL11.glScalef(size,size,size);
        GL11.glRotatef(-RenderManager.instance.playerViewY,0,1,0);
        GL11.glRotatef(RenderManager.instance.playerViewX,1,0,0);
        b.startDrawing(GL11.GL_TRIANGLES);
        if (fx.kind() == DbeKiImpact.SKIP_TELL) {
            double f = Math.min(1,t/6);
            // Close a broken lens on the shoulders. Keep the face legible.
            double radius = 1.29-.79*f;
            for (int j=0;j<6;j++) {
                double a = j*TAU/6 + f*.45;
                arc(b,a,a+.78,radius,.052,.1,0x5649dd,116);
                arc(b,a,a+.65,radius,.014,.11,ICE,222);
                cut(b,Math.cos(a)*radius,Math.sin(a)*radius,Math.cos(a)*radius*.87,
                        Math.sin(a)*radius*.87,.12,.016,WHITE,212);
            }
            double r = Math.sin(f*Math.PI)*1.12;
            cut(b,-r,.43,r,.43,.51,.035,VIOLET,165);
            cut(b,-r,.43,r,.43,.52,.009,WHITE,241);
        } else {
            double open = Math.min(1,Math.max(0,(t-2)/10));
            double scatter = 1-(1-open)*(1-open);
            int light = (int)(250*(1-open)*(1-open));
            double phase = (fx.getEntityId()&15)*.31;
            double radius = 1.26+.88*scatter;
            for (int i=0;i<16;i++) {
                double a = phase+i*TAU/16, next = a+TAU/16;
                double d = .5+.46*Math.cos(i*2.71);
                double x = .17*scatter*Math.cos(a), y = .17*scatter*Math.sin(a);
                double side = .47+scatter*(d-.75);
                double ax = radius*Math.cos(a), ay = radius*Math.sin(a);
                double bx = radius*Math.cos(next), by = radius*Math.sin(next);
                // Translucent indigo panels have a clear centre and a luminous outer rim.
                v(b,x,y,side,0x655be1,light/22);
                v(b,ax,ay,side-.18,0x4237ea,light/4);
                v(b,bx,by,side-.18,0x12469d,light/3);
                arc(b,a,next-.012-scatter*.17,radius,.052,.32,VIOLET,light/2);
                arc(b,a,next-.016-scatter*.18,radius,.013,.33,i%3==1?WHITE:ICE,light);
                if (i%2==0) {
                    double inner = (.37+d*.28)+scatter*.7;
                    double cx = inner*Math.cos(a+.10), cy = inner*Math.sin(a+.10);
                    cut(b,cx,cy,ax,ay,.56,.029,0x737aff,light/2);
                    cut(b,cx,cy,ax,ay,.57,.007,WHITE,light);
                    cut(b,cx,cy,cx*.74,cy*.74,.57,.005,ICE,light);
                    cut(b,cx,cy,cx+.35*bx,cy+.35*by,.56,.005,ICE,light*2/3);
                }
            }
            if (open>0) {
                double flash = Math.max(0,1-open*3.5);
                for(int i=0;i<4;i++){
                    double a = .26+i*TAU/4, r = 1.85-.33*(i%2);
                    cut(b,0,0,r*Math.cos(a),r*Math.sin(a),.61,.074*flash,ICE,(int)(168*flash));
                    cut(b,0,0,r*Math.cos(a),r*Math.sin(a),.62,.022*flash,WHITE,(int)(246*flash));
                }
            }
            // A fixed distribution keeps the shards motionless until the break.
            for (int j=0;j<36;j++){
                double a = j*2.39996+phase, d = .5+.5*Math.cos(j*1.817);
                double r = .7+.50*d+scatter*(.58+1.47*d);
                double z = .83*Math.sin(j*5.13)*(1+scatter);
                double x = Math.cos(a)*r,y = Math.sin(a)*r-open*open*.50;
                double spin = a+.35+open*(j%2==0?3:-4);
                double dx = Math.cos(spin),dy = Math.sin(spin);
                double len = (.07+.21*d)*(1-open*.47), w = len*(.14+.15*Math.sin(j*.4)*Math.sin(j*.4));
                int alpha = (int)((1-open)*(110+130*Math.min(1,open*9)));
                v(b,x+dx*len,y+dy*len,z+.06,WHITE,alpha);
                v(b,x-w*dy,y+w*dx,z,ICE,alpha*3/4);
                v(b,x+dy*w,y-dx*w,z-.05,VIOLET,alpha/2);
                cut(b,x+dx*len,y+dy*len,x-w*dy,y+w*dx,z+.04,.009,WHITE,alpha);
            }
        }
        b.draw();
    }

    private static void v(Tessellator b,double x,double y,double z,int color,int opacity) {
        b.setColorRGBA_I(color,opacity);
        b.addVertex(x,y,z);
    }

    private static void arc(Tessellator b,double a,double end,double r,double w,double z,int col,int alpha) {
        for (int i=0;i<5;i++){
            double f=a+(end-a)*i/5,g=a+(end-a)*(i+1)/5;
            double x=Math.cos(f),y=Math.sin(f),u=Math.cos(g),v=Math.sin(g);
            v(b,x*r,y*r,z,col,alpha);v(b,x*(r+w),y*(r+w),z,col,alpha/2);v(b,u*r,v*r,z,col,alpha);
            v(b,u*r,v*r,z,col,alpha);v(b,x*(r+w),y*(r+w),z,col,alpha/2);v(b,u*(r+w),v*(r+w),z,col,alpha/2);
        }
    }

    private static void cut(Tessellator b,double x,double y,double u,double v,double z,double w,int col,int alpha) {
        double k = w/Math.max(.001,Math.hypot(u-x,v-y)), dx=(v-y)*k,dy=(x-u)*k;
        v(b,x-dx,y-dy,z,col,alpha);v(b,x+dx,y+dy,z,col,alpha);v(b,u,v,z,col,alpha);
    }
}
