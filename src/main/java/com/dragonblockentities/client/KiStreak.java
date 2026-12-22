package com.dragonblockentities.client;

import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/**
 * CN: 气功弹的**速度拉伸光带**（彗星/水滴形）。
 * EN: Velocity-stretched ki streak (comet / teardrop shape).
 *
 * <p>需求：圆形气功在高速飞行时会被拉成一条光带（见参考图里黄/红那两条长带）——
 * 头部是完整的圆球，往尾部逐渐收细并变透明。<b>不是</b>历史轨迹拖尾，而是按当前速度
 * 把球沿飞行方向拉伸。</p>
 *
 * <p>和 {@link KiSphere#drawStretched} 的区别：那边是对称椭球（两端一样粗），
 * 这边是<b>头粗尾细</b>——本地 +Z 端是球头，-Z 端收成尖锥，并且 alpha 沿长度线性衰减，
 * 所以尾部自然淡出而不是硬边。</p>
 *
 * <p>网格只建一次（显示列表）。顶点带 alpha（靠 {@code glColor4f} 的 alpha 分量 +
 * 每顶点单独指定），所以尾部渐隐是烘进网格的，绘制时不需要额外状态。</p>
 */
public final class KiStreak {

    /** 头部半球的细分（环数）。 */
    private static final int HEAD_RINGS = 8;
    /** 头部的经线分段。 */
    private static final int SEGMENTS = 16;
    /** 尾部锥体的长度分段（越多渐隐越平滑）。 */
    private static final int TAIL_STEPS = 10;

    /** 头部半球显示列表（+Z 侧，z∈[0,1]）。 */
    private static int headList = -1;
    /** 尾部锥体显示列表（-Z 侧，z∈[-1,0]）。 */
    private static int tailList = -1;

    private KiStreak() {}

    /**
     * 画一条拉伸光带。
     *
     * @param radius    头部球半径（格）
     * @param tailLength 尾部延伸长度（格，从球心往 -Z 方向）
     * @param r,g,b     颜色 0..1
     * @param alpha     头部不透明度，尾部会线性衰减到 0
     */
    public static void draw(float radius, float tailLength, float r, float g, float b, float alpha) {
        if (tailLength <= 0.01F) {
            // 几乎不拉伸时退化成普通球，省一次矩阵操作
            KiSphere.draw(radius, r, g, b, alpha);
            return;
        }
        ensure();
        GL11.glColor4f(r, g, b, alpha);
        // CN: 头部和尾部必须**分开缩放**！第一版把两者放在同一个单位网格里、
        //     统一按 (radius + tailLength) 缩 Z —— 结果头部半球 z∈[0,1] 也被拉长 6 倍多，
        //     变成一个巨大椭球，加性混合下直接把整屏刷白（截图里就是全屏青白）。
        //     正确做法：头部用 KiSphere 画正圆（不拉伸），尾部单独按 tailLength 拉。
        // EN: Head and tail must scale separately. The first version put both in one unit mesh
        //     and scaled Z by (radius + tailLength), which stretched the head hemisphere ~6x
        //     into a giant ellipsoid that whited out the whole screen.
        // ---- 头部：正圆球，不拉伸 ----
        GL11.glPushMatrix();
        GL11.glScalef(radius, radius, radius);
        GL11.glCallList(headList);
        GL11.glPopMatrix();

        // ---- 尾部：锥体，z 方向按 tailLength 拉伸 ----
        GL11.glPushMatrix();
        GL11.glScalef(radius, radius, tailLength);
        GL11.glCallList(tailList);
        GL11.glPopMatrix();
    }

    /** 三层发光版：外晕 → 主体 → 亮核，和 {@link KiSphere#drawGlowBall} 的层次一致。 */
    public static void drawGlow(float radius, float tailLength, float r, float g, float b, float alpha) {
        if (tailLength <= 0.01F) {
            KiSphere.drawGlowBall(radius, r, g, b, alpha);
            return;
        }
        draw(radius * 1.22F, tailLength * 1.05F, r, g, b, alpha * 0.32F);
        draw(radius, tailLength, r, g, b, alpha * 0.85F);
        draw(radius * 0.55F, tailLength * 0.88F, mix(r), mix(g), mix(b), Math.min(1.0F, alpha));
    }

