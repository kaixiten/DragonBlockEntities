package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiWave;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/** Both camera and aim are sampled in world space, independent of entity packet cadence. */
public final class DbeKiWaveRenderer extends Render {
    // The native DBC shot becomes a DBE wave at contact. Use the same
    // narrow profile on both sides of the handoff, independent of hit radius.
    static final float PLAYER_CANNON_CORE = .105F;
    static final double PLAYER_CANNON_ORBIT = .34;
    static final double NPC_CANNON_ORBIT = 1.0625;

    private final KiStream stream = new KiStream();
    private final KiWaveFx waveFx = new KiWaveFx();
    private final KiWaveExit exit = new KiWaveExit();
    private final Random arcNoise = new Random(0);
    private static final KiPalette THUNDER = new KiPalette(0xfff6bb, 0xffb51b, true, 1, 1);

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
        DbeKiWave wave = (DbeKiWave) entity;
        Vec3 dir = wave.beamDir();
        Vec3 origin = wave.beamOrigin(partial);
        float length = wave.renderLength(partial, origin, dir);
        float remaining = wave.remainingTicks(partial);
        boolean spiral = wave.isSpiral();
        boolean laser = wave.visualSkillId() == com.dragonblockentities.skill.SkillRegistry.FINGER_BEAM.id;
        boolean thunder = wave.isThunderShock();
        // Never interpolate the discharge through a newly detected obstruction.
        if (thunder) length = Math.min(length, wave.waveLength());
        Minecraft mc = Minecraft.getMinecraft();
        boolean localView = mc.gameSettings.thirdPersonView == 0 && mc.renderViewEntity != null
                && wave.ownerLiving() == mc.renderViewEntity;
        if (remaining <= 0 || length <= .01F && (thunder || spiral || wave.ticksExisted > 1)) return;
        float width = spiral || laser ? Math.max(.10F, wave.waveWidth() * .19F) : Math.max(.14F, wave.waveWidth() * .62F);
        if (thunder) width = Math.min(.09F, Math.max(.045F, wave.waveWidth() * .21F));
        boolean playerCannon = spiral && wave.ownerLiving() instanceof net.minecraft.entity.player.EntityPlayer;
        float scale = 1;
        if (playerCannon) {
            scale = JinRyuu.JRMCore.client.config.jrmc.JGConfigClientSettings.CLIENT_Ki_Scale * .1F;
            if (scale <= 0) return;
            width = PLAYER_CANNON_CORE * scale;
        }
        exit.sample(length, width, remaining, spiral || laser || thunder);
        length -= exit.cut;
        double ox = x + origin.xCoord - (wave.lastTickPosX + (wave.posX - wave.lastTickPosX) * partial);
        double oy = y + origin.yCoord - (wave.lastTickPosY + (wave.posY - wave.lastTickPosY) * partial);
        double oz = z + origin.zCoord - (wave.lastTickPosZ + (wave.posZ - wave.lastTickPosZ) * partial);
        // Shorten only the connector, without carrying a second flare along it.
        // The far endpoint and server contact sweep keep their original coordinates.
        Vec3 shift = wave.offset(exit.cut);
        ox += shift.xCoord;
        oy += shift.yCoord;
        oz += shift.zCoord;
        double cx = ActiveRenderInfo.objectX - ox, cy = ActiveRenderInfo.objectY - oy, cz = ActiveRenderInfo.objectZ - oz;
        double dx = dir.xCoord * length, dy = dir.yCoord * length, dz = dir.zCoord * length;
        float age = wave.ticksExisted + partial;
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(ox, oy, oz);
            if (spiral || laser || thunder) {
                KiPalette colors = thunder ? THUNDER : spiral ? new KiPalette(0xffff00, 0xff00ff, true, 1, 1)
                        : new KiPalette(wave.borderRgb(), wave.mainRgb(), true, 1, 1);
                if (exit.attached) {
                    KiBeamRootFx.draw(dx, dy, dz, width, colors, age, 1, Math.sqrt(cx * cx + cy * cy + cz * cz));
                }
                if (thunder && length > .5F) {
                    // Keep both filaments stable across repeated passes of the same frame.
                    arcNoise.setSeed(31013L * wave.getEntityId() + wave.ticksExisted / 2);
                    double radius = Math.min(.32, wave.waveWidth() * .62);
                    for (int side = -1; side <= 1; side += 2) {
                        stream.begin(cx, cy, cz);
                        thunderArc(dir, length, side * radius);
                        if(wave.bent())stream.follow(wave,dir,exit.cut,length);
                        stream.draw(KiStream.Kind.SPIRAL, THUNDER, width * .32F, 0, age, .92F, false);
                    }
                } else if (spiral && length > .5F) {
                    for (int side = -1; side <= 1; side += 2) {
                        stream.begin(cx, cy, cz);
                        spiral(stream, dx, dy, dz, length, side * (playerCannon ? PLAYER_CANNON_ORBIT * scale : NPC_CANNON_ORBIT), age, exit);
                        if(wave.bent())stream.follow(wave,dir,exit.cut,length);
                        stream.draw(KiStream.Kind.SPIRAL, colors, width * .38F, 0, age, .72F, false);
                    }
                }
                path(wave,cx,cy,cz,dx,dy,dz,exit.cut,length);
                stream.draw(KiStream.Kind.LASER, colors, width, 0, age, 1, true);
            } else {
                KiPalette colors = new KiPalette(wave.borderRgb(), wave.mainRgb(), true, 1, 1);
                // The first length packet interpolates up from zero. Keep the
                // gathered charge visible until the swept surface has a length.
                if (length <= .01F) {
                    if (!exit.attached) return;
                    waveFx.charge(colors, KiWaveFx.chargeRadius(width, localView), 1, age, 1, wave.visualSkillId());
                    return;
                }
                path(wave,cx,cy,cz,dx,dy,dz,exit.cut,length);
                stream.drawWave(waveFx, colors, width, width * 3.1F, age, exit.attached, exit,
                    localView, wave.visualSkillId());
            }
            if (wave.drawsContact()) KiContactFx.draw(dir, length, age);
        }
    }

    private void path(DbeKiWave wave, double cx, double cy, double cz, double dx, double dy,
                      double dz, double cut, double length) {
        if (!wave.bent()) { line(cx,cy,cz,dx,dy,dz); return; }
        stream.begin(cx,cy,cz);
        stream.add(0,0,0,1);
        Vec3 base=wave.offset(cut);
        double step=wave.pathStep();
        double end=cut+length;
        for(double s=(Math.floor(cut/step)+1)*step;;s+=step) {
            Vec3 p=wave.offset(Math.min(end,s));
            stream.add(p.xCoord-base.xCoord,p.yCoord-base.yCoord,p.zCoord-base.zCoord,1);
            if(s>=end)break;
        }
    }

    private void line(double cx, double cy, double cz, double dx, double dy, double dz) {
        stream.begin(cx, cy, cz);
        stream.add(0, 0, 0, 1);
        stream.add(dx, dy, dz, 1);
    }

    // Fold the arcs onto the centreline at both ends of the visible segment.
    private void thunderArc(Vec3 dir, float length, double radius) {
        double ax = dir.xCoord, ay = dir.yCoord, az = dir.zCoord;
        double flat = Math.hypot(ax, az);
        double ux = flat < 1e-5 ? 1 : -az / flat;
        double uz = flat < 1e-5 ? 0 : ax / flat;
        double vx = ay * uz, vy = az * ux - ax * uz, vz = -ay * ux;
        int steps = Math.max(3, Math.min(144, (int) Math.ceil(length / .46)));
        stream.add(0, 0, 0, 0);
        for (int i = 1; i < steps; i++) {
            double s = length * (i + .5 * (arcNoise.nextFloat() - .5)) / steps;
            float fade = KiOrbCard.smooth(0, .6F, (float) Math.min(s, length - s));
            double u = radius * fade * (.12 + .68 * arcNoise.nextFloat());
            double v = radius * fade * (arcNoise.nextFloat() - .5);
            stream.add(ax * s + ux * u + vx * v, ay * s + vy * v, az * s + uz * u + vz * v, fade);
        }
        stream.add(ax * length, ay * length, az * length, 0);
    }

    // Pitch is a world distance, so extending the laser never stretches the previous turns.
    static void spiral(KiStream path, double dx, double dy, double dz, double length,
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
