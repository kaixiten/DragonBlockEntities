package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.KiBarrier;
import net.minecraft.client.renderer.ActiveRenderInfo;
import org.lwjgl.opengl.GL11;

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
            shell((float)KiBarrier.radius(mob.height), KiBarrier.DURATION - remaining + partial,
                    KiBarrier.strength(mob), ActiveRenderInfo.objectX - x, ActiveRenderInfo.objectY - y,
                    ActiveRenderInfo.objectZ - z);
        }
    }

    static void shell(float radius, float age, float strength, double dx, double dy, double dz) {
        float grow = Math.min(1, age / 4);
        float life = Math.min(1, (KiBarrier.DURATION - age) / 4);
        // A fast shot can reach the rim during the opening animation. Once the
        // shield has taken a hit, keep the visible edge on the collision sphere.
        float scale = strength < 1 ? radius : radius * (.56f + .44f * grow * (2 - grow)) * (.91f + .09f * life);
        double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
        GL11.glRotated(Math.toDegrees(Math.atan2(dx, dz)), 0, 1, 0);
        GL11.glRotated(-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))), 1, 0, 0);
        GL11.glScalef(scale, scale, scale);
        float edge = (float)Math.min(.85, scale / Math.max(distance, .01));
        float pulse = (float)Math.sin(age * (.33 + (1 - strength) * .74));
        float shine = life * (.74f + .22f * strength + .07f * pulse);
        float hot = Math.min(1, (1 - grow) * 1.22f + (1 - strength) * .28f);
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
            arc(.013f + (1 - strength)*.008f, shine*.54f, 1.005f);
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

    // Split into short, outward moving crescents. Nothing resembling a solid
    // shield remains in front of a punch once the server commits that attack.
    static void breakApart(float radius, float t) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glScalef(radius, radius, radius);
        float fade = 1 - t;
        for (int i = 0; i < 17; i++) {
            GL11.glPushMatrix();
            GL11.glRotatef(137.5f*i, 0, 1, 0);
            GL11.glRotatef(-72 + 9*i, 0, 0, 1);
            GL11.glRotatef((i%3 - 1) * (48 + 35*t), 1, 0, 0);
            GL11.glRotatef(-42, 0, 0, 1);
            arc(.06f*fade, fade*fade, 1 + t*(.32f + .08f*(i%5)));
            GL11.glPopMatrix();
        }
    }
}