    private static float mix(float c) {
        return Math.min(1.0F, c * 0.55F + 0.45F);
    }

    /**
     * 建两个独立的单位网格显示列表：
     * <ul>
     *   <li>{@code headList}：+Z 方向的单位半球（z∈[0,1]），绘制时 X/Y/Z 都按 radius 缩 → 正圆头</li>
     *   <li>{@code tailList}：z∈[-1,0] 的锥体，绘制时 X/Y 按 radius、Z 按 tailLength 缩 → 尾巴长度独立可控</li>
     * </ul>
     *
     * <p><b>颜色由绘制前的 {@code glColor4f} 决定</b>（和 {@link KiSphere} 一致）。
     * 尾部渐隐靠<b>截面收细</b>实现，不是逐顶点 alpha ——
     * 早期版本用 {@code Tessellator.setColorRGBA_F} 逐顶点设 alpha，结果它把
     * {@code glColor4f} 的 rgb 一起覆盖成白色、alpha 也对不上，整条光带看不见。</p>
     */
    private static void ensure() {
        if (headList >= 0 && tailList >= 0) {
            return;
        }
        Tessellator t = Tessellator.instance;

        // ---- 头部：单位半球，+Z 侧 ----
        headList = GL11.glGenLists(1);
        GL11.glNewList(headList, GL11.GL_COMPILE);
        t.startDrawingQuads();
        for (int i = 0; i < HEAD_RINGS; i++) {
            // theta: 0（赤道，z=0）→ PI/2（极点，z=1）
            double th1 = (Math.PI / 2.0D) * i / HEAD_RINGS;
            double th2 = (Math.PI / 2.0D) * (i + 1) / HEAD_RINGS;
            double z1 = Math.sin(th1);
            double z2 = Math.sin(th2);
            double rad1 = Math.cos(th1);
            double rad2 = Math.cos(th2);
            for (int j = 0; j < SEGMENTS; j++) {
                double ph1 = 2.0D * Math.PI * j / SEGMENTS;
                double ph2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
                double c1 = Math.cos(ph1);
                double s1 = Math.sin(ph1);
                double c2 = Math.cos(ph2);
                double s2 = Math.sin(ph2);
                t.addVertex(rad1 * c1, rad1 * s1, z1);
                t.addVertex(rad1 * c2, rad1 * s2, z1);
                t.addVertex(rad2 * c2, rad2 * s2, z2);
                t.addVertex(rad2 * c1, rad2 * s1, z2);
            }
        }
        t.draw();
        GL11.glEndList();

        // ---- 尾部：单位锥体，z 从 0 到 -1，截面半径 1 → 0（收尖即视觉渐隐）----
        tailList = GL11.glGenLists(1);
        GL11.glNewList(tailList, GL11.GL_COMPILE);
        t.startDrawingQuads();
        for (int i = 0; i < TAIL_STEPS; i++) {
            double f1 = (double) i / TAIL_STEPS;
            double f2 = (double) (i + 1) / TAIL_STEPS;
            double z1 = -f1;
            double z2 = -f2;
            // 平方衰减让尾部更快收尖，观感更像彗星
            double rad1 = (1.0D - f1) * (1.0D - f1);
            double rad2 = (1.0D - f2) * (1.0D - f2);
            for (int j = 0; j < SEGMENTS; j++) {
                double ph1 = 2.0D * Math.PI * j / SEGMENTS;
                double ph2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
                double c1 = Math.cos(ph1);
                double s1 = Math.sin(ph1);
                double c2 = Math.cos(ph2);
                double s2 = Math.sin(ph2);
                t.addVertex(rad1 * c1, rad1 * s1, z1);
                t.addVertex(rad1 * c2, rad1 * s2, z1);
                t.addVertex(rad2 * c2, rad2 * s2, z2);
                t.addVertex(rad2 * c1, rad2 * s1, z2);
            }
        }
        t.draw();
        GL11.glEndList();
    }
}
