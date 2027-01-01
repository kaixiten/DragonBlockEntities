package com.dragonblockentities.client;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.vecmath.Matrix4f;
import javax.vecmath.Vector3f;
import javax.vecmath.Vector4f;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.KiColor;
import com.dragonblockentities.skill.Skill;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;

/** Capture GeckoLib palm vertices before its software matrix stack is popped. */
public final class DbeChargeRenderer {
    private static final Map<String, Hand> CACHE = new HashMap<String, Hand>();
    private static final Anchor RIGHT = new Anchor(), LEFT = new Anchor();
    private static final KiWaveFx WAVE = new KiWaveFx();
    private static final KiSpecialBeamCharge SPECIAL = new KiSpecialBeamCharge();

    private DbeChargeRenderer() {}

    static void beginModel() {
        RIGHT.valid = LEFT.valid = false;
        RIGHT.score = LEFT.score = 0;
    }

    private static final class Anchor {
        /** 骨骼局部 → 模型空间（和方块顶点同一套坐标） */
        final Matrix4f matrix = new Matrix4f();
        /** 拳头末端（该骨骼方块顶点里沿手臂方向最外的那一点）在骨骼局部空间的坐标 */
        final Vector3f palm = new Vector3f();
        boolean valid;
        int score;
    }

    private static final class Hand {
        String right;
        String left;
    }

    /**
     * 骨骼回调里调用。必须在骨骼自己的变换<b>刚刚应用完</b>时调用（见 DbeGeoRenderer#renderRecursively），
     * 此时 {@code boneMatrix} 才是"这个骨骼 → 模型空间"的矩阵，且它变换的正是方块顶点的坐标系。
     */
    public static void captureBone(DbeMobEntity mob, GeoBone bone, Matrix4f boneMatrix) {
        if (mob == null || bone == null || bone.name == null || boneMatrix == null) {
            return;
        }
        if (!mob.isChargingKi() && !"grab".equals(mob.getCurrentAction()) && !mob.carryingForDrive()) {
            return;
        }
        Hand hand = handsFor(mob.currentModelKey());
        int score = handScore(bone, hand);
        if (score == 0) {
            return;
        }
        Anchor anchor = isLeftHand(bone, hand) ? LEFT : RIGHT;
        if (anchor.valid && anchor.score >= score) {
            return; // 这一帧已经抓到更靠"手"的骨骼了
        }
        Vector3f palm = cubePalm(bone);
        if (palm == null) {
            return; // 空骨骼（比如 UpBody）：没有方块就没有手心
        }
        anchor.matrix.set(boneMatrix);
        anchor.palm.set(palm);
        anchor.valid = true;
        anchor.score = score;
    }

    private static Vector4f palm(Anchor anchor, float pad) {
        if (!anchor.valid) return null;
        Vector4f point = new Vector4f(anchor.palm.x, anchor.palm.y - pad, anchor.palm.z, 1);
        anchor.matrix.transform(point);
        return point;
    }

    static void captureGrip(DbeMobEntity mob) {
        Vector4f grip = palm(LEFT, -.07F);
        if (grip == null) return;
        // The wall drive pins the victim with the left palm. Only spin throws use both.
        if (!mob.carryingForDrive()) {
            Vector4f right = palm(RIGHT, -.07F);
            if (right == null) return;
            grip.interpolate(right, .5F);
        }
        float[] scale = mob.currentScale();
        ThrowOrbit.hands(mob, grip.x*scale[0], grip.y*(scale.length >= 3 ? scale[1] : scale[0]),
                -grip.z*(scale.length >= 3 ? scale[2] : scale[0]));
    }

    static void renderCharge(DbeMobEntity mob, float partial, float bodyYaw) {
        Skill skill = mob.chargingKiSkill();
        if (skill == null || !mob.isChargeVisualActive() || mob.castTimerTicks() <= 0) return;
        float progress = mob.castProgress(partial);
        float age = mob.ticksExisted + partial;
        int color = KiColor.rgb(mob.chargeKiColor());
        KiPalette palette = new KiPalette(0xffffff, color, true, 1, 1);
        float radius = (.1125F + .2125F * progress) * (skill.id == 3 ? 2 : skill.id == 4 ? 2.2F : 1);
        try (KiRenderState ignored = new KiRenderState()) {
            if (skill.id == 9) {
                GL11.glTranslated(0, mob.height + 3 + progress * 5.5F, 0);
                unrotate(mob, bodyYaw);
                KiSpiritBombFx.draw(.12F + 6.48F * (float) Math.pow(progress, 1.3), age, 1);
                return;
            }
            if (skill.spiral()) radius = .215F;
            Vector4f a = palm(RIGHT, skill.spiral() ? .105F : radius + .02F);
            Vector4f b = palm(LEFT, radius + .02F);
            if (a == null) {
                a = b != null ? b : new Vector4f(0, mob.height * .70F, -.55F, 1);
                b = null;
            }
            if (b != null && skill.shots == 1 && skill.bothHands) {
                a.interpolate(b, .5F);
                b = null;
            }
            drawHand(mob, a, bodyYaw, skill, palette, radius, progress, age);
            if (b != null && skill.bothHands) drawHand(mob, b, bodyYaw, skill, palette, radius, progress, age);
        }
    }

