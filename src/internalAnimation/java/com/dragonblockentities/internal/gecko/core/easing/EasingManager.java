package com.dragonblockentities.internal.gecko.core.easing;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;
import java.util.stream.DoubleStream;

public class EasingManager {
	private static final EasingType[] TYPES = EasingType.values();
	private static final DoubleUnaryOperator[] NO_ARG_FUNCTIONS = buildNoArgCache();
	private static final ConcurrentMap<Long, DoubleUnaryOperator> ARG_FUNCTIONS = new ConcurrentHashMap<>();

	public static double ease(double number, EasingType easingType, List<Double> easingArgs) {
		Double firstArg = easingArgs == null || easingArgs.size() < 1 ? null : easingArgs.get(0);
		return resolve(easingType, firstArg).applyAsDouble(number);
	}

	/**
	 * Returns the easing function for the given type and optional first easing
	 * arg. Functions without an arg are prebuilt once per EasingType and looked
	 * up by ordinal; functions with an arg are cached by (type, arg) so the hot
	 * path performs no closure allocation. Ported from the DragonMineZ internal
	 * animation engine.
	 */
	public static DoubleUnaryOperator resolve(EasingType easingType, Double arg0) {
		if (arg0 == null) {
			return NO_ARG_FUNCTIONS[easingType.ordinal()];
		}
		long key = Double.doubleToRawLongBits(arg0) * 31 + easingType.ordinal();
		return ARG_FUNCTIONS.computeIfAbsent(key, k -> buildFunction(easingType, arg0));
	}

	private static DoubleUnaryOperator[] buildNoArgCache() {
		DoubleUnaryOperator[] cache = new DoubleUnaryOperator[TYPES.length];
		for (EasingType type : TYPES) {
			cache[type.ordinal()] = buildFunction(type, null);
		}
		return cache;
	}

	private static DoubleUnaryOperator buildFunction(EasingType easingType, Double arg0) {
		switch (easingType) {
		default:
		case Linear:
			return in(EasingManager::linear);
		case Step:
			return in(step(arg0));
		case EaseInSine:
			return in(EasingManager::sin);
		case EaseOutSine:
			return out(EasingManager::sin);
		case EaseInOutSine:
			return inOut(EasingManager::sin);
		case EaseInQuad:
			return in(EasingManager::quad);
		case EaseOutQuad:
			return out(EasingManager::quad);
		case EaseInOutQuad:
			return inOut(EasingManager::quad);
		case EaseInCubic:
			return in(EasingManager::cubic);
		case EaseOutCubic:
			return out(EasingManager::cubic);
		case EaseInOutCubic:
			return inOut(EasingManager::cubic);
		case EaseInExpo:
			return in(EasingManager::exp);
		case EaseOutExpo:
			return out(EasingManager::exp);
		case EaseInOutExpo:
			return inOut(EasingManager::exp);
		case EaseInCirc:
			return in(EasingManager::circle);
		case EaseOutCirc:
			return out(EasingManager::circle);
		case EaseInOutCirc:
			return inOut(EasingManager::circle);
		case EaseInQuart:
			return in(poly(4));
		case EaseOutQuart:
			return out(poly(4));
		case EaseInOutQuart:
			return inOut(poly(4));
		case EaseInQuint:
			return in(poly(5));
		case EaseOutQuint:
			return out(poly(5));
		case EaseInOutQuint:
			return inOut(poly(5));
		case EaseInBack:
			return in(back(arg0));
		case EaseOutBack:
			return out(back(arg0));
		case EaseInOutBack:
			return inOut(back(arg0));
		case EaseInElastic:
			return in(elastic(arg0));
		case EaseOutElastic:
			return out(elastic(arg0));
		case EaseInOutElastic:
			return inOut(elastic(arg0));
		case EaseInBounce:
			return in(bounceFn(arg0));
		case EaseOutBounce:
			return out(bounceFn(arg0));
		case EaseInOutBounce:
			return inOut(bounceFn(arg0));
		case Catmullrom:
			return in(EasingManager::catmullRom);
		}
	}

