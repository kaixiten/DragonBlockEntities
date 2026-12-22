package com.dragonblockentities.client;

import com.dragonblockentities.lib.ModVars;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** Camera-facing soft energy sprite used by ki orbs / beams. */
public final class KiGlow {

    private static final ResourceLocation TEX =
        new ResourceLocation(ModVars.MOD_ID, "textures/effect/ki_glow.png");

    private KiGlow() {}

    public static void draw(double x, double y, double z, float size,
                            float r, float g, float b, float alpha) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            return;
        }
        boolean texture = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);

        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1.0F, 0.0F, 0.0F);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glDepthMask(false);
        mc.getTextureManager().bindTexture(TEX);
        GL11.glColor4f(r, g, b, alpha);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0.0F, 0.0F); GL11.glVertex3f(-size, -size, 0.0F);
        GL11.glTexCoord2f(1.0F, 0.0F); GL11.glVertex3f(size, -size, 0.0F);
        GL11.glTexCoord2f(1.0F, 1.0F); GL11.glVertex3f(size, size, 0.0F);
        GL11.glTexCoord2f(0.0F, 1.0F); GL11.glVertex3f(-size, size, 0.0F);
        GL11.glEnd();
        GL11.glPopMatrix();

        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(depthMask);
        if (!texture) {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
        }
        if (cull) {
            GL11.glEnable(GL11.GL_CULL_FACE);
        }
        if (lighting) {
            GL11.glEnable(GL11.GL_LIGHTING);
        }
    }
}
