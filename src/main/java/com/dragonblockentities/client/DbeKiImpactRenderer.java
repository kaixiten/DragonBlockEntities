package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

final class DbeKiImpactRenderer extends Render {
    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
        DbeKiImpact hit = (DbeKiImpact) entity;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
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
