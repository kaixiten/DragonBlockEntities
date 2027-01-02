package com.dragonblockentities.entity;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillCategory;
import com.dragonblockentities.skill.SkillRegistry;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

/**
 * Skill execution and combat AI for {@link DbeMobEntity}.
 *
 * <p>Kept separate from the entity so the roster stays a pure data table. The AI is a simple
 * distance bracketed state machine: pick a ready skill that fits the current range, play its
 * cast animation, release DBE projectiles at the end of the cast, then wait out the
 * cooldown.</p>
 */
public final class SkillExecutor {

    private final DbeMobEntity mob;
    private final SkillCooldowns cooldowns = new SkillCooldowns();
    private GiantCombat stomp;
    private KaiokenAttack kaioken;
    private WolfFang wolfFang;

    boolean usingWolfFang() { return wolfFang != null; }
    private Skill castSkill;
    /** 连发阶段在打的技能（蓄力段结束后 castSkill 已清空，连发还得靠它） */
    private Skill burstSkill;
    private int castTimer;
    private long quickShotFirstUpdate;
    private static final int SNAP_GAP = 3;
    private int extraSnaps, snapSteps;
    private double swayX, swayZ;
    private int shotsLeft;
    private int shotTimer;
    /** 距离越远，两次远程技能之间的间隔越长（参考 Ninjin 的 fireAttackRate）。 */
    private int rangedCooldown;
    /** Remaining ticks of the active beam. */
    private int waveCooldown;
    private DbeKiWave activeWave;
    /** The visual size follows elapsed time. Damage follows the energy actually gathered. */
    private SpiritBomb spirit;
    private float spiritProgress;
    private double spiritHeight;

    // Feed the last partial step through normal collision resolution as well.
    double spiritLift() {
        return MathHelper.clamp_double(spiritHeight - mob.posY, 0, .28D);
    }
    /** 连发扇形的第几发（每次 cast 清零）。 */
    private int burstShotIndex;
    private int decisionTimer = 10;
    private int powerUpTicks;
    /** Cancel a windup or burst when its original target becomes invalid. */
    private EntityLivingBase lockedTarget;
    private Vec3 aim;
    static final int CAST_LEEWAY = 8;
    private KiRain.Channel rain;
    private double rainRise;
    private boolean playerMove, warningVolley, meleeStartup;
    private boolean knee, closingHook;
    private String ender;
    private int enderTell;

    boolean aimCommitted() { return isBusy() && aim != null; }
    double rainStep() { return KiRain.step(rainRise, SkillRegistry.RAIN_WINDUP - castTimer); }
    boolean inPlayerCombo() { return playerMove && burstSkill == SkillRegistry.MELEE_COMBO && isBusy(); }
    boolean castingMelee() {
        return castSkill != null && castSkill.category == SkillCategory.MELEE
                || burstSkill == SkillRegistry.MELEE_COMBO && shotsLeft > 0 && shotTimer <= nextTell();
    }

    private int nextTell() { return shotsLeft == 1 ? enderTell : knee ? 4 : closingHook ? 5 : 3; }

