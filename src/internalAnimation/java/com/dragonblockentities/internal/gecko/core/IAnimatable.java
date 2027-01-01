/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */
package com.dragonblockentities.internal.gecko.core;

import com.dragonblockentities.internal.gecko.core.manager.AnimationData;
import com.dragonblockentities.internal.gecko.core.manager.AnimationFactory;

/**
 * This interface must be applied to any object that wants to be animated
 */
public interface IAnimatable {
	void registerControllers(AnimationData data);

	AnimationFactory getFactory();
}
