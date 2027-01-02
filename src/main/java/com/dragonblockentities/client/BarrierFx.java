package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.KiBarrier;
import net.minecraft.client.renderer.ActiveRenderInfo;
import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** A transparent shell, with the light concentrated at grazing angles. */
final class BarrierFx {
    private static final int SIDES = 48;
    private static final float[] SIN = new float[SIDES+1], COS = new float[SIDES+1];

    static {
        for (int i = 0; i <= SIDES; i++) {
            SIN[i] = (float)Math.sin(i * (2*Math.PI/SIDES));
            COS[i] = (float)Math.cos(i * (2*Math.PI/SIDES));
        }
    }

    private BarrierFx() {}

    static void draw(DbeMobEntity mob, double x, double y, double z, float partial) {
        int remaining = KiBarrier.remaining(mob);
        if (remaining <= 0) return;
        y += mob.height * .5;
        try (KiRenderState state = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
            float age = KiBarrier.DURATION - remaining + partial;
            float strength = KiBarrier.strength(mob);
            float pulse = (float)Math.sin((mob.ticksExisted + partial) * .39);
            float shine = .74f + .22f * strength + .055f * pulse;
            float hot = 1 - smooth(0, 5, age) * (.72f + .28f * strength);
            // Enclose the entire body from the first frame. Attacks always
            // stop at this surface, including during the initial flash.
            shell((float)KiBarrier.radius(mob.height), mob.ticksExisted + partial,
                    shine, hot, x, y, z);
        }
    }

    static void release(float radius, float t, double x, double y, double z) {
        if (t >= 1) return;
        float expand = smooth(.03f, .82f, t);
        float fade = 1 - smooth(.44f, 1, t);
        shell(radius * (1 + .86f * expand), t*14, fade * (.9f - .20f*expand),
                .24f + .63f * smooth(0, .26f, t), x, y, z);
    }

    private static void shell(float scale, float age, float shine, float hot, double x, double y, double z) {
        double dx = ActiveRenderInfo.objectX - x, dy = ActiveRenderInfo.objectY - y, dz = ActiveRenderInfo.objectZ - z;
        double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
        GL11.glRotated(Math.toDegrees(Math.atan2(dx, dz)), 0, 1, 0);
        GL11.glRotated(-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))), 1, 0, 0);
        GL11.glScalef(scale, scale, scale);
        float edge = (float)Math.min(.85, scale / Math.max(distance, .01));
        // One strip per latitude. The camera compensation keeps the brightest
        // ring on the silhouette even when the camera moves in close.
        for (int i = -SIDES/4; i < SIDES/4; i++) {
            int a = (i + SIDES) % SIDES, b = a + 1;
            float fa = rim(SIN[a] - edge), fb = rim(SIN[b] - edge);
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int k = 0; k <= SIDES; k++) {
                surface(a, k, fa, shine, hot);
                surface(b, k, fb, shine, hot);
            }
            GL11.glEnd();
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i = 0; i < 9; i++) {
            GL11.glPushMatrix();
            GL11.glRotatef(57*i + age*1.25f, 0, 0, 1);
            GL11.glRotatef(15 + 19*i, 1, 0, 0);
            GL11.glRotatef(31*i + age*(i%2 == 0 ? 4 : -6), 0, 0, 1);
            arc(.013f + hot*.012f, shine*.54f, 1.005f);
            GL11.glPopMatrix();
        }
    }

    private static float rim(float z) {
        float d = Math.max(0, 1 - Math.abs(z));
        return d*d*d*d;
    }

    private static void surface(int i, int k, float f, float shine, float hot) {
        GL11.glColor4f(.05f + .64f*f + .28f*hot, .91f + .09f*f,
                .56f - .32f*f + .14f*hot, shine*(.074f + .79f*f + .075f*hot));
        GL11.glVertex3f(COS[i] * COS[k], COS[i] * SIN[k], SIN[i]);
    }

    private static void arc(float width, float strength, float r) {
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int k = 0; k <= 11; k++) {
            float taper = 4f*k*(11-k)/121;
            GL11.glColor4f(.51f, 1, .20f, strength*taper);
            GL11.glVertex3f(COS[k]*r, SIN[k]*r, -width*taper);
            GL11.glColor4f(.85f, 1, .72f, strength*taper);
            GL11.glVertex3f(COS[k]*r, SIN[k]*r, width*taper);
        }
        GL11.glEnd();
    }

}