    // Read the last four ticks of movement after contact, then commit before any tell starts.
    private void planEnder() {
        ender = "turn_kick";
        enderTell = 4;
        if (playerMove && lockedTarget instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer)lockedTarget;
            if (mob.air.canHammer(p)) {
                ender = "air_hammer";
                enderTell = 6;
            } else if (PlayerRead.blocking(p)) {
                ender = "power_punch";
                enderTell = 6;
            } else if (mob.footwork.aimY(p) - mob.posY > .32 && p.posY - mob.posY <= 1 && !p.onGround) {
                ender = "uppercut";
                enderTell = 5;
            } else if (mob.duel.read.approaching() && mob.getDistanceToEntity(p) < 1.45) {
                ender = "push_kick";
                enderTell = 5;
            }
        }
    }

    void payForPursuit() {
        mob.ki.pay(SkillRegistry.TELEPORT);
        cooldowns.set(SkillRegistry.TELEPORT.id, SkillRegistry.TELEPORT.cooldownTicks);
    }

    Skill ultimate() {
        Skill original = mob.getProfile().style.ultimate;
        if (original != SkillRegistry.SPIRIT_BOMB && original != SkillRegistry.FULL_WAVE) return original;
        return SpiritBomb.canCast(mob, mob.getAttackTarget()) ? SkillRegistry.SPIRIT_BOMB : SkillRegistry.FULL_WAVE;
    }

    boolean ready(Skill skill) {
        if (skill == null || !cooldowns.ready(skill.id) || skill == SkillRegistry.KI_RAIN && rain != null) return false;
        if (skill == SkillRegistry.SPIRIT_BOMB || skill == SkillRegistry.FULL_WAVE) {
            // Goku's two choices share a slot. Changing form or target cannot reset its cooldown.
            if (skill != ultimate() || !cooldowns.ready(SkillRegistry.SPIRIT_BOMB.id)
                    || !cooldowns.ready(SkillRegistry.FULL_WAVE.id)) return false;
            for (int id : mob.getProfile().skills)
                if (id == SkillRegistry.SPIRIT_BOMB.id || id == SkillRegistry.FULL_WAVE.id) return true;
            return false;
        }
        for (int id : mob.getProfile().skills) if (id == skill.id) return true;
        return false;
    }

    // Autonomous techniques pay once on successful startup. Forced test cards keep their own timing.
    private boolean readyGiant() {
        LookCatalog.Look look = LookCatalog.get(mob.currentModelKey());
        return look != null && look.giant();
    }

    boolean use(Skill skill) {
        if (mob.contest != null) return false;
        EntityLivingBase target = mob.getAttackTarget();
        if (!ready(skill) || !mob.ki.canPay(skill) || isBusy() || isWaveActive()
                || mob.isSkillSuppressed() || !CombatRules.canHit(mob, target)) return false;
        if (target instanceof EntityPlayer && !mob.duel.mayUse((EntityPlayer) target, skill)) return false;
        if (skill == SkillRegistry.AIR_SMASH && !mob.air.canHammer(target)) return false;
        if (skill == SkillRegistry.GRAB && (!mob.grab.canStart(target) || readyGiant())) return false;
        if (skill == SkillRegistry.GIANT_TOSS && (!mob.grab.canToss(target) || !GiantCombat.grounded(mob))) return false;
        if (skill == SkillRegistry.GIANT_STOMP && (!GiantCombat.grounded(mob)
                || !GiantCombat.grounded(target) || mob.isActionLocked())) return false;
        if (skill == SkillRegistry.BROLY_GRAB && !mob.drive.canStart(target)) return false;
        if (skill == SkillRegistry.KAIOKEN_ATTACK && !KaiokenAttack.canStart(mob,target)) return false;
        if (skill == SkillRegistry.WOLF_FANG && !WolfFang.canStart(mob, target)) return false;
        double distance = mob.getDistanceToEntity(target);
        if (distance < skill.minRange || distance > skill.maxRange || !mob.canEntityBeSeen(target)
                || (skill.ultimate() && !mob.ki.canLaunch(distance))) return false;
        if (skill == SkillRegistry.FLIGHT_PUNCH && (rushCooldown > 0 || !mob.air.preparePunch(target))) return false;
        beginCast(skill);
        if (castSkill != skill) return false;
        if (skill == SkillRegistry.FLIGHT_PUNCH) rushCooldown = RUSH_COOLDOWN;
        mob.ki.pay(skill);
        playerMove = target instanceof EntityPlayer;
        if (playerMove && skill == SkillRegistry.QUICK_SHOT) extraSnaps = chooseSnaps((EntityPlayer)target);
        // Brain selection precedes this tick's countdown. Give a three-tick windup
        // three full ticks, including after a jab that landed ten ticks earlier.
        meleeStartup = playerMove && skill.category == SkillCategory.MELEE;
        warningVolley = playerMove && skill == SkillRegistry.KI_BARRAGE && mob.mind.holdsBack();
        mob.duel.started(target, skill);
        return true;
    }

    private boolean windingUpMajor() {
        return playerMove && castSkill != null && castSkill.category == SkillCategory.RANGED
            && castSkill != SkillRegistry.QUICK_SHOT;
    }

    // Only autonomous pressure gets extra shots. Re-evaluate the target before
    // each release and leave at least one bar for a defensive response.
    private int chooseSnaps(EntityPlayer player) {
        int reserve = mob.ki.amount() - CombatKi.BAR;
        PlayerRead read = mob.duel.read;
        if (reserve < CombatKi.cost(SkillRegistry.QUICK_SHOT) || read.approaching()
                || PlayerRead.blocking(player) || mob.mind.holdsBack()) return 0;
        boolean opening = read.recovery() != PlayerRead.Recovery.NONE || read.backingAway() || read.crossing();
        return opening && reserve >= CombatKi.BAR ? 2 : 1;
    }

    private boolean repeatSnap() {
        Skill snap = SkillRegistry.QUICK_SHOT;
        double gap = mob.getDistanceToEntity(lockedTarget);
        if (gap < snap.minRange || gap > snap.maxRange || mob.duel.read.approaching()
                || mob.ki.amount() < CombatKi.BAR + CombatKi.cost(snap) || !mob.ki.canPay(snap)
                || !CombatRules.canHit(mob, lockedTarget)) return false;
        aim = Vec3.createVectorHelper(lockedTarget.posX, lockedTarget.posY + lockedTarget.height * .6, lockedTarget.posZ);
        if (!releaseShot(snap)) return false;
        mob.ki.pay(snap);
        return true;
    }

    void notePlayerBreak(EntityPlayer attacker) {
        if (lockedTarget == attacker && windingUpMajor()) mob.mind.disrupted(attacker);
    }

    // ---- behaviour layer (dash + power up): intrinsic behaviours, not loadout skills ----
    /** Ticks between two gap-closer dashes. */
    private static final int RUSH_COOLDOWN = 70;
    /** Dash window: only close in when the target sits inside [5.5, 14] blocks. */
    private static final float RUSH_MIN_RANGE = 5.5F;
    private static final float RUSH_MAX_RANGE = 14.0F;
    /** Ticks the power-up state lasts once triggered. */
    private static final int POWERUP_DURATION = 200;
    private int rushCooldown;

    public SkillExecutor(DbeMobEntity mob) {
        this.mob = mob;
    }

    public Skill currentCast() {
        return castSkill;
    }

    public boolean isBusy() {
        return castSkill != null || shotsLeft > 0;
    }

    /** True while a launched ki wave is still alive (or its post-fire lock). */
    public boolean isWaveActive() {
        return waveCooldown > 0 || rain != null;
    }

    public double damageMultiplier() {
        return powerUpTicks > 0 ? 1.5D : 1.0D;
    }

    void interruptForHit() {
        cancelCast();
        if (activeWave != null) activeWave.setDead();
        activeWave = null;
        waveCooldown = 0;
        decisionTimer = 6;
    }

    public void cancelCast() {
        if (rain != null) cooldowns.set(SkillRegistry.KI_RAIN.id, SkillRegistry.KI_RAIN.cooldownTicks);
        if (burstSkill == SkillRegistry.KI_RAIN && SkillRegistry.KI_RAIN.animation.equals(mob.getCurrentAction()))
            mob.cancelAction();
        rain = null;
        spirit = null;
        stomp = null;
        if (castSkill == SkillRegistry.GRAB && "grab".equals(mob.getCurrentAction())) mob.cancelAction();
        if (kaioken != null && ("kaioken_attack".equals(mob.getCurrentAction()) || mob.kaiokenWave()))
            mob.cancelAction();
        kaioken = null;
        if (wolfFang != null && WolfFang.ACTION.equals(mob.getCurrentAction())) mob.cancelAction();
        wolfFang = null;
        if (castSkill == SkillRegistry.GRAB || castSkill == SkillRegistry.GIANT_TOSS
                || castSkill == SkillRegistry.BROLY_GRAB) mob.grab.drop();
        // finishCast clears castSkill before the first contact. The burst still
        // owns that contact even though no follow-up shots have been queued yet.
        if (playerMove && lockedTarget instanceof EntityPlayer && burstSkill != null)
            mob.duel.interrupted((EntityPlayer)lockedTarget, burstSkill);
        aim = null;
        playerMove = warningVolley = meleeStartup = false;
        this.lockedTarget = null;
        this.castSkill = null;
        this.burstSkill = null;
        this.shotsLeft = 0;
        this.castTimer = 0;
        this.mob.setCasting(false, -1);
        this.mob.setChargeVisualActive(false);
        this.mob.setCastTimer(0);
    }


    // One decision per world update, shared by the pose and the skill. A burst of
    // catch-up ticks can otherwise send both ends of a quick shot in one frame.
    // Allow an extra tick for jitter. Never add steps when the server is slow.
    boolean advanceCastClock() {
        if (castSkill == null && burstSkill == SkillRegistry.QUICK_SHOT && shotsLeft > 0)
            return quickShotStepDue(SkillRegistry.QUICK_SHOT.castTicks + snapSteps, System.nanoTime() - quickShotFirstUpdate);
        if (castSkill != SkillRegistry.QUICK_SHOT) return true;
        int steps = castSkill.castTicks - castTimer;
        long now = System.nanoTime();
        if (steps == 0) quickShotFirstUpdate = now;
        return quickShotStepDue(steps, now - quickShotFirstUpdate);
    }

    static boolean quickShotStepDue(int steps, long elapsedNanos) {
        return steps < 2 || elapsedNanos >= (steps - 1L) * 50_000_000L;
    }

    // A direct step advances one logical tick. World updates also supply the pose clock.
    public void tick() { tick(true); }

    void tick(boolean advanceCast) {
        tickCooldowns();
        if (mob.ki.charging()) return;
        if (mob.isSkillSuppressed() || mob.reaction.occupied() || lostTarget()) {
            if (isBusy()) abort();
            return;
        }
        // Stardust Burst needs room to spread. Voluntarily drop the channel
        // before the next shot, without imposing the hit recovery animation.
        if (burstSkill == SkillRegistry.KI_RAIN && lockedTarget != null
                && mob.getDistanceSqToEntity(lockedTarget) < burstSkill.minRange * burstSkill.minRange) {
            cancelCast();
            decisionTimer = 0;
            return;
        }
        // Keep cooldowns, death, interruptions and target validation live even
        // while a fast-forwarded update is waiting for the next visible pose.
        if (!advanceCast && burstSkill == SkillRegistry.QUICK_SHOT) return;
        if (meleeStartup) {
            meleeStartup = false;
            return;
        }
        if (wolfFang != null) {
            boolean connected = wolfFang.advance(mob, lockedTarget, castSkill.castTicks - castTimer + 1);
            if (wolfFang == null) return; // interrupted inside a victim callback
            if (!connected) abort();
            else if (--castTimer == 0 || !lockedTarget.isEntityAlive()) finishContacts();
            else mob.setCastTimer(castTimer);
            return;
        }
        if (kaioken != null) {
            tickKaioken();
            return;
        }
        if (castSkill != null && castSkill.category == SkillCategory.RANGED) updateTelegraph();
        // A completed cast can arm a burst, but never fires its second shot in the same tick.
        if (castSkill != null && castTimer > 0) tickWindup();
        else if (shotsLeft > 0 && burstSkill != null) tickBurst();
        else chooseNextMove();
    }

    private void tickCooldowns() {
        if (powerUpTicks > 0) powerUpTicks--;
        if (waveCooldown > 0 && --waveCooldown == 0) {
            activeWave = null;
            if (!mob.reaction.occupied()) {
                mob.cancelAction();
                mob.startAction("recover", 8);
            }
        }
        if (rangedCooldown > 0) rangedCooldown--;
        if (rushCooldown > 0) rushCooldown--;
        cooldowns.tick();
    }

    private boolean lostTarget() {
        if (!isBusy() || kaioken != null) return false;
        // The final palm deliberately sends the opponent out of range. No
        // further contacts are possible while returning to guard.
        if (wolfFang != null && wolfFang.recovering()) return false;
        Skill active = castSkill != null ? castSkill : burstSkill;
        EntityLivingBase target = mob.getAttackTarget();
        // Range-based disengagement for Stardust Burst is handled separately.
        // Closing in does not interrupt other committed attacks.
        return active == null || target != lockedTarget || target == null || !target.isEntityAlive()
                || active == SkillRegistry.KI_RAIN && (!mob.isActionLocked()
                    || !active.animation.equals(mob.getCurrentAction()))
                || active == SkillRegistry.SPIRIT_BOMB && !SpiritBomb.canCast(mob, target)
                || (!CombatRules.canHit(mob, target))
                || mob.getDistanceToEntity(target) > active.maxRange + CAST_LEEWAY || !mob.canEntityBeSeen(target);
    }

    private void tickKaioken() {
        if (!kaioken.canContinue(lockedTarget)) {
            abort();
            return;
        }
        if (castSkill == SkillRegistry.KAIOKEN_ATTACK) {
            int remaining = kaioken.tick(lockedTarget,castSkill.castTicks-castTimer+1);
            if (kaioken == null) return; // interrupted inside a contact callback
            if (remaining < 0) abort();
            else if (remaining == 0) beginKaiokenWave();
            else mob.setCastTimer(castTimer = remaining);
        } else {
            if (castTimer >= 4) aim = kaioken.aimWave(lockedTarget);
            if (--castTimer <= 0) finishCast();
            else mob.setCastTimer(castTimer);
        }
    }

    private void updateTelegraph() {
        int elapsed = castSkill.castTicks - castTimer;
        if (elapsed >= castSkill.chargeDelay() && !mob.isChargeVisualActive()) mob.setChargeVisualActive(true);
        // Keep the telegraph for heavy shots. A barrage aims at each hand release.
        if ((playerMove || castSkill == SkillRegistry.KI_RAIN) && aim == null && castSkill.lockAim(castTimer))
            aim = Vec3.createVectorHelper(lockedTarget.posX, lockedTarget.posY + lockedTarget.height * .6, lockedTarget.posZ);
        if (castSkill == SkillRegistry.KI_RAIN && aim != null) KiRain.angle(mob, aim);
    }

    private void tickWindup() {
        if (castSkill == SkillRegistry.BROLY_GRAB) {
            tickBrolyGrab();
            return;
        }
        if (castSkill == SkillRegistry.SPIRIT_BOMB && gatherOrRelease()) return;
        if (castSkill.category == SkillCategory.MELEE && !advanceMelee()) {
            abort();
            return;
        }
        if (--castTimer <= 0) {
            finishCast();
        } else {
            mob.setCastTimer(castTimer);
        }
    }

    // All damage was resolved at the authored contacts, not on cast expiry.
    private void finishContacts() {
        wolfFang = null;
        castSkill = burstSkill = null;
        lockedTarget = null;
        playerMove = false;
        castTimer = 0;
        mob.setCastTimer(0);
        mob.setCasting(false, -1);
    }

    private void tickBrolyGrab() {
        BrolyGrab.Step step = mob.drive.advance(lockedTarget, castSkill.castTicks - castTimer + 1);
        if (step == BrolyGrab.Step.MISSED) abort();
        else if (step == BrolyGrab.Step.FINISHED) {
            finishContacts();
        } else if (--castTimer <= 0) abort();
        else mob.setCastTimer(castTimer);
    }

    /** Returns true if an approaching foe forced an early release. */
    private boolean gatherOrRelease() {
        EntityLivingBase target = mob.getAttackTarget();
        if (!playerMove && target != null && target.isEntityAlive() && mob.getDistanceToEntity(target) <= 3.0F
                && castTimer < castSkill.castTicks - 20) {
            finishCast();
            return true;
        }
        spirit.gather(mob, lockedTarget);
        return false;
    }

    private boolean advanceMelee() {
        if (castSkill == SkillRegistry.DRUNKEN_FIST && lockedTarget != null) {
            if (castTimer >= 6 && mob.onGround && EscapeRoute.safeStep(mob, swayX, 0, swayZ, true)) {
                mob.moveInFlight(swayX, -.001, swayZ);
            } else if (castTimer == 5) {
                mob.cancelAction();
                if (!mob.startAction("cross_punch", 14)) return false;
                mob.commitStrike(lockedTarget);
            }
        }
        if (playerMove && (castSkill == SkillRegistry.FLIGHT_PUNCH || castSkill == SkillRegistry.MELEE_COMBO
                || castSkill == SkillRegistry.MELEE_HEAVY || castSkill == SkillRegistry.PUSH_KICK
                || castSkill == SkillRegistry.UPPERCUT || castSkill == SkillRegistry.SWEEP))
            mob.followSkillStrike(lockedTarget, castTimer);
        if (castSkill == SkillRegistry.FLIGHT_PUNCH && !mob.air.punchStep(lockedTarget, castSkill.castTicks - castTimer))
            return false;
        if (castSkill == SkillRegistry.GIANT_STOMP)
            return stomp != null && stomp.tick(mob, castSkill.castTicks - castTimer + 1, damageMultiplier());
        if (castSkill == SkillRegistry.GRAB || castSkill == SkillRegistry.GIANT_TOSS)
            return mob.grab.advance(lockedTarget, castSkill.castTicks - castTimer + 1);
        if (castTimer == 2) CombatSounds.swing(mob, false);
        return true;
    }

    private void tickBurst() {
        if (rain != null) {
            // Emitting is one action, not a succession of windups. In particular
            // do not restart the pose, charge cue or release stamp every tick.
            boolean fired = releaseShot(burstSkill);
            if (rain == null) return; // a spawn hook interrupted the caster
            if (fired) mob.markKiRelease(burstSkill);
            if (--shotsLeft == 0) {
                cooldowns.set(burstSkill.id, burstSkill.cooldownTicks);
                rain = null;
                lockedTarget = null;
                burstSkill = null;
                aim = null;
            }
            return;
        }
        if (burstSkill == SkillRegistry.QUICK_SHOT) {
            snapSteps++;
            if (--shotTimer <= 0) {
                shotsLeft = repeatSnap() ? shotsLeft - 1 : 0;
                shotTimer = SNAP_GAP;
                if (shotsLeft == 0) { burstSkill = null; lockedTarget = null; }
            }
            return;
        }
        shotTimer--;
        if (burstSkill == SkillRegistry.MELEE_COMBO && !advanceCombo()) {
            abort();
            return;
        }
        if (shotTimer == 1 && burstSkill.category == SkillCategory.MELEE) CombatSounds.swing(mob, false);
        if (shotTimer <= 0) {
            if (burstSkill.category == SkillCategory.MELEE) {
                if (!meleeStrike(burstSkill)) return;
            } else if (releaseShot(burstSkill)) {
                mob.markKiRelease(burstSkill);
            }
            shotsLeft--;
            shotTimer = Math.max(1, burstSkill.shotInterval);
            if (shotsLeft <= 0) { burstSkill = null; lockedTarget = null; }
        }
    }

    private boolean advanceCombo() {
        // Each follow-up has its own windup and a fixed line of attack. The
        // player can leave the hit zone after seeing the shoulder or hip turn.
        if (playerMove && shotsLeft == 2 && !knee && shotTimer == 5)
            closingHook = mob.getDistanceToEntity(lockedTarget) > 1.55;
        if (shotsLeft == 1 && shotTimer == 6) planEnder();
        if (shotTimer == nextTell()) {
            boolean last = shotsLeft == 1;
            String clip = last ? ender : knee ? "air_knee" : closingHook ? "burst_hook" : "body_hook";
            int duration = last ? enderTell + 8 : 8;
            if (playerMove && !mob.prepareFollowUp(lockedTarget, !last && !knee)) return false;
            if (!mob.startAction(clip, duration)) return false;
            if (!last && knee) mob.stepIntoKnee(lockedTarget);
            mob.commitStrike(lockedTarget);
        }
        if (playerMove && shotTimer < nextTell()
                && !"air_hammer".equals(mob.getCurrentAction())) mob.followSkillStrike(lockedTarget, shotTimer);
        if (playerMove && shotsLeft == 2 && !knee
                && shotTimer > 0 && shotTimer <= (closingHook ? 4 : 3)
                && !mob.stepIntoHook(lockedTarget, closingHook, shotTimer)) return false;
        return true;
    }

    private void chooseNextMove() {
        if (mob.isActionLocked() || isWaveActive() || mob.reaction.underBeam()) return;
        if (mob.brain().state()==NpcBrain.State.SUPPORT) return;
        if (mob.getProfile().role.ordinary()) return;
        EntityLivingBase foe = mob.getAttackTarget();
        if (foe instanceof EntityPlayer) {
            double gap = mob.getDistanceToEntity(foe);
            NpcBrain.State state = mob.brain().state();
            // The previous action can expire between brain.tick() and this tick.
            // Re-evaluate the shot before spending the same opening on movement.
            boolean approaching = state == NpcBrain.State.CHASE || state == NpcBrain.State.FLY;
            if (approaching && mob.pursuit.chasingRunner(foe)) return;
            if ((state == NpcBrain.State.RANGED || approaching) && canQuickShot(foe, gap)
                    && use(SkillRegistry.QUICK_SHOT)) {
                mob.duel.read.pressed();
                return;
            }
            if (approaching && wantsIntercept(foe, gap) && tryRush(gap, foe, false)) return;
            // The final recovery tick may clear the lock after the brain's decision.
            // Commit the punch here before the ordinary rush consumes its cooldown.
            if (approaching && tryFlightPunch(foe, gap)) {
                meleeStartup = false; // this tick's windup countdown has already passed
                return;
            }
        }
        // The brain has already committed to a firing lane or a refill.
        // Don't wait for the next periodic scan to act on that decision.
        NpcBrain.State plan = mob.brain().state();
        if (plan == NpcBrain.State.RANGED || plan == NpcBrain.State.CHARGE
                || mob.ki.ultimateReady() || --decisionTimer <= 0) {
            decisionTimer = 6;
            decide();
        } else if (rushCooldown == 0 && mob.air.active() && mob.brain().state() == NpcBrain.State.FLY
                && !mob.ki.ultimateReady()) {
            // The aerial approach can cross the whole burst window in six ticks.
            // Check only movement here, never advance the ranged decision clock.
            EntityLivingBase target = mob.getAttackTarget();
            if (target instanceof EntityPlayer && mob.duel.open((EntityPlayer)target)) {
                double gap = mob.getDistanceToEntity(target);
                if (mob.mind.wantsRush(gap)) tryRush(gap, target, false);
            }
        }
    }

    private void abort() {
        boolean recovery = playerMove && !mob.reaction.occupied();
        cancelCast();
        mob.cancelAction();
        if (recovery) mob.startAction("recover", 14);
        decisionTimer = 4;
    }

    boolean tryMelee(EntityLivingBase target) {
        if (mob.isSkillSuppressed() || isBusy() || isWaveActive() || !CombatRules.canHit(mob, target)) return false;
        return mob.duel.melee(target);
    }

    boolean rangedReady() { return rangedCooldown == 0 && !isBusy() && !isWaveActive(); }

    boolean coverShot(EntityPlayer target) {
        if(rangedCooldown>0 || target!=mob.getAttackTarget() || mob.reaction.underBeam()) return false;
        return use(SkillRegistry.QUICK_SHOT) || use(SkillRegistry.KI_BARRAGE);
    }

    boolean canQuickShot(EntityLivingBase target, double distance) {
        return rangedCooldown == 0 && !mob.isActionLocked() && !mob.isSkillSuppressed()
                && !isBusy() && !isWaveActive() && !mob.reaction.occupied() && !mob.reaction.holdingGround()
                && mob.scriptedMode() == 0 && mob.duel.quickShot(target, distance);
    }

    boolean tryFlightPunch(EntityLivingBase target, double gap) {
        if (mob.pursuit.inFlightApproach(target)) return false;
        Skill punch = SkillRegistry.FLIGHT_PUNCH;
        if (!(target instanceof EntityPlayer) || !mob.air.active() || gap < punch.minRange || gap > punch.maxRange
                || rushCooldown > 0 || mob.isActionLocked() || mob.scriptedMode() != 0 || mob.reaction.occupied()
                || target.hurtTime > 0 || mob.duel.closingIn() || mob.duel.read.crossing() || mob.pursuit.starting(target)
                || !mob.mind.wantsPursuit() || PlayerRead.blocking((EntityPlayer)target)) return false;
        return use(punch);
    }

    boolean tryDrive(EntityLivingBase target, double gap) {
        if (mob.getProfile().role.ordinary() || mob.air.active()) return false;
        if (!(target instanceof EntityPlayer) || gap < 2.35 || gap > 3.8 || rushCooldown > 0
                || mob.isActionLocked() || mob.isSkillSuppressed() || isBusy() || isWaveActive()
                || mob.scriptedMode() != 0 || mob.reaction.occupied() || mob.reaction.holdingGround()
                || !mob.duel.driveOpening((EntityPlayer)target)
                || !mob.startDrivePunch((EntityPlayer)target)) return false;
        rushCooldown = RUSH_COOLDOWN;
        return true;
    }

    boolean wantsIntercept(EntityLivingBase target, double distance) {
        return target instanceof EntityPlayer && rushCooldown == 0 && (mob.onGround || mob.air.active())
            && !mob.reaction.occupied() && !mob.reaction.holdingGround() && mob.scriptedMode() == 0
            && !mob.isActionLocked() && !isBusy() && !isWaveActive()
            && mob.duel.open((EntityPlayer)target) && mob.duel.read.pressure(distance);
    }

    boolean liningUp(EntityLivingBase target, double distance) {
        return rangedCooldown == 0 && !mob.isActionLocked() && !mob.isSkillSuppressed()
            && mob.duel.aim(target, distance) != null;
    }

    private void decide() {
        NpcBrain.State state = mob.brain().state();
        if (state != NpcBrain.State.CHASE && state != NpcBrain.State.FLY
                && state != NpcBrain.State.CHARGE && state != NpcBrain.State.RANGED) return;
        EntityLivingBase target = mob.getAttackTarget();
        if (!CombatRules.canHit(mob, target) || !mob.canEntityBeSeen(target)) return;
        double dist = mob.getDistanceToEntity(target);
        if (dist > 64) return;
        // Give the opponent two seconds to react to the aura before spending all five bars.
        if (dist >= 16 && mob.ki.showingPower()) return;
        if ((state == NpcBrain.State.CHASE || state == NpcBrain.State.FLY)
                && mob.pursuit.speed(target) > .55 && mob.mind.wantsPursuit() && !mob.mind.holdsBack()) return;
        // Reaching a Titan's surface takes priority over starting a charge
        // at the (often much larger) distance to its centre.
        if (state == NpcBrain.State.FLY && TitanBattle.match(mob, target) && TitanBattle.qualifies(mob)) {
            if (TitanBattle.reach(mob, target) >= 14 && rangedCooldown == 0) {
                Skill shot = mob.duel.ranged(target, dist);
                if (shot != null && mob.ki.canPay(shot)) use(shot);
            }
            return;
        }
        if (mob.ki.tryCharge(target, dist) || state == NpcBrain.State.CHARGE && !mob.ki.ultimateReady()) return;
        boolean player = target instanceof EntityPlayer;
        if (player && !mob.duel.open((EntityPlayer)target)) return;
        Skill choice = rangedCooldown == 0 ? mob.duel.ranged(target, dist) : null;
        if (choice != null && use(choice)) return;
        if (state == NpcBrain.State.RANGED || mob.ki.ultimateReady() || mob.mind.holdsBack()) return;
        // Offensive blinks stay exclusive to NPC duels. Keep the last bar for defense.
        if (!player && mob.mind.mood() == CombatMind.Mood.DESPERATE && mob.getProfile().canTeleport
                && mob.getHealth() < mob.getMaxHealth() * .40F && dist >= 5 && dist <= 24
                && mob.ki.amount() >= 2 * CombatKi.BAR && use(SkillRegistry.TELEPORT)) return;
        if (mob.mind.wantsRush(dist)) tryRush(dist, target, false);
    }

    public void cast(Skill skill) {
        if ((mob.getProfile().role.ordinary() || mob.getProfile().role == CombatRole.ROSHI)
                && !ready(skill)) return;
        if (mob.contest != null) return;
        if (skill == null) return;
        if (skill == SkillRegistry.KAIOKEN_ATTACK || skill == SkillRegistry.WOLF_FANG
                || skill == SkillRegistry.GIANT_TOSS || skill == SkillRegistry.GIANT_STOMP
                || skill == SkillRegistry.GRAB || skill == SkillRegistry.BROLY_GRAB || skill == SkillRegistry.FLIGHT_PUNCH
                || skill.ultimate()) use(skill);
        else beginCast(skill);
    }

    private void beginCast(Skill skill) {
        if (skill == null || mob.worldObj.isRemote || mob.grab.held()
                || isBusy() || isWaveActive() || mob.reaction.occupied()) return;
        if (skill == SkillRegistry.SPIRIT_BOMB && !SpiritBomb.canCast(mob, mob.getAttackTarget())) return;
        if (skill == SkillRegistry.KI_RAIN && !ready(skill)) return;
        playerMove = warningVolley = meleeStartup = false;
        aim = null;
        this.lockedTarget = mob.getAttackTarget();
        this.castSkill = skill;
        this.burstSkill = skill;
        this.castTimer = Math.max(1, skill.castTicks);
        extraSnaps = snapSteps = 0;
        // 连发不在蓄力阶段打：蓄力走完（finishCast）才打第一发，剩下的交给 tick() 的发射段
        this.shotsLeft = 0;
        this.burstShotIndex = 0;
        this.closingHook = false;
        this.shotTimer = Math.max(1, skill.shotInterval);
        if (skill == SkillRegistry.SPIRIT_BOMB) {
            spirit = new SpiritBomb();
            this.spiritHeight = mob.posY + 4.5D;
        }
        // CN: 先确认动作能启动，再写冷却；启动失败不能白白吃冷却。
        // CN: 如果当前还卡在近战连段动作里，先让位给气功动作，避免“有蓄力无动作”。
        // EN: Let a ki cast interrupt a lingering melee action instead of aborting silently.
        String current = mob.getCurrentAction();
        if (mob.isActionLocked() && ("combo1".equals(current) || "combo2".equals(current))) {
            mob.cancelAction();
        }
        // 动作动画没抢到（上一段动作还没结束）就不要进入蓄力，
        // 否则会站着播待机动作却已经开始读气功。
        // A player-facing melee cast skips its first countdown tick (meleeStartup).
        // Keep the throw's post-release rotation on the same clock as its last spin.
        int startup = (skill == SkillRegistry.KAIOKEN_ATTACK || skill == SkillRegistry.WOLF_FANG
                || skill == SkillRegistry.GIANT_TOSS || skill == SkillRegistry.GIANT_STOMP
                || skill == SkillRegistry.GRAB || skill == SkillRegistry.BROLY_GRAB)
                && lockedTarget instanceof EntityPlayer ? 1 : 0;
        if (!mob.startAction(skill.animation, Math.max(1, skill.animTicks + startup))) {
            cancelCast();
            return;
        }
        if (skill == SkillRegistry.KI_RAIN) rainRise = KiRain.rise(mob, lockedTarget);
        if (skill.category == SkillCategory.MELEE && lockedTarget != null) {
            if (skill == SkillRegistry.WOLF_FANG) wolfFang = new WolfFang();
            else mob.commitStrike(lockedTarget);
            if (skill == SkillRegistry.GRAB || skill == SkillRegistry.GIANT_TOSS) mob.grab.begin();
            if (skill == SkillRegistry.DRUNKEN_FIST) {
                double x = lockedTarget.posX - mob.posX, z = lockedTarget.posZ - mob.posZ;
                double scale = (mob.getRNG().nextBoolean() ? .14 : -.14) / Math.max(.1, Math.hypot(x, z));
                swayX = z * scale;
                swayZ = -x * scale;
            }
            if (skill == SkillRegistry.GIANT_STOMP) stomp = new GiantCombat(mob);
            if (skill == SkillRegistry.BROLY_GRAB) mob.drive.begin();
            if (skill == SkillRegistry.KAIOKEN_ATTACK) kaioken = new KaiokenAttack(mob);
            if (lockedTarget instanceof EntityPlayer) mob.resetJab();
        }
        cooldowns.set(skill.id, skill.cooldownTicks);
        mob.setCasting(true, skill.id);
        mob.setChargeVisualActive(skill.category == SkillCategory.RANGED && skill.chargeDelay() == 0);
        if (skill.category == SkillCategory.RANGED) {
            // 40 tick 起步，20 格外约 80 tick，再加 0~20 随机错开。
            rangedCooldown = 40 + (int) Math.min(60.0D, mob.getDistanceToEntity(mob.getAttackTarget() == null ? mob : mob.getAttackTarget()) * 2.0D)
                + mob.getRNG().nextInt(21);
            if (skill == SkillRegistry.SPIRIT_BOMB) {
                rangedCooldown += 80;
            }
        }
        // 蓄力进度：客户端按"剩余 tick / castTicks"算球的大小，所以剩余 tick 必须同步过去
        mob.setCastTimer(this.castTimer);
        if (skill == SkillRegistry.MELEE_HEAVY && lockedTarget instanceof DbeMobEntity)
            ((DbeMobEntity)lockedTarget).reaction.heavyTell(mob);
        if (skill.category == SkillCategory.RANGED) {
            // Each client follows the synced cast so interrupted charge audio stops with this NPC.
            DbeLog.debug("charge: {} ({}t) dist={}", skill.name, Integer.valueOf(skill.castTicks),
                Double.valueOf(mob.getAttackTarget() == null ? 0.0D
                    : mob.getDistanceToEntity(mob.getAttackTarget())));
        } else if (!skill.isSelf() && skill.sound != null && skill.sound.length() > 0) {
            mob.worldObj.playSoundAtEntity(mob, skill.sound, 0.7F, 1.0F);
        }
    }

    // The rush already paid. Switch the synced skill so the regular two-hand
    // charge, sound, collision and channel use Goku's Kamehameha profile.
    private void beginKaiokenWave() {
        Skill wave = SkillRegistry.KI_WAVE;
        mob.cancelAction();
        if (!mob.startAction("kaioken_kame", KaiokenAttack.CHARGE_TICKS + wave.animTicks - wave.castTicks + 1)) {
            abort();
            return;
        }
        aim = null;
        castSkill = wave;
        castTimer = KaiokenAttack.CHARGE_TICKS;
        mob.setCastTimer(castTimer);
        mob.setCasting(true, wave.id);
        mob.setChargeVisualActive(true);
    }

    private void finishCast() {
        Skill skill = castSkill;
        if (skill == SkillRegistry.SPIRIT_BOMB) {
            if (spirit == null || !SpiritBomb.canCast(mob, lockedTarget)) { abort(); return; }
            // Keep the early-release orb visible. This floor adds no damage.
            float progress = 1.0F - (float) castTimer / Math.max(1, skill.castTicks);
            spiritProgress = Math.max(0.15F, Math.min(1.0F, progress));
        }
        castSkill = null;
        mob.setCasting(false, -1);
        mob.setChargeVisualActive(false);
        mob.setCastTimer(0);
        if (skill == null) return;
        if (skill.isSelf()) {
            lockedTarget = null;
            applySelfBuff(skill);
            burstSkill = null;
            return;
        }
        // 蓄力段结束 = 动画里"前推发射"的那一帧：这里打第一发
        boolean fired = false;
        if (skill == SkillRegistry.GIANT_STOMP) {
            stomp = null; // the travelling wave already resolved its own contacts
        } else if (skill == SkillRegistry.GRAB || skill == SkillRegistry.GIANT_TOSS) {
            mob.grab.release(lockedTarget, skill.damageScale * damageMultiplier());
        } else if (skill.category == SkillCategory.MELEE) {
            if (!meleeStrike(skill)) return;
        } else {
            fired = releaseShot(skill);
            if (skill == SkillRegistry.KI_RAIN && rain == null) {
                cancelCast();
                return;
            }
            spirit = null;
            kaioken = null;
        }
        // Ordinary volleys keep their skill-defined count. The short harassment
        // follow-ups fit inside the original nineteen-tick hand animation.
        if (skill == SkillRegistry.MELEE_COMBO)
            knee = playerMove && mob.air.active() && mob.getDistanceToEntity(lockedTarget) <= 1.5;
        shotsLeft = Math.max(0, skill.shots - 1);
        shotTimer = Math.max(1, skill.shotInterval);
        if (skill == SkillRegistry.QUICK_SHOT && fired) {
            shotsLeft = extraSnaps;
            shotTimer = SNAP_GAP;
        }
        if (shotsLeft == 0) { burstSkill = null; lockedTarget = null; }
        if (skill.category == SkillCategory.RANGED) {
            // CN: 从真正发射这一刻开始算长冷却，避免上一发还在飞就接下一发。
            // EN: Start the long cooldown at release, not at cast start.
            EntityLivingBase t = mob.getAttackTarget();
            int dist = t == null ? 0 : (int) mob.getDistanceToEntity(t);
            int delay = 42 + Math.min(30, dist) + mob.getRNG().nextInt(16);
            rangedCooldown = Math.max(rangedCooldown, playerMove ? delay : mob.mind.volleyDelay(delay));
            if (skill == SkillRegistry.SPIRIT_BOMB) {
                rangedCooldown += 100;
            }
        }
        if (skill == SkillRegistry.SPIRIT_BOMB) {
            // 元气弹的蓄力动作是 300 tick 的循环；提前/正常发射后必须立刻结束，
            // 否则 NPC 会落地后一直播蓄力动作。
            mob.cancelAction();
            mob.startAction("ki_press_throw", 12);
            // 发射后先在空中飞一会，不要立刻掉下去。
            mob.recoverSpiritBomb(50);
        } else if (skill.category == SkillCategory.RANGED && !mob.onGround) {
            // CN: 只有远距离空中施法才给轻微悬停；地面施法不再触发“跳一下”。
            // EN: Only airborne long-range casts get hover; ground casts must not hop.
            EntityLivingBase t = mob.getAttackTarget();
            if (t != null && mob.getDistanceToEntity(t) > 10.0D) {
                mob.startSpiritHover(40);
            }
        }
        // The Spirit Bomb changes clips on release. Stamp the throwing clip,
        // never the discarded charge, and only after a successful world spawn.
        if (fired) mob.markKiRelease(skill);
    }
    private void applySelfBuff(Skill skill) {
        if (skill == SkillRegistry.TELEPORT) { // zanzoken
            mob.teleportBehindTarget();
        }
    }

    // ---------------------------------------------------------------- behaviour layer

    /** Scripted test-card power-up. Autonomous combat uses CombatKi. */
    public void triggerPowerUp() {
        triggerPowerUp(true);
    }

    /**
     * CN: 触发爆气。
     *
     * @param playAnimation true = 播 aura_burst 一次性动作并清寻路（独立爆气时用）；
     *                      false = 只起光环和加成，不抢动作通道（蓄力期间叠加爆气时用，
     *                      否则 aura_burst 会把正在播的气功蓄力动画顶掉）。
     */
    public void triggerPowerUp(boolean playAnimation) {
        powerUpTicks = POWERUP_DURATION;
        mob.auraBurst(40);
        mob.worldObj.playSoundAtEntity(mob, "jinryuudragonbc:DBC3.force", 0.5F, 0.9F);
        if (!playAnimation) {
            return;
        }
        mob.motionX = 0.0D;
        mob.motionZ = 0.0D;
        mob.getNavigator().clearPathEntity();
        mob.startAction("aura_burst", 34);
    }

    // Launch pursuit and ordinary dashes consume the same movement cooldown.
    boolean startPursuitDash(String clip) {
        return mob.air.active() && beginDash(clip);
    }

    boolean startReadDash() {
        return (mob.air.active() || mob.onGround) && beginDash("flank_dash");
    }

    private boolean beginDash(String clip) {
        if (rushCooldown > 0 || isBusy() || isWaveActive()
                || !mob.startAction(clip, 7)) return false;
        rushCooldown = RUSH_COOLDOWN;
        mob.soundRush(false);
        return true;
    }

    /** Dash as a gap closer: hop forward when the target sits in the rush window. */
    boolean tryRush(double dist, EntityLivingBase target, boolean pursuit) {
        if (mob.getProfile().role.ordinary()) return false;
        if (!pursuit && (mob.pursuit.movedThisTick() || mob.pursuit.speed(target) > .55
                || mob.pursuit.starting(target) && !wantsIntercept(target,dist))) return false;
        if (rushCooldown > 0 || target instanceof EntityPlayer && mob.duel.read.approaching()) return false;
        if (mob.isActionLocked() || !mob.canEntityBeSeen(target)) return false;
        // Never spend a forward dash on the floor directly below a high target.
        if (!pursuit && mob.duel.aboveGroundReach(target)) return false;
        boolean intercept = !pursuit && wantsIntercept(target, dist);
        if (dist < (pursuit || intercept ? 3.3 : RUSH_MIN_RANGE) || dist > RUSH_MAX_RANGE) return false;
        if (mob.air.active()) {
            if (!mob.air.rush(target, dist, intercept)) return false;
            if (intercept) mob.duel.intercepted();
            rushCooldown = RUSH_COOLDOWN;
            mob.soundRush(false);
            return true;
        }
        if (!mob.onGround) return false;
        double dx = target.posX - mob.posX;
        double dz = target.posZ - mob.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len <= 1.6D) return false;
        mob.startDashFront(intercept);
        if (mob.scriptedMode() != 2) return false;
        rushCooldown = RUSH_COOLDOWN;
        if (intercept) mob.duel.intercepted();
        mob.soundRush(false);
        return true;
    }

    /** Melee delivery: a real contact hit through the standard mob damage chain (no ki projectile). */
    private boolean meleeStrike(Skill skill) {
        EntityLivingBase target = mob.getAttackTarget();
        boolean hammer = skill == SkillRegistry.AIR_SMASH || "air_hammer".equals(mob.getCurrentAction());
        boolean inReach = mob.canLandStrike(target) && (!hammer || mob.air.canHammer(target));
        if (!inReach) {
            if (!playerMove) return true;
            mob.missedStrike(target);
            abort();
            return false;
        }
        double attack = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        float dmg = (float) (attack * skill.damageScale * damageMultiplier());
        boolean finisher = skill.id == SkillRegistry.MELEE_COMBO.id && shotsLeft == 1;
        double before = target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer) target) : target.getHealth();
        // The middle hit can be a hook or a knee. The stage, not its animation,
        // determines whether it can interrupt a player or start a launch.
        HitResponse.Strike strike = new HitResponse.Strike(mob, target, skill == SkillRegistry.MELEE_COMBO && !finisher);
        boolean hit = strike.melee(target, finisher ? dmg * 1.6F : dmg);
        double after = target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer) target) : target.getHealth();
        if (after < before) {
            if (!strike.blocked && playerMove) {
                mob.mind.connected(target);
                // Recovery overlaps the descent. Keep the regular penalty for
                // a missed/blocked rush and leave technique cooldowns alone.
                if (skill == SkillRegistry.FLIGHT_PUNCH && target instanceof EntityPlayer)
                    mob.duel.shortenRecovery((EntityPlayer)target, 13);
                if (skill == SkillRegistry.MELEE_COMBO && !finisher && !strike.resisted)
                    mob.footwork.start((EntityPlayer) target, shotsLeft == 2 ? 6 : 5);
            }
            boolean strong = finisher || skill.shots == 1;
            float height = skill == SkillRegistry.SWEEP ? .24F : "push_kick".equals(mob.getCurrentAction()) ? .51F
                    : skill == SkillRegistry.UPPERCUT || skill == SkillRegistry.AIR_SMASH || finisher ? .85F
                    : skill == SkillRegistry.MELEE_COMBO && shotsLeft == 2 ? .64F : .72F;
            byte kind = strike.blocked ? DbeKiImpact.GUARD : strong ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT;
            DbeKiImpact.contact(mob, target, kind, height);
        }
        if (playerMove && (after >= before || strike.blocked || !target.isEntityAlive())) {
            if (target instanceof EntityPlayer && target.isEntityAlive()) {
                cancelCast();
                mob.duel.resisted((EntityPlayer) target);
                decisionTimer = 4;
            } else abort();
            return false;
        }
        if (mob.getProfile().role.ordinary()) return hit;
        if (playerMove && after < before && !strike.blocked && target instanceof EntityPlayer) {
            boolean end = finisher || skill.shots == 1;
            // Keep the original recovery on aerial openers and launchers.
            if (skill == SkillRegistry.MELEE_COMBO || skill == SkillRegistry.PUSH_KICK || skill == SkillRegistry.MELEE_HEAVY)
                mob.duel.contact((EntityPlayer)target, end && !hammer && !"uppercut".equals(mob.getCurrentAction()));
            if (!hammer && end)
                mob.duel.launch.begin((EntityPlayer)target, "uppercut".equals(mob.getCurrentAction()));
        }
        boolean kickEnd = finisher && "turn_kick".equals(mob.getCurrentAction());
        if (after < before && !strike.blocked && (finisher || "power_punch".equals(mob.getCurrentAction()) || "push_kick".equals(mob.getCurrentAction())))
            mob.duel.knockedBack();
        boolean push = "push_kick".equals(mob.getCurrentAction());
        if (playerMove && after < before && !strike.blocked && (finisher || push)) {
            mob.kickLaunch.beginCombo((EntityPlayer)target, finisher);
        } else if (hit && !strike.blocked && (skill == SkillRegistry.UPPERCUT || skill == SkillRegistry.PUSH_KICK)) {
            boolean rising = skill == SkillRegistry.UPPERCUT;
            if (target instanceof DbeMobEntity) {
                if (target.getHealth() < before) ((DbeMobEntity)target).reaction.finisher(mob, rising);
            } else {
                double dx = target.posX - mob.posX, dz = target.posZ - mob.posZ;
                double scale = (rising ? .12 : .65) / Math.max(.1, Math.hypot(dx,dz));
                target.addVelocity(dx * scale, rising ? .37 : .04, dz * scale);
                target.velocityChanged = true;
            }
        }
        if (hit && (kickEnd && !playerMove || skill.id == SkillRegistry.MELEE_HEAVY.id) && !(target instanceof DbeMobEntity)) {
            double dx = target.posX - mob.posX, dz = target.posZ - mob.posZ;
            double norm = Math.max(.1, Math.hypot(dx, dz));
            target.addVelocity(dx / norm * .48, .16, dz / norm * .48);
            target.velocityChanged = true;
        }
        return true;
    }

    private boolean releaseShot(Skill skill) {
        EntityLivingBase target = mob.getAttackTarget();
        float damage = shotDamage(skill);
        if (skill == SkillRegistry.KI_RAIN) {
            if (aim == null) return false;
            if (rain == null) rain = new KiRain.Channel(aim);
            return rain.emit(mob, target, damage);
        }
        if (skill.beam) {
            int channel = Math.max(10, skill.animTicks - skill.castTicks);
            DbeKiWave wave = ProjectileRelease.beam(mob, target, skill, aim, damage, channel);
            if (wave == null) return false;
            // Do not lock the next action if a world hook rejected the beam.
            waveCooldown = channel;
            activeWave = wave;
            return true;
        }
        if (skill == SkillRegistry.KI_BARRAGE) burstShotIndex++;
        return ProjectileRelease.blast(mob, target, skill, aim, damage, burstShotIndex, playerMove, spiritProgress);
    }

    private float shotDamage(Skill skill) {
        if (skill == SkillRegistry.SPIRIT_BOMB) return spirit.damage(mob);
        double attack = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        double scale = skill.damageScale * damageMultiplier();
        float damage = (float)Math.max(skill == SkillRegistry.QUICK_SHOT ? 0.0D : 4.0D, attack * scale);
        if (kaioken != null && skill == SkillRegistry.KI_WAVE) damage = kaioken.waveDamage();
        return warningVolley ? damage * .5F : damage;
    }

    /** Used by the renderer/particles: how many ticks the power-up flash should last. */
    public int powerUpTicks() {
        return powerUpTicks;
    }

    static float clamp(float v, float min, float max) {
        return MathHelper.clamp_float(v, min, max);
    }
}
