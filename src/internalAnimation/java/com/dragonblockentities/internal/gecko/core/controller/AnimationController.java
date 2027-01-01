/*
 * Copyright (c) 2020.
 * Author: Bernie G. (Gecko)
 */

package com.dragonblockentities.internal.gecko.core.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.function.Function;

import org.apache.commons.lang3.tuple.Pair;

import com.dragonblockentities.internal.gecko.molang.IValue;
import com.dragonblockentities.internal.gecko.molang.MolangParser;

import com.dragonblockentities.internal.gecko.core.AnimationState;
import com.dragonblockentities.internal.gecko.core.ConstantValue;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.IAnimatableModel;
import com.dragonblockentities.internal.gecko.core.PlayState;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.builder.AnimationBuilder;
import com.dragonblockentities.internal.gecko.core.builder.RawAnimation;
import com.dragonblockentities.internal.gecko.core.builder.ILoopType;
import com.dragonblockentities.internal.gecko.core.easing.EasingType;
import com.dragonblockentities.internal.gecko.core.event.CustomInstructionKeyframeEvent;
import com.dragonblockentities.internal.gecko.core.event.ParticleKeyFrameEvent;
import com.dragonblockentities.internal.gecko.core.event.SoundKeyframeEvent;
import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.keyframe.AnimationPointQueue;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimation;
import com.dragonblockentities.internal.gecko.core.keyframe.BoneAnimationQueue;
import com.dragonblockentities.internal.gecko.core.keyframe.EventKeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.KeyFrameTimeline;
import com.dragonblockentities.internal.gecko.core.keyframe.ParticleEventKeyFrame;
import com.dragonblockentities.internal.gecko.core.keyframe.VectorKeyFrameList;
import com.dragonblockentities.internal.gecko.core.processor.IBone;
import com.dragonblockentities.internal.gecko.core.snapshot.BoneSnapshot;
import com.dragonblockentities.internal.gecko.core.util.Axis;

/**
 * The type Animation controller.
 *
 * @param <T> the type parameter
 */
public class AnimationController<T extends IAnimatable> {
	static List<ModelFetcher<?>> modelFetchers = new ArrayList<>();
	/**
	 * The Entity.
	 */
	protected T animatable;
	/**
	 * The animation predicate, is tested in every process call (i.e. every frame)
	 */
	protected IAnimationPredicate<T> animationPredicate;

	/**
	 * The name of the animation controller
	 */
	private final String name;

	protected AnimationState animationState = AnimationState.Stopped;

	/**
	 * How long it takes to transition between animations
	 */
	public double transitionLengthTicks;

	/**
	 * The sound listener is called every time a sound keyframe is encountered (i.e.
	 * every frame)
	 */
	private ISoundListener<T> soundListener;

	/**
	 * The particle listener is called every time a particle keyframe is encountered
	 * (i.e. every frame)
	 */
	private IParticleListener<T> particleListener;

	/**
	 * The custom instruction listener is called every time a custom instruction
	 * keyframe is encountered (i.e. every frame)
	 */
	private ICustomInstructionListener<T> customInstructionListener;
	public boolean isJustStarting = false;
    public int particleUpdatesPerSecond = 20;

	public static void addModelFetcher(ModelFetcher<?> fetcher) {
		modelFetchers.add(fetcher);
	}

	public static void removeModelFetcher(ModelFetcher<?> fetcher) {
		Objects.requireNonNull(fetcher);
		modelFetchers.remove(fetcher);
	}

	/**
	 * An AnimationPredicate is run every render frame for ever AnimationController.
	 * The "test" method is where you should change animations, stop animations,
	 * restart, etc.
	 */
	@FunctionalInterface
	public interface IAnimationPredicate<P extends IAnimatable> {
		/**
		 * An AnimationPredicate is run every render frame for ever AnimationController.
		 * The "test" method is where you should change animations, stop animations,
		 * restart, etc.
		 *
		 * @return CONTINUE if the animation should continue, STOP if it should stop.
		 */
		PlayState test(AnimationEvent<P> event);
	}