    // The origin follows the model. Billboards themselves must face the world camera.
    private static void unrotate(DbeMobEntity mob, float bodyYaw) {
        float[] scale = mob.currentScale();
        if (scale.length >= 3) {
            float avg = (scale[0] + scale[1] + scale[2]) / 3F;
            GL11.glScalef(avg / Math.max(.001F, scale[0]), avg / Math.max(.001F, scale[1]),
                avg / Math.max(.001F, scale[2]));
        }
        GL11.glRotatef(bodyYaw - 180, 0, 1, 0);
    }

    private static void drawHand(DbeMobEntity mob, Vector4f point, float yaw, Skill skill,
                                 KiPalette colors, float radius, float progress, float age) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(point.x, point.y, point.z);
            unrotate(mob, yaw);
            if (skill.spiral()) {
                SPECIAL.draw(radius * KiOrbCard.smooth(0, 1, progress), progress, age, mob.getEntityId(), 1);
            } else if (skill.beam) {
                WAVE.charge(colors, KiWaveFx.chargeRadius(skill.orbSize * .38F, false), progress, age, 1, skill.id);
            } else if (skill.id == 4) {
                GL11.glRotatef(age * 28, 0, 1, 0);
                KiDiscFx.draw(radius, .07F, colors, 1, age);
            } else {
                KiOrbCard.drawRound(radius * KiOrbCard.swell(progress), colors, progress);
            }
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static int handScore(GeoBone bone, Hand hand) {
        String name = bone.name;
        String parent = bone.parent == null ? null : bone.parent.name;
        if (hand.right != null && (name.equals(hand.right) || (parent != null && parent.equals(hand.right)))) {
            return parent != null && parent.equals(hand.right) ? 2 : 1;
        }
        if (hand.left != null && (name.equals(hand.left) || (parent != null && parent.equals(hand.left)))) {
            return parent != null && parent.equals(hand.left) ? 2 : 1;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("forearm") || lower.contains("hand") || lower.contains("fist")) {
            return 1;
        }
        return 0;
    }

    private static boolean isLeftHand(GeoBone bone, Hand hand) {
        if (hand.left != null) {
            String parent = bone.parent == null ? null : bone.parent.name;
            if (bone.name.equals(hand.left) || (parent != null && parent.equals(hand.left))) {
                return true;
            }
            if (hand.right != null && (bone.name.equals(hand.right) || (parent != null && parent.equals(hand.right)))) {
                return false;
            }
        }
        String lower = bone.name.toLowerCase(Locale.ROOT);
        return lower.startsWith("left") || lower.contains("_l") || lower.contains("l_");
    }

    /**
     * 手心（拳头末端）在骨骼局部空间的坐标：方块顶点里 <b>Y 最小</b>的那一层。
     * 实测（2026-10-14 用户反馈）Y 大的一头是**肩膀方向**，取它会把球画到小臂上端；
     * 拳头在 Y 小的那一头，球再沿 -Y 推出去才是"托在掌外"。
     */
    private static Vector3f cubePalm(GeoBone bone) {
        Vector3f[] box = cubeBounds(bone);
        if (box == null) {
            return null;
        }
        // box[0] = 中心，box[1] = 各轴最小值，box[2] = 各轴最大值
        return new Vector3f(box[0].x, box[1].y, box[0].z);
    }

    /** 返回 [中心, 最大角]（坐标系与渲染用的顶点完全一致），空骨骼返回 null */
    private static Vector3f[] cubeBounds(GeoBone bone) {
        if (bone.childCubes == null || bone.childCubes.isEmpty()) {
            return null;
        }
        double x = 0D;
        double y = 0D;
        double z = 0D;
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        int n = 0;
        for (GeoCube cube : bone.childCubes) {
            if (cube == null || cube.quads == null) {
                continue;
            }
            for (GeoQuad quad : cube.quads) {
                if (quad == null || quad.vertices == null) {
                    continue;
                }
                for (GeoVertex vertex : quad.vertices) {
                    if (vertex == null || vertex.position == null) {
                        continue;
                    }
                    x += vertex.position.x;
                    y += vertex.position.y;
                    z += vertex.position.z;
                    if (vertex.position.x < minX) minX = vertex.position.x;
                    if (vertex.position.y < minY) minY = vertex.position.y;
                    if (vertex.position.z < minZ) minZ = vertex.position.z;
                    if (vertex.position.x > maxX) maxX = vertex.position.x;
                    if (vertex.position.y > maxY) maxY = vertex.position.y;
                    if (vertex.position.z > maxZ) maxZ = vertex.position.z;
                    n++;
                }
            }
        }
        if (n == 0) {
            return null;
        }
        return new Vector3f[] {
            new Vector3f((float)(x / n), (float)(y / n), (float)(z / n)),
            new Vector3f((float)minX, (float)minY, (float)minZ),
            new Vector3f((float)maxX, (float)maxY, (float)maxZ)
        };
    }

    /** 从 rigmap 读某个模型的上臂骨骼名（缓存） */
    private static synchronized Hand handsFor(String modelKey) {
        Hand cached = CACHE.get(modelKey);
        if (cached != null) {
            return cached;
        }
        Hand out = new Hand();
        try {
            RigData.RigEntry rig = RigData.get(modelKey);
            if (rig != null) {
                out.right = rig.armRight;
                out.left = rig.armLeft;
            }
        } catch (Throwable ignored) {
            // rigmap 读不到就靠名字启发式（handScore）
        }
        CACHE.put(modelKey, out);
        return out;
    }
}
