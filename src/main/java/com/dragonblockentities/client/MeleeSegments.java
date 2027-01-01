package com.dragonblockentities.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.file.AnimationFile;
import com.dragonblockentities.internal.gecko.molang.IValue;

/**
 * Each original public pair contains two contacts, at ticks 2 and 7. The server
 * now sends one action per hit. Split at the intervening recoil pose and put
 * each contact at authored tick 7, before the controller applies MeleeTiming.
 */
final class MeleeSegments {
    private static final String[] PAIRS = {
        "pair_straights", "pair_hook_cross", "pair_roundhouse", "pair_power", "pair_launch"
    };
    private static final Map<AnimationFile, Map<String, Animation>> CACHE = new WeakHashMap<>();

    private MeleeSegments() {}

    /** Render thread only. The cache follows the lifetime of the loaded animation file. */
    static Animation get(AnimationFile file, String move, String link) {
        if (link == null && !move.startsWith("pair_")) return null;
        String key = link == null ? move : link;
        Map<String, Animation> parts = CACHE.computeIfAbsent(file, unused -> new HashMap<>());
        if (parts.containsKey(key)) return parts.get(key);
        Animation result = resolve(file, move, link);
        parts.put(key, result);
        return result;
    }

    private static Animation resolve(AnimationFile file, String move, String link) {
        if (link == null) {
            for (String pair : PAIRS) {
                if (pair.equals(move)) return slice(file.getAnimation(move), move,
                        pair.equals(PAIRS[0]) ? Part.OPENER : Part.SINGLE);
            }
            return null;
        }
        Animation authored = file.getAnimation(link);
        if (authored != null) return authored;
        if ("pair_reply_2".equals(link)) return slice(file.getAnimation(PAIRS[0]), link, Part.RESET);
        if ("pair_reply_7".equals(link)) return slice(file.getAnimation(PAIRS[3]), link, Part.PAUSE);
        for (int i = 0; i < PAIRS.length; i++) {
            if (("pair_link_" + (i * 2 + 1)).equals(link)) return slice(file.getAnimation(PAIRS[i]), link, Part.FIRST);
            if (("pair_link_" + (i * 2 + 2)).equals(link)) return slice(file.getAnimation(PAIRS[i]), link, Part.SECOND);
        }
        return null;
    }

    // Each pair is a source key index and its destination tick. -1 selects the
    // last key, including the extra follow-through on the launcher. A reply gap
    // holds the connection pose without replaying a strike or its sound.
    private enum Part {
        OPENER(0,0, 5,3, 6,7, 7,8, 0,10),
        FIRST(0,0, 1,3, 2,7, 3,8, 4,10),
        SECOND(4,0, 5,3, 6,7, 7,8, -1,10),
        SINGLE(0,0, 5,3, 6,7, 7,8, -1,10),
        RESET(-1,0, -1,5),
        PAUSE(4,0, 4,5);

        final int[] keys;
        Part(int... keys) { this.keys = keys; }
    }

    private static Animation slice(Animation source, String name, Part part) {
        if (source == null || source.boneAnimations == null || !source.soundKeyFrames.isEmpty()
                || !source.particleKeyFrames.isEmpty() || !source.customInstructionKeyframes.isEmpty()) return null;
        Animation out = Animation.copy(source);
        out.animationName = name;
        out.animationLength = (double)part.keys[part.keys.length - 1];
        out.boneAnimations = new ArrayList<>(source.boneAnimations.size());
        for (BoneAnimation bone : source.boneAnimations) {
            BoneAnimation result = new BoneAnimation();
            result.boneName = bone.boneName;
            result.rotationKeyFrames = split(bone.rotationKeyFrames, part);
            result.positionKeyFrames = split(bone.positionKeyFrames, part);
            result.scaleKeyFrames = split(bone.scaleKeyFrames, part);
            if (result.rotationKeyFrames == null || result.positionKeyFrames == null || result.scaleKeyFrames == null)
                return null;
            out.boneAnimations.add(result);
        }
        return out;
    }

    private static VectorKeyFrameList<KeyFrame<IValue>> split(VectorKeyFrameList<KeyFrame<IValue>> v, Part part) {
        if (v.xKeyFrames.isEmpty() && v.yKeyFrames.isEmpty() && v.zKeyFrames.isEmpty()) return v;
        // Resource packs can replace the motion. Only adapt the original two-hit layout.
        if (!matches(v.xKeyFrames) || !matches(v.yKeyFrames) || !matches(v.zKeyFrames)) return null;
        return new VectorKeyFrameList<>(axis(v.xKeyFrames, part), axis(v.yKeyFrames, part), axis(v.zKeyFrames, part));
    }

    private static boolean matches(List<KeyFrame<IValue>> frames) {
        if (frames.size() != 9 && frames.size() != 10) return false;
        double t = 0;
        for (int i = 0; i < frames.size(); i++) {
            t += frames.get(i).getLength();
            if (i == 2 && Math.abs(t - 2) > .001 || i == 6 && Math.abs(t - 7) > .001) return false;
        }
        return Math.abs(t - (frames.size() == 9 ? 10 : 12)) < .001;
    }

    private static List<KeyFrame<IValue>> axis(List<KeyFrame<IValue>> frames, Part part) {
        List<KeyFrame<IValue>> out = new ArrayList<>(part.keys.length / 2);
        IValue last = null;
        int time = 0;
        for (int i = 0; i < part.keys.length; i += 2) {
            int index = part.keys[i], end = part.keys[i + 1];
            KeyFrame<IValue> key = frames.get(index < 0 ? frames.size() - 1 : index);
            IValue pose = key.getEndValue();
            out.add(new KeyFrame<>(end - time, last == null ? pose : last, pose, key.easingType, key.easingArgs));
            last = pose;
            time = end;
        }
        return out;
    }
}
