package com.dragonblockentities.client.atlas;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.SelectedRoster;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/** Common lighting and scissoring for the catalogue, party model and roster portraits. */
public final class FighterPreview {
    public static DbeMobEntity create(String key,Minecraft mc) {
        DbeMobEntity mob=SelectedRoster.create(key,mc.theWorld);
        if(mob==null)return null;
        mob.onGround=true;
        mob.setPosition(mc.thePlayer.posX,mc.thePlayer.posY,mc.thePlayer.posZ);
        mob.prevPosX=mob.lastTickPosX=mob.posX;
        mob.prevPosY=mob.lastTickPosY=mob.posY;
        mob.prevPosZ=mob.lastTickPosZ=mob.posZ;
        // Detached previews never tick EntityLivingBase. Otherwise the renderer
        // replays the constructor's random head yaw from zero every partial tick.
        mob.prevRotationYaw=mob.rotationYaw=mob.prevRotationYawHead=mob.rotationYawHead=0;
        mob.prevRenderYawOffset=mob.renderYawOffset=0;
        mob.prevRotationPitch=mob.rotationPitch=0;
        return mob;
    }

    // Collision height ignores hair. Include the crest and the small pitch of
    // the full-body camera without changing hit boxes or the portrait framing.
    private static float fullBodyHeight(String key,float height) {
        if ("gt_gogeta_ssj4".equals(key)) return height*1.48F;
        return height*1.35F;
    }

    private final java.nio.FloatBuffer light=org.lwjgl.BufferUtils.createFloatBuffer(4);
    private java.nio.FloatBuffer rgb(float brightness) {
        light.clear();
        light.put(brightness).put(brightness).put(brightness).put(1);
        light.flip();
        return light;
    }

    public void draw(GuiScreen screen, DbeMobEntity preview, float angle, SelectedRoster.Look next,
            int cx,int feet,int available,int left,int top,int right,int bottom,float partial,boolean portrait) {
        if(preview==null || left>=right || top>=bottom) return;
        int width=screen.width,height=screen.height;
        net.minecraft.client.Minecraft mc=net.minecraft.client.Minecraft.getMinecraft();
        float lx=OpenGlHelper.lastBrightnessX,ly=OpenGlHelper.lastBrightnessY;
        float view=RenderManager.instance.playerViewY;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(left*mc.displayWidth/width,(height-bottom)*mc.displayHeight/height,
                (right-left)*mc.displayWidth/width,(bottom-top)*mc.displayHeight/height);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_NORMALIZE);
            GL11.glColor4f(1,1,1,1);
            GL11.glTranslatef(cx,feet,100);
            // Reserve space for both models for the entire loop. Do not jump the camera on commit.
            float h=preview.height,w=preview.width;
            float visible=portrait?h*1.35F:fullBodyHeight(preview.getProfile().registryName,h);
            if(next!=null) {
                h=Math.max(h,next.height);
                w=Math.max(w,next.width);
                visible=Math.max(visible,portrait?next.height*1.35F:fullBodyHeight(next.key,next.height));
            }
            float s=(available-5)/Math.max(visible,w*1.45F);
            if(!portrait)s=Math.min(s,(right-left-3)/Math.max(w*1.6F,h*.88F));
            // Long weapons extend well past the collision box. Keep the same zoom
            // between the two forms and center the tool as the model rotates.
            String key=preview.currentModelKey();
            if(!portrait && "tamagami_1".equals(key)) {
                double yaw=Math.toRadians(angle);
                GL11.glTranslatef((float)((right-left)*(.11*Math.cos(yaw)-.11*Math.sin(yaw))),0,0);
                s*=.76F;
            } else if(!portrait && "tamagami_3".equals(key)) {
                double yaw=Math.toRadians(angle);
                GL11.glTranslatef((float)(.095F*(right-left)*Math.cos(yaw)),0,0);
                s*=.80F;
            } else if (!portrait && "tamagami_2".equals(key)) {
                GL11.glTranslatef((float)(-.11F*(right-left)*Math.sin(Math.toRadians(angle))),0,0);
                s*=.84F;
            }
            GL11.glScalef(-s,s,s);
            GL11.glRotatef(180,0,0,1);
            GL11.glRotatef(135,0,1,0);
            RenderHelper.enableStandardItemLighting();
            // Broad fill avoids turning faces black when the model turns away from the key.
            GL11.glLightModel(GL11.GL_LIGHT_MODEL_AMBIENT,rgb(.78F));
            GL11.glLight(GL11.GL_LIGHT0,GL11.GL_DIFFUSE,rgb(.25F));
            GL11.glLight(GL11.GL_LIGHT1,GL11.GL_DIFFUSE,rgb(.22F));
            GL11.glRotatef(-135,0,1,0);
            GL11.glRotatef(-5,1,0,0);
            GL11.glRotatef(angle,0,1,0);
            RenderManager.instance.playerViewY=180;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,240,240);
            RenderManager.instance.renderEntityWithPosYaw(preview,0,0,0,0,partial);
        } finally {
            RenderManager.instance.playerViewY=view;
            RenderHelper.disableStandardItemLighting();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,lx,ly);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
