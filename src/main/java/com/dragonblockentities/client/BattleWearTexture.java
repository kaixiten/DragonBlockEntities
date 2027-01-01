package com.dragonblockentities.client;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

/** Shared transparent marks for the public rig. Never read or replace a character skin. */
final class BattleWearTexture {
    private static ResourceLocation location;

    static ResourceLocation get() {
        if (location == null) {
            location = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation(
                "dbe_battle_wear", new DynamicTexture(new BattleWearTexture().paintSheet()));
        }
        return location;
    }

    static final int RES=128;
    private final BufferedImage sheet=new BufferedImage(16*RES,8*RES,BufferedImage.TYPE_INT_ARGB);
    private final Graphics2D g=sheet.createGraphics();
    static final int INK=0x1d111e, SHADOW=0x592133, RUST=0x9c3235, RED=0xc34137;
    static final int SKIN=0xf5b38b, SKIN_D=0xb56851, MOSS=0x68b538, MOSS_D=0x316322;
    static final int NAVY=0x183967, NAVY_D=0x081731, DARK=0x272233, DARK_D=0x0b0811;
    private void tile(int col,int stage) {
        int x=col%16*RES,y=(col/16*4+stage-1)*RES;
        g.setTransform(new AffineTransform());
        g.setClip(x,y,RES,RES);
        g.translate(x,y);
    }
    static Polygon poly(int... a) {
        Polygon p=new Polygon();
        for(int i=0;i<a.length;i+=2)p.addPoint(a[i],a[i+1]);
        return p;
    }
    private void fill(int color,int... a) {
        g.setColor(new Color(color,true));
        g.fill(poly(a));
    }
    private void paint(int color,int... a) { fill(color|0xff000000,a); }

    // Broad bruise, two broken ink strokes and dry hatching. Local centre = 0,0.
    private void bruise(int x,int y,double w,double h,double angle,int n) {
        AffineTransform t=g.getTransform();
        g.translate(x,y);g.rotate(angle);g.scale(w,h);
        fill(0x82531922,-28,1,-13,-8,-10,-5,7,-11,0,-6,22,-9,18,-4,31,-6,11,3,17,3,0,9,-11,6,-25,9,-18,4);
        if(n>1)paint(SHADOW,-22,1,-2,-5,3,-4,25,-7,9,0,12,1,-2,4,-10,3,-28,6);
        paint(INK,-30,4,-8,-2,-5,-1,26,-7,7,-1,1,-1,-3,1,-15,2);
        if(n>1)paint(RED,-21,4,-7,0,0,1,14,-2,0,3,-6,2);
        paint(INK,-15,9,-3,5,10,4,-2,8);
        paint(INK,-23,-5,-14,-10,-16,-6);
        paint(INK,9,9,23,4,17,8);
        if(n>2) {
            paint(SHADOW,-9,2,-4,2,-7,14,-6,19,-9,21,-10,14);
            paint(RUST,-9,3,-6,3,-9,15);
        }
        g.setTransform(t);
    }
    private void cheek(int n) {
        bruise(23,89,.57,.70,-.24,n);
        paint(INK,10,85,14,78,13,84);
        paint(INK,15,86,20,76,18,84);
        if(n>=2){
            bruise(108,85,.48,.69,.48,n-1);
            paint(SHADOW,13,96,16,93,15,104,12,107);
            paint(INK,99,95,109,98,107,100);
        }
        if(n>=3) {
            bruise(30,26,.64,.66,-.62,2);
            paint(SHADOW,33,24,37,20,37,29,31,36,30,44,27,47,29,35,33,30);
            paint(RUST,34,24,36,23,35,30,30,35);
            paint(INK,79,110,89,105,83,110);
            paint(SHADOW,71,106,76,105,78,112,76,119,73,122,74,113);
        }
        if(n==4){
            paint(SHADOW,103,85,110,87,111,94,107,106,108,110,105,117,103,107,106,96);
            paint(RED,106,88,109,89,109,94,105,105,107,94);
            paint(RUST,16,95,18,93,17,108,13,114,14,121,11,118,12,111,15,106);
            paint(INK,82,29,103,36,97,37,87,34);
            paint(INK,91,29,104,33,100,34);
        }
    }

