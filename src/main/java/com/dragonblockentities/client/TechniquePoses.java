package com.dragonblockentities.client;

import com.dragonblockentities.entity.KiBarrier;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.builder.ILoopType.EDefaultLoopTypes;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.molang.IValue;
import java.util.ArrayList;
import java.util.List;

/** Shared humanoid channels. The independent arm and forearm hinges keep the palms free. */
final class TechniquePoses {
    static final Animation BARRIER = brace();
    static final Animation RAIN = rain(false);
    static final Animation RAIN_AIR = rain(true);

    private final double[] ticks;
    private final Animation clip = new Animation();

    private TechniquePoses(String name, double... ticks) {
        this.ticks = ticks;
        clip.animationName = name;
        clip.animationLength = ticks[ticks.length - 1];
        clip.loop = EDefaultLoopTypes.PLAY_ONCE;
        clip.boneAnimations = new ArrayList<>(11);
    }

    // Tuck the elbows in, plant the legs, then spread the arms at the expansion.
    private static Animation brace() {
        TechniquePoses p = new TechniquePoses(KiBarrier.ACTION, 0, 2, 5, 9, 25, 40, 55, KiBarrier.DURATION);
        p.joint("root",   0,-.4,0, 0,-1.25,0, 0,-.42,0, 0,-.76,0, 0,-.60,0, 0,-.76,0, 0,-.6,0, 0,-.4,0);
        p.joint("waist",  7,7,0, 17,1,0, -9,0,0, -2,0,0, -5,1,0, -2,0,0, -5,1,0, 7,7,0);
        p.joint("head",  -4,-6,0, -6,0,0, -3,0,0, 2,0,0, 4,-1,0, 2,0,0, 4,-1,0, -4,-6,0);
        for (int side : new int[]{1,-1}) {
            String prefix = side == 1 ? "right_" : "left_";
            p.joint(prefix + "arm", -37,0,16*side, -61,-22*side,8*side, 12,0,69*side, -6,0,47*side,
                    -2,0,50*side, -6,0,47*side, -2,0,50*side, -37,0,16*side);
            p.hinge(prefix + "forearm", -74,-84,-18,-42,-37,-42,-37,-74);
            p.joint(prefix + "leg", -17,4*side,9*side, -33,6*side,11*side, -15,5*side,13*side,
                    -21,5*side,13*side, -19,5*side,13*side, -21,5*side,13*side, -19,5*side,13*side, -17,4*side,9*side);
            p.hinge(prefix + "knee", 30,56,27,37,33,37,33,30);
        }
        return p.clip;
    }

