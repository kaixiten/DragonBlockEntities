package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;
import net.minecraftforge.client.event.RenderWorldLastEvent;

/**
 * CN: 元气弹汇聚小球的独立世界空间渲染。
 *     不挂在实体模型矩阵下，所以绝不会跟着 NPC 转身。
 * EN: World-space rendering for Spirit Bomb motes; independent from the model matrix.
 */
public final class DbeSpiritMoteRenderer {

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) {
            return;
        }
        float partial = event.partialTicks;
        // CN: RenderWorldLast 的矩阵是相机原点，必须减去 viewer 位置。
        // EN: RenderWorldLast uses camera-relative coordinates; subtract the viewer position.
        double vx = RenderManager.instance.viewerPosX;
        double vy = RenderManager.instance.viewerPosY;
        double vz = RenderManager.instance.viewerPosZ;
        for (Object obj : mc.theWorld.loadedEntityList) {
            if (!(obj instanceof DbeMobEntity)) {
                continue;
            }
            DbeMobEntity mob = (DbeMobEntity) obj;
            StompWave.draw(mob, vx, vy, vz, partial);
            SpeedLines.draw(mob, vx, vy, vz, partial);
            if (!mob.isCasting() || mob.getCastingSkill() != 9) {
                continue;
            }
            float progress = mob.castProgress(partial);
            if (progress >= 0.999F) {
                continue;
            }
            double ex = mob.lastTickPosX + (mob.posX - mob.lastTickPosX) * partial;
            double ey = mob.lastTickPosY + (mob.posY - mob.lastTickPosY) * partial
                + mob.height + 3.0D + progress * 5.5D;
            double ez = mob.lastTickPosZ + (mob.posZ - mob.lastTickPosZ) * partial;
            try (KiRenderState ignored = new KiRenderState()) {
                GL11.glTranslated(ex - vx, ey - vy, ez - vz);
                renderSpiritStream(mob.ticksExisted + partial, 7.5F, KiOrbCard.smooth(.02F, .2F, progress),
                    .12F + 6.48F * (float) Math.pow(progress, 1.3));
            }
        }
    }

    private static final float[][] SPIRIT_SOURCES = new float[50][5];
    static {
        java.util.Random rnd = new java.util.Random(0x5B17);
        for (float[] source : SPIRIT_SOURCES) {
            double yaw = rnd.nextDouble() * Math.PI * 2;
            double pitch = (rnd.nextDouble() - .5) * Math.PI * .7;
            source[0] = (float) (Math.cos(pitch) * Math.sin(yaw));
            source[1] = (float) Math.sin(pitch);
            source[2] = (float) (Math.cos(pitch) * Math.cos(yaw));
            source[3] = rnd.nextFloat();
            source[4] = rnd.nextFloat();
        }
    }

    /** DBE style: particles start far away on fixed directions and fly into the orb. */
    static void renderSpiritStream(float age, float orbSize, float alphaScale, float surfaceRadius) {
        int count = SPIRIT_SOURCES.length;
        float distanceScale = Math.max(12.0F, orbSize * 2.0F);
        // Stop the inward flight at the outer shell instead of letting every
        // mote sink to the white-hot centre. Fade them over the last part of
        // the approach so they vanish smoothly at a much larger radius.
        float stopRadius = Math.max(0.15F, surfaceRadius * 0.68F);
        float fadeStart = Math.max(stopRadius + 0.05F, surfaceRadius * 1.05F);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i = 0; i < count; i++) {
            float[] source = SPIRIT_SOURCES[i];
            double dx = source[0], dy = source[1], dz = source[2];
            double phase = (age * 0.018D + i / (double) count) % 1.0D;
            double startDistance = distanceScale * (2.0D + source[3] * 3.0D);
            double dist = stopRadius + (startDistance - stopRadius) * (1.0D - phase);
            float fade = Math.max(0.0F, Math.min(1.0F, (float) ((dist - stopRadius) / (fadeStart - stopRadius))));
            if (fade <= 0.01F) continue;
            float moteSize = Math.max(0.05F, Math.min(0.16F, orbSize * 0.010F));
            float size = moteSize * (0.7F + source[4] * 0.6F);
            KiLight.draw(dx * dist, dy * dist, dz * dist, size,
                0.35F, 0.75F, 1.0F, 0.9F * alphaScale * fade);
        }
    }
}
