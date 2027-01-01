package com.dragonblockentities.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.dragonblockentities.internal.gecko.core.ConstantValue;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.molang.IValue;

/**
 * Join a shortened string to its actual preceding pose, including a reply pause.
 * Ticks are in authored time. MeleeTiming maps tick 7 to the server contact.
 * Only the render thread bakes these tracks, once per loaded entry and finish.
 */
final class FinishingMotion {
    private static final Map<Animation, Animation[]> CACHE = new WeakHashMap<>();
    private static final double[] TIME = {0, 2.5, 4.65, 7, 7.9, 9.65, 12};

    private final Animation previous, guard, result;
    private final boolean air, mirror;
    private final double[] time;

    // Both of these links originally held a half-pair, sometimes a straight
    // punch. Bind the named roundhouse between the exact neighbouring poses.
    static String roundhouseEntry(String action, String linked) {
        if (!"pair_roundhouse".equals(action)) return null;
        if ("pair_link_2".equals(linked)) return "pair_link_1";
        if ("pair_link_4".equals(linked)) return "pair_link_3";
        return null;
    }

    static Animation connect(Animation previous, Animation guard, String action, boolean air) {
        if (previous == null || guard == null) return guard;
        boolean mid = previous.animationName != null
                && previous.animationName.equals(roundhouseEntry(action, guard.animationName));
        int kind = "pair_launch".equals(action) ? 0 : "pair_finish_drive".equals(action) ? 1
                : "pair_finish_kick".equals(action) ? 2 : mid ? 3 : -1;
        if (kind < 0 || !mid && !"pair_link_10".equals(guard.animationName)
                || !guard.soundKeyFrames.isEmpty() || !guard.particleKeyFrames.isEmpty()
                || !guard.customInstructionKeyframes.isEmpty()) return guard;

        int slot = kind + (air ? 4 : 0);
        Animation[] poses = CACHE.computeIfAbsent(previous, unused -> new Animation[8]);
        if (poses[slot] == null) {
            FinishingMotion motion = new FinishingMotion(previous, guard, air,
                    mid ? KickMotion.LINK : kind != 2 ? TIME : air ? KickMotion.BEATS : KickMotion.SPIN);
            if (kind == 0) motion.uppercut();
            else if (kind == 1) motion.drive();
            else if (air && !mid) KickMotion.high(motion);
            else KickMotion.spin(motion);
            poses[slot] = motion.complete();
        }
        return poses[slot];
    }

    private FinishingMotion(Animation previous, Animation guard, boolean air, double[] time) {
        this.time = time;
        this.mirror = time == KickMotion.LINK;
        this.previous = previous;
        this.guard = guard;
        this.air = air;
        this.result = Animation.copy(guard);
        result.animationLength = time[time.length - 1];
        result.boneAnimations = new ArrayList<>(11);
    }

    // Retain the live tail curves. Some rigs also have a small, separate
    // chest twist. Unknown bones or dynamic core channels keep the pack's clip.
    private Animation complete() {
        if (result.boneAnimations.size() != 11) return guard;
        for (BoneAnimation bone : guard.boneAnimations) {
            if ("body".equals(bone.boneName)) {
                if (time == TIME) joint("body", 2,-2,0, 1,0,0, 0,1,0, 0,1,0, 1,0,0);
                else joint("body", new double[(time.length - 2)*3]);
            } else if (bone.boneName.startsWith("tail")) result.boneAnimations.add(bone);
        }
        return result.boneAnimations.size() == guard.boneAnimations.size() ? result : guard;
    }

    // Each row is load, drive, contact, follow-through and recoil in Bedrock axes.
    // The planted leg straightens before the fist rises. Keep the other hand up.
    private void uppercut() {
        joint("root",        1.05,-1.49,-.8,  .04,-.52,-1.43, -.17,.05,-2.38, -.19,.13,-2.79, -.03,-.09,-1.75);
        joint("waist",         18,-19,-10,     7,9,-3,     -5,36,7,     -7,40,8,      -3,19,5);
        joint("head",         -12,16,7,       -4,-8,2,      4,-28,-6,    6,-34,-7,     3,-16,-3);
        joint("right_arm",    -53,-1,16,     -50,-10,21,  -33,-22,23, -31,-23,24,   -40,-15,17);
        joint("left_arm",      10,14,-20,    -22,-3,-13,  -93,-12,-11,-108,-15,-12, -59,-20,-18);
        hinge("right_forearm", -85,-88,-88,-85,-82);
        hinge("left_forearm",  -75,-82,-34,-32,-65);
        joint("right_leg",   -15,4,10,  1,2,10,   16,-10,12,   16,-12,13,   3,-6,10);
        joint("left_leg",    -48,10,-10,-31,5,-12, -14,0,-11,  -10,0,-11,  -18,2,-11);
        hinge("right_knee",    63,41,19,16,24);
        hinge("left_knee",     74,51,28,24,30);
    }

