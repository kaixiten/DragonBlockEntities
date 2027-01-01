//
// Source code recreated from a .class file by IntelliJ IDEA
// (powered by FernFlower decompiler)
//

package com.dragonblockentities.internal.gecko.core.keyframe;

import java.io.Serializable;
import java.util.Collections;
import java.util.List;

public class VectorKeyFrameList<T extends KeyFrame> implements Serializable {
    private static final long serialVersionUID = 42L;
    public List<T> xKeyFrames;
    public List<T> yKeyFrames;
    public List<T> zKeyFrames;

    private transient KeyFrameTimeline<T> xTimeline;
    private transient KeyFrameTimeline<T> yTimeline;
    private transient KeyFrameTimeline<T> zTimeline;

    public VectorKeyFrameList(List<T> XKeyFrames, List<T> YKeyFrames, List<T> ZKeyFrames) {
        this.xKeyFrames = XKeyFrames;
        this.yKeyFrames = YKeyFrames;
        this.zKeyFrames = ZKeyFrames;
    }

    public VectorKeyFrameList() {
        this.xKeyFrames = Collections.emptyList();
        this.yKeyFrames = Collections.emptyList();
        this.zKeyFrames = Collections.emptyList();
    }

    /**
     * Lazily built cumulative-time index over the x keyframes. Only valid while
     * the frame list isn't mutated, which holds once an animation is loaded.
     */
    public KeyFrameTimeline<T> getXTimeline() {
        if (this.xTimeline == null) {
            this.xTimeline = new KeyFrameTimeline<>(this.xKeyFrames);
        }
        return this.xTimeline;
    }

    public KeyFrameTimeline<T> getYTimeline() {
        if (this.yTimeline == null) {
            this.yTimeline = new KeyFrameTimeline<>(this.yKeyFrames);
        }
        return this.yTimeline;
    }

    public KeyFrameTimeline<T> getZTimeline() {
        if (this.zTimeline == null) {
            this.zTimeline = new KeyFrameTimeline<>(this.zKeyFrames);
        }
        return this.zTimeline;
    }

    public double getLastKeyframeTime() {
        double xTime = 0.0;
        for (int i = 0; i < this.xKeyFrames.size(); i++) {
            xTime += this.xKeyFrames.get(i).getLength();
        }

        double yTime = 0.0;
        for (int i = 0; i < this.yKeyFrames.size(); i++) {
            yTime += this.yKeyFrames.get(i).getLength();
        }

        double zTime = 0.0;
        for (int i = 0; i < this.zKeyFrames.size(); i++) {
            zTime += this.zKeyFrames.get(i).getLength();
        }

        return Math.max(xTime, Math.max(yTime, zTime));
    }
}