    private void rip(int x,int y,double sx,double sy,double tilt,int under,int shadow,int fibre,boolean wound) {
        AffineTransform t=g.getTransform();Shape clip=g.getClip();
        g.translate(x,y);g.rotate(tilt);g.scale(sx,sy);
        // Frayed rim, deep shadow, lip of the cloth, lit undershirt or skin.
        paint(INK,-70,9,-42,-4,-30,-5,-50,-10,-18,-13,-25,-21,-4,-16,25,-32,15,-20,47,-25,
                34,-14,70,-19,46,-9,34,-1,45,1,26,8,29,14,5,10,-30,26,-19,16,-51,21,-33,10);
        paint(fibre,-48,18,-23,7,-37,6,-15,4,7,-2,25,11,4,8,-22,21,-17,14);
        paint(fibre,-41,-9,-19,-13,-7,-8);
        paint(fibre,21,-19,44,-24,30,-15);
        int[] hole={-46,5,-24,-3,-18,-8,-28,-9,-8,-11,13,-23,5,-13,32,-18,26,-10,53,-15,25,-2,32,1,18,6,3,5,-15,16,-7,8,-30,13,-22,5};
        paint(shadow,hole);g.clip(poly(hole));
        paint(under,-49,12,-12,-5,-3,-4,11,-10,11,-6,50,-14,14,5,-40,25);
        paint(INK,-34,0,-7,-4,-4,-6,-21,0);
        paint(INK,1,9,10,1,27,-3,8,5);
        if(wound)bruise(3,0,.53,.66,-.09,2);
        g.setTransform(t);g.setClip(clip);
    }
    private void gi(int n,int under,int shadow,int fibre,boolean back,boolean layers){
        if(back){g.translate(128,0);g.scale(-1,1);}
        int y=back?68:layers&&under==NAVY?84:64;
        rip(27,y,.28+.18*n,.28+.25*n,back?.22:-.32,under,shadow,fibre,!layers&&n>=3);
        paint(INK,7,y+14,30,y+8,17,y+13);
        if(n>=2) {
            rip(108,27,.38+.18*n,.29+.37*n,-.65,under,shadow,fibre,!layers&&n==4);
            paint(INK,81,58,101,43,95,51);
            paint(INK,92,59,114,43,99,57);
        }
        if(n>=3) {
            if(layers)rip(19,y,.14*n,.16*n,-.35,SKIN,SKIN_D,0x2b527c,true);
            if(under==NAVY || back)rip(89,114,.18*n,.12*n,-.06,under,shadow,fibre,false);
        }
        if(n==4){
            rip(11,24,.71,1.17,.5,under,shadow,fibre,!layers);
            if(layers)rip(116,16,.63,.86,-.6,SKIN,SKIN_D,NAVY,true);
        }
    }
    private void armor(int n){
        paint(INK,0,16,22,30,25,27,39,34,35,41,57,47,31,44,33,37,25,33,21,35);
        paint(INK,28,32,33,20,46,9,38,21,33,34);
        paint(0xffffff,6,26,21,36,26,34,22,39);
        if(n<2)return;
        paint(INK,0,16,10,12,24,21,23,27,41,31,37,45,19,50,16,43,6,47,0,41);
        paint(NAVY_D,0,22,8,16,17,22,18,29,36,34,33,41,20,44,14,37,5,42,-2,39);
        paint(NAVY,1,25,15,24,18,35,29,36,17,41,13,35,3,40);
        paint(0xcdd8e1,0,42,7,48,16,43,21,55,36,45,19,51,15,47,6,53);
        paint(INK,14,44,25,61,21,71,39,86,16,72,20,61);
        paint(INK,108,46,101,60,125,75,103,71,89,83,97,67,80,60,99,59);
        if(n<3)return;
        paint(INK,133,68,101,58,89,61,97,69,81,77,93,84,82,97,104,94,116,105,134,83);
        paint(NAVY_D,129,71,104,61,99,64,103,70,88,76,98,82,91,91,107,89,116,99,130,84);
        paint(NAVY,130,82,113,67,102,72,111,76,93,88,112,87,116,95);
        paint(0xecf3ff,94,86,87,97,104,94,102,100,81,101);
        paint(INK,93,78,72,75,68,86,55,90,63,85,69,71);
        paint(INK,27,45,39,64,52,56,64,77,52,62,36,69);
        if(n==4) {
            paint(INK,-1,0,27,0,24,19,37,16,51,32,42,52,20,49,17,64,-2,59);
            paint(NAVY_D,0,0,22,0,19,26,34,21,46,34,40,46,18,43,12,58,0,53);
            paint(NAVY,1,8,16,4,12,32,21,31,36,27,23,40,11,41,6,51,-1,48);
            paint(INK,51,32,71,39,89,23,81,35,104,24,80,41,67,44);
            rip(14,33,.37,.57,-.65,SKIN,SKIN_D,0x4068ae,true);
        }
    }
    BufferedImage paintSheet() {
        for(int n=1;n<=4;n++){
            tile(0,n);cheek(n);
            tile(1,n);bruise(29,67,.75,.78,-.47,n);
            if(n>=2)bruise(100,31,.78,.71,.41,n-1);
            if(n>=3)bruise(88,97,1,.9,-.5,n-1);
            if(n==4)bruise(13,19,.59,.84,.34,3);
            tile(2,n);bruise(54,65,1.4,.92,-.54,n);
            if(n>=2)bruise(95,21,1,.8,.1,n-1);
            if(n>=3)bruise(77,100,1.2,1,.33,n);
            tile(3,n);if(n>=2)bruise(51,43,1.2,.97,.43,n-1);
            if(n>=3)bruise(33,87,.92,.91,-.56,n);
            if(n==4)bruise(89,97,1.1,.69,-.3,3);
            tile(4,n);if(n>=2)bruise(78,36,1.33,.84,-.39,n-1);
            tile(5,n);if(n>=3)bruise(71,69,1.4,1,.32,n);
            tile(6,n);armor(n);
            tile(7,n);g.translate(128,0);g.scale(-1,1);armor(n);
            for(int j=0;j<2;j++){
                boolean back=j>0;
                tile(8+j,n);gi(n,NAVY,NAVY_D,0xffb143,back,true);
                tile(10+j,n);gi(n,SKIN,SKIN_D,0x8575b1,back,false);
                tile(12+j,n);gi(n,DARK,DARK_D,0x8896c2,back,true);
                tile(14+j,n);gi(n,MOSS,MOSS_D,0x76559b,back,false);
            }
            int[] edge={0xf89630,0x66508e,0x4071b4,0x716695,0xb8b6cc,0x584779};
            for(int i=0;i<edge.length;i++) {
                boolean green=i==5;
                int base=green?MOSS:SKIN,shade=green?MOSS_D:SKIN_D;
                tile(16+i*2,n);
                if(n>=2)rip(44,81,.22*n,.33*n,-.25,base,shade,edge[i],n>=3);
                if(n>=3)rip(101,32,.52,.52,-.34,base,shade,edge[i],false);
                if(n>=4)rip(7,105,.69,.66,-.21,base,shade,edge[i],false);
                tile(17+i*2,n);
                if(n>=3)rip(97,63,.2*n,.31*n,.46,base,shade,edge[i],n==4);
                if(n>=4)rip(88,93,.51,.3,.43,base,shade,edge[i],false);
            }
            for(int j=0;j<2;j++) {
                int edgeColor=j==0?0x2e5999:0x7578a1;
                tile(28+j*2,n);
                if(n>=2)rip(69,27,.21*n,.25*n,-.51,SKIN,SKIN_D,edgeColor,n>=3);
                if(n>=3)rip(32,49,.59,.32,-.46,SKIN,SKIN_D,edgeColor,false);
                tile(29+j*2,n);
                if(n>=3)rip(40,90,.2*n,.29*n,.2,SKIN,SKIN_D,edgeColor,n>=4);
            }
        }
        g.dispose();
        return sheet;
    }
}
