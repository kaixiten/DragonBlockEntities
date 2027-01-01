package com.dragonblockentities.client;

import com.dragonblockentities.entity.AuraStyle;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.renderers.geo.IGeoRenderer;

/** Client-side form transitions drawn with the public lighting primitives. */
public final class DbeAuraRenderer {
    private DbeAuraRenderer() {}

    static <T extends DbeMobEntity> void render(IGeoRenderer<T> renderer, GeoModel model, T mob,
                                               float yaw, float partial, FormAura aura) {
        if (model == null || !mob.isEntityAlive()) return;
        if (mob.kaiokenActive() || mob.kaiokenWave()) {
            KaiokenFx.mantle(mob,yaw,partial);
            return;
        }
        if (aura.flightPower > 0) FlightAura.draw(mob, yaw, partial, aura.flightPower, aura);
        FormEffects.sparks(mob,partial);
        if (aura.flightPower > 0 || aura.scale <= 0 || aura.power <= 0) return;
        float power = aura.power;
        float time = mob.ticksExisted + partial;
        float size = mob.height / 1.8f * aura.scale;
        boolean ground = groundRing(mob);
        // Separate matrix/blend state for each style, including the billboarded
        // God shader. Both profiles use the same age so their trails never restart.
        if (aura.mix < 1) drawStyle(renderer, model, mob, yaw, time, size, aura.from, aura, power * (1 - aura.mix), ground);
        if (aura.mix > 0) drawStyle(renderer, model, mob, yaw, time, size, aura.to, aura, power * aura.mix, ground);
    }

    // The client and a CNPC host can briefly disagree about onGround. Check the
    // top of a real block under the soles once for both passes and both styles.
    static boolean groundRing(DbeMobEntity mob) {
        if (mob.flyingPose() || mob.isRiding() || mob.isInWater() || mob.motionY > .001D) return false;
        double x = mob.posX, z = mob.posZ, y = mob.boundingBox.minY;
        double r = Math.min(.18D, mob.width * .25D);
        double tolerance = 1.0D / 32; // precision of 1.7.10 entity positions
        AxisAlignedBB sole = AxisAlignedBB.getBoundingBox(x-r, y-tolerance, z-r, x+r, y+.001D, z+r);
        for (AxisAlignedBB block : mob.worldObj.func_147461_a(sole)) {
            if (block.maxY <= y + tolerance) return true;
        }
        return false;
    }

    private static <T extends DbeMobEntity> void drawStyle(IGeoRenderer<T> renderer, GeoModel model, T mob,
            float yaw, float time, float size, AuraStyle style, FormAura aura, float power, boolean ground) {
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glScalef(size, size, size);
            GL11.glRotatef(yaw - 180, 0, 1, 0);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glCullFace(GL11.GL_BACK);
            if (style == AuraStyle.GOD) {
                GodAura.draw(mob, time, power, ground);
                return;
            }
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            int edge = style == AuraStyle.BASE ? aura.tint : style.color;
            int core = style == AuraStyle.BASE ? aura.core : style.accent;
            float red = (edge >> 16 & 255) / 255f, green = (edge >> 8 & 255) / 255f, blue = (edge & 255) / 255f;
            KiLight.draw(0, 1, 0, 1.67f + .09f * (float)Math.sin(.45 * time), red, green, blue, power * .49f);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            flames(time, edge, core, Math.min(1, power));
            if (ground && (mob.isChargingKi() || mob.burstTicks() > 0)) {
                GL11.glBegin(GL11.GL_QUAD_STRIP);
                double r = 1.15 + .13 * Math.cos(.24 * time);
                for (int i = 0; i <= 48; i++) {
                    double a = i * Math.PI / 24, x = Math.cos(a), z = Math.sin(a);
                    GL11.glColor4f(red, green, blue, power * .38f);
                    GL11.glVertex3d(x * r, .025, z * r);
                    GL11.glColor4f(red, green, blue, 0);
                    GL11.glVertex3d(x * (r + .46), .035, z * (r + .46));
                }
                GL11.glEnd();
            }
        }
        if (style == AuraStyle.ULTRA_INSTINCT) silverRim(renderer, model, mob, power);
    }

    /** Two tapered layers share one draw and stay attached to the actor as it turns. */
    private static void flames(float time, int edge, int core, float power) {
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i = 0; i < 30; i++) {
            boolean outer = i < 18;
            double angle = i * 2.4 + time * .013;
            double x = Math.cos(angle), z = Math.sin(angle);
            double flicker = Math.sin(i * 6.8 + time * .37);
            double top = (outer ? 2.52 : 2.08) + .24 * flicker + .19 * Math.cos(9.2 * i - .19 * time);
            double r = outer ? .68 : .49;
            int rgb = outer ? edge : core;
            int alpha = (int)((outer ? 87 : 105) * power * (.88 + .12 * flicker));
            for (int layer = 0; layer < 2; layer++) {
                double side = layer == 0 ? -.21 : .21;
                t.setColorRGBA_I(rgb, 0);
                t.addVertex(x * .27, .04, z * .27);
                t.setColorRGBA_I(rgb, alpha);
                t.addVertex(x * r, .89, z * r);
                t.setColorRGBA_I(rgb, 0);
                t.addVertex(x * .25 - z * flicker * .12, top, z * .25 + x * flicker * .12);
                t.addVertex(x * (r + .15) - z * side, 1.35, z * (r + .15) + x * side);
            }
        }
        t.draw();
    }

    private static <T extends DbeMobEntity> void silverRim(IGeoRenderer<T> renderer, GeoModel model, T mob, float power) {
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslatef(0, 1.12f, 0);
            GL11.glScalef(1.09f, 1.045f, 1.09f);
            GL11.glTranslatef(0, -1.12f, 0);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            for (GeoBone bone : model.topLevelBones)
                renderer.renderRecursively(t, mob, bone, .89f, .95f, 1, .76f * power);
            t.draw();
        }
    }
}
