package com.dragonblockentities.internal.gecko.core;

import com.dragonblockentities.internal.gecko.molang.IValue;

public class ConstantValue implements IValue {
	// Signed zero matters for mirrored rotation channels.
	private static final ConstantValue ZERO = new ConstantValue(0);
	private static final ConstantValue NEGATIVE_ZERO = new ConstantValue(-0.0);
	private static final ConstantValue UNIT = new ConstantValue(1);
	private final double value;

	public ConstantValue(double value) {
		this.value = value;
	}

	@Override
	public double get() {
		return value;
	}

	public static ConstantValue fromDouble(double d) {
		if (d == 0) return Double.doubleToRawLongBits(d) == 0 ? ZERO : NEGATIVE_ZERO;
		if (d == 1) return UNIT;
		return new ConstantValue(d);
	}

	public static ConstantValue fromFloat(float d) {
		if (d == 0) return Double.doubleToRawLongBits(d) == 0 ? ZERO : NEGATIVE_ZERO;
		if (d == 1) return UNIT;
		return new ConstantValue(d);
	}

	public static ConstantValue parseDouble(String s) {
		return new ConstantValue(Double.parseDouble(s));
	}

	public static ConstantValue parseFloat(String s) {
		return new ConstantValue(Float.parseFloat(s));
	}

	public static ConstantValue subtract(IValue first, IValue second) {
		return ConstantValue.fromDouble(first.get() - second.get());
	}

}
