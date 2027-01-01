package com.dragonblockentities.internal.gecko.core.processor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.tuple.Pair;

import com.dragonblockentities.internal.gecko.molang.MolangParser;

import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.IAnimatableModel;
import com.dragonblockentities.internal.gecko.core.controller.AnimationController;
import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.keyframe.AnimationPoint;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimationQueue;
import com.dragonblockentities.internal.gecko.core.manager.AnimationData;
import com.dragonblockentities.internal.gecko.core.snapshot.BoneSnapshot;
import com.dragonblockentities.internal.gecko.core.snapshot.DirtyTracker;
import com.dragonblockentities.internal.gecko.core.util.MathUtil;

public class AnimationProcessor<T extends IAnimatable> {
	public boolean reloadAnimations = false;
	private List<IBone> modelRendererList = new ArrayList();
	// Only skip a duplicate pass while the shared skeleton still has
	// this entity's pose. The renderer must not keep its world alive.
	private int lastId;
	private double lastTick = Double.NaN;
	private final IAnimatableModel animatedModel;
	/** Reused per-frame dirty tracker map, kept in sync with the bone list. */
	private final HashMap<String, DirtyTracker> modelTracker = new HashMap<>();

	public AnimationProcessor(IAnimatableModel animatedModel) {
		this.animatedModel = animatedModel;
	}

