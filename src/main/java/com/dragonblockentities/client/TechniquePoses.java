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
    static final Animation RAIN = rain();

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

    // Coil into the right side, lift the palm, then let each pulse recoil
    // through the elbow and the shoulder before recovering to guard.
    private static Animation rain() {
        TechniquePoses p = new TechniquePoses("ki_rain", 0, 6, 15, 24, 28, 31, 34, 37, 40, 44, 50);
        p.joint("root", 0,-.4,0, .6,-1.2,.4, .3,-.8,.1, .3,-.9,0, -.4,-.38,-.8, 0,-.63,-.4,
                -.32,-.43,-.7, 0,-.68,-.38, -.5,-.4,-.9, 0,-.7,-.4, 0,-.4,0);
        p.joint("waist", 6,4,0, 13,-27,7, -4,-9,5, -7,-11,4, 5,8,-3, 1,2,-1, 5,8,-3,
                0,1,-1, 7,9,-4, 2,5,-1, 6,4,0);
        p.joint("head", -3,-4,0, -8,24,-4, 4,9,-4, 6,11,-4, -4,-8,3, 0,-2,1, -4,-8,3,
                0,-1,1, -6,-9,4, -3,-5,1, -3,-4,0);
        p.joint("right_arm", -36,0,16, -10,-12,32, -94,7,26, -84,9,22, -96,-7,4, -87,-4,11,
                -96,-7,4, -86,-4,11, -97,-8,4, -88,-2,12, -36,0,16);
        p.hinge("right_forearm", -68,-96,-49,-57,-6,-25,-7,-25,-6,-22,-68);
        p.joint("left_arm", -31,0,-16, -63,4,-22, -12,8,-26, -14,9,-28, 25,-2,-35, 17,-1,-31,
                24,-2,-35, 16,-1,-31, 27,-4,-36, 14,-2,-31, -31,0,-16);
        p.hinge("left_forearm", -70,-62,-48,-50,-36,-44,-36,-44,-35,-48,-70);
        p.joint("right_leg", -14,1,11, -31,3,14, -21,2,13, -23,2,13, -9,1,12, -15,2,13,
                -10,1,12, -16,2,13, -8,1,12, -16,2,13, -14,1,11);
        p.hinge("right_knee", 29,54,39,41,22,30,23,31,22,32,29);
        p.joint("left_leg", -19,2,-10, -28,3,-13, -24,4,-13, -24,4,-13, -26,4,-12, -25,4,-13,
                -26,4,-12, -26,4,-13, -28,4,-12, -23,4,-13, -19,2,-10);
        p.hinge("left_knee", 31,49,40,41,30,36,31,37,31,36,31);
        return p.clip;
    }

    private void hinge(String name, double... pitch) {
        double[] angles = new double[pitch.length * 3];
        for (int i = 0; i < pitch.length; i++) angles[3*i] = pitch[i];
        joint(name, angles);
    }

    private void joint(String name, double... xyz) {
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
