package com.dragonblockentities.internal.gecko.core.util;

import java.util.function.Function;

import com.dragonblockentities.internal.gecko.core.easing.EasingType;
import com.dragonblockentities.internal.gecko.core.keyframe.AnimationPoint;

public class MathUtil {
	/**
	 * Lerps an AnimationPoint
	 *
	 * @param animationPoint The animation point
	 * @return the resulting lerped value
	 */
	public static float lerpValues(AnimationPoint animationPoint, EasingType easingType,
			Function<Double, Double> customEasingMethod) {
		if (animationPoint.currentTick >= animationPoint.animationEndTick) {
			return (float) animationPoint.animationEndValue;
		}
		if (animationPoint.currentTick == 0 && animationPoint.animationEndTick == 0) {
			return (float) animationPoint.animationEndValue;
		}

		if (easingType == EasingType.CUSTOM && customEasingMethod != null) {
			return lerpValues(customEasingMethod.apply(animationPoint.currentTick / animationPoint.animationEndTick),
					animationPoint.animationStartValue, animationPoint.animationEndValue);
		}
		Double easingArg = null;
		if (easingType == EasingType.NONE && animationPoint.keyframe != null) {
			easingType = animationPoint.keyframe.easingType;
		}
		if (animationPoint.keyframe != null && animationPoint.keyframe.easingArgs != null
				&& !animationPoint.keyframe.easingArgs.isEmpty()) {
			easingArg = animationPoint.keyframe.easingArgs.get(0);
		}
		double ease = animationPoint.applyEasing(easingType, easingArg,
				animationPoint.currentTick / animationPoint.animationEndTick);
		return lerpValues(ease, animationPoint.animationStartValue, animationPoint.animationEndValue);
	}

	/**
	 * This is the actual function that smoothly interpolates (lerp) between
	 * keyframes
	 *
	 * @param startValue The animation's start value
	 * @param endValue   The animation's end value
	 * @return The interpolated value
	 */
	public static float lerpValues(double percentCompleted, double startValue, double endValue) {
		// current tick / position should be between 0 and 1 and represent the
		// percentage of the lerping that has completed
		return (float) lerp(percentCompleted, startValue, endValue);
	}

	public static double lerp(double pct, double start, double end) {
		return start + pct * (end - start);
	}
}
