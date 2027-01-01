package com.dragonblockentities.internal.gecko.core.keyframe;

import java.util.List;

/**
 * Immutable index over a keyframe list with precomputed cumulative end times.
 * Lookups use a per-queue monotonic playback cursor (amortized O(1) during
 * normal playback) and fall back to a binary search after seeks or animation
 * switches. Ported from the DragonMineZ internal animation engine.
 */
public class KeyFrameTimeline<T extends KeyFrame> {
	private final List<T> frames;
	private final double[] endTimes;

	public KeyFrameTimeline(List<T> frames) {
		this.frames = frames;
		this.endTimes = new double[frames.size()];
		double endTime = 0;

		for (int i = 0; i < frames.size(); i++) {
			endTime += frames.get(i).getLength();
			this.endTimes[i] = endTime;
		}
	}

	public boolean isEmpty() {
		return this.frames.isEmpty();
	}

	public int size() {
		return this.frames.size();
	}

	public T frameAt(int index) {
		return this.frames.get(index);
	}

	public double endTime() {
		return this.endTimes.length == 0 ? 0 : this.endTimes[this.endTimes.length - 1];
	}

	/**
	 * Resolves the index of the keyframe active at the given tick. The cursor
	 * cache is only valid for this timeline with monotonically increasing ticks;
	 * anything else falls back to a binary search.
	 */
	public int resolveFrameIndex(double tick, AnimationPointQueue cursor) {
		if (this.frames.isEmpty())
			throw new IllegalStateException("Cannot resolve an empty keyframe timeline");

		int index = cursor.cachedFrameIndex(this, tick);

		if (index >= 0) {
			while (index < this.endTimes.length - 1 && this.endTimes[index] <= tick)
				index++;
		} else {
			index = findFirstEndAfter(tick);
		}

		cursor.cacheFrameIndex(this, index, tick);

		return index;
	}

	/**
	 * Returns the tick relative to the start of the given frame. Past the end of
	 * the timeline the raw tick is returned so that callers detect
	 * "past last frame" as currentTick >= keyframe length, matching the legacy
	 * linear-scan semantics.
	 */
	public double localTick(int index, double tick) {
		if (index == this.endTimes.length - 1 && this.endTimes[index] <= tick)
			return tick;

		return tick - (index == 0 ? 0 : this.endTimes[index - 1]);
	}

	private int findFirstEndAfter(double tick) {
		int low = 0;
		int high = this.endTimes.length;

		while (low < high) {
			int middle = (low + high) >>> 1;

			if (this.endTimes[middle] > tick)
				high = middle;
			else
				low = middle + 1;
		}

		return low == this.endTimes.length ? this.endTimes.length - 1 : low;
	}
}