	/**
	 * Sound Listeners are run when a sound keyframe is hit. You can either return
	 * the SoundEvent and geckolib will play the sound for you, or return null and
	 * handle the sounds yourself.
	 */
	@FunctionalInterface
	public interface ISoundListener<A extends IAnimatable> {
		/**
		 * Sound Listeners are run when a sound keyframe is hit. You can either return
		 * the SoundEvent and geckolib will play the sound for you, or return null and
		 * handle the sounds yourself.
		 */
		void playSound(SoundKeyframeEvent<A> event);
	}

	/**
	 * Particle Listeners are run when a sound keyframe is hit. You need to handle
	 * the actual playing of the particle yourself.
	 */
	@FunctionalInterface
	public interface IParticleListener<A extends IAnimatable> {
		/**
		 * Particle Listeners are run when a sound keyframe is hit. You need to handle
		 * the actual playing of the particle yourself.
		 */
		void summonParticle(ParticleKeyFrameEvent<A> event);
	}

	/**
	 * Custom instructions can be added in blockbench by enabling animation effects
	 * in Animation - Animate Effects. You can then add custom instruction keyframes
	 * and use them as timecodes/events to handle in code.
	 */
	@FunctionalInterface
	public interface ICustomInstructionListener<A extends IAnimatable> {
		/**
		 * Custom instructions can be added in blockbench by enabling animation effects
		 * in Animation - Animate Effects. You can then add custom instruction keyframes
		 * and use them as timecodes/events to handle in code.
		 */
		void executeInstruction(CustomInstructionKeyframeEvent<A> event);
	}

	private final HashMap<String, BoneAnimationQueue> boneAnimationQueues = new HashMap<>();
	public double tickOffset;
	protected Queue<Animation> animationQueue = new LinkedList<>();
	public Animation currentAnimation;
	public AnimationBuilder currentAnimationBuilder = new AnimationBuilder();
	protected boolean shouldResetTick = false;
	private final HashMap<String, BoneSnapshot> boneSnapshots = new HashMap<>();
	private boolean justStopped = false;
	protected boolean justStartedTransition = false;
	public Function<Double, Double> customEasingMethod;
	protected boolean needsAnimationReload = false;
	public double animationSpeed = 1D;
	private final Set<EventKeyFrame<?>> executedKeyFrames = new HashSet<>();
	/** Immutable list owned by the currently bound geometry. */
	private List<IBone> boundBones;
	// A controller may visit several clips on one rig. Keep queues for bones
	// actually animated, and index the live subset in the clip's track order.
	private static final BoneAnimationQueue[] NO_TRACKS = new BoneAnimationQueue[0];
	private BoneAnimationQueue[] tracks = NO_TRACKS;
	private List<BoneAnimation> boundTracks;

	public BoneAnimationQueue[] getActiveQueues() { return tracks; }

	/**
	 * This method sets the current animation with an animation builder. You can run
	 * this method every frame, if you pass in the same animation builder every
	 * time, it won't restart. Additionally, it smoothly transitions between
	 * animation states.
	 */
	public void setAnimation(AnimationBuilder builder) {
        ///ADDED
        if(builder!=null && !builder.getRawAnimationList().isEmpty()){
            if(builder.getRawAnimationList().equals(this.currentAnimationBuilder.getRawAnimationList()) && !this.needsAnimationReload){
                if(builder.getRawAnimationList().get(builder.getRawAnimationList().size()-1).loopType == ILoopType.EDefaultLoopTypes.LOOP && currentAnimation==null){
                    needsAnimationReload = true;
                }
            }
        }
        ///END ADDED
		IAnimatableModel<T> model = getModel(this.animatable);
		if (model != null) {
			if (builder == null || builder.getRawAnimationList().size() == 0) {
				animationState = AnimationState.Stopped;
			} else if (!builder.getRawAnimationList().equals(currentAnimationBuilder.getRawAnimationList())
					|| needsAnimationReload) {
				LinkedList<Animation> animations = new LinkedList<>();
				for (RawAnimation raw : builder.getRawAnimationList()) {
					Animation animation = resolve(model, raw);
					if (animation == null) return;
					animations.add(animation);
				}
				animationQueue = animations;
				currentAnimationBuilder = builder;

				// Reset the adjusted tick to 0 on next animation process call
				shouldResetTick = true;
				this.animationState = AnimationState.Transitioning;
				justStartedTransition = true;
				needsAnimationReload = false;
			}
		}
	}

