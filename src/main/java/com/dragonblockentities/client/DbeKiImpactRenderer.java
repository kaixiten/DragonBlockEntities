package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.Vec3;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

final class DbeKiImpactRenderer extends Render {
    // The local flyer may be several blocks beyond the server's contact point.
    // Hold the flash on the local back through the first tick, then let it dissipate.
    private final java.util.Map<DbeKiImpact, Vec3> contacts = new java.util.WeakHashMap<>();

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
        DbeKiImpact hit = (DbeKiImpact) entity;
        if (hit.sweptPlayer() != -1) {
            Entity player = Minecraft.getMinecraft().thePlayer;
            if (player != null && player.getEntityId() == hit.sweptPlayer()) {
                Vec3 point = contacts.get(hit);
                if (hit.ticksExisted <= 1 || point == null) {
                    double angle = Math.toRadians(hit.rotationYaw);
                    point = Vec3.createVectorHelper(
                            player.lastTickPosX + (player.posX - player.lastTickPosX) * partial + .30 * Math.sin(angle),
                            player.lastTickPosY + (player.posY - player.lastTickPosY) * partial - player.yOffset + player.height * .64,
                            player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partial - .30 * Math.cos(angle));
                    contacts.put(hit, point);
                }
                if (point != null) {
                    x = point.xCoord - RenderManager.renderPosX;
                    y = point.yCoord - RenderManager.renderPosY;
                    z = point.zCoord - RenderManager.renderPosZ;
                }
            }
        }
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
            if (hit.kind() == DbeKiImpact.RAIN_CONTACT) {
                RainContactFx.draw(hit.rotationYaw, hit.rotationPitch, hit.radius(), hit.color(), hit.getEntityId(),
                        Math.min(1, (hit.ticksExisted + partial) / hit.duration()));
                return;
            }
            if (hit.kind() == DbeKiImpact.BARRIER_BREAK) {
                BarrierFx.breakApart(hit.radius(), Math.min(1, (hit.ticksExisted + partial) / hit.duration()));
                return;
            }
            if (hit.kind() == DbeKiImpact.SKIP_FIELD || hit.kind() == DbeKiImpact.SKIP_TELL) {
                TimeSkipFx.draw(hit,partial);
                return;
            }
            if (hit.kind() == DbeKiImpact.ROCK) {
                DbeFracture.draw(hit,partial,1);
                return;
            }
            if (hit.kind() == DbeKiImpact.CUT) {
                float age = hit.ticksExisted + partial, t = age / hit.duration();
                GL11.glRotatef(15, 0, 0, 1);
                GL11.glScalef(1.75f, .45f, .64f);
                KiDiscFx.draw(hit.radius() * (.5f + t), .06f, new KiPalette(0xffffff, hit.color(), true, 1, 1),
                        Math.max(0, 1 - t), age);
                return;
            }
            if (hit.kind() == DbeKiImpact.NOVA || hit.kind() == DbeKiImpact.VOLLEY) {
                KiExplosionFx.draw(hit.radius(), hit.ticksExisted + partial, hit.duration(),
                        0xffffff, hit.color(), true, hit.getEntityId());
                return;
            }
            if (hit.kind() != DbeKiImpact.KI) {
                // Keep a close first-person contact below eye level, without any full-screen flash.
                double distance = Math.sqrt(x*x + y*y + z*z);
                if (hit.terrainHit() && distance < 40) {
                    // The decal stays on the block plane. Only the flash is pulled toward the camera.
                    DbeFracture.draw(hit, partial, (float)Math.min(1, (40 - distance) / 8));
                }
                if (distance > .15) {
                    // DMZ ComboVfx.Draw.pull puts the spray just ahead of the striking limb.
                    // Keep the full depth test, and limit displacement in first person.
                    double radius = hit.kind() == DbeKiImpact.HEAVY ? .95 : .55;
                    double pull = Math.min(Math.min(.4, .6 * radius), distance * .5) / distance;
                    GL11.glTranslated(-x * pull, -y * pull, -z * pull);
                    DbeStrikeFx.draw(hit, partial, (float)Math.min(1, distance * .74));
                }
                return;
            }
            KiExplosionFx.draw(hit.radius(), hit.ticksExisted + partial, hit.duration(),
                hit.color(), hit.color(), true, hit.getEntityId());
        }
    }

    @Override protected ResourceLocation getEntityTexture(Entity entity) { return null; }
}
