package com.dragonblockentities.entity;

import com.dragonblockentities.internal.gecko.core.AnimationState;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.PlayState;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.core.builder.AnimationBuilder;
import com.dragonblockentities.internal.gecko.core.controller.AnimationController;
import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.manager.AnimationData;
import net.minecraft.entity.EntityLivingBase;

/**
 * Local controller and blend state. Only reads synchronized gameplay state.
 * These are private GeckoLib controllers, without a Minecraft client class dependency.
 */
final class FighterPlayback {
    private static final double MAIN_SPEED = 1.1D;
    private final DbeMobEntity mob;
    private boolean renderingApproach, idlePaused;
    private String lastMainAnimation, lastActionAnimation;
    private int lastActionRemaining, lastActionBeat, replyPoseUntil = -1;
    private StrideClips steps;
    private boolean groundStride;
    private int travelTick = -2;
    private double lastTravel, previousTravel;

    FighterPlayback(DbeMobEntity mob) { this.mob = mob; }

    boolean groundStride() { return groundStride; }
    boolean paused() { return idlePaused; }
    boolean approaching() { return renderingApproach; }

    private boolean underBeam() {
        return (mob.getDataWatcher().getWatchableObjectInt(EntitySync.VISUALS) & EntitySync.BEAM) != 0;
    }

    /** Render scope only. Never postpone the server hit or a skill/escape pose. */
    boolean renderApproach(boolean active) {
        boolean previous = renderingApproach;
        renderingApproach = active && "fly_chase".equals(lastMainAnimation) && mob.performingStrike();
        return previous;
    }

    private boolean showingAction() {
        if (renderingApproach || mob.forms.returningToBase() || mob.cruisingRecovery()) return false;
        return mob.isActionLocked() || mob.holdingReplyPose() || "ki_press_throw".equals(mob.getCurrentAction())
                && (mob.getDataWatcher().getWatchableObjectInt(EntitySync.ACTION_ID) & EntitySync.THROW_FOLLOW) != 0;
    }

    private String locomotion(float limb) {
        // Damage reactions are server actions. Vanilla hurtTime also runs on trades.
        if (mob.deathTime > 0) return "death";
        if (underBeam()) return mob.flyingPose() ? "fly_idle" : "idle";
        if (mob.holdingPunchPose()) return "fly_brace";
        if (!mob.onGround && !mob.flyingPose() && !mob.chargingSpiritBomb()
                && !mob.isInWater() && !mob.isOnLadder() && !mob.isRiding()
                && (mob.motionY > .015 || mob.posY - mob.prevPosY > .05 || mob.fallDistance > .2F
                    || "jump".equals(lastMainAnimation))) return "jump";
        if (mob.flyingPose()) {
            if (renderingApproach || mob.steadyGlide()) return "fly_chase";
            if (mob.preparingFlyingPunch()) return "fly_ready";
            double travel = Math.hypot(mob.posX - mob.prevPosX, mob.posZ - mob.prevPosZ);
            double threshold = "fly_fast".equals(lastMainAnimation) ? .10 : .18;
            return travel > threshold ? "fly_fast" : "fly_idle";
        }
        // A remote entity may slide between position packets with zero local motion.
        double travel = Math.hypot(mob.posX - mob.prevPosX, mob.posZ - mob.prevPosZ);
        double speed = travel > .001 && travel <= BipedStride.MAX_STEP + .01
                ? travel : Math.hypot(mob.motionX, mob.motionZ);
        if (travelTick != mob.ticksExisted) {
            previousTravel = travelTick == mob.ticksExisted - 1 ? lastTravel : 0;
            lastTravel = speed;
            travelTick = mob.ticksExisted;
        }
        // A missing packet followed by two ticks of travel is still a walk.
        // Never defer a stance change while casting or entering combat.
        if (steps != null && ("walk".equals(lastMainAnimation) || "run".equals(lastMainAnimation))
                && !mob.isChargingKi() && !mob.isCasting() && !mob.injuryAlert()) {
            if (speed <= .015 && previousTravel > .015) return lastMainAnimation;
            speed = (speed + previousTravel) * .5;
        }
        if (!(limb > .01F || speed > .015D)) return "idle";
        EntityLivingBase chase = mob.getAttackTarget();
        boolean chasing = chase != null && mob.getDistanceToEntity(chase) > 4.0D;
        boolean running = "run".equals(lastMainAnimation);
        return limb > (running ? .31F : .42F) || speed > (running ? .09 : .13) || chasing ? "run" : "walk";
    }

