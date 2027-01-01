package com.dragonblockentities.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.molang.IValue;

/**
 * Entity-local animation curves. The renderer reads the current sample through
 * the usual Gecko controller, including its transitions and interrupted actions.
 * Keep the source's tail, cape and other auxiliary tracks live.
 */
final class StrideClips {
    final BipedStride stride = new BipedStride();
    private final Animation[] sources = new Animation[3], bound = new Animation[3];

    static int slot(String name) {
        return "walk".equals(name) ? 0 : "run".equals(name) ? 1 : "jump".equals(name) ? 2 : -1;
    }

    Animation bind(String name, Animation source) {
        int slot = slot(name);
        if (slot < 0 || source == null || source.boneAnimations == null) return source;
        if (sources[slot] == source) return bound[slot];
        Animation clip = Animation.copy(source);
        clip.boneAnimations = new ArrayList<>(source.boneAnimations.size() + 5);
        for (BoneAnimation bone : source.boneAnimations) {
            if (!driven(bone.boneName)) clip.boneAnimations.add(bone);
        }
        for (int i = 0; i < BipedStride.JOINTS.length; i++) {
            BoneAnimation bone = new BoneAnimation();
            bone.boneName = BipedStride.JOINTS[i];
            double[] values = stride.pose[i];
            VectorKeyFrameList<KeyFrame<IValue>> track = new VectorKeyFrameList<>(
                    channel(() -> values[0]), channel(() -> values[1]), channel(() -> values[2]));
            if (i == 6 || i == 7) {
                double[] hip = stride.pose[i + 4];
                bone.positionKeyFrames = new VectorKeyFrameList<>(
                        channel(() -> 0), channel(() -> hip[1]), channel(() -> 0));
            } else bone.positionKeyFrames = i == 0 ? track : new VectorKeyFrameList<>();
            bone.rotationKeyFrames = i == 0 ? new VectorKeyFrameList<>() : track;
            bone.scaleKeyFrames = new VectorKeyFrameList<>();
            clip.boneAnimations.add(bone);
        }
        sources[slot] = source;
        bound[slot] = clip;
        return clip;
    }

    private static boolean driven(String name) {
        for (String joint : BipedStride.JOINTS) if (joint.equals(name)) return true;
        return false;
    }

    // Non-constant rotation channels use degrees, as in a Molang expression.
    private static List<KeyFrame<IValue>> channel(IValue value) {
        return Collections.singletonList(new KeyFrame<>(1, value, value));
    }
}
