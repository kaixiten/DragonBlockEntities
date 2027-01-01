/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */

package com.dragonblockentities.internal.gecko.core.keyframe;

import com.dragonblockentities.internal.gecko.core.processor.IBone;

public class BoneAnimationQueue {
	public final IBone bone;
	public AnimationPointQueue rotationXQueue = new AnimationPointQueue();
	public AnimationPointQueue rotationYQueue = new AnimationPointQueue();
	public AnimationPointQueue rotationZQueue = new AnimationPointQueue();
	public AnimationPointQueue positionXQueue = new AnimationPointQueue();
	public AnimationPointQueue positionYQueue = new AnimationPointQueue();
	public AnimationPointQueue positionZQueue = new AnimationPointQueue();
	public AnimationPointQueue scaleXQueue = new AnimationPointQueue();
	public AnimationPointQueue scaleYQueue = new AnimationPointQueue();
	public AnimationPointQueue scaleZQueue = new AnimationPointQueue();

	public BoneAnimationQueue(IBone bone) {
		this.bone = bone;
	}

	/**
	 * Cheap check whether any channel was given a point this frame, letting the
	 * animation processor skip inactive bones without any map lookups.
	 */
	public boolean hasAnyPoint() {
		return rotationXQueue.hasPoint() || rotationYQueue.hasPoint() || rotationZQueue.hasPoint()
				|| positionXQueue.hasPoint() || positionYQueue.hasPoint() || positionZQueue.hasPoint()
				|| scaleXQueue.hasPoint() || scaleYQueue.hasPoint() || scaleZQueue.hasPoint();
	}
}
