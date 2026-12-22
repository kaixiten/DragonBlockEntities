package com.dragonblockentities.entity;

import com.dragonblockentities.lib.DbeLog;
import com.dragonblockentities.skill.KiColor;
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
    /** cooldown per skill id */
    private final int[] cooldowns = new int[64];
    private Skill castSkill;
    /** 连发阶段在打的技能（蓄力段结束后 castSkill 已清空，连发还得靠它） */
    private Skill burstSkill;
    private int castTimer;
    private int shotsLeft;
    private int shotTimer;
    /** 距离越远，两次远程技能之间的间隔越长（参考 Ninjin 的 fireAttackRate）。 */
    private int rangedCooldown;
    /** Remaining ticks of the active beam. */
    private int waveCooldown;
    private DbeKiWave activeWave;
    /** 元气弹：蓄力完成度（0..1），提前发射时用于伤害折扣。 */
    private float spiritDamageFactor = 1.0F;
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
    private boolean playerMove, warningVolley, meleeStartup;
    private boolean knee, closingHook;
    private String ender;
    private int enderTell;

    boolean aimCommitted() { return isBusy() && aim != null; }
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
        cooldowns[SkillRegistry.TELEPORT.id] = SkillRegistry.TELEPORT.cooldownTicks;
    }

    boolean ready(Skill skill) {
        if (skill == null || cooldowns[skill.id] != 0) return false;
        for (int id : mob.getProfile().skills) if (id == skill.id) return true;
        return false;
    }

    // Autonomous techniques pay once on successful startup. Forced test cards keep their own timing.
    boolean use(Skill skill) {
        EntityLivingBase target = mob.getAttackTarget();
        if (!ready(skill) || !mob.ki.canPay(skill) || isBusy() || isWaveActive()
                || mob.isSkillSuppressed() || !CombatRules.canHit(mob, target)) return false;
        if (target instanceof EntityPlayer && !mob.duel.mayUse((EntityPlayer) target, skill)) return false;
        if (skill == SkillRegistry.AIR_SMASH && !mob.air.canHammer(target)) return false;
        if (skill == SkillRegistry.GRAB && !mob.grab.canStart(target)) return false;
        if (skill == SkillRegistry.BROLY_GRAB && !mob.drive.canStart(target)) return false;
        double distance = mob.getDistanceToEntity(target);
        if (distance < skill.minRange || distance > skill.maxRange || !mob.canEntityBeSeen(target)
                || (skill.ultimate() && !mob.ki.canLaunch(distance))) return false;
        if (skill == SkillRegistry.FLIGHT_PUNCH && (rushCooldown > 0 || !mob.air.preparePunch(target))) return false;
        beginCast(skill);
        if (castSkill != skill) return false;
        if (skill == SkillRegistry.FLIGHT_PUNCH) rushCooldown = RUSH_COOLDOWN;
        mob.ki.pay(skill);
        playerMove = target instanceof EntityPlayer;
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
        return waveCooldown > 0;
    }

    private double spiritAlignmentMultiplier(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer)) {
            return 1.0D;
        }
        try {
            int align = JinRyuu.JRMCore.JRMCoreH.getByte((EntityPlayer) target, "jrmcAlign");
            align = Math.max(0, Math.min(100, align));
            return 1.0D + (100 - align) / 100.0D * 1.5D;
        } catch (Throwable ignored) {
            return 1.0D;
        }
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
        if (castSkill == SkillRegistry.GRAB || castSkill == SkillRegistry.BROLY_GRAB) mob.grab.drop();
        if (playerMove && lockedTarget instanceof EntityPlayer && isBusy())
            mob.duel.interrupted((EntityPlayer)lockedTarget);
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


    // The server runs the entire timeline, even if no client is watching this mob.
    public void tick() {
        if (powerUpTicks > 0) powerUpTicks--;
        if (waveCooldown > 0 && --waveCooldown == 0) {
            activeWave = null;
            if (!mob.isAiFrozenForTest() && !mob.reaction.occupied()) {
                mob.cancelAction();
                mob.startAction("recover", 8);
            }
        }
        if (rangedCooldown > 0) rangedCooldown--;
        if (rushCooldown > 0) rushCooldown--;
        for (int i = 0; i < cooldowns.length; i++) if (cooldowns[i] > 0) cooldowns[i]--;
        if (mob.ki.charging()) return;
        if (mob.isSkillSuppressed() || mob.reaction.occupied()) {
            if (isBusy()) abort();
            return;
        }
        if (isBusy()) {
            Skill active = castSkill != null ? castSkill : burstSkill;
            EntityLivingBase target = mob.getAttackTarget();
            if (target != null && target == lockedTarget && windingUpMajor() && mob.getDistanceSqToEntity(target) < 36
                    && CombatRules.canHit(mob,target) && mob.canEntityBeSeen(target)) mob.mind.disrupted(target);
            if (target != lockedTarget || target == null || !target.isEntityAlive()
                    || (!mob.isAiFrozenForTest() && !CombatRules.canHit(mob, target))
                    || (playerMove && active.category == SkillCategory.RANGED && mob.getDistanceSqToEntity(target) < 36)
                    || mob.getDistanceToEntity(target) > active.maxRange + 8 || !mob.canEntityBeSeen(target)) {
                abort();
                return;
            }
        }
        if (meleeStartup) {
            meleeStartup = false;
            return;
        }
        if (castSkill != null && castSkill.category == SkillCategory.RANGED) {
            int elapsed = castSkill.castTicks - castTimer;
            if (elapsed >= chargeDelay(castSkill) && !mob.isChargeVisualActive()) mob.setChargeVisualActive(true);
            // One aim point per volley, committed early enough for a sidestep.
            if (playerMove && aim == null && castTimer <= (castSkill.ultimate() ? 24 : 10))
                aim = Vec3.createVectorHelper(lockedTarget.posX, lockedTarget.posY + lockedTarget.height * .6, lockedTarget.posZ);
        }
        if (castSkill != null && castTimer > 0) {
            if (castSkill == SkillRegistry.BROLY_GRAB) {
                BrolyGrab.Step step = mob.drive.advance(lockedTarget, castSkill.castTicks - castTimer + 1);
                if (step == BrolyGrab.Step.MISSED) abort();
                else if (step == BrolyGrab.Step.FINISHED) {
                    // Contact or a clean release already resolved the move. Never
                    // fall through to finishCast()'s automatic melee damage.
                    castSkill = burstSkill = null;
                    lockedTarget = null;
                    playerMove = false;
                    castTimer = 0;
                    mob.setCastTimer(0);
                    mob.setCasting(false,-1);
                } else if (--castTimer <= 0) abort();
                else mob.setCastTimer(castTimer);
                return;
            }
            if (castSkill == SkillRegistry.FLIGHT_PUNCH && !mob.air.punchStep(lockedTarget, castSkill.castTicks - castTimer)) {
                abort();
                return;
            }
            if (castSkill.id == 9) {
                // 元气弹：先升空，再悬浮蓄力；敌人近身 3 格时提前放。
                EntityLivingBase t = mob.getAttackTarget();
                if (!playerMove && t != null && t.isEntityAlive() && mob.getDistanceToEntity(t) <= 3.0F
                        && castTimer < castSkill.castTicks - 20) {
                    finishCast();
                    return;
                }
            }
            if (castSkill == SkillRegistry.GRAB) {
                if (!mob.grab.advance(lockedTarget, castSkill.castTicks - castTimer + 1)) {
                    abort();
                    return;
                }
            } else if (castTimer == 2 && castSkill.category == SkillCategory.MELEE) CombatSounds.swing(mob, false);
            if (--castTimer <= 0) {
                finishCast();
            } else {
                mob.setCastTimer(castTimer);
            }
            return;
        }
        // ② 发射段：连发在这里逐发打出
        if (shotsLeft > 0 && burstSkill != null) {
            shotTimer--;
            // Each follow-up has its own windup and a fixed line of attack. The
            // player can leave the hit zone after seeing the shoulder or hip turn.
            if (playerMove && burstSkill == SkillRegistry.MELEE_COMBO && shotsLeft == 2 && !knee && shotTimer == 5)
                closingHook = mob.getDistanceToEntity(lockedTarget) > 1.55;
            if (burstSkill == SkillRegistry.MELEE_COMBO && shotsLeft == 1 && shotTimer == 6) planEnder();
            if (burstSkill == SkillRegistry.MELEE_COMBO && shotTimer == nextTell()) {
                boolean last = shotsLeft == 1;
                String clip = last ? ender : knee ? "air_knee" : closingHook ? "burst_hook" : "body_hook";
                int duration = last ? enderTell + 8 : 8;
                if (playerMove && !mob.prepareFollowUp(lockedTarget, !last && !knee)) {
                    abort();
                    return;
                }
                if (!mob.startAction(clip, duration)) {
                    abort();
                    return;
                }
                if (!last && knee) mob.stepIntoKnee(lockedTarget);
                mob.commitStrike(lockedTarget);
            }
            if (playerMove && burstSkill == SkillRegistry.MELEE_COMBO && shotsLeft == 2 && !knee
                    && shotTimer > 0 && shotTimer <= (closingHook ? 4 : 3)
                    && !mob.stepIntoHook(lockedTarget, closingHook, shotTimer)) {
                abort();
                return;
            }
            if (shotTimer == 1 && burstSkill.category == SkillCategory.MELEE) CombatSounds.swing(mob, false);
            if (shotTimer <= 0) {
                if (burstSkill.category == SkillCategory.MELEE) {
                    if (!meleeStrike(burstSkill)) return;
                } else {
                    releaseShot(burstSkill);
                }
                shotsLeft--;
                shotTimer = Math.max(1, burstSkill.shotInterval);
                if (shotsLeft <= 0) { burstSkill = null; lockedTarget = null; }
            }
            return;
        }

        if (mob.isAiFrozenForTest() || mob.isActionLocked() || isWaveActive() || mob.reaction.underBeam()) return;
        EntityLivingBase foe = mob.getAttackTarget();
        if (foe instanceof EntityPlayer) {
            double gap = mob.getDistanceToEntity(foe);
            NpcBrain.State state = mob.brain().state();
            // The previous action can expire between brain.tick() and this tick.
            // Re-evaluate the shot before spending the same opening on movement.
            boolean approaching = state == NpcBrain.State.CHASE || state == NpcBrain.State.FLY;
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
        if (mob.ki.ultimateReady() || --decisionTimer <= 0) {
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

    private static int chargeDelay(Skill skill) {
        if (skill.spiral()) return 10;
        if (skill == SkillRegistry.FINAL_FLASH) return 20;
        if (skill == SkillRegistry.GALICK_GUN || skill == SkillRegistry.MASENKO) return 4;
        return "ki_kame".equals(skill.animation) ? 12 : 0;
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

    boolean canQuickShot(EntityLivingBase target, double distance) {
        return rangedCooldown == 0 && !mob.isActionLocked() && !mob.isSkillSuppressed()
                && !isBusy() && !isWaveActive() && !mob.reaction.occupied() && !mob.reaction.holdingGround()
                && mob.scriptedMode() == 0 && mob.duel.quickShot(target, distance);
    }

    boolean tryFlightPunch(EntityLivingBase target, double gap) {
        Skill punch = SkillRegistry.FLIGHT_PUNCH;
        if (!(target instanceof EntityPlayer) || !mob.air.active() || gap < punch.minRange || gap > punch.maxRange
                || rushCooldown > 0 || mob.isActionLocked() || mob.scriptedMode() != 0 || mob.reaction.occupied()
                || target.hurtTime > 0 || mob.duel.closingIn() || mob.duel.read.crossing()
                || !mob.mind.wantsPursuit() || PlayerRead.blocking((EntityPlayer)target)) return false;
        return use(punch);
    }

    boolean tryDrive(EntityLivingBase target, double gap) {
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
        if (skill == null) return;
        if (skill == SkillRegistry.GRAB || skill == SkillRegistry.BROLY_GRAB || skill == SkillRegistry.FLIGHT_PUNCH
                || skill.ultimate() && !mob.isAiFrozenForTest()) use(skill);
        else beginCast(skill);
    }

    private void beginCast(Skill skill) {
        if (skill == null || mob.worldObj.isRemote || mob.grab.held()
                || isBusy() || isWaveActive() || mob.reaction.occupied()) return;
        playerMove = warningVolley = meleeStartup = false;
        aim = null;
        this.lockedTarget = mob.getAttackTarget();
        this.castSkill = skill;
        this.burstSkill = skill;
        this.castTimer = Math.max(1, skill.castTicks);
        // 连发不在蓄力阶段打：蓄力走完（finishCast）才打第一发，剩下的交给 tick() 的发射段
        this.shotsLeft = 0;
        this.burstShotIndex = 0;
        this.closingHook = false;
        this.shotTimer = Math.max(1, skill.shotInterval);
        this.spiritDamageFactor = 1.0F;
        if (skill.id == 9) {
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
        int startup = (skill == SkillRegistry.GRAB || skill == SkillRegistry.BROLY_GRAB)
                && lockedTarget instanceof EntityPlayer ? 1 : 0;
        if (!mob.startAction(skill.animation, Math.max(1, skill.animTicks + startup))) {
            cancelCast();
            return;
        }
        if (skill.category == SkillCategory.MELEE && lockedTarget != null) {
            mob.commitStrike(lockedTarget);
            if (skill == SkillRegistry.GRAB) mob.grab.begin();
            if (skill == SkillRegistry.BROLY_GRAB) mob.drive.begin();
            if (lockedTarget instanceof EntityPlayer) mob.resetJab();
        }
        this.cooldowns[skill.id] = skill.cooldownTicks;
        mob.setCasting(true, skill.id);
        mob.setChargeVisualActive(skill.category == SkillCategory.RANGED && chargeDelay(skill) == 0);
        if (skill.category == SkillCategory.RANGED) {
            // 40 tick 起步，20 格外约 80 tick，再加 0~20 随机错开。
            rangedCooldown = 40 + (int) Math.min(60.0D, mob.getDistanceToEntity(mob.getAttackTarget() == null ? mob : mob.getAttackTarget()) * 2.0D)
                + mob.getRNG().nextInt(21);
            if (skill.id == 9) {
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

    private void finishCast() {
        Skill skill = castSkill;
        if (skill != null && skill.id == 9) {
            // 蓄力越久伤害越高；3 格内提前放会打折。
            float progress = 1.0F - (float) castTimer / Math.max(1, skill.castTicks);
            this.spiritDamageFactor = Math.max(0.15F, Math.min(1.0F, progress));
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
        if (skill == SkillRegistry.GRAB) {
            mob.grab.release(lockedTarget, skill.damageScale * damageMultiplier());
        } else if (skill.category == SkillCategory.MELEE) {
            if (!meleeStrike(skill)) return;
        } else {
            releaseShot(skill);
        }
        // The skill defines the whole volley. Its first shot has just fired.
        // Mood affects selection, never the configured count or spacing.
        if (skill == SkillRegistry.MELEE_COMBO)
            knee = playerMove && mob.air.active() && mob.getDistanceToEntity(lockedTarget) <= 1.5;
        shotsLeft = Math.max(0, skill.shots - 1);
        shotTimer = Math.max(1, skill.shotInterval);
        if (shotsLeft == 0) { burstSkill = null; lockedTarget = null; }
        if (skill.category == SkillCategory.RANGED) {
            // CN: 从真正发射这一刻开始算长冷却，避免上一发还在飞就接下一发。
            // EN: Start the long cooldown at release, not at cast start.
            EntityLivingBase t = mob.getAttackTarget();
            int dist = t == null ? 0 : (int) mob.getDistanceToEntity(t);
            int delay = 42 + Math.min(30, dist) + mob.getRNG().nextInt(16);
            rangedCooldown = Math.max(rangedCooldown, playerMove ? delay : mob.mind.volleyDelay(delay));
            if (skill.id == 9) {
                rangedCooldown += 100;
            }
        }
        if (skill.id == 9) {
            // 元气弹的蓄力动作是 300 tick 的循环；提前/正常发射后必须立刻结束，
            // 否则 NPC 会落地后一直播蓄力动作。
            mob.cancelAction();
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
    }
    private void applySelfBuff(Skill skill) {
        if (skill.id == 8) { // zanzoken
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
        if (rushCooldown > 0 || isBusy() || isWaveActive() || !mob.air.active()
                || !mob.startAction(clip, 7)) return false;
        rushCooldown = RUSH_COOLDOWN;
        mob.soundRush(false);
        return true;
    }

    /** Dash as a gap closer: hop forward when the target sits in the rush window. */
    boolean tryRush(double dist, EntityLivingBase target, boolean pursuit) {
        if (rushCooldown > 0 || target instanceof EntityPlayer && mob.duel.read.approaching()) return false;
        if (mob.isActionLocked() || !mob.canEntityBeSeen(target)) return false;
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
        float before = target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer) target) : target.getHealth();
        HitResponse.Strike strike = new HitResponse.Strike(mob, target);
        boolean hit = target.attackEntityFrom(strike, finisher ? dmg * 1.6F : dmg);
        float after = target instanceof EntityPlayer ? CombatRules.vitality((EntityPlayer) target) : target.getHealth();
        if (after < before) {
            if (!strike.blocked && playerMove) {
                mob.mind.connected(target);
                if (skill == SkillRegistry.MELEE_COMBO && !finisher)
                    mob.footwork.start((EntityPlayer) target, shotsLeft == 2 ? 6 : 5);
            }
            boolean strong = finisher || skill.shots == 1;
            float height = skill == SkillRegistry.SWEEP ? .24F : "push_kick".equals(mob.getCurrentAction()) ? .51F
                    : skill == SkillRegistry.UPPERCUT || skill == SkillRegistry.AIR_SMASH || finisher ? .85F
                    : skill == SkillRegistry.MELEE_COMBO && shotsLeft == 2 ? .64F : .72F;
            byte kind = strike.blocked ? DbeKiImpact.GUARD : strong ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT;
            DbeKiImpact.contact(mob, target, kind, height);
        }
        if (playerMove && (after >= before || !target.isEntityAlive())) {
            if (target instanceof EntityPlayer && target.isEntityAlive()) {
                cancelCast();
                mob.duel.resisted((EntityPlayer) target);
                decisionTimer = 4;
            } else abort();
            return false;
        }
        if (playerMove && after < before && !strike.blocked && target instanceof EntityPlayer) {
            boolean end = finisher || skill.shots == 1;
            // Keep the original recovery on aerial openers and launchers.
            if (skill == SkillRegistry.MELEE_COMBO || skill == SkillRegistry.PUSH_KICK || skill == SkillRegistry.MELEE_HEAVY)
                mob.duel.contact((EntityPlayer)target, end && !hammer && !"uppercut".equals(mob.getCurrentAction()));
            if (!hammer && end)
                mob.duel.launch.begin((EntityPlayer)target, "uppercut".equals(mob.getCurrentAction()));
        }
        boolean kickEnd = finisher && "turn_kick".equals(mob.getCurrentAction());
        if (after < before && !strike.blocked && (kickEnd || "power_punch".equals(mob.getCurrentAction()) || "push_kick".equals(mob.getCurrentAction())))
            mob.duel.knockedBack();
        boolean push = "push_kick".equals(mob.getCurrentAction());
        if (playerMove && after < before && !strike.blocked && (kickEnd || push)) {
            mob.kickLaunch.begin((EntityPlayer)target);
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
    private void releaseShot(Skill skill) {
        MobProfile p = mob.getProfile();
        EntityLivingBase target = mob.getAttackTarget();
        // CN: 元气弹固定白蓝；其它技能=生物技能色 > 技能默认色 > 生物 attackColors[0]。
        // EN: Spirit Bomb is always white/blue; others: mob skill colour > skill default > attackColors[0].
        int colorIdx;
        if (skill.id == 9) {
            colorIdx = 2;
        } else {
            colorIdx = p.colorForSkill(skill.id, -1);
            if (colorIdx <= 0) {
                colorIdx = skill.kiColor > 0 ? skill.kiColor : (p.attackColors.length > 0 ? p.attackColors[0] : 2);
            }
        }

        double attack = mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        double scale = skill.damageScale * damageMultiplier();
        if (skill.id == 9) {
            scale *= spiritDamageFactor;
        }
        // The four-point floor for major moves would overpower a light shot on low-stat NPCs.
        boolean lightShot = skill == SkillRegistry.QUICK_SHOT;
        float dmg = (float) Math.max(lightShot ? 0.0D : 4.0D, attack * scale);
        if (warningVolley) dmg *= .5F;
        if (skill.id == 9) {
            // CN: DBC 善恶值越低（越恶）元气弹伤害越高，最多 2.5 倍。
            // EN: Lower DBC alignment (more evil) → stronger Spirit Bomb, up to 2.5x.
            dmg *= spiritAlignmentMultiplier(target);
        }

        Vec3 look = mob.getLook(1.0F);
        double offset = mob.width + 0.6D;
        double x = mob.posX + look.xCoord * offset;
        double y = mob.posY + mob.height * 0.55D;
        double z = mob.posZ + look.zCoord * offset;
        if (skill.id == 9) {
            x = mob.posX;
            y = mob.posY + mob.height + 3 + spiritDamageFactor * 5.5;
            z = mob.posZ;
        }

        if (skill.beam) {
            int channel = Math.max(10, skill.animTicks - skill.castTicks);
            DbeKiWave wave = new DbeKiWave(mob.worldObj);
            wave.setVisualSkillId(skill.id);
            wave.setSpiral(skill.spiral());
            wave.setup(mob, target, skill.orbSize * 0.62F, dmg, KiColor.rgb(colorIdx), 0xFFFFFF, channel, aim);
            if (!mob.worldObj.spawnEntityInWorld(wave)) return;
            CombatSounds.fire(mob, skill);
            // 光柱寿命内禁止开始下一个气功/连发/爆气，避免波还没消失就续下一套。
            this.waveCooldown = channel;
            this.activeWave = wave;
            DbeLog.debug("wave: {} channel={}t target={} dist={}", skill.name,
                Integer.valueOf(channel),
                target == null ? "null" : target.getCommandSenderName(),
                Double.valueOf(target == null ? 0.0D : mob.getDistanceToEntity(target)));
            return;
        }
        DbeKiBlast blast = new DbeKiBlast(mob.worldObj);
        if (skill == SkillRegistry.KI_BARRAGE) blast.markBarrage();
        // 连发气功有两段渐进追踪；其他气功弹保持直线。
        int homingTurns = skill.id == 1 && !playerMove ? 2 : 0;
        // 霰弹枪式圆形散布，不是顺着左到右扫射。
        float spread = skill.shots > 1 ? 0.12F : 0.0F;
        if (target != null) {
            DbeLog.debug("aim {} targetEye={} mobEye={} dist={}", skill.name,
                Double.valueOf(target.posY + target.getEyeHeight()),
                Double.valueOf(mob.posY + mob.height * 0.55D),
                Double.valueOf(mob.getDistanceToEntity(target)));
        }
        float shotSize = skill.orbSize;
        if (skill.id == 9) {
            // 发射大小跟当前蓄力进度走：半途发射就是一颗较小的元气弹。
            float charge = Math.max(0.15F, Math.min(1.0F, spiritDamageFactor));
            shotSize = (.12F + 6.48F * (float) Math.pow(charge, 1.3D)) / .88F;
        }
        if (skill.id == 1) {
            double side = burstShotIndex++ % 2 == 0 ? .28 : -.28;
            x += look.zCoord * side;
            z -= look.xCoord * side;
        }
        blast.setup(mob, target, x, y, z, shotSize, KiColor.rgb(colorIdx), KiColor.rgb(colorIdx),
            dmg, skill.orbSpeed, lightShot ? .06F : .4F, false, homingTurns, spread, aim);
        if (skill.id == 4) {
            blast.setDisc(true);
        }
        if (skill.id == 9) {
            blast.setSpirit(true);
        }
        // Direction is already randomized inside a circular cone in setup().
        if (!mob.worldObj.spawnEntityInWorld(blast)) return;
        CombatSounds.fire(mob, skill);

        if (skill.category == SkillCategory.RANGED) {
            DbeLog.debug("fire: {} {}/{}", skill.name, Integer.valueOf(skill.shots > 1 ? burstShotIndex : 1), Integer.valueOf(skill.shots));
        }
    }

    /** Used by the renderer/particles: how many ticks the power-up flash should last. */
    public int powerUpTicks() {
        return powerUpTicks;
    }

    static float clamp(float v, float min, float max) {
        return MathHelper.clamp_float(v, min, max);
    }
}