    // The hands swing out behind the hips, meet above the brow and press once.
    // The rear leg trails in the air. On the ground it braces against the throw.
    private static Animation rain(boolean air) {
        TechniquePoses p = new TechniquePoses("ki_rain", 0, 3, 6, 9, 11, 14, 18, 23, 25, 28, 30, 33, 38, 44, 50);
        p.joint("root", 0,-.4,0, .35,-1.1,-.45, .45,-1.6,-.9, .14,-.6,-.3, 0,-.15,.22,
                0,-.1,.45, 0,-.36,.36, -.12,-.64,.31, 0,-.92,.42, 0,-.25,-.57, 0,-.34,-.70,
                0,-.85,-.38, -.27,-1,.3, .17,-.64,.21, 0,-.4,0);
        p.joint("waist", 6,5,0, 19,10,-4, 32,12,-5, 12,6,-3, -3,1,0, -8,0,1, -5,1,0, -9,-1,-1,
                -12,0,0, 11,0,0, 15,0,0, 19,0,1, 13,-9,4, 2,4,-2, 6,5,0);
        p.joint("head", -4,-5,0, -18,-8,3, -26,-11,4, -14,-7,2, -4,-1,0, 0,0,-1, 4,-1,0, 3,1,1,
                9,0,0, -16,0,0, -17,0,0, -17,0,0, -10,8,-3, -2,-3,1, -4,-5,0);
        for (int d : new int[]{1,-1}) {
            String side = d == 1 ? "right_" : "left_";
            BoneAnimation arm = p.joint(side + "arm",
                    -36,0,16*d, -7+5*d,-10*d,23*d, 45+7*d,-12*d,42*d, -74+6*d,72*d,22*d,
                    -116+3*d,47*d,6*d, -143,14*d,-13*d, -150,13*d,-12*d, -145,12*d,-13*d,
                    -136,22*d,-8*d, -144,8*d,-6*d, -152,7*d,-5*d, -142,14*d,-10*d, -68-6*d,27*d,17*d,
                    -21+4*d,4*d,29*d, -36,0,16*d);
            p.shoulder(arm);
            p.joint(side + "forearm",
                    -68,0,0, -62,0,-6*d, -19,4*d,0, -9,0,0, -17,-17*d,-11*d,
                    -20,-24*d,-24*d, -15,-26*d,-23*d, -16,-22*d,-25*d, -24,-22*d,-32*d,
                    -9,-8*d,-23*d, -8,-7*d,-21*d, -11,-7*d,-16*d, -29,0,-9*d, -55,0,-6*d, -68,0,0);
        }
        if (air) {
            p.joint("right_leg", -12,1,10, -8,6,14, 15,8,17, 22,6,13, 16,6,13, 1,4,12, -1,4,12,
                    -4,4,11, -7,5,11, 12,6,12, 17,7,13, 20,9,14, 12,5,14, -6,3,12, -12,1,10);
            p.hinge("right_knee", 29,41,48,34,28,26,25,26,31,33,39,43,39,36,29);
            p.joint("left_leg", -22,0,-10, -43,2,-13, -55,1,-17, -51,0,-13, -59,5,-13,
                    -75,7,-14, -67,8,-14, -69,8,-14, -78,9,-15, -61,4,-12, -49,3,-12, -46,2,-13,
                    -36,4,-15, -26,2,-11, -22,0,-10);
            p.hinge("left_knee", 34,56,71,68,71,87,78,80,85,76,76,63,55,40,34);
        } else {
            p.joint("right_leg", -14,1,11, -16,4,15, -18,5,17, -10,5,17, -7,5,16, -5,4,15, -6,4,15,
                    -10,4,16, -12,4,17, 2,5,15, 3,6,15, 0,6,16, -9,5,16, -13,3,14, -14,1,11);
            p.hinge("right_knee", 29,44,53,35,25,20,23,30,37,19,23,30,39,34,29);
            p.joint("left_leg", -19,2,-10, -34,4,-12, -39,5,-13, -29,4,-13, -22,5,-13, -19,4,-12,
                    -23,4,-12, -29,5,-13, -33,6,-14, -24,5,-12, -25,5,-12, -33,4,-13, -32,4,-13,
                    -24,2,-11, -19,2,-10);
            p.hinge("left_knee", 31,42,49,37,25,23,27,34,39,27,31,42,44,37,31);
        }
        return p.clip;
    }

    // Translate the shoulder girdle as the upper arms rise. This lets the
    // elbows clear a square head without stretching either arm segment.
    private void shoulder(BoneAnimation arm) {
        double[] up = {0,0,-.3,.42,1.84,3,3,2.95,2.7,3.1,3,2.9,1,.2,0};
        double[] z = {0,.6,1.1,0,-1,-1.9,-1.8,-1.9,-2.05,-2.2,-2.15,-2.2,-1,.3,0};
        arm.positionKeyFrames = new VectorKeyFrameList<>(FinishingMotion.samples(ticks, new double[ticks.length]),
                FinishingMotion.samples(ticks, up), FinishingMotion.samples(ticks, z));
    }

    private void hinge(String name, double... pitch) {
        double[] angles = new double[pitch.length * 3];
        for (int i = 0; i < pitch.length; i++) angles[3*i] = pitch[i];
        joint(name, angles);
    }

    private BoneAnimation joint(String name, double... xyz) {
        if (xyz.length != 3*ticks.length) throw new IllegalArgumentException(name);
        boolean root = "root".equals(name);
        BoneAnimation b = new BoneAnimation();
        b.boneName = name;
        VectorKeyFrameList<KeyFrame<IValue>> track = new VectorKeyFrameList<>(
                axis(xyz, 0, root), axis(xyz, 1, root), axis(xyz, 2, root));
        b.rotationKeyFrames = root ? new VectorKeyFrameList<>() : track;
        b.positionKeyFrames = root ? track : new VectorKeyFrameList<>();
        b.scaleKeyFrames = new VectorKeyFrameList<>();
        clip.boneAnimations.add(b);
        return b;
    }

    private List<KeyFrame<IValue>> axis(double[] xyz, int axis, boolean root) {
        double[] values = new double[ticks.length];
        for (int i = 0; i < ticks.length; i++) {
            double v = xyz[3*i + axis];
            values[i] = root ? v : Math.toRadians(axis == 2 ? v : -v);
        }
        return FinishingMotion.samples(ticks, values);
    }
}
