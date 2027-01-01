package com.dragonblockentities.client;

import JinRyuu.JRMCore.client.config.jrmc.JGConfigClientSettings;
import JinRyuu.JRMCore.entity.EntityCusPar;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import net.minecraftforge.client.event.FOVUpdateEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import org.lwjgl.opengl.GL11;

/** Client-local only. Shakes the view without writing to the player's aim or damaging blocks. */
public final class FormEffects {
    private static long start;
    private static float strength;

    @SubscribeEvent public void update(LivingEvent.LivingUpdateEvent event) {
        if(!(event.entityLiving instanceof DbeMobEntity) || !event.entityLiving.worldObj.isRemote) return;
        DbeMobEntity m=(DbeMobEntity)event.entityLiving;
        if (m.forms.remaining()>0 && !m.forms.returningToBase()) charge(m,m.forms.remaining());
    }

    /** Also used by the visible NPC+ host. Its cached model never receives a living tick. */
    public static void charge(EntityLivingBase m,int left) {
        if(left<=0 || left>FighterForms.DURATION || !m.isEntityAlive()) return;
        Minecraft mc=Minecraft.getMinecraft();
        if(mc.thePlayer==null || m.getDistanceSqToEntity(mc.thePlayer)>32*32) return;
        if(left==5 && FighterForms.shake) {
            strength=Math.max(0,1-m.getDistanceToEntity(mc.thePlayer)/13F);
            start=m.worldObj.getTotalWorldTime();
        }
        if(!FighterForms.effects || !(JGConfigClientSettings.CLIENT_GR1 || JGConfigClientSettings.CLIENT_GR8)) return;
        int count=Math.min(4,JGConfigClientSettings.get_da1());
        for(int i=0;i<count;i++) debris(m,left);
    }

    private static void debris(EntityLivingBase m,int left) {
        java.util.Random rng=m.worldObj.rand;
        double angle=rng.nextDouble()*Math.PI*2, dx=Math.cos(angle), dz=Math.sin(angle);
        double radius=.75+rng.nextDouble()*(1.5+1.75*(1-left/(double)FighterForms.DURATION));
        double x=m.posX+dx*radius, z=m.posZ+dz*radius;
        int bx=MathHelper.floor_double(x),bz=MathHelper.floor_double(z);
        int top=MathHelper.floor_double(m.boundingBox.minY-.01);
        // Sample the actual surface, including low flight over an uneven slope.
        for(int y=top;y>=0 && y>top-5;y--) {
            if(!m.worldObj.blockExists(bx,y,bz)) return;
            Block block=m.worldObj.getBlock(bx,y,bz);
            Material mat=block.getMaterial();
            if(mat.isLiquid()) return;
            if(!mat.isSolid()) continue;
            if(m.worldObj.getBlock(bx,y+1,bz).getMaterial().isSolid()) return;
            boolean grass=mat==Material.grass;
            if(!grass && mat!=Material.ground && mat!=Material.rock) return;
            if(JGConfigClientSettings.CLIENT_GR1) fragment(m,x,y+1.03,z,dx,dz,false);
            if(grass && JGConfigClientSettings.CLIENT_GR8) fragment(m,x,y+1.06,z,dx,dz,true);
            return;
        }
    }

    // DBC's own EntityAura2 atlas: 0..12 are stones, 16..23 are blades of grass.
    private static void fragment(EntityLivingBase m,double x,double y,double z,double dx,double dz,boolean grass) {
        java.util.Random rng=m.worldObj.rand;
        boolean model=grass ? JGConfigClientSettings.CLIENT_GR11 : JGConfigClientSettings.CLIENT_GR10;
        int first=grass ? 16 : 0, count=grass ? 8 : 13;
        // The player effect is normally seen from inside the aura. In front
        // of an NPC large foreground stones can mask the entire face.
        float size=grass ? .005F+rng.nextFloat()*.009F : .0035F+rng.nextFloat()*.009F;
        net.minecraft.entity.Entity eye=Minecraft.getMinecraft().renderViewEntity;
        if(eye!=null) {
            double distance=eye.getDistanceToEntity(m);
            if(distance>1) size*=Math.min(1D,eye.getDistance(x,y,z)/distance);
        }
        double drift=.012+.025*rng.nextDouble();
        EntityCusPar part=new EntityCusPar("jinryuudragonbc:bens_particles.png",m.worldObj,1,1,
                x,y,z,0,0,0,dx*drift,.05+rng.nextDouble()*.2,dz*drift,grass?(rng.nextFloat()-.5F)*.001F:0,
                first+rng.nextInt(count),first,count,32,true,.5F,false,0,1,"",160,0,size,0,0,0,
                255,255,255,0,0,0,0,0,0,2,.7F,0,.95F,1,.01F,model,model?(grass?0:1):-1,false,null);
        m.worldObj.spawnEntityInWorld(part);
    }

    @SubscribeEvent public void camera(FOVUpdateEvent e) {
        if(strength<=0 || !FighterForms.shake) return;
        long age=e.entity.worldObj.getTotalWorldTime()-start;
        if(age<0 || age>=8) { strength=0; return; }
        e.newfov*=1+(age%2==0?1:-1)*strength*(1-age/8F)*.045F;
    }

    static void sparks(DbeMobEntity mob,float partial) {
        int left=mob.forms.remaining();
        if(!FighterForms.effects || left==0 || left>20 || mob.forms.returningToBase()) return;
        float size=mob.height/1.8F/mob.currentScale()[0];
        try(KiRenderState ignored=new KiRenderState()) {
            GL11.glScalef(size,size,size);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
            GL11.glPushAttrib(GL11.GL_LINE_BIT);
            for(int arc=0;arc<3;arc++) {
                double base=(mob.ticksExisted+partial)*.13+arc*2.094;
                for(int pass=0;pass<2;pass++) {
                    GL11.glLineWidth(pass==0?3:1);
                    if(pass==0) GL11.glColor4f(.27F,.65F,1F,.6F);
                    else GL11.glColor4f(.87F,.99F,1F,1F);
                    GL11.glBegin(GL11.GL_LINE_STRIP);
                    for(int j=0;j<10;j++) {
                        double a=base+.19*Math.sin((left/2)*18+j*7.8+arc*12.6);
                        double r=.65+.19*Math.cos((left/2)*3.5+j*4.3);
                        GL11.glVertex3d(Math.sin(a)*r,.10+j*.226,Math.cos(a)*r);
                    }
                    GL11.glEnd();
                }
            }
            GL11.glPopAttrib();
        }
    }
}