	/**
	 * By default Geckolib uses the easing types of every keyframe. If you want to
	 * override that for an entire AnimationController, change this value.
	 */
	public EasingType easingType = EasingType.NONE;

	/**
	 * Instantiates a new Animation controller. Each animation controller can run
	 * one animation at a time. You can have several animation controllers for each
	 * entity, i.e. one animation to control the entity's size, one to control
	 * movement, attacks, etc.
	 *
	 * @param animatable            The entity
	 * @param name                  Name of the animation controller
	 *                              (move_controller, size_controller,
	 *                              attack_controller, etc.)
	 * @param transitionLengthTicks How long it takes to transition between
	 *                              animations (IN TICKS!!)
	 */
	public AnimationController(T animatable, String name, float transitionLengthTicks,
			IAnimationPredicate<T> animationPredicate) {
		this.animatable = animatable;
		this.name = name;
		this.transitionLengthTicks = transitionLengthTicks;
		this.animationPredicate = animationPredicate;
		tickOffset = 0.0d;
	}

	/**
	 * Instantiates a new Animation controller. Each animation controller can run
	 * one animation at a time. You can have several animation controllers for each
	 * entity, i.e. one animation to control the entity's size, one to control
	 * movement, attacks, etc.
	 *
	 * @param animatable            The entity
	 * @param name                  Name of the animation controller
	 *                              (move_controller, size_controller,
	 *                              attack_controller, etc.)
	 * @param transitionLengthTicks How long it takes to transition between
	 *                              animations (IN TICKS!!)
	 * @param easingtype            The method of easing to use. The other
	 *                              constructor defaults to no easing.
	 */
	public AnimationController(T animatable, String name, float transitionLengthTicks, EasingType easingtype,
			IAnimationPredicate<T> animationPredicate) {
		this.animatable = animatable;
		this.name = name;
		this.transitionLengthTicks = transitionLengthTicks;
		this.easingType = easingtype;
		this.animationPredicate = animationPredicate;
		tickOffset = 0.0d;
	}

	/**
	 * Instantiates a new Animation controller. Each animation controller can run
	 * one animation at a time. You can have several animation controllers for each
	 * entity, i.e. one animation to control the entity's size, one to control
	 * movement, attacks, etc.
	 *
	 * @param animatable            The entity
	 * @param name                  Name of the animation controller
	 *                              (move_controller, size_controller,
	 *                              attack_controller, etc.)
	 * @param transitionLengthTicks How long it takes to transition between
	 *                              animations (IN TICKS!!)
	 * @param customEasingMethod    If you want to use an easing method that's not
	 *                              included in the EasingType enum, pass your
	 *                              method into here. The parameter that's passed in
	 *                              will be a number between 0 and 1. Return a
	 *                              number also within 0 and 1. Take a look at
	 *                              {@link com.dragonblockentities.internal.gecko.core.easing.EasingManager}
	 */
	public AnimationController(T animatable, String name, float transitionLengthTicks,
			Function<Double, Double> customEasingMethod, IAnimationPredicate<T> animationPredicate) {
		this.animatable = animatable;
		this.name = name;
		this.transitionLengthTicks = transitionLengthTicks;
		this.customEasingMethod = customEasingMethod;
		this.easingType = EasingType.CUSTOM;
		this.animationPredicate = animationPredicate;
		tickOffset = 0.0d;
	}

	/**
	 * Gets the controller's name.
	 *
	 * @return the name
	 */
	public String getName() {
		return name;
	}

	/**
	 * Gets the current animation. Can be null
	 *
	 * @return the current animation
	 */

	public Animation getCurrentAnimation() {
		return currentAnimation;
	}

	/**
	 * Returns the current state of this animation controller.
	 */
	public AnimationState getAnimationState() {
		return animationState;
	}

	/**
	 * Gets the current animation's bone animation queues.
	 *
	 * @return the bone animation queues
	 */
	public HashMap<String, BoneAnimationQueue> getBoneAnimationQueues() {
		return boneAnimationQueues;
	}

	/**
	 * Registers a sound listener.
	 */
	public void registerSoundListener(ISoundListener<T> soundListener) {
		this.soundListener = soundListener;
	}

