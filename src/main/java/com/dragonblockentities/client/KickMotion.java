package com.dragonblockentities.client;

import java.util.List;

import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.molang.IValue;

/** An air chamber and a planted spinning heel kick. Pose time 7 is the single impact. */
final class KickMotion {
    static final double[] BEATS = {0, 1.45, 2.65, 3.8, 4.9, 5.7, 6.32, 7, 7.5, 8.26, 9.65, 10.8, 12};

    // Carry a folded knee for more of the turn, then whip through the final
    // arc. Keep the plant, contact, and release keys common to both spins.
    static final double[] SPIN = {0, 1.55, 2.65, 3.96, 5.13, 5.93, 6.49, 7, 7.5, 8.26, 9.65, 10.8, 12};

    // An in-string roundhouse returns to the next attack in ten authored
    // ticks. Only the follow-through is shorter than the finishing kick.
    static final double[] LINK = {0, 1.55, 2.65, 3.96, 5.13, 5.93, 6.49, 7, 7.37, 7.8, 8.54, 9.25, 10};

    private KickMotion() {}

    // The right knee folds under the body. Drive the left knee first, whip
    // the shin through the last arc, then fold it before lowering the thigh.
    static void high(FinishingMotion m) {
        m.joint("root", -.4,.28,-.87, .36,-.48,-.16, .82,-.29,-.44, 1.01,.48,-1.1, .85,1.42,-2.28,
                .35,2.53,-3.85, -.43,3.65,-5.25, -.74,3.8,-5.56, -.68,3.66,-5.31, -.15,2.6,-3.5, .15,1,-1.58);
        m.joint("waist", 3,-19,-7, 18,11,6, 23,18,9, 8,6,4, -7,-9,-6,
                -23,0,-13, -38,13,-16, -39,15,-17, -37,17,-21, -17,0,-12, 3,-7,-5);
        m.joint("head", 1,14,5, -12,-15,-4, -16,-24,-6, -5,-20,-2, 9,-12,6,
                19,-16,9, 27,-4,8, 28,-3,10, 25,-6,10, 9,0,8, -2,7,4);
        m.joint("right_arm", -20,9,35, -56,-8,26, -48,-12,24, -33,-16,23, -37,-21,19,
                -45,-10,21, -51,2,23, -53,3,24, -52,1,23, -42,-8,22, -41,-7,22);
        m.hinge("right_forearm", -66,-82,-81,-88,-93,-88,-71,-72,-75,-83,-78);
        m.joint("left_arm", -44,-8,-28, -22,0,-37, -12,8,-44, -24,18,-53, 9,5,-57,
                38,-3,-64, 63,-17,-53, 67,-19,-51, 55,-15,-45, 11,-5,-37, -28,-4,-24);
        m.hinge("left_forearm", -73,-71,-82,-92,-78,-48,-22,-20,-30,-57,-76);
        m.joint("right_leg", -44,16,15, -15,5,9, -12,-8,9, -29,-8,12, -11,8,11,
                -7,15,15, 4,21,18, 6,23,20, 2,19,20, -17,9,16, -20,7,13);
        m.hinge("right_knee", 75,52,36,61,68,63,62,64,70,63,36);
        m.joint("left_leg", -21,6,-8, -37,-8,-10, -67,-12,-19, -96,1,-25, -116,18,-27,
                -126,1,-22, -136,-16,-8, -138,-14,-7, -128,-9,-12, -95,-7,-24, -51,-12,-15);
        m.hinge("left_knee", 44,62,94,116,102,68,5,6,26,88,63);
        m.turn(0, 7,15,19,8,-10,-23,-25,-25,-23,-11,-3,0);
    }

    // Load against the turn, spot with the head, gather both arms and the
    // right knee to turn, then open the limbs across the contact plane.
    static void spin(FinishingMotion m) {
        m.joint("waist", 19,33,13, 10,1,7, 3,-28,-1, 0,-26,-6, -9,-32,2,
                -18,-34,15, -26,-28,24, -29,-28,25, -25,-21,21, -9,1,12, 5,2,3);
        m.joint("head", -14,-22,-8, -6,-27,-3, -3,-51,3, -6,-53,7, 2,-42,2,
                12,-32,-10, 17,-12,-15, 20,3,-15, 18,20,-13, 6,11,-9, -3,2,-3);
        m.joint("right_arm", 1,14,45, -42,14,38, -57,-12,24, -64,-18,17, -43,-5,27,
                -6,9,48, 46,23,64, 51,25,65, 42,27,56, -6,21,35, -35,0,27);
        m.hinge("right_forearm", -59,-69,-83,-72,-77,-50,-22,-19,-24,-52,-81);
        m.joint("left_arm", -61,-13,-28, -39,-15,-56, -38,-4,-36, -46,14,-18, -61,20,-16,
                -65,11,-16, -54,3,-20, -50,5,-21, -44,8,-23, -35,6,-28, -40,-6,-25);
        m.hinge("left_forearm", -59,-39,-70,-84,-74,-66,-77,-78,-83,-83,-76);
        m.joint("right_leg", -17,-9,17, 8,20,27, -7,32,33, -38,22,31, -73,-3,29,
                -99,-21,19, -121,-48,6, -122,-47,4, -111,-37,9, -64,-12,16, -32,9,15);
        m.hinge("right_knee", 41,39,82,103,80,54,5,6,23,71,50);
        m.joint("left_leg", -30,0,-6, -25,6,-1, -15,8,6, -11,0,8, -7,-8,4,
                -1,-10,1, 7,-17,-2, 7,-16,-3, 3,-12,-4, -22,4,-6, -20,5,-9);
        m.hinge("left_knee", 56,48,30,24,19,18,12,13,17,47,40);
        m.turn(0, -14,14,79,171,237,284,320,341,360,370,365,360);
    }

    // Use the actual leg tracks at bake time. Turning around a root at the
    // middle of the hips lets the support foot draw a circle on the ground.
    static double[] pivot(double spin, BoneAnimation leg, BoneAnimation knee, double time, int side) {
        double pitch = at(leg.rotationKeyFrames.xKeyFrames, time);
        double yaw = at(leg.rotationKeyFrames.yKeyFrames, time);
        double roll = at(leg.rotationKeyFrames.zKeyFrames, time);
        double shin = pitch + at(knee.rotationKeyFrames.xKeyFrames, time);
        double y = -6*(Math.cos(pitch) + Math.cos(shin)) + 1.5*Math.sin(shin);
        double z = -6*(Math.sin(pitch) + Math.sin(shin)) - 1.5*Math.cos(shin);
        double x = side * 2 + Math.cos(roll)*Math.sin(yaw)*z - Math.sin(roll)*y;
        double height = 12 + Math.sin(roll)*Math.sin(yaw)*z + Math.cos(roll)*y;
        double travel = Math.cos(yaw)*z;
        // Standard DBE biped, model pixels. Root translation flips X in Gecko.
        return new double[]{x*Math.cos(spin) + travel*Math.sin(spin) - side * 2.95,
                -height + .14, -2.75 + x*Math.sin(spin) - travel*Math.cos(spin)};
    }

    private static double at(List<KeyFrame<IValue>> keys, double t) {
        for (KeyFrame<IValue> key : keys) {
            if (t <= key.getLength()) {
                double a = key.getStartValue().get();
                return a + (key.getEndValue().get() - a) * (t / key.getLength());
            }
            t -= key.getLength();
        }
        return keys.get(keys.size()-1).getEndValue().get();
    }
}
