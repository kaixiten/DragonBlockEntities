/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */

package com.dragonblockentities.internal.gecko.core.keyframe;

import com.dragonblockentities.internal.gecko.molang.IValue;

import com.dragonblockentities.internal.gecko.core.processor.IBone;

/**
 * An animation point queue holds the animation point used to lerp between
 * values each frame. A queue never holds more than one point between a
 * controller writing it and the processor polling it, so this is a reusable
 * single-slot handoff instead of a linked list: no per-frame node or point
 * allocations. It also carries the per-queue playback cursor used by
 * {@link KeyFrameTimeline}. Ported from the DragonMineZ internal animation
 * engine.
 */
public class AnimationPointQueue {
	public IBone model;

	private final AnimationPoint point = new AnimationPoint(null, 0, 0, 0, 0);
	private boolean present;
	private KeyFrameTimeline<?> cachedTimeline;
	private int cachedFrameIndex;
	private double cachedTick = Double.NaN;

	public void set(KeyFrame<IValue> keyFrame, double currentTick, double animationEndTick, double animationStartValue,
			double animationEndValue) {
		this.point.set(keyFrame, currentTick, animationEndTick, animationStartValue, animationEndValue);
		this.present = true;
	}

	/**
	 * Copies the given point into the reusable slot. Kept for API compatibility
	 * with the old linked-list based queue.
	 */
	public boolean add(AnimationPoint point) {
		set(point.keyframe, point.currentTick, point.animationEndTick, point.animationStartValue,
				point.animationEndValue);
		return true;
	}

	public AnimationPoint peek() {
		return this.present ? this.point : null;
	}

	public AnimationPoint poll() {
		if (!this.present)
			return null;

		this.present = false;

		return this.point;
	}

	public void clear() {
		this.present = false;
	}

	public boolean isEmpty() {
		return !this.present;
	}

	public boolean hasPoint() {
		return this.present;
	}

	int cachedFrameIndex(KeyFrameTimeline<?> timeline, double tick) {
		return this.cachedTimeline == timeline && tick >= this.cachedTick ? this.cachedFrameIndex : -1;
	}

	void cacheFrameIndex(KeyFrameTimeline<?> timeline, int frameIndex, double tick) {
		this.cachedTimeline = timeline;
		this.cachedFrameIndex = frameIndex;
		this.cachedTick = tick;
	}
}