	/**
	 * Registers a particle listener.
	 */
	public void registerParticleListener(IParticleListener<T> particleListener) {
		this.particleListener = particleListener;
	}

	/**
	 * Registers a custom instruction listener.
	 */
	public void registerCustomInstructionListener(ICustomInstructionListener<T> customInstructionListener) {
		this.customInstructionListener = customInstructionListener;
	}

	/**
	 * This method is called every frame in order to populate the animation point
	 * queues, and process animation state logic.
	 *
	 * @param tick                   The current tick + partial tick
	 * @param event                  The animation test event
	 * @param modelRendererList      The list of all AnimatedModelRender's
	 * @param boneSnapshotCollection The bone snapshot collection
	 */
	public void process(double tick, AnimationEvent<T> event, List<IBone> modelRendererList,
			HashMap<String, Pair<IBone, BoneSnapshot>> boneSnapshotCollection, MolangParser parser,
			boolean crashWhenCantFindBone) {
		parser.setValue("query.life_time", tick / 20);

		if (boundBones != modelRendererList) {
			boundBones = modelRendererList;
			boneAnimationQueues.clear();
			boundTracks = null;
			tracks = NO_TRACKS;
		}

		double actualTick = tick;
		tick = adjustTick(tick);

		// Transition period has ended, reset the tick and set the animation to running
		if (animationState == AnimationState.Transitioning && tick >= transitionLengthTicks) {
			this.shouldResetTick = true;
			animationState = AnimationState.Running;
			tick = adjustTick(actualTick);
		}

		assert tick >= 0 : "GeckoLib: Tick was less than zero";

		// This tests the animation predicate
		PlayState playState = this.testAnimationPredicate(event);
		if (playState == PlayState.STOP || (currentAnimation == null && animationQueue.size() == 0)) {
			// The animation should transition to the model's initial state
			animationState = AnimationState.Stopped;
			justStopped = true;
			return;
		}
		if (justStartedTransition && (shouldResetTick || justStopped)) {
			justStopped = false;
			tick = adjustTick(actualTick);
		} else if (currentAnimation == null && this.animationQueue.size() != 0) {
			this.shouldResetTick = true;
			this.animationState = AnimationState.Transitioning;
			justStartedTransition = true;
			needsAnimationReload = false;
			tick = adjustTick(actualTick);
		} else {
			if (animationState != AnimationState.Transitioning) {
				animationState = AnimationState.Running;
			}
		}

		// Handle transitioning to a different animation (or just starting one)
		if (animationState == AnimationState.Transitioning) {
			// Just started transitioning, so set the current animation to the first one
			if (tick == 0 || isJustStarting) {
				justStartedTransition = false;
				this.currentAnimation = animationQueue.poll();
				resetEventKeyFrames();
				saveSnapshotsForAnimation(currentAnimation, boneSnapshotCollection);
			}
			if (currentAnimation != null) {
				bindTracks(currentAnimation, boneSnapshotCollection);
				setAnimTime(parser, 0);
				for (int i = 0, boneAnimationCount = currentAnimation.boneAnimations.size(); i < boneAnimationCount; i++) {
					BoneAnimation boneAnimation = currentAnimation.boneAnimations.get(i);
					String boneName = boneAnimation.boneName;
					BoneAnimationQueue boneAnimationQueue = tracks[i];
					BoneSnapshot boneSnapshot = this.boneSnapshots.get(boneName);
					IBone bone = boneAnimationQueue == null ? null : boneAnimationQueue.bone;
					if (bone == null) {
						if (crashWhenCantFindBone) {
							throw new RuntimeException("Could not find bone: " + boneName);
						} else {
							continue;
						}
					}
					BoneSnapshot initialSnapshot = bone.getInitialSnapshot();
					assert boneSnapshot != null : "Bone snapshot was null";

					VectorKeyFrameList<KeyFrame<IValue>> rotationKeyFrames = boneAnimation.rotationKeyFrames;
					VectorKeyFrameList<KeyFrame<IValue>> positionKeyFrames = boneAnimation.positionKeyFrames;
					VectorKeyFrameList<KeyFrame<IValue>> scaleKeyFrames = boneAnimation.scaleKeyFrames;

					// Adding the initial positions of the upcoming animation, so the model
					// transitions to the initial state of the new animation
					if (!rotationKeyFrames.xKeyFrames.isEmpty()) {
						double xValue = getStartValueAtTick(rotationKeyFrames, 0, true, false, Axis.X,
								boneAnimationQueue.rotationXQueue);
						double yValue = getStartValueAtTick(rotationKeyFrames, 0, true, false, Axis.Y,
								boneAnimationQueue.rotationYQueue);
						double zValue = getStartValueAtTick(rotationKeyFrames, 0, true, false, Axis.Z,
								boneAnimationQueue.rotationZQueue);
						boneAnimationQueue.rotationXQueue.set(null, tick, transitionLengthTicks,
								boneSnapshot.rotationValueX - initialSnapshot.rotationValueX, xValue);
						boneAnimationQueue.rotationYQueue.set(null, tick, transitionLengthTicks,
								boneSnapshot.rotationValueY - initialSnapshot.rotationValueY, yValue);
						boneAnimationQueue.rotationZQueue.set(null, tick, transitionLengthTicks,
								boneSnapshot.rotationValueZ - initialSnapshot.rotationValueZ, zValue);
					}

					if (!positionKeyFrames.xKeyFrames.isEmpty()) {
						double xValue = getStartValueAtTick(positionKeyFrames, 0, false, false, Axis.X,
								boneAnimationQueue.positionXQueue);
						double yValue = getStartValueAtTick(positionKeyFrames, 0, false, false, Axis.Y,
								boneAnimationQueue.positionYQueue);
						double zValue = getStartValueAtTick(positionKeyFrames, 0, false, false, Axis.Z,
								boneAnimationQueue.positionZQueue);
						boneAnimationQueue.positionXQueue.set(null, tick, transitionLengthTicks,
								boneSnapshot.positionOffsetX, xValue);
						boneAnimationQueue.positionYQueue.set(null, tick, transitionLengthTicks,
								boneSnapshot.positionOffsetY, yValue);
						boneAnimationQueue.positionZQueue.set(null, tick, transitionLengthTicks,
								boneSnapshot.positionOffsetZ, zValue);
					}

					if (!scaleKeyFrames.xKeyFrames.isEmpty()) {
						double xValue = getStartValueAtTick(scaleKeyFrames, 0, false, false, Axis.X,
								boneAnimationQueue.scaleXQueue);
						double yValue = getStartValueAtTick(scaleKeyFrames, 0, false, false, Axis.Y,
								boneAnimationQueue.scaleYQueue);
						double zValue = getStartValueAtTick(scaleKeyFrames, 0, false, false, Axis.Z,
								boneAnimationQueue.scaleZQueue);
						boneAnimationQueue.scaleXQueue.set(null, tick, transitionLengthTicks, boneSnapshot.scaleValueX,
								xValue);
						boneAnimationQueue.scaleYQueue.set(null, tick, transitionLengthTicks, boneSnapshot.scaleValueY,
								yValue);
						boneAnimationQueue.scaleZQueue.set(null, tick, transitionLengthTicks, boneSnapshot.scaleValueZ,
								zValue);
					}
				}
			}
		} else if (getAnimationState() == AnimationState.Running) {
			// Actually run the animation
			bindTracks(currentAnimation, boneSnapshotCollection);
			processCurrentAnimation(tick, actualTick, parser, crashWhenCantFindBone);
		}
	}

