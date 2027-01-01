/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */

package com.dragonblockentities.internal.gecko.core.keyframe;

import java.util.function.DoubleUnaryOperator;

import com.dragonblockentities.internal.gecko.molang.IValue;

import com.dragonblockentities.internal.gecko.core.easing.EasingManager;
import com.dragonblockentities.internal.gecko.core.easing.EasingType;

public class AnimationPoint {
	/**
	 * The current tick in the animation to lerp from
	 */
	public double currentTick;
	/**
	 * The tick that the current animation should end at
	 */
	public double animationEndTick;
	/**
	 * The Animation start value.
	 */
	public double animationStartValue;
	/**
	 * The Animation end value.
	 */
	public double animationEndValue;

	/**
	 * The current keyframe.
	 */
	public KeyFrame<IValue> keyframe;

	private EasingType cachedEasingType;
	private DoubleUnaryOperator cachedEasingTransformer;
	private long cachedEasingValueBits;
	private boolean cachedEasingValuePresent;

	public AnimationPoint(KeyFrame<IValue> keyframe, Double currentTick, Double animationEndTick,
			Double animationStartValue, Double animationEndValue) {
		set(keyframe, currentTick, animationEndTick, animationStartValue, animationEndValue);
	}

	public AnimationPoint(KeyFrame<IValue> keyframe, double tick, double animationEndTick, float animationStartValue,
			double animationEndValue) {
		set(keyframe, tick, animationEndTick, animationStartValue, animationEndValue);
	}

	public void set(KeyFrame<IValue> keyframe, double currentTick, double animationEndTick, double animationStartValue,
			double animationEndValue) {
		this.keyframe = keyframe;
		this.currentTick = currentTick;
		this.animationEndTick = animationEndTick;
		this.animationStartValue = animationStartValue;
		this.animationEndValue = animationEndValue;
	}

	/**
	 * Applies the easing function for the given type/argument, caching the built
	 * transformer so repeated evaluations on the same keyframe don't re-create
	 * closures or hit a map. Ported from the DragonMineZ internal animation
	 * engine.
	 */
	public double applyEasing(EasingType easingType, Double easingValue, double time) {
		boolean valuePresent = easingValue != null;
		long valueBits = valuePresent ? Double.doubleToLongBits(easingValue) : 0;

		if (this.cachedEasingTransformer == null || this.cachedEasingType != easingType
				|| this.cachedEasingValuePresent != valuePresent
				|| (valuePresent && this.cachedEasingValueBits != valueBits)) {
			this.cachedEasingType = easingType;
			this.cachedEasingValuePresent = valuePresent;
			this.cachedEasingValueBits = valueBits;
			this.cachedEasingTransformer = EasingManager.resolve(easingType, easingValue);
		}

		return this.cachedEasingTransformer.applyAsDouble(time);
	}

	@Override
	public String toString() {
		return "Tick: " + currentTick + " | End Tick: " + animationEndTick + " | Start Value: " + animationStartValue
				+ " | End Value: " + animationEndValue;
	}
}