    private void drive() {
        int tuck = air ? 39 : 13;
        int pivot = air ? -20 : 6;
        if (air) {
            joint("root", .65,.35,-.6, .3,.7,-1.2, -.52,1.4,-3.2, -.56,1.3,-3.35, .1,.6,-1.5);
        } else {
            joint("root", .27,.01,-.55, -.32,.06,-1.07, .71,.4,-3.45, .71,.4,-3.45, -.02,.17,-1.28);
        }
        joint("waist", 8,17,-3, -9,-4,4, -21,-21,11, -22,-24,12, -11,-12,6);
        joint("head", -6,-14,3, 7,3,-3, 16.8,18.06,-8, 17.6,19.78,-9, 8,10,-4);
        joint("right_arm", -43,-9,22, -12,4,32, 36,15,42, 41,17,45, 2,7,28);
        joint("left_arm", -39,-5,-16, -51,4,-19, -43,20,-22, -40,21,-23, -41,11,-17);
        hinge("right_forearm", -76,-61,-32,-29,-64);
        hinge("left_forearm", -81,-79,-85,-83,-81);
        joint("right_leg", -52,4,14, -103,9,12, -106,4,6, -107,2,5, -78,9,12);
        joint("left_leg", -19,0,-9, air ? pivot : -8,-14,-9, pivot,-31,-7, pivot,-32,-7, -9,-13,-8);
        hinge("right_knee", 68,82,5,6,61);
        hinge("left_knee", 35,tuck+5,tuck,tuck,tuck+9);
    }

    void hinge(String name, double... angles) {
        double[] poses = new double[angles.length * 3];
        for (int i = 0; i < angles.length; i++) poses[i*3] = angles[i];
        joint(name, poses);
    }