	private void setAnimTime(MolangParser parser, double tick) {
		parser.setValue("query.anim_time", tick / 20);
	}

	private IAnimatableModel<T> getModel(T animatable) {
		for (ModelFetcher modelFetcher : modelFetchers) {
			IAnimatableModel<T> model = (IAnimatableModel<T>) modelFetcher.apply(animatable);
			if (model != null) {
				return model;
			}
		}
		System.out.printf(
				"Could not find suitable model for animatable of type %s. Did you register a Model Fetcher?%n",
				animatable.getClass());
		return null;
	}

	protected PlayState testAnimationPredicate(AnimationEvent<T> event) {
		return this.animationPredicate.test(event);
	}

	// At the beginning of a new transition, save a snapshot of the model's
	// rotation, position, and scale values as the initial value to lerp from
	private void saveSnapshotsForAnimation(Animation animation,
			HashMap<String, Pair<IBone, BoneSnapshot>> boneSnapshotCollection) {
		if (animation == null || animation.boneAnimations == null) {
			return;
		}
		for (BoneAnimation track : animation.boneAnimations) {
			Pair<IBone, BoneSnapshot> snapshot = boneSnapshotCollection.get(track.boneName);
			if (snapshot != null) boneSnapshots.put(track.boneName, new BoneSnapshot(snapshot.getRight()));
		}
	}

