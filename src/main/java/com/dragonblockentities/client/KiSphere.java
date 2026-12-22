package com.dragonblockentities.client;

import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/**
 * 共用的"气功发光球"网格：单位球只建一次（显示列表），画的时候按半径缩放 + 上色。
 *
 * <p>对照 DragonMineZ（{@code KiMeshFactory.getSphereMesh()}）：那边也是**半径 1 的 UV 球体网格**
 * （32 段 × 16 环），用 size 参数当半径缩放、靠核心色/边缘色上色；1.7.10 没有他们的自定义 shader，
 * 所以用"三层同心球 + 加性混合"做出同样的发光球观感。</p>
 *
 * <p>手上的聚气点（{@link DbeChargeRenderer}）和飞出去的气功弹（{@link DbeKiBlastRenderer}）都用它，
 * 保证"手上那颗"和"打出去那颗"长得一样。</p>
 */
public final class KiSphere {

    /** 球网格细分（环 × 段）。DMZ 是 16×32，1.7.10 上 12×18 已经够圆且便宜。 */
    private static final int RINGS = 12;
    private static final int SEGMENTS = 18;

    private static int list = -1;

    private KiSphere() {}

    /** 单层球（半径单位=格，颜色 0..1，加性混合由调用方设好）。 */
    public static void draw(float radius, float r, float g, float b, float alpha) {
        ensure();
        GL11.glPushMatrix();
        GL11.glScalef(radius, radius, radius);
        GL11.glColor4f(r, g, b, alpha);
        GL11.glCallList(list);
        GL11.glPopMatrix();
    }

    /** DMZ 那种发光球：外圈光晕 → 主体 → 偏白亮核，三层同心。 */
    public static void drawGlowBall(float radius, float r, float g, float b, float alpha) {
        draw(radius * 1.22F, r, g, b, alpha * 0.32F);
        draw(radius, r, g, b, alpha * 0.85F);
        draw(radius * 0.55F, mix(r), mix(g), mix(b), Math.min(1.0F, alpha));
    }

    /** 拉长版（气功波/光束）：球沿本地 +Z 拉成光柱，调用方负责把 +Z 对准飞行方向。 */
    public static void drawGlowBallStretched(float radius, float halfLength, float r, float g, float b, float alpha) {
        drawStretched(radius * 1.22F, halfLength * 1.1F, r, g, b, alpha * 0.32F);
        drawStretched(radius, halfLength, r, g, b, alpha * 0.85F);
        drawStretched(radius * 0.55F, halfLength * 0.9F, mix(r), mix(g), mix(b), Math.min(1.0F, alpha));
    }

    private static void drawStretched(float radius, float halfLength, float r, float g, float b, float alpha) {
        ensure();
        GL11.glPushMatrix();
        GL11.glScalef(radius, radius, halfLength);
        GL11.glColor4f(r, g, b, alpha);
        GL11.glCallList(list);
        GL11.glPopMatrix();
    }

    private static float mix(float c) {
        return Math.min(1.0F, c * 0.55F + 0.45F);
    }

    /** 只建一次单位球显示列表（顶点不带颜色，颜色由绘制前的 glColor4f 决定）。 */
    private static void ensure() {
        if (list >= 0) {
            return;
        }
        list = GL11.glGenLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i = 0; i < RINGS; i++) {
            double theta1 = Math.PI * i / RINGS;
            double theta2 = Math.PI * (i + 1) / RINGS;
            double y1 = Math.cos(theta1);
            double y2 = Math.cos(theta2);
            double r1 = Math.sin(theta1);
            double r2 = Math.sin(theta2);
            for (int j = 0; j < SEGMENTS; j++) {
                double phi1 = 2.0D * Math.PI * j / SEGMENTS;
                double phi2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
                double c1 = Math.cos(phi1);
                double s1 = Math.sin(phi1);
                double c2 = Math.cos(phi2);
                double s2 = Math.sin(phi2);
                t.addVertex(r1 * c1, y1, r1 * s1);
                t.addVertex(r1 * c2, y1, r1 * s2);
                t.addVertex(r2 * c2, y2, r2 * s2);
                t.addVertex(r2 * c1, y2, r2 * s1);
            }
        }
        t.draw();
        GL11.glEndList();
    }
}
