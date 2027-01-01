package com.dragonblockentities.client;

import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/** Short, tapered streaks in the contact plane, attached to the current render
 * position. No separate sphere, lingering world position or explosion sound. */
final class KiContactFx {
    private KiContactFx() {}

    static void draw(Vec3 axis, float length, float age) {
        if (axis == null || length <= 0) return;
        GL11.glPushMatrix();
        GL11.glTranslated(axis.xCoord * length, axis.yCoord * length, axis.zCoord * length);
        GL11.glRotated(Math.toDegrees(Math.atan2(axis.xCoord, axis.zCoord)), 0, 1, 0);
        GL11.glRotated(-Math.toDegrees(Math.asin(Math.min(1, Math.max(-1, axis.yCoord)))), 1, 0, 0);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < 14; i++) {
            double phase = age * .19 + i * .618;
            double t = phase - Math.floor(phase);
            double angle = i * 2.4 + Math.floor(phase) * .67;
            double x = Math.cos(angle), y = Math.sin(angle);
            double r = .08 + t * .64, tip = r + (.30 + .09 * (i % 5)) * (1 - t);
            double width = .048 * (1 - t);
            GL11.glColor4f(1, .9f, .56f, (float)Math.sin(t * Math.PI));
            GL11.glVertex3d(x * r, y * r, -width);
            GL11.glVertex3d(x * r, y * r, width);
            GL11.glColor4f(.62f, .92f, 1, 0);
            GL11.glVertex3d(x * tip, y * tip, (i % 2 == 0 ? 1 : -1) * .17);
        }
        GL11.glEnd();
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glPopMatrix();
    }
}