	// The MIT license notice below applies to the easing functions below except for
	// bounce and step
	/**
	 * Copyright (c) Facebook, Inc. and its affiliates.
	 *
	 * This source code is licensed under the MIT license found in the LICENSE file
	 * in the root directory of this source tree.
	 */

	/**
	 * Runs an easing function forwards.
	 */
	static DoubleUnaryOperator in(DoubleUnaryOperator easing) {
		return easing;
	}

	/**
	 * Runs an easing function backwards.
	 */
	static DoubleUnaryOperator out(DoubleUnaryOperator easing) {
		return t -> 1 - easing.applyAsDouble(1 - t);
	}

	/**
	 * Makes any easing function symmetrical. The easing function will run forwards
	 * for half of the duration, then backwards for the rest of the duration.
	 */
	static DoubleUnaryOperator inOut(DoubleUnaryOperator easing) {
		return t -> {
			if (t < 0.5) {
				return easing.applyAsDouble(t * 2) / 2;
			}
			return 1 - easing.applyAsDouble((1 - t) * 2) / 2;
		};
	}

	/**
	 * A linear function, `f(t) = t`. Position correlates to elapsed time one to
	 * one.
	 * <p>
	 * http://cubic-bezier.com/#0,0,1,1
	 */
	static double linear(double t) {
		return t;
	}

	/**
	 * Performs a Catmull-Rom interpolation, used to get smooth interpolated motion
	 * between keyframes.<br>
	 * <a href="https://pub.dev/documentation/latlong2/latest/spline/CatmullRom-class.html">CatmullRom#position</a>
	 */
	static double catmullRom(double n) {
		return n;
	}

	public float q(float t) {
		return 0.5f * (4 + t - t * t);
	}

	/**
	 * A quadratic function, `f(t) = t * t`. Position equals the square of elapsed
	 * time.
	 * <p>
	 * http://easings.net/#easeInQuad
	 */
	static double quad(double t) {
		return t * t;
	}

	/**
	 * A cubic function, `f(t) = t * t * t`. Position equals the cube of elapsed
	 * time.
	 * <p>
	 * http://easings.net/#easeInCubic
	 */
	static double cubic(double t) {
		return t * t * t;
	}

	/**
	 * A power function. Position is equal to the Nth power of elapsed time.
	 * <p>
	 * n = 4: http://easings.net/#easeInQuart n = 5: http://easings.net/#easeInQuint
	 */
	static DoubleUnaryOperator poly(double n) {
		return (t) -> Math.pow(t, n);
	}

	/**
	 * A sinusoidal function.
	 * <p>
	 * http://easings.net/#easeInSine
	 */
	static double sin(double t) {
		return 1 - Math.cos((float) ((t * Math.PI) / 2));
	}

	/**
	 * A circular function.
	 * <p>
	 * http://easings.net/#easeInCirc
	 */
	static double circle(double t) {
		return 1 - Math.sqrt(1 - t * t);
	}

	/**
	 * An exponential function.
	 * <p>
	 * http://easings.net/#easeInExpo
	 */
	static double exp(double t) {
		return Math.pow(2, 10 * (t - 1));
	}

	/**
	 * A simple elastic interaction, similar to a spring oscillating back and forth.
	 * <p>
	 * Default bounciness is 1, which overshoots a little bit once. 0 bounciness
	 * doesn't overshoot at all, and bounciness of N > 1 will overshoot about N
	 * times.
	 * <p>
	 * http://easings.net/#easeInElastic
	 */
	static DoubleUnaryOperator elastic(Double bounciness) {
		double p = (bounciness == null ? 1 : bounciness) * Math.PI;
		return t -> 1 - Math.pow(Math.cos((float) ((t * Math.PI) / 2)), 3) * Math.cos((float) (t * p));
	}

	/**
	 * Use with `Animated.parallel()` to create a simple effect where the object
	 * animates back slightly as the animation starts.
	 * <p>
	 * Wolfram Plot:
	 * <p>
	 * - http://tiny.cc/back_default (s = 1.70158, default)
	 */
	static DoubleUnaryOperator back(Double s) {
		double p = s == null ? 1.70158 : s * 1.70158;
		return t -> t * t * ((p + 1) * t - p);
	}