	private void bindTracks(Animation animation, HashMap<String, Pair<IBone, BoneSnapshot>> snapshots) {
		if (boundTracks == animation.boneAnimations) return;
		boundTracks = animation.boneAnimations;
		int size = boundTracks.size();
		if (tracks.length != size) tracks = new BoneAnimationQueue[size];
		for (int i = 0; i < size; i++) {
			String name = boundTracks.get(i).boneName;
			BoneAnimationQueue queue = boneAnimationQueues.get(name);
			if (queue == null) {
				Pair<IBone, BoneSnapshot> pair = snapshots.get(name);
				if (pair != null) {
					queue = new BoneAnimationQueue(pair.getLeft());
					boneAnimationQueues.put(name, queue);
				}
			}
			tracks[i] = queue;
		}
	}

	private void processCurrentAnimation(double tick, double actualTick, MolangParser parser,
			boolean crashWhenCantFindBone) {
		assert currentAnimation != null;
		// Animation has ended
		if (tick >= currentAnimation.animationLength) {
			resetEventKeyFrames();
			// If the current animation is set to loop, keep it as the current animation and
			// just start over
			if (!currentAnimation.loop.isRepeatingAfterEnd()) {
				// Pull the next animation from the queue
				Animation peek = animationQueue.peek();
				if (peek == null) {
					// No more animations left, stop the animation controller
					this.animationState = AnimationState.Stopped;
					return;
				} else {
					// Otherwise, set the state to transitioning and start transitioning to the next
					// animation next frame
					this.animationState = AnimationState.Transitioning;
					shouldResetTick = true;
					currentAnimation = this.animationQueue.peek();
				}
			} else {
				// Reset the adjusted tick so the next animation starts at tick 0
				shouldResetTick = true;
				tick = adjustTick(actualTick);
			}
		}
		setAnimTime(parser, tick);

		// Loop through every boneanimation in the current animation and process the
		// values
		List<BoneAnimation> boneAnimations = currentAnimation.boneAnimations;
		for (int i = 0, boneAnimationCount = boneAnimations.size(); i < boneAnimationCount; i++) {
			BoneAnimation boneAnimation = boneAnimations.get(i);
			BoneAnimationQueue boneAnimationQueue = tracks[i];
			if (boneAnimationQueue == null) {
				if (crashWhenCantFindBone) {
					throw new RuntimeException("Could not find bone: " + boneAnimation.boneName);
				} else {
					continue;
				}
			}

			VectorKeyFrameList<KeyFrame<IValue>> rotationKeyFrames = boneAnimation.rotationKeyFrames;
			VectorKeyFrameList<KeyFrame<IValue>> positionKeyFrames = boneAnimation.positionKeyFrames;
			VectorKeyFrameList<KeyFrame<IValue>> scaleKeyFrames = boneAnimation.scaleKeyFrames;

			if (!rotationKeyFrames.xKeyFrames.isEmpty()) {
				setAnimationPointAtTick(rotationKeyFrames, tick, true, false, Axis.X, boneAnimationQueue.rotationXQueue);
				setAnimationPointAtTick(rotationKeyFrames, tick, true, false, Axis.Y, boneAnimationQueue.rotationYQueue);
				setAnimationPointAtTick(rotationKeyFrames, tick, true, false, Axis.Z, boneAnimationQueue.rotationZQueue);
			}

			if (!positionKeyFrames.xKeyFrames.isEmpty()) {
				setAnimationPointAtTick(positionKeyFrames, tick, false, false, Axis.X, boneAnimationQueue.positionXQueue);
				setAnimationPointAtTick(positionKeyFrames, tick, false, false, Axis.Y, boneAnimationQueue.positionYQueue);
				setAnimationPointAtTick(positionKeyFrames, tick, false, false, Axis.Z, boneAnimationQueue.positionZQueue);
			}

			if (!scaleKeyFrames.xKeyFrames.isEmpty()) {
				setAnimationPointAtTick(scaleKeyFrames, tick, false, false, Axis.X, boneAnimationQueue.scaleXQueue);
				setAnimationPointAtTick(scaleKeyFrames, tick, false, false, Axis.Y, boneAnimationQueue.scaleYQueue);
				setAnimationPointAtTick(scaleKeyFrames, tick, false, false, Axis.Z, boneAnimationQueue.scaleZQueue);
			}
		}

		if (soundListener != null || particleListener != null || customInstructionListener != null) {
			List<EventKeyFrame<String>> soundKeyFrames = currentAnimation.soundKeyFrames;
			for (int i = 0, size = soundKeyFrames.size(); i < size; i++) {
				EventKeyFrame<String> soundKeyFrame = soundKeyFrames.get(i);
				if (!this.executedKeyFrames.contains(soundKeyFrame) && tick >= soundKeyFrame.getStartTick()) {
					if (soundListener != null) {
						SoundKeyframeEvent<T> event = new SoundKeyframeEvent<>(this.animatable, tick,
								soundKeyFrame.getEventData(), this);
						soundListener.playSound(event);
					}

					this.executedKeyFrames.add(soundKeyFrame);
				}
			}

			List<ParticleEventKeyFrame> particleKeyFrames = currentAnimation.particleKeyFrames;
			for (int i = 0, size = particleKeyFrames.size(); i < size; i++) {
				ParticleEventKeyFrame particleEventKeyFrame = particleKeyFrames.get(i);
				if (!this.executedKeyFrames.contains(particleEventKeyFrame)
						&& tick >= particleEventKeyFrame.getStartTick()) {
					if (particleListener != null) {
						ParticleKeyFrameEvent<T> event = new ParticleKeyFrameEvent<>(this.animatable, tick,
								particleEventKeyFrame.effect, particleEventKeyFrame.locator, particleEventKeyFrame.script,
								this);
						particleListener.summonParticle(event);
					}

					this.executedKeyFrames.add(particleEventKeyFrame);
				}
			}

			List<EventKeyFrame<String>> customInstructionKeyFrames = currentAnimation.customInstructionKeyframes;
			for (int i = 0, size = customInstructionKeyFrames.size(); i < size; i++) {
				EventKeyFrame<String> customInstructionKeyFrame = customInstructionKeyFrames.get(i);
				if (!this.executedKeyFrames.contains(customInstructionKeyFrame)
						&& tick >= customInstructionKeyFrame.getStartTick()) {
					if (customInstructionListener != null) {
						CustomInstructionKeyframeEvent<T> event = new CustomInstructionKeyframeEvent<>(this.animatable,
								tick, customInstructionKeyFrame.getEventData(), this);
						customInstructionListener.executeInstruction(event);
					}

					this.executedKeyFrames.add(customInstructionKeyFrame);
				}
			}
		}

		if (this.transitionLengthTicks == 0 && shouldResetTick && this.animationState == AnimationState.Transitioning) {
			this.currentAnimation = animationQueue.poll();
		}
	}