    Animation movementClip(String name, Animation source, float thigh, float shin, float depth) {
        if (steps == null || !name.equals(lastMainAnimation)) return source;
        steps.stride.fit(thigh, shin, depth);
        Animation motion = steps.bind(name, source);
        groundStride = motion != source && !"jump".equals(name);
        return motion;
    }

    private String sampleStride(String anim, float partial) {
        double now = mob.ticksExisted + (double)partial;
        boolean landing = steps != null && "idle".equals(anim) && mob.onGround && steps.stride.landing(now);
        if (!landing && StrideClips.slot(anim) < 0 || mob.isRiding() || mob.flyingPose()) {
            if (steps != null) steps.stride.reset();
            return anim;
        }
        SelectedRoster.Look look = SelectedRoster.get(mob.currentModelKey());
        if (look == null || look.giant() || !look.meleeBank.fighterCombo()) {
            steps = null;
            return anim;
        }
        if (steps == null) steps = new StrideClips();
        double dy = mob.posY - mob.prevPosY;
        steps.stride.sample(now, mob.prevPosX + partial * (mob.posX - mob.prevPosX),
                mob.prevPosY + partial * dy, mob.prevPosZ + partial * (mob.posZ - mob.prevPosZ),
                mob.renderYawOffset, steps.stride.legLength(look.scale[0] * mob.forms.size()), Math.abs(dy) > .001 ? dy : mob.motionY,
                "jump".equals(anim), "run".equals(anim));
        return landing ? "jump" : anim;
    }

    private double movementBlend(String clip) {
        if ("jump".equals(clip)) return 1.25;
        if ("fly_brace".equals(clip) || "battle_stance".equals(clip) || "fly_chase".equals(clip)) return 3;
        if ("fly_ready".equals(clip)) return 2.6;
        return mob.flyingPose() ? 2.5 : 5;
    }

    private <E extends IAnimatable> PlayState mainPredicate(AnimationEvent<E> event) {
        AnimationController<?> controller = event.getController();
        controller.setAnimationSpeed(MAIN_SPEED);
        // While a one-shot action is running the action controller owns the rig.
        // If the locomotion controller keeps writing arm/leg queues, it can
        // overwrite the action and ki_kame ends up with idle arms.
        if (showingAction()) {
            idlePaused = false;
            if (steps != null) steps.stride.reset();
            groundStride = false;
            lastMainAnimation = null;
            return PlayState.STOP;
        }
        String anim = locomotion(event.getLimbSwingAmount());
        // A quiet combat tick (including the gap before/after gathering energy)
        // still faces an opponent. The real action controller always takes priority.
        if (mob.injuryAlert() || mob.isCasting() || mob.isChargingKi() || underBeam()) {
            if ("idle".equals(anim)) anim = "battle_stance";
            else if ("fly_idle".equals(anim)) anim = "fly_brace";
        }
        anim = sampleStride(anim, event.getPartialTick());
        boolean sameStride = steps != null && StrideClips.slot(anim) >= 0 && StrideClips.slot(lastMainAnimation) >= 0;
        boolean changed = !anim.equals(lastMainAnimation);
        if (changed) groundStride = false;
        lastMainAnimation = anim;
        // Keep the logical rest state for transformation recovery. A beam's
        // idle base and all one-shot actions must retain their own timing.
        boolean pause = relaxedPose() && mob.idleDisabled();
        changed |= pause != idlePaused;
        idlePaused = pause;
        if (pause && "idle".equals(anim)) return PlayState.STOP;
        if (changed) {
            controller.transitionLengthTicks = sameStride ? 0 : movementBlend(anim);
            controller.markNeedsReload();
            controller.setAnimation(new AnimationBuilder().loop(anim));
        }
        // Hold the authored hover stance, not the ground bind pose. Let the
        // transition finish before stopping its clock so flight can resume.
        if (pause && controller.getAnimationState() == AnimationState.Running)
            controller.setAnimationSpeed(0);
        return PlayState.CONTINUE;
    }

