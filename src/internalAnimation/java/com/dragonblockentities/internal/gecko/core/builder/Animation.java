//
// Source code recreated from a .class file by IntelliJ IDEA
// (powered by FernFlower decompiler)
//

package com.dragonblockentities.internal.gecko.core.builder;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import com.dragonblockentities.internal.gecko.core.builder.ILoopType.EDefaultLoopTypes;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.EventKeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.ParticleEventKeyFrame;

public class Animation implements Serializable {
    private static final long serialVersionUID = 42L;
    public String animationName;
    public Double animationLength;
    public ILoopType loop;
    public List<BoneAnimation> boneAnimations;
    public List<EventKeyFrame<String>> soundKeyFrames;
    public List<ParticleEventKeyFrame> particleKeyFrames;
    public List<EventKeyFrame<String>> customInstructionKeyframes;

    public Animation() {
        this.loop = EDefaultLoopTypes.LOOP;
        this.soundKeyFrames = new ArrayList();
        this.particleKeyFrames = new ArrayList();
        this.customInstructionKeyframes = new ArrayList();
    }

    private Animation(Animation source) {
        animationName = source.animationName;
        animationLength = source.animationLength;
        loop = source.loop;
        boneAnimations = source.boneAnimations;
        soundKeyFrames = source.soundKeyFrames;
        particleKeyFrames = source.particleKeyFrames;
        customInstructionKeyframes = source.customInstructionKeyframes;
    }

    /** Only playback policy is mutable. Each entity owns its own controller and queues. */
    public static Animation copy(Animation animation) {
        return animation == null ? null : new Animation(animation);
    }
}