	private Animation resolve(IAnimatableModel<T> model, RawAnimation raw) {
		MolangParser parser = com.dragonblockentities.internal.gecko.molang.MolangRegistrar.getParser();
		boolean hadQueries = parser.needsWorldQueries();
		Animation source = model.getAnimation(raw.animationName, animatable);
		// A new pack clip can introduce a query after this frame's setup.
		if (!hadQueries && parser.needsWorldQueries()) model.setMolangQueries(animatable, model.getCurrentTick());
		if (source == null) return null;
		Animation animation = Animation.copy(source);
		if (raw.loopType != null) animation.loop = raw.loopType;
		return animation;
	}

	/**
	 * Discard every pointer to the previous geometry. DBE plays one clip per
	 * controller. Re-resolve it on the new rig, keeping its clock and loop mode.
	 */
	public void changeRig(IAnimatableModel<T> model, HashMap<String, Pair<IBone, BoneSnapshot>> snapshots) {
		boundBones = null;
		boneSnapshots.clear();
		if (currentAnimationBuilder.getRawAnimationList().isEmpty()) return;
		Animation next = resolve(model, currentAnimationBuilder.getRawAnimationList().get(0));
		boolean queued = !animationQueue.isEmpty();
		animationQueue.clear();
		currentAnimation = queued ? null : next;
		if (next != null) {
			if (queued) animationQueue.add(next);
			else saveSnapshotsForAnimation(next, snapshots);
		}
	}