    // Root angles on each segment stay near zero. At the half-turn the
    // equivalent signed angles meet without any backward interpolation.
    // This matters when a hit interrupts playback or Gecko returns to guard.
    void turn(double... degrees) {
        if (mirror && air) joint("root", 0,0,0, 0,-.5,0, 0,0,0, 0,.8,-.6, 0,1.1,-1,
                0,1.6,-1.5, 0,1.8,-2, 0,1.8,-2, 0,1.3,-1, 0,.7,0, 0,.2,0);
        if (!air) joint("root", new double[3 * (degrees.length - 2)]);
        BoneAnimation root = bone(result, "root");
        String pivotSide = mirror ? "right_" : "left_";
        BoneAnimation leg = bone(result, pivotSide + "leg"), knee = bone(result, pivotSide + "knee");
        if (root == null || leg == null || knee == null) return;
        double[] angles = new double[degrees.length];
        for (int i = 0; i < angles.length; i++) angles[i] = Math.toRadians(mirror ? -degrees[i] : degrees[i]);
        List<KeyFrame<IValue>> yaw = samples(time, angles);
        VectorKeyFrameList<KeyFrame<IValue>> pivot = new VectorKeyFrameList<>(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        double tick = 0;
        double[] entry = air ? null : endpoint(previous);
        double[] exit = air ? null : endpoint(guard);
        double[] old = entry;
        double release = mirror ? 7.8 : 8.26;
        for (int i = 0; i < yaw.size(); i++) {
            KeyFrame<IValue> frame = yaw.get(i);
            double start = frame.getStartValue().get(), end = frame.getEndValue().get(), span = frame.getLength();
            tick += span;
            double shift = Math.rint((start + end) / (4 * Math.PI)) * 2 * Math.PI;
            yaw.set(i, key(span, start - shift, end - shift));
            if (!air) {
                double[] pos = KickMotion.pivot(end, leg, knee, tick, mirror ? 1 : -1);
                if (tick < 2.65) blend(pos, entry, tick / 2.65);
                if (tick > release) blend(pos, exit, (result.animationLength - tick) / (result.animationLength - release));
                pivot.xKeyFrames.add(key(span, old[0], pos[0]));
                pivot.yKeyFrames.add(key(span, old[1], pos[1]));
                pivot.zKeyFrames.add(key(span, old[2], pos[2]));
                old = pos;
            }
        }
        if (!air) root.positionKeyFrames = pivot;
        List<KeyFrame<IValue>> zero = java.util.Collections.singletonList(key(result.animationLength, 0, 0));
        root.rotationKeyFrames = new VectorKeyFrameList<>(zero, yaw, zero);
    }

    private static BoneAnimation bone(Animation clip, String name) {
        for (BoneAnimation b : clip.boneAnimations) if (b.boneName.equals(name)) return b;
        return null;
    }

    private static double[] endpoint(Animation clip) {
        VectorKeyFrameList<KeyFrame<IValue>> v = bone(clip, "root").positionKeyFrames;
        return new double[]{last(v.xKeyFrames).get(), last(v.yKeyFrames).get(), last(v.zKeyFrames).get()};
    }

    private static void blend(double[] v, double[] edge, double t) {
        t = t*t*(3 - 2*t);
        for (int i = 0; i < v.length; i++) v[i] = edge[i] + (v[i] - edge[i]) * t;
    }

    private static KeyFrame<IValue> key(double duration, double start, double end) {
        return new KeyFrame<>(duration, ConstantValue.fromDouble(start), ConstantValue.fromDouble(end));
    }

    private static VectorKeyFrameList<KeyFrame<IValue>> channels(Animation clip, String name, boolean root) {
        for (BoneAnimation bone : clip.boneAnimations) {
            if (name.equals(bone.boneName)) return root ? bone.positionKeyFrames : bone.rotationKeyFrames;
        }
        return null;
    }

    void joint(String name, double... poses) {
        boolean root = "root".equals(name);
        if (mirror && !root) {
            // Reverse only the authored interior. The neighbouring clips
            // already contain the fighter's true starting and ending poses.
            if (name.startsWith("left_")) name = "right_" + name.substring(5);
            else if (name.startsWith("right_")) name = "left_" + name.substring(6);
            for (int i = 0; i < poses.length; i++) if (i % 3 != 0) poses[i] = -poses[i];
        }
        VectorKeyFrameList<KeyFrame<IValue>> a = channels(previous, name, root), b = channels(guard, name, root);
        if (a == null || b == null) return;
        List<KeyFrame<IValue>> x = curve(a.xKeyFrames, b.xKeyFrames, poses, 0, root);
        List<KeyFrame<IValue>> y = curve(a.yKeyFrames, b.yKeyFrames, poses, 1, root);
        List<KeyFrame<IValue>> z = curve(a.zKeyFrames, b.zKeyFrames, poses, 2, root);
        if (x == null || y == null || z == null) return;
        BoneAnimation bone = new BoneAnimation();
        bone.boneName = name;
        VectorKeyFrameList<KeyFrame<IValue>> track = new VectorKeyFrameList<>(x, y, z);
        bone.positionKeyFrames = root ? track : new VectorKeyFrameList<>();
        bone.rotationKeyFrames = root ? new VectorKeyFrameList<>() : track;
        bone.scaleKeyFrames = new VectorKeyFrameList<>();
        result.boneAnimations.add(bone);
    }

    private static IValue last(List<KeyFrame<IValue>> keys) {
        return keys.isEmpty() ? null : keys.get(keys.size() - 1).getEndValue();
    }

    // Shape-preserving cubic segments. Flatten at reversals so an elbow or
    // knee never overshoots full extension. Retain each authored key exactly.
    private List<KeyFrame<IValue>> curve(List<KeyFrame<IValue>> entry, List<KeyFrame<IValue>> exit,
            double[] poses, int axis, boolean position) {
        IValue start = last(entry), end = last(exit);
        if (!(start instanceof ConstantValue) || !(end instanceof ConstantValue)) return null;
        int last = time.length - 1;
        double[] v = new double[time.length];
        v[0] = start.get();
        v[last] = end.get();
        for (int i = 1; i < last; i++) {
            double value = poses[(i - 1) * 3 + axis];
            v[i] = position ? value : Math.toRadians(axis == 2 ? value : -value);
        }
        return samples(time, v);
    }

    private static List<KeyFrame<IValue>> samples(double[] time, double[] v) {
        int last = time.length - 1;
        double[] slope = new double[time.length];
        IValue start = ConstantValue.fromDouble(v[0]);
        for (int i = 1; i < last; i++) {
            double a = (v[i] - v[i - 1]) / (time[i] - time[i - 1]);
            double b = (v[i + 1] - v[i]) / (time[i + 1] - time[i]);
            if (a * b > 0) slope[i] = 2 * a * b / (a + b);
        }
        List<KeyFrame<IValue>> list = new ArrayList<>(last * 3);
        for (int i = 0; i < last; i++) {
            double duration = time[i + 1] - time[i];
            int steps = v[i] == v[i + 1] ? 1 : time == TIME ? 3 : 4;
            for (int j = 1; j <= steps; j++) {
                double u = (double)j / steps, t = 1 - u;
                double sample = v[i] * t * t * (1 + 2 * u) + v[i + 1] * u * u * (1 + 2 * t)
                        + duration * t * u * (t * slope[i] - u * slope[i + 1]);
                IValue next = ConstantValue.fromDouble(sample);
                list.add(new KeyFrame<>(duration / steps, start, next));
                start = next;
            }
        }
        return list;
    }
}