    /** Only layer relaxed acting over an actual rest clip. A beam can also use idle as its base. */
    boolean relaxedPose() {
        return ("idle".equals(lastMainAnimation) || "fly_idle".equals(lastMainAnimation))
            && !mob.injuryAlert() && !showingAction() && !underBeam() && !mob.isActionLocked() && !mob.isCasting()
                && !mob.isChargingKi() && !mob.isChargeVisualActive() && !mob.preparingFlyingPunch() && !mob.holdingPunchPose()
                && mob.hurtTime == 0 && !mob.isDead && mob.deathTime == 0 && !mob.isRiding();
    }

    private void startClip(AnimationController<?> controller, String action, int remaining,
            boolean thrust, boolean intake) {
        lastActionAnimation = action;
        replyPoseUntil = -1;
        controller.markNeedsReload();
        boolean impact = "grabbed".equals(action) || action.startsWith("hit_") || "stagger".equals(action)
                || action.startsWith("air_slip_") || "air_recover".equals(action);
        boolean slip = "dodge".equals(action) && remaining <= 6;
        boolean quick = thrust || impact || slip || mob.performingStrike() || action.startsWith("kaioken_")
                || action.startsWith("evade_") || "air_dash".equals(action) || "ki_laser".equals(action)
                || "guard".equals(action) || "guard_hit".equals(action);
        boolean exchange = action.startsWith("exchange_");
        boolean press = action.startsWith("ki_press_");
        boolean held = DbeMobEntity.isPressHold(action);
        boolean linked = mob.linkedMeleeClip(action) != null;
        boolean instant = exchange || intake || TimeSkip.ACTION.equals(action) || WolfFang.ACTION.equals(action)
                || "ki_rain".equals(action);

        // A linked pose is authored at the contact boundary. Keep that pose between packets.
        if (linked) controller.transitionLengthTicks = .25;
        else if (press) controller.transitionLengthTicks = held ? 2 : 1;
        else if (instant || "blink_reply".equals(action)) controller.transitionLengthTicks = 0;
        // Give the running stride time to settle into the chamber. The
        // footwork clips account for this blend before the contact tick.
        else if (("rush_jabs".equals(action) || "rush_kick".equals(action))
                && mob.basicMeleeSet() == MeleeBank.FOOTWORK.basicIndex()) controller.transitionLengthTicks = .85;
        else controller.transitionLengthTicks = quick ? .35 : 2;

        double speed;
        if (linked && "recover".equals(action)) speed = 5D / Math.max(1, remaining);
        else if (instant || press) speed = 1D;
        else speed = slip ? 1.45D : mob.timingForAction(action).playback();
        controller.setAnimationSpeed(speed);
        AnimationBuilder builder = new AnimationBuilder();
        if (linked || intake || held || "death".equals(action) || "blink_reply".equals(action)
                || "ki_press_throw".equals(action)) builder.playAndHold(action);
        else if ("ki_focus".equals(action) || "evade_advance".equals(action)) builder.loop(action);
        else builder.playOnce(action);
        controller.setAnimation(builder);
    }

