package com.dragonblockentities.client;

import com.dragonblockentities.entity.AuraStyle;
import com.dragonblockentities.entity.DbeMobEntity;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.renderers.geo.IGeoRenderer;

/** Body light and rising sparks. Coordinates are relative to the mob's feet. */
final class DbeAuraRenderer {
    private DbeAuraRenderer() {}

    static <T extends DbeMobEntity> void render(IGeoRenderer<T> renderer, GeoModel model,
                                                T mob, float yaw, float partial) {
        if (model == null || !mob.isEntityAlive()) return;
        float rush = mob.rushGlow(partial);
        if (rush > .01f && mob.hasAnyAura() && !mob.gatheringKi() && !mob.isChargingKi()) {
            FlightAura.draw(mob, partial, rush);
        }
        float size = mob.auraScale() * mob.height / 1.8f;
        if (size <= 0) return;
        float t = mob.ticksExisted + partial;
        float power = mob.burstTicks() > 0 ? 1.2f : mob.isChargingKi() ? .75f : 1;
        try (KiRenderState state = new KiRenderState()) {
            GL11.glScalef(size, size, size);
            GL11.glRotatef(yaw - 180, 0, 1, 0);
            if (mob.auraStyle() == AuraStyle.GOD) {
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GodAura.draw(mob, t, power);
                return;
            }
            int rgb = mob.currentAuraColor();
            float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
            KiLight.draw(0, 1, 0, 1.7f + .09f * (float)Math.sin(.45 * t), r, g, b, .52f * power);
            for (int k = 0; k < 18; k++) {
                double phase = (k * .618 + t * .052) % 1;
                double angle = k * 2.4 + t * .06;
                double radius = .4 + .28 * Math.sin(Math.PI * phase);
                KiLight.draw(Math.cos(angle) * radius, phase * 2.35, Math.sin(angle) * radius,
                        .21f, r, g, b, (float)Math.sin(Math.PI * phase) * .62f * power);
            }
        }
    }
}
