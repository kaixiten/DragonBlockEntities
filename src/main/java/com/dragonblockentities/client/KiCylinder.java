package com.dragonblockentities.client;

import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/**
 * 共用的网格：单位球（{@link KiSphere} 用）和**单位圆柱**（气功波用）。
 *
 * <p>圆柱沿本地 +Z 从 z=0 伸到 z=1、半径 1；画的时候 <b>先把 +Z 对准光束方向</b>，
 * 再 {@code glScalef(radius, radius, length)}。这样和 DMZ 的 {@code KiWaveRenderer} 一样：
 * 三层同心圆柱（外壳光晕 / 主体 / 白核）+ 枪口球 + 命中点球。</p>
 */
public final class KiCylinder {

    /** 圆柱细分（圈）。DMZ 的圆柱也是分段网格，1.7.10 上 20 段够圆。 */
    private static final int SEGMENTS = 20;
    private static final int RINGS = 12;

    private static int cylinderList = -1;
    private static int sphereList = -1;

    private KiCylinder() {}

    /** 单位圆柱（+Z 方向，长度 1，半径 1），颜色由绘制前的 glColor4f 决定。 */
    public static void drawCylinder(float radius, float length, float r, float g, float b, float a) {
        ensureCylinder();
        GL11.glPushMatrix();
        GL11.glScalef(radius, radius, length);
        GL11.glColor4f(r, g, b, a);
        GL11.glCallList(cylinderList);
        GL11.glPopMatrix();
    }

    /**
     * 一条连续的管状网格（不是逐段圆柱）。
     * 每圈顶点在连接点共享，避免 trail 分段处出现一圈圈的接缝/亮环。
     */
    public static void drawTube(Vec3[] pts, float radius, float r, float g, float b, float a) {
        drawTube(pts, radius, r, g, b, a, 0.0F);
    }