	public void tickAnimation(IAnimatable entity, Integer uniqueID, double seekTime, AnimationEvent event,
			MolangParser parser, boolean crashWhenCantFindBone) {
		AnimationData manager = entity.getFactory().getOrCreateAnimationData(uniqueID);
		boolean rebind = manager.boundBones != modelRendererList || reloadAnimations;
		if (!rebind && lastId == uniqueID && lastTick == seekTime && manager.lastSeek == seekTime) return;
		lastId = uniqueID;
		lastTick = manager.lastSeek = seekTime;

		HashMap<String, Pair<IBone, BoneSnapshot>> boneSnapshots = manager.getBoneSnapshotCollection();
		boolean replacing = manager.boundBones != null && rebind;
		if (rebind || boneSnapshots.size() != modelRendererList.size()) {
			manager.boundBones = modelRendererList;
			boneSnapshots.clear();
			for (IBone bone : modelRendererList)
				boneSnapshots.put(bone.getName(), Pair.of(bone, new BoneSnapshot(bone.getInitialSnapshot())));
		}
		for (DirtyTracker tracker : modelTracker.values()) tracker.reset();

		for (AnimationController<T> controller : manager.getAnimationControllers().values()) {
			if (replacing) controller.changeRig(animatedModel, boneSnapshots);
			controller.isJustStarting = manager.isFirstTick;

			// Set current controller to animation test event
			event.setController(controller);

			// Process animations and add new values to the point queues
			controller.process(seekTime, event, modelRendererList, boneSnapshots, parser, crashWhenCantFindBone);

			for (BoneAnimationQueue boneAnimation : controller.getActiveQueues()) {
				if (boneAnimation == null || !boneAnimation.hasAnyPoint()) {
					continue;
				}
				IBone bone = boneAnimation.bone;

				AnimationPoint rXPoint = boneAnimation.rotationXQueue.poll();
				AnimationPoint rYPoint = boneAnimation.rotationYQueue.poll();
				AnimationPoint rZPoint = boneAnimation.rotationZQueue.poll();

				AnimationPoint pXPoint = boneAnimation.positionXQueue.poll();
				AnimationPoint pYPoint = boneAnimation.positionYQueue.poll();
				AnimationPoint pZPoint = boneAnimation.positionZQueue.poll();

				AnimationPoint sXPoint = boneAnimation.scaleXQueue.poll();
				AnimationPoint sYPoint = boneAnimation.scaleYQueue.poll();
				AnimationPoint sZPoint = boneAnimation.scaleZQueue.poll();

				Pair<IBone, BoneSnapshot> snapshotPair = boneSnapshots.get(bone.getName());
				if (snapshotPair == null) {
					continue;
				}
				BoneSnapshot snapshot = snapshotPair.getRight();
				BoneSnapshot initialSnapshot = bone.getInitialSnapshot();

				// If there's any rotation points for this bone
				DirtyTracker dirtyTracker = modelTracker.get(bone.getName());
				if (dirtyTracker == null) {
					continue;
				}
				if (rXPoint != null && rYPoint != null && rZPoint != null) {
					bone.setRotationX(MathUtil.lerpValues(rXPoint, controller.easingType, controller.customEasingMethod)
							+ initialSnapshot.rotationValueX);
					bone.setRotationY(MathUtil.lerpValues(rYPoint, controller.easingType, controller.customEasingMethod)
							+ initialSnapshot.rotationValueY);
					bone.setRotationZ(MathUtil.lerpValues(rZPoint, controller.easingType, controller.customEasingMethod)
							+ initialSnapshot.rotationValueZ);
					snapshot.rotationValueX = bone.getRotationX();
					snapshot.rotationValueY = bone.getRotationY();
					snapshot.rotationValueZ = bone.getRotationZ();
					snapshot.isCurrentlyRunningRotationAnimation = true;
					dirtyTracker.hasRotationChanged = true;
				}

				// If there's any position points for this bone
				if (pXPoint != null && pYPoint != null && pZPoint != null) {
					bone.setPositionX(
							MathUtil.lerpValues(pXPoint, controller.easingType, controller.customEasingMethod));
					bone.setPositionY(
							MathUtil.lerpValues(pYPoint, controller.easingType, controller.customEasingMethod));
					bone.setPositionZ(
							MathUtil.lerpValues(pZPoint, controller.easingType, controller.customEasingMethod));
					snapshot.positionOffsetX = bone.getPositionX();
					snapshot.positionOffsetY = bone.getPositionY();
					snapshot.positionOffsetZ = bone.getPositionZ();
					snapshot.isCurrentlyRunningPositionAnimation = true;

					dirtyTracker.hasPositionChanged = true;
				}

				// If there's any scale points for this bone
				if (sXPoint != null && sYPoint != null && sZPoint != null) {
					bone.setScaleX(MathUtil.lerpValues(sXPoint, controller.easingType, controller.customEasingMethod));
					bone.setScaleY(MathUtil.lerpValues(sYPoint, controller.easingType, controller.customEasingMethod));
					bone.setScaleZ(MathUtil.lerpValues(sZPoint, controller.easingType, controller.customEasingMethod));
					snapshot.scaleValueX = bone.getScaleX();
					snapshot.scaleValueY = bone.getScaleY();
					snapshot.scaleValueZ = bone.getScaleZ();
					snapshot.isCurrentlyRunningScaleAnimation = true;

					dirtyTracker.hasScaleChanged = true;
				}
			}
		}

		this.reloadAnimations = false;

		double resetTickLength = manager.getResetSpeed();
		for (Map.Entry<String, DirtyTracker> tracker : modelTracker.entrySet()) {
			IBone model = tracker.getValue().model;
			BoneSnapshot initialSnapshot = model.getInitialSnapshot();
			Pair<IBone, BoneSnapshot> snapshotPair = boneSnapshots.get(tracker.getKey());
			BoneSnapshot saveSnapshot = snapshotPair == null ? null : snapshotPair.getRight();
			if (saveSnapshot == null) {
				if (crashWhenCantFindBone) {
					throw new RuntimeException(
							"Could not find save snapshot for bone: " + tracker.getValue().model.getName()
									+ ". Please don't add bones that are used in an animation at runtime.");
				} else {
					continue;
				}
			}

			if (!tracker.getValue().hasRotationChanged) {
				if (saveSnapshot.isCurrentlyRunningRotationAnimation) {
					saveSnapshot.mostRecentResetRotationTick = (float) seekTime;
					saveSnapshot.isCurrentlyRunningRotationAnimation = false;
				}

				double percentageReset = Math
						.min((seekTime - saveSnapshot.mostRecentResetRotationTick) / resetTickLength, 1);

				if (percentageReset >= 1 && saveSnapshot.rotationValueX == initialSnapshot.rotationValueX
						&& saveSnapshot.rotationValueY == initialSnapshot.rotationValueY
						&& saveSnapshot.rotationValueZ == initialSnapshot.rotationValueZ) {
					// Already back at the initial pose, keep it pinned without redoing the lerp
					model.setRotationX(initialSnapshot.rotationValueX);
					model.setRotationY(initialSnapshot.rotationValueY);
					model.setRotationZ(initialSnapshot.rotationValueZ);
				} else {
					model.setRotationX(MathUtil.lerpValues(percentageReset, saveSnapshot.rotationValueX,
							initialSnapshot.rotationValueX));
					model.setRotationY(MathUtil.lerpValues(percentageReset, saveSnapshot.rotationValueY,
							initialSnapshot.rotationValueY));
					model.setRotationZ(MathUtil.lerpValues(percentageReset, saveSnapshot.rotationValueZ,
							initialSnapshot.rotationValueZ));

					if (percentageReset >= 1) {
						saveSnapshot.rotationValueX = model.getRotationX();
						saveSnapshot.rotationValueY = model.getRotationY();
						saveSnapshot.rotationValueZ = model.getRotationZ();
					}
				}
			}
			if (!tracker.getValue().hasPositionChanged) {
				if (saveSnapshot.isCurrentlyRunningPositionAnimation) {
					saveSnapshot.mostRecentResetPositionTick = (float) seekTime;
					saveSnapshot.isCurrentlyRunningPositionAnimation = false;
				}

				double percentageReset = Math
						.min((seekTime - saveSnapshot.mostRecentResetPositionTick) / resetTickLength, 1);

				if (percentageReset >= 1 && saveSnapshot.positionOffsetX == initialSnapshot.positionOffsetX
						&& saveSnapshot.positionOffsetY == initialSnapshot.positionOffsetY
						&& saveSnapshot.positionOffsetZ == initialSnapshot.positionOffsetZ) {
					model.setPositionX(initialSnapshot.positionOffsetX);
					model.setPositionY(initialSnapshot.positionOffsetY);
					model.setPositionZ(initialSnapshot.positionOffsetZ);
				} else {
					model.setPositionX(MathUtil.lerpValues(percentageReset, saveSnapshot.positionOffsetX,
							initialSnapshot.positionOffsetX));
					model.setPositionY(MathUtil.lerpValues(percentageReset, saveSnapshot.positionOffsetY,
							initialSnapshot.positionOffsetY));
					model.setPositionZ(MathUtil.lerpValues(percentageReset, saveSnapshot.positionOffsetZ,
							initialSnapshot.positionOffsetZ));

					if (percentageReset >= 1) {
						saveSnapshot.positionOffsetX = model.getPositionX();
						saveSnapshot.positionOffsetY = model.getPositionY();
						saveSnapshot.positionOffsetZ = model.getPositionZ();
					}
				}
			}
			if (!tracker.getValue().hasScaleChanged) {
				if (saveSnapshot.isCurrentlyRunningScaleAnimation) {
					saveSnapshot.mostRecentResetScaleTick = (float) seekTime;
					saveSnapshot.isCurrentlyRunningScaleAnimation = false;
				}

				double percentageReset = Math.min((seekTime - saveSnapshot.mostRecentResetScaleTick) / resetTickLength,
						1);

				if (percentageReset >= 1 && saveSnapshot.scaleValueX == initialSnapshot.scaleValueX
						&& saveSnapshot.scaleValueY == initialSnapshot.scaleValueY
						&& saveSnapshot.scaleValueZ == initialSnapshot.scaleValueZ) {
					model.setScaleX(initialSnapshot.scaleValueX);
					model.setScaleY(initialSnapshot.scaleValueY);
					model.setScaleZ(initialSnapshot.scaleValueZ);
				} else {
					model.setScaleX(
							MathUtil.lerpValues(percentageReset, saveSnapshot.scaleValueX, initialSnapshot.scaleValueX));
					model.setScaleY(
							MathUtil.lerpValues(percentageReset, saveSnapshot.scaleValueY, initialSnapshot.scaleValueY));
					model.setScaleZ(
							MathUtil.lerpValues(percentageReset, saveSnapshot.scaleValueZ, initialSnapshot.scaleValueZ));

					if (percentageReset >= 1) {
						saveSnapshot.scaleValueX = model.getScaleX();
						saveSnapshot.scaleValueY = model.getScaleY();
						saveSnapshot.scaleValueZ = model.getScaleZ();
					}
				}
			}
		}
		manager.isFirstTick = false;
	}

	public IBone getBone(String name) {
		DirtyTracker entry = modelTracker.get(name);
		return entry == null ? null : entry.model;
	}

	/** Called only on a geometry change, including a resource reload. */
	public void bind(List<IBone> bones) {
		modelRendererList = bones;
		modelTracker.clear();
		lastTick = Double.NaN;
		for (IBone bone : bones) modelTracker.put(bone.getName(), new DirtyTracker(false, false, false, bone));
	}

	public List<IBone> getModelRendererList() {
		return modelRendererList;
	}

	public void preAnimationSetup(IAnimatable animatable, double seekTime) {
		this.animatedModel.setMolangQueries(animatable, seekTime);
	}
}