	/**
	 * Provides a simple bouncing effect.
	 * <p>
	 * Props to Waterded#6455 for making the bounce adjustable and GiantLuigi4#6616
	 * for helping clean it up using min instead of ternaries
	 * http://easings.net/#easeInBounce
	 */
	public static Function<Double, Double> bounce(Double s) {
		DoubleUnaryOperator fn = bounceFn(s);
		return fn::applyAsDouble;
	}

	static DoubleUnaryOperator bounceFn(Double s) {
		double k = s == null ? 0.5 : s;
		DoubleUnaryOperator q = x -> (121.0 / 16.0) * x * x;
		DoubleUnaryOperator w = x -> ((121.0 / 4.0) * k) * Math.pow(x - (6.0 / 11.0), 2) + 1 - k;
		DoubleUnaryOperator r = x -> 121 * k * k * Math.pow(x - (9.0 / 11.0), 2) + 1 - k * k;
		DoubleUnaryOperator t = x -> 484 * k * k * k * Math.pow(x - (10.5 / 11.0), 2) + 1 - k * k * k;
		return x -> min(q.applyAsDouble(x), w.applyAsDouble(x), r.applyAsDouble(x), t.applyAsDouble(x));
	}

	static DoubleUnaryOperator step(Double stepArg) {
		int steps = stepArg != null ? stepArg.intValue() : 2;
		double[] intervals = stepRange(steps);
		return t -> intervals[findIntervalBorderIndex(t, intervals, false)];
	}

	static double min(double a, double b, double c, double d) {
		return Math.min(Math.min(a, b), Math.min(c, d));
	}

	// The MIT license notice below applies to the function findIntervalBorderIndex
	/*
	 * The MIT License (MIT)
	 *
	 * Copyright (c) 2015 Boris Chumichev
	 *
	 * Permission is hereby granted, free of charge, to any person obtaining a copy
	 * of this software and associated documentation files (the "Software"), to deal
	 * in the Software without restriction, including without limitation the rights
	 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
	 * copies of the Software, and to permit persons to whom the Software is
	 * furnished to do so, subject to the following conditions:
	 *
	 * The above copyright notice and this permission notice shall be included in
	 * all copies or substantial portions of the Software.
	 *
	 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
	 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
	 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
	 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
	 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
	 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
	 * SOFTWARE.
	 *
	 * /**
	 *
	 * Utilizes bisection method to search an interval to which point belongs to,
	 * then returns an index of left or right border of the interval
	 *
	 * @param {Number} point
	 *
	 * @param {Array} intervals
	 *
	 * @param {Boolean} useRightBorder
	 *
	 * @returns {Number}
	 */
	static int findIntervalBorderIndex(double point, double[] intervals, boolean useRightBorder) {
		// If point is beyond given intervals
		if (point < intervals[0])
			return 0;
		if (point > intervals[intervals.length - 1])
			return intervals.length - 1;
		// If point is inside interval
		// Start searching on a full range of intervals
		int indexOfNumberToCompare = 0;
		int leftBorderIndex = 0;
		int rightBorderIndex = intervals.length - 1;
		// Reduce searching range till it find an interval point belongs to using binary
		// search
		while (rightBorderIndex - leftBorderIndex != 1) {
			indexOfNumberToCompare = leftBorderIndex + (rightBorderIndex - leftBorderIndex) / 2;
			if (point >= intervals[indexOfNumberToCompare]) {
				leftBorderIndex = indexOfNumberToCompare;
			} else {
				rightBorderIndex = indexOfNumberToCompare;
			}
		}
		return useRightBorder ? rightBorderIndex : leftBorderIndex;
	}

	static double[] stepRange(int steps) {
		final double stop = 1;
		if (steps < 2)
			throw new IllegalArgumentException("steps must be > 2, got:" + steps);
		double stepLength = stop / (double) steps;
		// There must be an easier way of doing this but I just don't care
		AtomicInteger i = new AtomicInteger();
		return DoubleStream.generate(() -> i.getAndIncrement() * stepLength).limit(steps).toArray();
	};
}
