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
    private final boolean air;

    static Animation connect(Animation previous, Animation guard, String action, boolean air) {
        int kind = "pair_launch".equals(action) ? 0 : "pair_finish_drive".equals(action) ? 1
                : "pair_finish_kick".equals(action) ? 2 : -1;
        if (kind < 0 || previous == null || guard == null || !"pair_link_10".equals(guard.animationName)
                || !guard.soundKeyFrames.isEmpty() || !guard.particleKeyFrames.isEmpty()
                || !guard.customInstructionKeyframes.isEmpty()) return guard;

        int slot = kind + (air ? 3 : 0);
        Animation[] poses = CACHE.computeIfAbsent(previous, unused -> new Animation[6]);
        if (poses[slot] == null) {
            FinishingMotion motion = new FinishingMotion(previous, guard, air);
            if (kind == 0) motion.uppercut();
            else motion.kick(kind == 2);
            poses[slot] = motion.complete();
        }
        return poses[slot];
    }

    private FinishingMotion(Animation previous, Animation guard, boolean air) {
        this.previous = previous;
        this.guard = guard;
        this.air = air;
        this.result = Animation.copy(guard);
        result.animationLength = TIME[TIME.length - 1];
        result.boneAnimations = new ArrayList<>(11);
    }

    // Retain the live tail curves. Some rigs also have a small, separate
    // chest twist. Unknown bones or dynamic core channels keep the pack's clip.
    private Animation complete() {
        if (result.boneAnimations.size() != 11) return guard;
        for (BoneAnimation bone : guard.boneAnimations) {
            if ("body".equals(bone.boneName))
                joint("body", 2,-2,0, 1,0,0, 0,1,0, 0,1,0, 1,0,0);
            else if (bone.boneName.startsWith("tail")) result.boneAnimations.add(bone);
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
        flex("right_forearm", -85,-88,-88,-85,-82);
        flex("left_forearm",  -75,-82,-34,-32,-65);
        joint("right_leg",   -15,4,10,  1,2,10,   16,-10,12,   16,-12,13,   3,-6,10);
        joint("left_leg",    -48,10,-10,-31,5,-12, -14,0,-11,  -10,0,-11,  -18,2,-11);
        flex("right_knee",    63,41,19,16,24);
        flex("left_knee",     74,51,28,24,30);
    }

    // A drive extends the right knee into the body. The high kick uses the
    // opposite side, greater hip rotation and a bent-leg return before planting.
    private void kick(boolean high) {
        int side = high ? -1 : 1;
        String strike = high ? "left_" : "right_";
        String support = high ? "right_" : "left_";
        int extension = high ? -131 : -106;
        int turn = high ? 34 : 21;
        int tilt = high ? -30 : -21;
        int tuck = air ? 39 : 13;
        int pivot = air ? -20 : 6;

        if (air) {
            joint("root", .65*side,.35,-.6, .3*side,.7,-1.2, -.52*side,1.4,-3.2,
                    -.56*side,1.3,-3.35, .1*side,.6,-1.5);
        } else {
            // Counter the support leg's pivot so the ball of the foot stays planted.
            joint("root", .27*side,.01,-.55, -.32*side,.06,-1.07, .71*side,.4,-3.45,
                    .71*side,.4,-3.45, -.02*side,.17,-1.28);
        }
        joint("waist",  8,17*side,-3*side, -9,-4*side,4*side, tilt,-turn*side,11*side,
                tilt-1,-(turn+3)*side,12*side, -11,-12*side,6*side);
        joint("head",  -6,-14*side,3*side, 7,3*side,-3*side, -tilt*.8,turn*.86*side,-8*side,
                -tilt*.8,(turn+2)*.86*side,-9*side, 8,10*side,-4*side);
        joint(strike+"arm", -43,-9*side,22*side, -12,4*side,32*side, 36,15*side,42*side,
                41,17*side,45*side, 2,7*side,28*side);
        joint(support+"arm", -39,-5*side,-16*side, -51,4*side,-19*side, -43,20*side,-22*side,
                -40,21*side,-23*side, -41,11*side,-17*side);
        flex(strike+"forearm", -76,-61,-32,-29,-64);
        flex(support+"forearm", -81,-79,-85,-83,-81);
        joint(strike+"leg", -52,4*side,14*side, -103,9*side,12*side, extension,4*side,6*side,
                extension-1,2*side,5*side, -78,9*side,12*side);
        joint(support+"leg", -19,0,-9*side, air ? pivot : -8,-14*side,-9*side, pivot,-31*side,-7*side,
                pivot,-32*side,-7*side, -9,-13*side,-8*side);
        flex(strike+"knee", 68,82,5,6,61);
        flex(support+"knee", 35,tuck+5,tuck,tuck,tuck+9);
    }

    private void flex(String name, double load, double drive, double hit, double follow, double retract) {
        joint(name, load,0,0, drive,0,0, hit,0,0, follow,0,0, retract,0,0);
    }

    private static VectorKeyFrameList<KeyFrame<IValue>> channels(Animation clip, String name, boolean root) {
        for (BoneAnimation bone : clip.boneAnimations) {
            if (name.equals(bone.boneName)) return root ? bone.positionKeyFrames : bone.rotationKeyFrames;
        }
        return null;
    }

    private void joint(String name, double... poses) {
        boolean root = "root".equals(name);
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
    private static List<KeyFrame<IValue>> curve(List<KeyFrame<IValue>> entry, List<KeyFrame<IValue>> exit,
            double[] poses, int axis, boolean position) {
        IValue start = last(entry), end = last(exit);
        if (!(start instanceof ConstantValue) || !(end instanceof ConstantValue)) return null;
        int last = TIME.length - 1;
        double[] v = new double[TIME.length], slope = new double[TIME.length];
        v[0] = start.get();
        v[last] = end.get();
        for (int i = 1; i < last; i++) {
            double value = poses[(i - 1) * 3 + axis];
            v[i] = position ? value : Math.toRadians(axis == 2 ? value : -value);
        }
        for (int i = 1; i < last; i++) {
            double a = (v[i] - v[i - 1]) / (TIME[i] - TIME[i - 1]);
            double b = (v[i + 1] - v[i]) / (TIME[i + 1] - TIME[i]);
            if (a * b > 0) slope[i] = 2 * a * b / (a + b);
        }
        List<KeyFrame<IValue>> list = new ArrayList<>(last * 3);
        for (int i = 0; i < last; i++) {
            double duration = TIME[i + 1] - TIME[i];
            int steps = v[i] == v[i + 1] ? 1 : 3;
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
