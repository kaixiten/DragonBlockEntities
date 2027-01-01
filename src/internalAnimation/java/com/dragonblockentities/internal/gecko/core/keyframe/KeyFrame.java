//
// Source code recreated from a .class file by IntelliJ IDEA
// (powered by FernFlower decompiler)
//

package com.dragonblockentities.internal.gecko.core.keyframe;

import java.io.Serializable;
import java.util.Collections;
import java.util.List;

import com.dragonblockentities.internal.gecko.core.easing.EasingType;

public class KeyFrame<T> implements Serializable {
    private static final long serialVersionUID = 42L;
    private double length;
    private T startValue;
    private T endValue;
    public EasingType easingType;
    public List<Double> easingArgs;

    public KeyFrame(double length, T startValue, T endValue) {
        this(length, startValue, endValue, EasingType.Linear);
    }

    public KeyFrame(double length, T startValue, T endValue, EasingType easingType) {
        this(length, startValue, endValue, easingType, Collections.emptyList());
    }

    public KeyFrame(double length, T startValue, T endValue, EasingType easingType, List<Double> easingArgs) {
        this.length = length;
        this.startValue = startValue;
        this.endValue = endValue;
        this.easingType = easingType;
        this.easingArgs = easingArgs;
    }

    public double getLength() {
        return this.length;
    }

    public void setLength(double length) {
        this.length = length;
    }

    public T getStartValue() {
        return this.startValue;
    }

    public void setStartValue(T startValue) {
        this.startValue = startValue;
    }

    public T getEndValue() {
        return this.endValue;
    }

    public void setEndValue(T endValue) {
        this.endValue = endValue;
    }

    public int hashCode() {
        int result = Double.hashCode(this.length);
        result = 31 * result + (this.startValue != null ? this.startValue.hashCode() : 0);
        result = 31 * result + (this.endValue != null ? this.endValue.hashCode() : 0);
        return result;
    }

    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof KeyFrame)) {
            return false;
        }
        KeyFrame<?> other = (KeyFrame<?>) obj;
        return this.length == other.length && this.startValue == other.startValue && this.endValue == other.endValue;
    }
}
