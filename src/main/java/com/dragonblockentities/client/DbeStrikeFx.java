package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeKiImpact;
import org.lwjgl.opengl.GL11;

/** Camera-facing flash with radial sparks for physical impacts. */
final class DbeStrikeFx {
    private DbeStrikeFx() {}

    static void draw(DbeKiImpact hit, float partial, float viewScale) {
        float t = Math.min(1, (hit.ticksExisted + partial) / hit.duration());
        float alpha = (1 - t) * (1 - t);
        float s = hit.radius() * viewScale * (.42f + t);
        boolean guard = hit.kind() == DbeKiImpact.GUARD;
        float r = guard ? .38f : 1, g = guard ? .8f : .66f, b = guard ? 1 : .22f;
        KiLight.draw(0, 0, 0, s * 1.7f, r, g, b, alpha);
        GL11.glPushMatrix();
        KiLight.faceCamera();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLES);
        int count = hit.terrainHit() ? 19 : hit.kind() == DbeKiImpact.HEAVY ? 14 : 9;
        for (int k = 0; k < count; k++) {
            double a = 2 * Math.PI * k / count + hit.getEntityId();
            double x = s * Math.cos(a), y = s * Math.sin(a);
            double length = .9 + .051 * (k * 7 % 13);
            GL11.glColor4f(1, 1, 1, alpha);
            GL11.glVertex2d(x * t - y * .08, y * t + x * .08);
            GL11.glVertex2d(x * t + y * .08, y * t - x * .08);
            GL11.glColor4f(r, g, b, 0);
            GL11.glVertex2d(x * length, y * length);
        }
        GL11.glEnd();
        GL11.glPopMatrix();
    }
}