    private <E extends IAnimatable> PlayState actionPredicate(AnimationEvent<E> event) {
        AnimationController<?> controller = event.getController();
        boolean reply = mob.blinkReply() || mob.holdingReplyPose() && !mob.isActionLocked();
        String action = reply ? "blink_reply" : mob.getCurrentAction();
        if ("dash_front".equals(action) && mob.flyingPose()) action = "air_dash";
        if (showingAction() && action != null) {
            // Let the hands reach the muzzle just before the wave spawns, even if
            // the client first saw the windup several ticks after its start.
            boolean thrust = ("ki_galick".equals(action) || "ki_masenko".equals(action)
                    || "ki_burning".equals(action)) && mob.castTimerTicks() <= 2;
            if (thrust) action += "_release";
            // Repeated playOnce requests freeze the clip at its first frame.
            // A reset of the action timer distinguishes successive hits with the same clip.
            int remaining = mob.getDataWatcher().getWatchableObjectInt(EntitySync.ACTION);
            // A miss opens the punish window immediately. Play out the current
            // swing before blending to the six-tick recovery. A hit still interrupts.
            if ("recover".equals(action) && remaining > 6 && !"grab".equals(lastActionAnimation)
                    && DbeMobEntity.strikeClip(lastActionAnimation) && controller.getCurrentAnimation() != null)
                return PlayState.CONTINUE;
            boolean intake = KiAbsorption.ACTION.equals(action);
            // A dropped transition can leave the same action name and a lower
            // countdown even though a different link now owns the pose.
            int beat = mob.actionBeat(action);
            boolean heldGuard = KiBarrier.ACTION.equals(action) && remaining <= KiBarrier.PRESSURE_HOLD;
            if (!action.equals(lastActionAnimation) || beat != lastActionBeat
                    || !intake && !heldGuard && remaining > lastActionRemaining) {
                lastActionBeat = beat;
                startClip(controller, action, remaining, thrust, intake);
            }
            // The server clears its action lock for one tick on each side of
            // the reply. Keep that one render tick in the same moving pose.
            // No extra attack frames or delayed hit checks on the server.
            if (remaining <= 2) {
                String motion = mob.linkedMeleeClip(action);
                if ("pair_link_2".equals(motion) || "pair_link_7".equals(motion)
                        || "pair_reply_2".equals(motion) || "pair_reply_7".equals(motion))
                    replyPoseUntil = mob.ticksExisted + 1;
            }
            lastActionRemaining = remaining;
            return PlayState.CONTINUE;
        }
        if (mob.ticksExisted <= replyPoseUntil && !mob.isActionLocked() && lastActionAnimation != null
                && lastActionAnimation.equals(action) && controller.getCurrentAnimation() != null
                && mob.isEntityAlive() && mob.hurtTime == 0 && !mob.isCasting() && !mob.isChargingKi()
                && !mob.forms.returningToBase() && !renderingApproach) return PlayState.CONTINUE;
        replyPoseUntil = -1;
        lastActionAnimation = null;
        // CN: 动作结束后立刻停止控制器，避免 ki_spiritbomb 这种 loop 动作
        //     停留在最后一帧，把手臂/头部姿态永久留在模型上。
        // EN: Stop the controller immediately after the action; otherwise a looping
        //     clip can leave arm/head bones stuck in the last pose.
        return PlayState.STOP;
    }

    void register(AnimationData data) {
        AnimationController<DbeMobEntity> main = new AnimationController<DbeMobEntity>(mob, "main", 5F, this::mainPredicate);
        main.setAnimationSpeed(MAIN_SPEED);
        data.addAnimationController(main);
        AnimationController<DbeMobEntity> action = new AnimationController<DbeMobEntity>(
            mob, "action", 2F, this::actionPredicate) {
                @Override protected double adjustTick(double tick) {
                    double local = super.adjustTick(tick);
                    if (getAnimationState() != AnimationState.Running) return local;
                    float partial = (float)(tick - Math.floor(tick));
                    if (KiBarrier.ACTION.equals(lastActionAnimation)) {
                        int left = KiBarrier.remaining(mob);
                        if (left > 0) return KiBarrier.poseTick(left, partial);
                    }
                    if (!"ki_rain".equals(lastActionAnimation) || !"ki_rain".equals(mob.getCurrentAction())) return local;
                    // Use the same replicated clock as the palm light. Starting
                    // to track a caster mid-volley must not replay the windup.
                    return KiRain.poseTick(mob, partial);
                }
            };
        action.setAnimationSpeed(1.0D);
        // Blockbench 的 sound keyframe：直接播放动画里写的 DBC 音效 id。
        action.registerSoundListener(event -> {
            if (event != null && event.sound != null && !event.sound.isEmpty()) {
                mob.worldObj.playSoundAtEntity(mob, event.sound, 0.7F, 1.0F);
            }
        });
        // Timing belongs to the server, even with no clients tracking this entity.
        data.addAnimationController(action);
    }
}
