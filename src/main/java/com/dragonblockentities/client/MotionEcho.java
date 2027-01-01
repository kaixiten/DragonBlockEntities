package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector4f;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;

/** Departure pose for the post-launch rear strike only. Render thread only. */
final class MotionEcho {
    private static final Map<DbeMobEntity, MotionEcho> TRACKS = new WeakHashMap<>();
    private Pose previous = new Pose(), echo = new Pose();
    private static final double LIFETIME = 6;
    private int sequence, lastTick = -1;
    private double born = Double.NEGATIVE_INFINITY, heading, pitch;

    // Gecko has already transformed the cube including its own pivot. Retain
    // only the mesh and final matrices, never the mob or its animation state.
    private static final class Part {
        GeoCube cube;
        final Matrix4f matrix = new Matrix4f();
    }

    static final class Pose {
        private final ArrayList<Part> parts = new ArrayList<>();
        private final Vector4f v = new Vector4f();
        private int count;
        private double x, y, z;
        private float yaw;

        void save(GeoCube cube, Matrix4f matrix) {
            if (count == parts.size()) parts.add(new Part());
            Part p = parts.get(count++);
            p.cube = cube;
            p.matrix.set(matrix);
        }

        void draw(Tessellator t, float alpha) {
            t.startDrawingQuads();
            t.setColorRGBA_F(.76F, .87F, 1, alpha);
            for (int i = 0; i < count; i++) {
                Part p = parts.get(i);
                for (GeoQuad face : p.cube.quads) {
                    if (face == null) continue;
                    for (GeoVertex vertex : face.vertices) {
                        v.set(vertex.position.x, vertex.position.y, vertex.position.z, 1);
                        p.matrix.transform(v);
                        t.addVertexWithUV(v.x, v.y, v.z, vertex.textureU, vertex.textureV);
                    }
                }
            }
            t.draw();
        }
    }

    static Pose begin(DbeMobEntity mob, float yaw, float partial) {
        if (!mob.isEntityAlive()) {
            TRACKS.remove(mob);
            return null;
        }
        MotionEcho track = TRACKS.computeIfAbsent(mob, key -> new MotionEcho());
        return track.update(mob, yaw, partial);
    }

    private Pose update(DbeMobEntity mob, float yaw, float partial) {
        int tick = mob.ticksExisted;
        double time = tick + (double)partial;
        double dx = mob.posX - mob.lastTickPosX, dy = mob.posY - mob.lastTickPosY, dz = mob.posZ - mob.lastTickPosZ;
        double x = mob.lastTickPosX + dx*partial, y = mob.lastTickPosY + dy*partial, z = mob.lastTickPosZ + dz*partial;
        boolean sample = tick != lastTick;
        if (sample) {
            boolean fresh = previous.count > 0 && tick > lastTick && tick-lastTick <= 3;
            boolean blink = sequence != mob.blinkSequence();
            if (blink || !fresh) {
                sequence = mob.blinkSequence();
                born = Double.NEGATIVE_INFINITY;
            }
            // A position packet can beat its watcher by a frame. Preserve the
            // departure until the matching rear-strike bit arrives. Never join
            // a large correction with a chain of interpolated silhouettes.
            if (fresh && !blink && mob.getDistanceSq(previous.x, previous.y, previous.z) > 16) {
                born = Double.NEGATIVE_INFINITY;
                return null;
            }
            // A rear-strike flag persists until the next blink. Only its sequence
            // edge can emit a pose, including when the fighter later flies back.
            boolean lunge = mob.kaiokenActive() && dx*dx+dy*dy+dz*dz>.36 && time-born>2;
            if (fresh && (blink && mob.rearStrikeBlink() || lunge)) {
                Pose old = echo;
                echo = previous;
                previous = old;
                born = time;
                dx = mob.serverPosX/32D - echo.x;
                dy = mob.serverPosY/32D - echo.y;
                dz = mob.serverPosZ/32D - echo.z;
                double flat = Math.hypot(dx, dz);
                heading = flat > .1 ? Math.toDegrees(Math.atan2(dx,dz)) : -echo.yaw;
                pitch = -Math.toDegrees(Math.atan2(dy, Math.max(.1, flat)));
            }
            lastTick = tick;
            previous.count = 0;
            previous.x = x;
            previous.y = y;
            previous.z = z;
            previous.yaw = yaw;
        }
        double age = time-born;
        if (age >= 0 && age < LIFETIME) {
            double distance = Math.sqrt((x-echo.x)*(x-echo.x)+(y-echo.y)*(y-echo.y)+(z-echo.z)*(z-echo.z));
            float power = (float)(Math.min(1, distance/.85) * (1-age/LIFETIME));
            if (power > .025F) draw(mob, yaw, x, y, z, power);
        }
        return sample ? previous : null;
    }

    private void draw(DbeMobEntity mob, float yaw, double x, double y, double z, float power) {
        // Before the normal model scale, with the fighter's texture already bound.
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glRotatef(yaw-180, 0,1,0);
            GL11.glTranslated(echo.x-x, echo.y-y, echo.z-z);
            float[] s = mob.currentScale();
            float sy = s.length >= 3 ? s[1] : s[0];
            GL11.glPushMatrix();
            GL11.glRotatef(180-echo.yaw, 0,1,0);
            GL11.glScalef(s[0], sy, s.length >= 3 ? s[2] : s[0]);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glCullFace(GL11.GL_BACK);
            Tessellator t = Tessellator.instance;
            echo.draw(t, power * .57F);
            GL11.glPopMatrix();

            // The lines stay local to the departure. They never span the teleport.
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glTranslated(0, sy*1.05, 0);
            GL11.glRotated(heading, 0,1,0);
            GL11.glRotated(pitch, 1,0,0);
            GL11.glScalef(sy,sy,sy);
            t.startDrawing(GL11.GL_TRIANGLES);
            for (int i=0; i<17; i++) {
                double h = (i-8)*.128, offset = .28*Math.sin(i*2.4);
                double z0 = -.34 + .14*(i%5);
                double length = 1.65 + .27*((i*7)%6);
                double width = .012 + .006*(i%3);
                FlightAura.ribbon(t,offset,h,z0,0,width*3,.6,length,mob.currentAuraColor2(),(int)(112*power));
                FlightAura.ribbon(t,offset,h,z0,0,width,.38,length,0xF1FAFF,(int)(240*power));
            }
            t.draw();
        }
    }
}
