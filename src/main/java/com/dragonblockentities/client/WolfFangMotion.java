package com.dragonblockentities.client;

import java.util.ArrayList;
import java.util.List;

import com.dragonblockentities.internal.gecko.core.ConstantValue;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.builder.ILoopType.EDefaultLoopTypes;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.molang.IValue;

/** A split-rig flurry for the three Yamcha looks. Baked once, never in the render loop. */
final class WolfFangMotion {
    // Time in ticks, right and left extension, shoulder lead, torso pitch, bank.
    // A negative extension chambers the palm. Both arms fire on the last beat.
    private static final double[][] BEATS = {
        {0,    0,    0,     8,   6,   0},
        {2.5, -.42, .05,   24,  14,   7},
        {4,    1,  -.12,  -26,   5,  -6},
        {4.5, .98, -.14,  -28,   6,  -6},
        {6.6, .09, -.38,  -16,  15,  -4},
        {8,   -.1,  1,     26,  21,   9},
        {8.5, -.2, .98,    28,  21,   9},
        {11,  -.4, .12,    22,  17,   8},
        {13,   1,  -.12,  -27,  13,  -9},
        {13.5,.97, -.16,  -29,  13,  -8},
        {16,  .13, -.4,   -22,  12,  -9},
        {18,  -.1,  1,     28,   2,   6},
        {18.5,-.1, .98,    29,   1,   7},
        {21,  -.3, -.25,   10,  11,   3},
        {24,  -.6, -.6,     0,  -6,   0},
        {26,   1,   1,      0,  15,   0},
        {27,  .99, .99,     0,  16,   0},
        {30,  .25, .25,     4,  10,   0},
        {33,   0,   0,      8,   6,   0}
    };
    private static final Animation STANDING = build(false);
    private static final Animation FLYING = build(true);

    static Animation get(boolean flying) {
        return flying ? FLYING : STANDING;
    }

    private static Animation build(boolean air) {
        Animation clip = new Animation();
        clip.animationName = air ? "wolf_fang_air" : "wolf_fang";
        clip.animationLength = BEATS[BEATS.length - 1][0];
        clip.loop = EDefaultLoopTypes.PLAY_ONCE;
        clip.boneAnimations = new ArrayList<>(10);
        track(clip, "waist", p -> new double[]{p[4], p[3], p[5]});
        track(clip, "head", p -> new double[]{-p[4] * .78, -p[3] * .92, -p[5] * .8});
        arm(clip, "right_", 1, 1);
        arm(clip, "left_", 2, -1);
        // Keep the feet fixed while the shoulders turn. Only the airborne
        // version tucks in and opens out with the two-handed thrust.
        track(clip, "right_leg", p -> new double[]{air ? -53 + p[4] : -33, 5, 10});
        track(clip, "right_knee", p -> new double[]{air ? 68 - p[4] : 31, 0, 0});
        track(clip, "left_leg", p -> new double[]{air ? 9 + p[4] : 2, -8, -10});
        track(clip, "left_knee", p -> new double[]{air ? 39 : 31, 0, 0});
        return clip;
    }

    private static void arm(Animation clip, String side, int index, int outward) {
        track(clip, side + "arm", p -> {
            double reach = p[index];
            // Counter-rotate part of the waist yaw so the hands converge
            // instead of swinging through the target's far shoulder.
            return new double[]{-36 - 48 * reach, -p[3] * reach * .66 - outward * 12 * reach,
                outward * (18 - 13 * reach)};
        });
        track(clip, side + "forearm", p -> new double[]{-85 + 78 * Math.max(0, p[index]), 0, 0});
    }

    private interface Angles {
        double[] degrees(double[] beat);
    }

    private static void track(Animation clip, String name, Angles pose) {
        BoneAnimation bone = new BoneAnimation();
        bone.boneName = name;
        List<KeyFrame<IValue>> x = new ArrayList<>(), y = new ArrayList<>(), z = new ArrayList<>();
        double[] from = pose.degrees(BEATS[0]);
        for (int i = 1; i < BEATS.length; i++) {
            double dt = BEATS[i][0] - BEATS[i - 1][0];
            double[] to = pose.degrees(BEATS[i]);
            x.add(segment(dt, -from[0], -to[0]));
            y.add(segment(dt, -from[1], -to[1]));
            z.add(segment(dt, from[2], to[2]));
            from = to;
        }
        bone.rotationKeyFrames = new VectorKeyFrameList<>(x, y, z);
        bone.positionKeyFrames = new VectorKeyFrameList<>();
        bone.scaleKeyFrames = new VectorKeyFrameList<>();
        clip.boneAnimations.add(bone);
    }

    private static KeyFrame<IValue> segment(double ticks, double from, double to) {
        return new KeyFrame<>(ticks, ConstantValue.fromDouble(Math.toRadians(from)),
                ConstantValue.fromDouble(Math.toRadians(to)));
    }

    private WolfFangMotion() {}
}
