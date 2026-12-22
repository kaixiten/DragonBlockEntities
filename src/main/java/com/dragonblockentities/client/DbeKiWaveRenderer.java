package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiWave;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/** Both camera and aim are sampled in world space, independent of entity packet cadence. */
public final class DbeKiWaveRenderer extends Render {
    private final KiStream stream = new KiStream();
    private final KiWaveFx waveFx = new KiWaveFx();
    private final KiWaveExit exit = new KiWaveExit();

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
        DbeKiWave wave = (DbeKiWave) entity;
        float length = wave.renderLength(partial);
        float remaining = wave.remainingTicks(partial);
        boolean spiral = wave.isSpiral();
        if (remaining <= 0 || length <= .01F && (spiral || wave.ticksExisted > 1)) return;
        float width = spiral ? Math.max(.10F, wave.waveWidth() * .19F) : Math.max(.14F, wave.waveWidth() * .62F);
        exit.sample(length, width, remaining, spiral);
        Vec3 dir = wave.beamDir();
        length -= exit.cut;
        Vec3 origin = wave.beamOrigin(partial);
        double ox = x + origin.xCoord - (wave.lastTickPosX + (wave.posX - wave.lastTickPosX) * partial);
        double oy = y + origin.yCoord - (wave.lastTickPosY + (wave.posY - wave.lastTickPosY) * partial);
        double oz = z + origin.zCoord - (wave.lastTickPosZ + (wave.posZ - wave.lastTickPosZ) * partial);
        // Shorten only the connector, without carrying a second flare along it.
        // The far endpoint and server contact sweep keep their original coordinates.
        ox += dir.xCoord * exit.cut;
        oy += dir.yCoord * exit.cut;
        oz += dir.zCoord * exit.cut;
        double cx = ActiveRenderInfo.objectX - ox, cy = ActiveRenderInfo.objectY - oy, cz = ActiveRenderInfo.objectZ - oz;
        double dx = dir.xCoord * length, dy = dir.yCoord * length, dz = dir.zCoord * length;
        float age = wave.ticksExisted + partial;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(ox, oy, oz);
            if (spiral) {
                KiPalette colors = new KiPalette(0xffff00, 0xff00ff, true, 1, 1);
                if (exit.attached) {
                    KiBeamRootFx.draw(dx, dy, dz, width, colors, age, 1, Math.sqrt(cx * cx + cy * cy + cz * cz));
                }
                if (length > .5F) {
                    for (int side = -1; side <= 1; side += 2) {
                        stream.begin(cx, cy, cz);
                        spiral(stream, dx, dy, dz, length, side * 1.0625, age, exit);
                        stream.draw(KiStream.Kind.SPIRAL, colors, width * .38F, 0, age, .72F, false);
                    }
                }
                line(cx, cy, cz, dx, dy, dz);
                stream.draw(KiStream.Kind.LASER, colors, width, 0, age, 1, true);
                GL11.glTranslated(dx, dy, dz);
                KiOrbCard.draw(width * 1.2F * exit.endScale, colors, age, 1, .15F, 0, false, wave.getEntityId());
            } else {
                KiPalette colors = new KiPalette(wave.borderRgb(), wave.mainRgb(), true, 1, 1);
                // The first length packet interpolates up from zero. Keep the
                // gathered charge visible until the swept surface has a length.
                if (length <= .01F) {
                    if (!exit.attached) return;
                    waveFx.charge(colors, KiWaveFx.chargeRadius(width, false), 1, age, 1, wave.visualSkillId());
                    return;
                }
                line(cx, cy, cz, dx, dy, dz);
                stream.drawWave(waveFx, colors, width, width * 3.1F, age, exit.attached, exit,
                    false, wave.visualSkillId());
            }
        }
    }

    private void line(double cx, double cy, double cz, double dx, double dy, double dz) {
        stream.begin(cx, cy, cz);
        stream.add(0, 0, 0, 1);
        stream.add(dx, dy, dz, 1);
    }

    // Pitch is a world distance, so extending the laser never stretches the previous turns.
    private static void spiral(KiStream path, double dx, double dy, double dz, double length,
                               double radius, float age, KiWaveExit exit) {
        double ax = dx / length, ay = dy / length, az = dz / length;
        double horizontal = Math.sqrt(ax * ax + az * az);
        double ux = horizontal < 1e-5 ? 1 : -az / horizontal;
        double uz = horizontal < 1e-5 ? 0 : ax / horizontal;
        double vx = ay * uz, vy = az * ux - ax * uz, vz = -ay * ux;
        double pitch = Math.min(20 / exit.length, .35);
        double turns = length * pitch;
        // Smooth close turns without exceeding the path buffer on long shots.
        int samples = Math.max(24, Math.min(256, (int) Math.ceil(turns * 32)));
        for (int i = 0; i <= samples; i++) {
            double t = (double) i / samples;
            double angle = (exit.cut * pitch + t * turns) * Math.PI * 2 - age * .42;
            float fade = KiOrbCard.smooth(0, .75F, (float) (Math.min(t, 1 - t) * length));
            double u = Math.cos(angle) * radius * fade;
            double v = Math.sin(angle) * radius * fade;
            path.add(dx * t + ux * u + vx * v, dy * t + vy * v, dz * t + uz * u + vz * v, fade);
        }
    }

    @Override
    protected ResourceLocation getEntityTexture(Entity entity) { return null; }
}
