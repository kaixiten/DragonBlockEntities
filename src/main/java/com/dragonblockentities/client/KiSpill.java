package com.dragonblockentities.client;

import com.dragonblockentities.skill.SkillRegistry;
import org.lwjgl.opengl.GL11;

import static com.dragonblockentities.client.KiOrbCard.smooth;

/** Palm light. All distances are measured in radii of the solid charge. */
final class KiSpill {
    // Unevenly spaced fans with a few paired slivers. Keep their axes stable
    // while the light builds so there is no spinning wheel or frame noise.
    private static final float[] ANGLE = { 12, 22, 64, 116, 149, 188, 207, 249, 298, 331 };
    private static final float[] REACH = { 4, 7.5F, 3, 5.7F, 3.6F, 5, 7.1F, 3.3F, 5.5F, 4.1F };
    private static final float[] WIDTH = { .03F, .107F, .055F, .049F, .105F, .045F, .092F, .05F, .067F, .025F };

    private KiSpill() {}

    static void draw(int skill, KiPalette palette, float radius, float power, float time, boolean charging) {
        boolean flash = skill == SkillRegistry.FINAL_FLASH.id;
        boolean blue = skill == SkillRegistry.KI_WAVE.id || skill == SkillRegistry.KI_RAIN.id;
        if ((!flash && !blue) || radius < .025F || power < .01F) return;
        float strength = power * palette.glowAlpha;
        float[] c = palette.glow;
        float r = c[0], g = Math.min(1, c[1] * 1.13F), b = c[2];
        // Local additive bounce around the palms. Retain depth testing even
        // at full power, so the caster and nearby blocks still occlude it.
        KiLight.draw(0, 0, 0, radius * (2.5F + power), r, g, b, .46F * strength);
        GL11.glPushMatrix();
        KiLight.faceCamera();
        GL11.glScalef(radius, radius, radius);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        if (charging) {
            // The entity transform can mirror local Z. Bias the coplanar
            // light towards the camera in depth space, not along local Z.
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(-1, -2);
            bloom(r, g, b, strength, time);
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
        }
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < ANGLE.length; i++) {
            double phase = time * (.42 + .037 * i) + i * 4.12;
            float beat = .5F + .5F * (float) Math.sin(phase);
            double angle = Math.toRadians(ANGLE[i] + (flash ? -34 : 0) + 1.6 * Math.cos(phase * .52));
            float x = (float) Math.cos(angle), y = (float) Math.sin(angle);
            float length = 1 + (REACH[i] - 1) * (.55F + .45F * beat) * (.38F + .62F * power);
            float width = WIDTH[i] * (flash ? 1.15F : 1) * (.75F + .5F * beat);
            float gain = strength * (.48F + .52F * beat);
            ray(x, y, width * 3.4F, length * .84F, r, g, b, .24F * gain);
            ray(x, y, width, length, r, g, b, .94F * gain);
            ray(x, y, width * .56F, 1 + (length - 1) * .46F, 1, 1, 1, .9F * gain);
        }
        GL11.glEnd();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }

    // The white-hot patches break through the coloured rim at different
    // angles each pulse. The depth-writing ball underneath remains intact.
    private static void bloom(float r, float g, float b, float power, float time) {
        float innerX = 0, innerY = 0, outerX = 0, outerY = 0;
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i <= 120; i++) {
            double a = Math.PI * 2 * (i % 120) / 120;
            float x = (float) Math.cos(a), y = (float) Math.sin(a);
            float pulse = (float) (.56 * Math.sin(5 * a + time * .31)
                + .27 * Math.cos(9 * a - time * .43) + .17 * Math.sin(17 * a + time * .18));
            float span = .46F + power * (.28F + .32F * pulse);
            float ix = x * span, iy = y * span;
            float ox = ix + x * .43F, oy = iy + y * .43F;
            if (i > 0) {
                GL11.glColor4f(1, 1, 1, power);
                GL11.glVertex3f(0, 0, 0);
                GL11.glVertex3f(innerX, innerY, 0);
                GL11.glVertex3f(ix, iy, 0);

                GL11.glVertex3f(innerX, innerY, 0);
                GL11.glVertex3f(ix, iy, 0);
                GL11.glColor4f(r, g, b, 0);
                GL11.glVertex3f(outerX, outerY, 0);

                GL11.glVertex3f(outerX, outerY, 0);
                GL11.glVertex3f(ox, oy, 0);
                GL11.glColor4f(1, 1, 1, power);
                GL11.glVertex3f(ix, iy, 0);
            }
            innerX = ix;
            innerY = iy;
            outerX = ox;
            outerY = oy;
        }
        GL11.glEnd();
    }

    private static void ray(float x, float y, float w, float length,
                            float r, float g, float b, float alpha) {
        GL11.glColor4f(r, g, b, alpha);
        GL11.glVertex3f(.45F * x - y * w, .45F * y + x * w, .012F);
        GL11.glVertex3f(.45F * x + y * w, .45F * y - x * w, .012F);
        GL11.glColor4f(r, g, b, 0);
        GL11.glVertex3f(x * length, y * length, .012F);
    }

    static float charge(float progress) {
        return smooth(.15F, .72F, progress) * (.65F + .35F * smooth(.7F, 1, progress));
    }
}
