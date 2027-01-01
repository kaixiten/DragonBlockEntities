/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */

package com.dragonblockentities.internal.gecko.core.snapshot;

import com.dragonblockentities.internal.gecko.core.processor.IBone;

public class DirtyTracker {
	public IBone model;
	public boolean hasScaleChanged;
	public boolean hasPositionChanged;
	public boolean hasRotationChanged;

	public DirtyTracker(boolean hasScaleChanged, boolean hasPositionChanged, boolean hasRotationChanged, IBone model) {
		this.hasScaleChanged = hasScaleChanged;
		this.hasPositionChanged = hasPositionChanged;
		this.hasRotationChanged = hasRotationChanged;
		this.model = model;
	}

	/**
	 * Resets the per-frame flags so this tracker can be reused across frames
	 * instead of being re-allocated.
	 */
	public void reset() {
		this.hasScaleChanged = false;
		this.hasPositionChanged = false;
		this.hasRotationChanged = false;
	}
}