    /** Same tube, with a small per-ring radius wobble to make the beam organic. */
    public static void drawTube(Vec3[] pts, float radius, float r, float g, float b, float a, float wobble) {
        if (pts == null || pts.length < 2 || radius <= 0.0F) {
            return;
        }
        if (wobble > 0.001F) {
            pts = densify(pts, 4);
        }
        int n = pts.length;
        double[] s = new double[n];
        for (int i = 1; i < n; i++) {
            s[i] = s[i - 1] + pts[i].distanceTo(pts[i - 1]);
        }
        double[] rr = new double[n];
        for (int i = 0; i < n; i++) {
            // Wobble is based on arc length, not vertex index, so the width
            // changes over distance instead of stepping at every trail point.
            rr[i] = radius * (1.0D + wobble * 0.55D * Math.sin(s[i] * 1.7D + 0.7D)
                    + wobble * 0.25D * Math.sin(s[i] * 3.1D + 1.9D));
            if (rr[i] < radius * 0.55D) rr[i] = radius * 0.55D;
        }
        for (int pass = 0; pass < 3; pass++) {
            double prev = rr[0];
            for (int i = 1; i < n - 1; i++) {
                double cur = rr[i];
                rr[i] = (prev + cur * 2.0D + rr[i + 1]) * 0.25D;
                prev = cur;
            }
        }
        double[][] side = new double[n][3];
        double[][] up = new double[n][3];
        for (int i = 0; i < n; i++) {
            Vec3 prev = pts[Math.max(0, i - 1)];
            Vec3 next = pts[Math.min(n - 1, i + 1)];
            double tx = next.xCoord - prev.xCoord;
            double ty = next.yCoord - prev.yCoord;
            double tz = next.zCoord - prev.zCoord;
            double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl < 1.0E-6D) {
                tx = 0.0D;
                ty = 0.0D;
                tz = 1.0D;
                tl = 1.0D;
            }
            tx /= tl; ty /= tl; tz /= tl;
            // pick a reference up that is not parallel to the tangent
            double rx = 0.0D, ry = 1.0D, rz = 0.0D;
            if (Math.abs(ty) > 0.95D) {
                rx = 1.0D; ry = 0.0D; rz = 0.0D;
            }
            double sx = ry * tz - rz * ty;
            double sy = rz * tx - rx * tz;
            double sz = rx * ty - ry * tx;
            double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl < 1.0E-6D) {
                sl = 1.0D;
            }
            sx /= sl; sy /= sl; sz /= sl;
            double ux = ty * sz - tz * sy;
            double uy = tz * sx - tx * sz;
            double uz = tx * sy - ty * sx;
            side[i][0] = sx; side[i][1] = sy; side[i][2] = sz;
            up[i][0] = ux; up[i][1] = uy; up[i][2] = uz;
        }

        // Immediate GL, not Tessellator: the tube is drawn while another
        // render pass may own the Tessellator state, which made it disappear.
        GL11.glColor4f(r, g, b, a);
        for (int i = 0; i < n - 1; i++) {
            Vec3 p1 = pts[i];
            Vec3 p2 = pts[i + 1];
            GL11.glBegin(GL11.GL_QUADS);
            for (int j = 0; j < SEGMENTS; j++) {
                double a1 = 2.0D * Math.PI * j / SEGMENTS;
                double a2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
                double c1 = Math.cos(a1), s1 = Math.sin(a1);
                double c2 = Math.cos(a2), s2 = Math.sin(a2);
                GL11.glVertex3d(p1.xCoord + (side[i][0] * c1 + up[i][0] * s1) * rr[i],
                    p1.yCoord + (side[i][1] * c1 + up[i][1] * s1) * rr[i],
                    p1.zCoord + (side[i][2] * c1 + up[i][2] * s1) * rr[i]);
                GL11.glVertex3d(p1.xCoord + (side[i][0] * c2 + up[i][0] * s2) * rr[i],
                    p1.yCoord + (side[i][1] * c2 + up[i][1] * s2) * rr[i],
                    p1.zCoord + (side[i][2] * c2 + up[i][2] * s2) * rr[i]);
                GL11.glVertex3d(p2.xCoord + (side[i + 1][0] * c2 + up[i + 1][0] * s2) * rr[i + 1],
                    p2.yCoord + (side[i + 1][1] * c2 + up[i + 1][1] * s2) * rr[i + 1],
                    p2.zCoord + (side[i + 1][2] * c2 + up[i + 1][2] * s2) * rr[i + 1]);
                GL11.glVertex3d(p2.xCoord + (side[i + 1][0] * c1 + up[i + 1][0] * s1) * rr[i + 1],
                    p2.yCoord + (side[i + 1][1] * c1 + up[i + 1][1] * s1) * rr[i + 1],
                    p2.zCoord + (side[i + 1][2] * c1 + up[i + 1][2] * s1) * rr[i + 1]);
            }
            GL11.glEnd();
        }
    }

    /**
     * 单层带视角着色的发光管：
     * 面向摄像机的中心是白色，边缘渐变成青色并透明。
     * 这样没有多层同心管，也就不会出现一层一层的硬边。
     */
    public static void drawShadedTube(Vec3[] pts, float radius,
                                      double camX, double camY, double camZ,
                                      float coreR, float coreG, float coreB,
                                      float edgeR, float edgeG, float edgeB,
                                      float coreAlpha, float edgeAlpha) {
        if (pts == null || pts.length < 2 || radius <= 0.0F) {
            return;
        }
        pts = densify(pts, 4);
        int n = pts.length;
        double[][] side = new double[n][3];
        double[][] up = new double[n][3];
        double[] rr = new double[n];
        for (int i = 0; i < n; i++) {
            Vec3 prev = pts[Math.max(0, i - 1)];
            Vec3 next = pts[Math.min(n - 1, i + 1)];
            double tx = next.xCoord - prev.xCoord;
            double ty = next.yCoord - prev.yCoord;
            double tz = next.zCoord - prev.zCoord;
            double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl < 1.0E-6D) { tx = 0; ty = 0; tz = 1; tl = 1; }
            tx /= tl; ty /= tl; tz /= tl;
            double rx = 0.0D, ry = 1.0D, rz = 0.0D;
            if (Math.abs(ty) > 0.95D) { rx = 1.0D; ry = 0.0D; rz = 0.0D; }
            double sx = ry * tz - rz * ty;
            double sy = rz * tx - rx * tz;
            double sz = rx * ty - ry * tx;
            double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl < 1.0E-6D) sl = 1.0D;
            sx /= sl; sy /= sl; sz /= sl;
            double ux = ty * sz - tz * sy;
            double uy = tz * sx - tx * sz;
            double uz = tx * sy - ty * sx;
            side[i][0] = sx; side[i][1] = sy; side[i][2] = sz;
            up[i][0] = ux; up[i][1] = uy; up[i][2] = uz;
            rr[i] = radius * (0.94D + 0.06D * Math.sin(i * 0.7D));
        }

        for (int i = 0; i < n - 1; i++) {
            Vec3 p1 = pts[i];
            Vec3 p2 = pts[i + 1];
            GL11.glBegin(GL11.GL_QUADS);
            for (int j = 0; j < SEGMENTS; j++) {
                double a1 = 2.0D * Math.PI * j / SEGMENTS;
                double a2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
                vertexColored(p1, side[i], up[i], rr[i], a1, camX, camY, camZ,
                    coreR, coreG, coreB, edgeR, edgeG, edgeB, coreAlpha, edgeAlpha);
                vertexColored(p1, side[i], up[i], rr[i], a2, camX, camY, camZ,
                    coreR, coreG, coreB, edgeR, edgeG, edgeB, coreAlpha, edgeAlpha);
                vertexColored(p2, side[i + 1], up[i + 1], rr[i + 1], a2, camX, camY, camZ,
                    coreR, coreG, coreB, edgeR, edgeG, edgeB, coreAlpha, edgeAlpha);
                vertexColored(p2, side[i + 1], up[i + 1], rr[i + 1], a1, camX, camY, camZ,
                    coreR, coreG, coreB, edgeR, edgeG, edgeB, coreAlpha, edgeAlpha);
            }
            GL11.glEnd();
        }
    }

    private static void vertexColored(Vec3 p, double[] side, double[] up, double radius, double angle,
                                      double camX, double camY, double camZ,
                                      float coreR, float coreG, float coreB,
                                      float edgeR, float edgeG, float edgeB,
                                      float coreAlpha, float edgeAlpha) {
        double c = Math.cos(angle), s = Math.sin(angle);
        double nx = side[0] * c + up[0] * s;
        double ny = side[1] * c + up[1] * s;
        double nz = side[2] * c + up[2] * s;
        double vx = p.xCoord + nx * radius;
        double vy = p.yCoord + ny * radius;
        double vz = p.zCoord + nz * radius;
        double dx = camX - vx, dy = camY - vy, dz = camZ - vz;
        double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dl < 1.0E-6D) dl = 1.0D;
        double facing = Math.abs((nx * dx + ny * dy + nz * dz) / dl);
        // smoothstep: 0 at silhouette, 1 facing the camera
        double t = Math.max(0.0D, Math.min(1.0D, (facing - 0.10D) / 0.80D));
        t = t * t * (3.0D - 2.0D * t);
        float cr = (float) (edgeR + (coreR - edgeR) * t);
        float cg = (float) (edgeG + (coreG - edgeG) * t);
        float cb = (float) (edgeB + (coreB - edgeB) * t);
        float ca = (float) (edgeAlpha + (coreAlpha - edgeAlpha) * t);
        GL11.glColor4f(cr, cg, cb, ca);
        GL11.glVertex3d(vx, vy, vz);
    }

    /** 气功波边缘的锯齿状能量尖刺（青色外焰，加性混合由调用方设置）。 */
    public static void drawBeamSpikes(Vec3[] pts, float radius, float r, float g, float b, int age) {
        if (pts == null || pts.length < 2) {
            return;
        }
        java.util.Random rnd = new java.util.Random(0x5EED + age / 2);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < pts.length - 1; i += 1) {
            Vec3 a = pts[i];
            Vec3 c = pts[i + 1];
            double tx = c.xCoord - a.xCoord;
            double ty = c.yCoord - a.yCoord;
            double tz = c.zCoord - a.zCoord;
            double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl < 1.0E-4D) continue;
            tx /= tl; ty /= tl; tz /= tl;
            double rx = 0.0D, ry = 1.0D, rz = 0.0D;
            if (Math.abs(ty) > 0.9D) { rx = 1.0D; ry = 0.0D; rz = 0.0D; }
            double sx = ry * tz - rz * ty;
            double sy = rz * tx - rx * tz;
            double sz = rx * ty - ry * tx;
            double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl < 1.0E-4D) sl = 1.0D;
            sx /= sl; sy /= sl; sz /= sl;
            double ux = ty * sz - tz * sy;
            double uy = tz * sx - tx * sz;
            double uz = tx * sy - ty * sx;
            int spikes = 5 + rnd.nextInt(5);
            for (int k = 0; k < spikes; k++) {
                double ang = rnd.nextDouble() * Math.PI * 2.0D;
                double ca = Math.cos(ang), sa = Math.sin(ang);
                // Spikes lean forward/backward along the beam, not only straight out.
                double lean = (rnd.nextDouble() - 0.5D) * 2.4D;
                double dx = sx * ca + ux * sa + tx * lean;
                double dy = sy * ca + uy * sa + ty * lean;
                double dz = sz * ca + uz * sa + tz * lean;
                double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dl < 1.0E-4D) dl = 1.0D;
                dx /= dl; dy /= dl; dz /= dl;
                // short flame tongues on the surface, not long rods
                double len = radius * (0.18D + rnd.nextDouble() * 0.55D);
                double along = (rnd.nextDouble() - 0.5D) * tl;
                double baseX = (a.xCoord + c.xCoord) * 0.5D + tx * along + dx * radius * 0.92D;
                double baseY = (a.yCoord + c.yCoord) * 0.5D + ty * along + dy * radius * 0.92D;
                double baseZ = (a.zCoord + c.zCoord) * 0.5D + tz * along + dz * radius * 0.92D;
                double sideW = radius * (0.05D + rnd.nextDouble() * 0.08D);
                if ((k & 1) == 0) GL11.glColor4f(1.0F, 1.0F, 1.0F, 0.30F);
                else GL11.glColor4f(r, g, b, 0.28F);
                GL11.glVertex3d(baseX - tx * sideW, baseY - ty * sideW, baseZ - tz * sideW);
                GL11.glVertex3d(baseX + tx * sideW, baseY + ty * sideW, baseZ + tz * sideW);
                GL11.glVertex3d(baseX + dx * len + tx * sideW * 0.5D,
                    baseY + dy * len + ty * sideW * 0.5D,
                    baseZ + dz * len + tz * sideW * 0.5D);
            }
        }
        GL11.glEnd();
    }

    /** 元气弹：远处蓝色小光球向球心汇聚，到达即消失。 */
    public static void drawSpiritMotes(double cx, double cy, double cz, float radius,
                                       float r, float g, float b, int age, float yawDeg) {
        // 固定种子：每个小球的出生方向固定，只有 phase 随时间增长，轨迹才是直线。
        java.util.Random rnd = new java.util.Random(0x5B17);
        int count = 80;
        // 抵消模型自身朝向，让汇聚小球固定在世界方向，不跟着 NPC 转身。
        GL11.glPushMatrix();
        GL11.glTranslated(cx, cy, cz);
        GL11.glRotatef(-yawDeg, 0.0F, 1.0F, 0.0F);
        for (int i = 0; i < count; i++) {
            double yaw = rnd.nextDouble() * Math.PI * 2.0D;
            double pitch = (rnd.nextDouble() - 0.5D) * Math.PI * 0.75D;
            double dx = Math.cos(pitch) * Math.sin(yaw);
            double dy = Math.sin(pitch);
            double dz = Math.cos(pitch) * Math.cos(yaw);
            double phase = (age * 0.035D + i * 0.11D) % 1.0D;
            // 至少比原来远 5 倍：从更远的地方汇聚过来。
            double dist = radius * (25.0D + rnd.nextDouble() * 25.0D) * (1.0D - phase);
            double size = radius * (0.035D + rnd.nextDouble() * 0.05D) * (1.0D - phase * 0.5D);
            if (phase > 0.94D) {
                continue;
            }
            GL11.glPushMatrix();
            GL11.glTranslated(dx * dist, dy * dist, dz * dist);
            KiSphere.drawGlowBall((float) size, 0.35F, 0.75F, 1.0F, 0.9F);
            GL11.glPopMatrix();
        }
        GL11.glPopMatrix();
    }

    /** 蓄力球向外溢出的能量射线。 */
    public static void drawChargeRays(double cx, double cy, double cz, float radius,
                                      float r, float g, float b, int age) {
        java.util.Random rnd = new java.util.Random(0xC0FFEE + age / 3);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < 22; i++) {
            double yaw = rnd.nextDouble() * Math.PI * 2.0D;
            double pitch = (rnd.nextDouble() - 0.5D) * Math.PI;
            double dx = Math.cos(pitch) * Math.sin(yaw);
            double dy = Math.sin(pitch);
            double dz = Math.cos(pitch) * Math.cos(yaw);
            double bx = cx + dx * radius * 0.82D;
            double by = cy + dy * radius * 0.82D;
            double bz = cz + dz * radius * 0.82D;
            double len = radius * (2.0D + rnd.nextDouble() * 4.0D);
            double w = radius * (0.05D + rnd.nextDouble() * 0.06D);
            double px = -Math.sin(yaw), pz = Math.cos(yaw);
            if ((i & 1) == 0) GL11.glColor4f(1.0F, 1.0F, 1.0F, 0.42F);
            else GL11.glColor4f(r, g, b, 0.48F);
            GL11.glVertex3d(bx + px * w, by, bz + pz * w);
            GL11.glVertex3d(bx - px * w, by, bz - pz * w);
            GL11.glVertex3d(bx + dx * len, by + dy * len, bz + dz * len);
        }
        GL11.glEnd();
    }

    /** 气功弹周围的星芒尖刺。 */
    public static void drawSphereSpikes(double cx, double cy, double cz, float radius,
                                        float r, float g, float b, int age) {
        java.util.Random rnd = new java.util.Random(0xB00B + age / 3);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < 26; i++) {
            double yaw = rnd.nextDouble() * Math.PI * 2.0D;
            double pitch = (rnd.nextDouble() - 0.5D) * Math.PI;
            double dx = Math.cos(pitch) * Math.sin(yaw);
            double dy = Math.sin(pitch);
            double dz = Math.cos(pitch) * Math.cos(yaw);
            double len = radius * (0.18D + rnd.nextDouble() * 0.45D);
            double w = radius * 0.055D;
            double px = -Math.sin(yaw), pz = Math.cos(yaw);
            if ((i & 1) == 0) GL11.glColor4f(1.0F, 1.0F, 1.0F, 0.45F);
            else GL11.glColor4f(r, g, b, 0.40F);
            double bx = cx + dx * radius * 0.92D;
            double by = cy + dy * radius * 0.92D;
            double bz = cz + dz * radius * 0.92D;
            GL11.glVertex3d(bx + px * w, by, bz + pz * w);
            GL11.glVertex3d(bx - px * w, by, bz - pz * w);
            GL11.glVertex3d(bx + dx * len, by + dy * len, bz + dz * len);
        }
        GL11.glEnd();
    }

    /** 扁平圆盘（气元斩）：半径在 XZ 平面，厚度沿 Y。 */
    public static void drawDisk(float radius, float thickness, float r, float g, float b, float a) {
        GL11.glColor4f(r, g, b, a);
        float hy = thickness * 0.5F;
        // top / bottom caps
        for (int side = -1; side <= 1; side += 2) {
            float y = side * hy;
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glVertex3d(0.0D, y, 0.0D);
            for (int j = 0; j <= SEGMENTS; j++) {
                double ang = 2.0D * Math.PI * j / SEGMENTS;
                GL11.glVertex3d(Math.cos(ang) * radius, y, Math.sin(ang) * radius);
            }
            GL11.glEnd();
        }
        // side wall
        GL11.glBegin(GL11.GL_QUADS);
        for (int j = 0; j < SEGMENTS; j++) {
            double a1 = 2.0D * Math.PI * j / SEGMENTS;
            double a2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
            double x1 = Math.cos(a1) * radius, z1 = Math.sin(a1) * radius;
            double x2 = Math.cos(a2) * radius, z2 = Math.sin(a2) * radius;
            GL11.glVertex3d(x1, -hy, z1);
            GL11.glVertex3d(x2, -hy, z2);
            GL11.glVertex3d(x2, hy, z2);
            GL11.glVertex3d(x1, hy, z1);
        }
        GL11.glEnd();
    }

    /** 单位球（半径 1），用于枪口/命中点的光球。 */
    public static void drawSphere(float radius, float r, float g, float b, float a) {
        ensureSphere();
        GL11.glPushMatrix();
        GL11.glScalef(radius, radius, radius);
        GL11.glColor4f(r, g, b, a);
        GL11.glCallList(sphereList);
        GL11.glPopMatrix();
    }

    private static Vec3[] densify(Vec3[] src, int steps) {
        if (src == null || src.length < 2 || steps < 2) {
            return src;
        }
        Vec3[] out = new Vec3[(src.length - 1) * steps + 1];
        int k = 0;
        for (int i = 0; i < src.length - 1; i++) {
            Vec3 a = src[i];
            Vec3 b = src[i + 1];
            for (int j = 0; j < steps; j++) {
                double t = j / (double) steps;
                out[k++] = Vec3.createVectorHelper(
                    a.xCoord + (b.xCoord - a.xCoord) * t,
                    a.yCoord + (b.yCoord - a.yCoord) * t,
                    a.zCoord + (b.zCoord - a.zCoord) * t);
            }
        }
        out[k] = src[src.length - 1];
        return out;
    }

    private static void ensureCylinder() {
        if (cylinderList >= 0) {
            return;
        }
        cylinderList = GL11.glGenLists(1);
        GL11.glNewList(cylinderList, GL11.GL_COMPILE);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int j = 0; j < SEGMENTS; j++) {
            double p1 = 2.0D * Math.PI * j / SEGMENTS;
            double p2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
            double x1 = Math.cos(p1);
            double y1 = Math.sin(p1);
            double x2 = Math.cos(p2);
            double y2 = Math.sin(p2);
            t.addVertex(x1, y1, 0.0D);
            t.addVertex(x2, y2, 0.0D);
            t.addVertex(x2, y2, 1.0D);
            t.addVertex(x1, y1, 1.0D);
        }
        t.draw();
        GL11.glEndList();
    }

    private static void ensureSphere() {
        if (sphereList >= 0) {
            return;
        }
        sphereList = GL11.glGenLists(1);
        GL11.glNewList(sphereList, GL11.GL_COMPILE);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        for (int i = 0; i < RINGS; i++) {
            double theta1 = Math.PI * i / RINGS;
            double theta2 = Math.PI * (i + 1) / RINGS;
            double yy1 = Math.cos(theta1);
            double yy2 = Math.cos(theta2);
            double rr1 = Math.sin(theta1);
            double rr2 = Math.sin(theta2);
            for (int j = 0; j < SEGMENTS; j++) {
                double p1 = 2.0D * Math.PI * j / SEGMENTS;
                double p2 = 2.0D * Math.PI * (j + 1) / SEGMENTS;
                double c1 = Math.cos(p1);
                double s1 = Math.sin(p1);
                double c2 = Math.cos(p2);
                double s2 = Math.sin(p2);
                t.addVertex(rr1 * c1, yy1, rr1 * s1);
                t.addVertex(rr1 * c2, yy1, rr1 * s2);
                t.addVertex(rr2 * c2, yy2, rr2 * s2);
                t.addVertex(rr2 * c1, yy2, rr2 * s1);
            }
        }
        t.draw();
        GL11.glEndList();
    }
}