	// Used to reset the "tick" everytime a new animation starts, a transition
	// starts, or something else of importance happens
	protected double adjustTick(double tick) {
		if (shouldResetTick) {
			if (getAnimationState() == AnimationState.Transitioning) {
				this.tickOffset = tick;
			} else if (getAnimationState() == AnimationState.Running) {
				this.tickOffset = tick;
			}
			shouldResetTick = false;
			return 0;
		} else {
			// assert tick - this.tickOffset >= 0;
			return animationSpeed * Math.max(tick - tickOffset, 0.0D);
		}
	}

	// Resolves the keyframe at the given tick via the timeline's playback cursor
	// and stores it in the queue's reusable point, without any allocation.
	private void setAnimationPointAtTick(VectorKeyFrameList<KeyFrame<IValue>> frameList, double tick,
			boolean isRotation, boolean mirrored, Axis axis, AnimationPointQueue queue) {
		KeyFrameTimeline<KeyFrame<IValue>> timeline = getTimeline(frameList, axis);
		int index = timeline.resolveFrameIndex(tick, queue);
		KeyFrame<IValue> currentFrame = timeline.frameAt(index);
		double startValue = currentFrame.getStartValue().get();
		double endValue = currentFrame.getEndValue().get();

		if (isRotation) {
			if (!(currentFrame.getStartValue() instanceof ConstantValue)) {
				startValue = Math.toRadians(startValue);
				if (axis == Axis.X || axis == Axis.Y) {
					startValue *= -1;
				}
			}
			if (!(currentFrame.getEndValue() instanceof ConstantValue)) {
				endValue = Math.toRadians(endValue);
				if (axis == Axis.X || axis == Axis.Y) {
					endValue *= -1;
				}
			}
		}

		if (mirrored) {
			startValue *= -1;
			endValue *= -1;
		}

		queue.set(currentFrame, timeline.localTick(index, tick), currentFrame.getLength(), startValue, endValue);
	}

	// Value-only variant used by the transition branch, which only needs the start
	// value at tick 0 as the target of the crossfade.
	private double getStartValueAtTick(VectorKeyFrameList<KeyFrame<IValue>> frameList, double tick, boolean isRotation,
			boolean mirrored, Axis axis, AnimationPointQueue cursor) {
		KeyFrameTimeline<KeyFrame<IValue>> timeline = getTimeline(frameList, axis);
		int index = timeline.resolveFrameIndex(tick, cursor);
		KeyFrame<IValue> currentFrame = timeline.frameAt(index);
		double startValue = currentFrame.getStartValue().get();

		if (isRotation && !(currentFrame.getStartValue() instanceof ConstantValue)) {
			startValue = Math.toRadians(startValue);
			if (axis == Axis.X || axis == Axis.Y) {
				startValue *= -1;
			}
		}

		return mirrored ? -startValue : startValue;
	}

	private static KeyFrameTimeline<KeyFrame<IValue>> getTimeline(VectorKeyFrameList<KeyFrame<IValue>> frameList,
			Axis axis) {
		switch (axis) {
		case X:
			return frameList.getXTimeline();
		case Y:
			return frameList.getYTimeline();
		default:
			return frameList.getZTimeline();
		}
	}

	private void resetEventKeyFrames() {
		this.executedKeyFrames.clear();
	}

	public void markNeedsReload() {
		this.needsAnimationReload = true;
	}

	public void clearAnimationCache() {
		this.currentAnimationBuilder = new AnimationBuilder();
	}

	public double getAnimationSpeed() {
		return animationSpeed;
	}

	public void setAnimationSpeed(double animationSpeed) {
		this.animationSpeed = animationSpeed;
	}

	@FunctionalInterface
	public interface ModelFetcher<T> extends Function<IAnimatable, IAnimatableModel<T>> {
	}
}
