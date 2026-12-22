package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EntityDamageSource;
import net.minecraft.util.Vec3;

/**
 * Server side. Player reactions and NPC duels use separate toughness budgets.
 * Only a confirmed loss of health may spend toughness, stagger or start a counter.
 */
final class HitResponse {
    private static final int NPC_BREAK = 40, PLAYER_BREAK = 20, PRESSURE_WINDOW = 30;
    private static final float FLINCH = .015F, PLAYER_HEAVY = .10F;
    private float playerStrain;
    private int strainTicks, footing;
    private boolean playerLaunch, pendingSlip, collided, spinningThrow;
    private int slideTicks;
    private Vec3 escape;
    private static final double[] LIFT_STEP = {.20, .37, .39, .29, .18, .10};
    private int previousGap, familiarGap, readUntil;
    private boolean changedRhythm;
    private final DbeMobEntity mob;
    private int stun, counter, counterCooldown, pressure, threshold, lastLight, meleeUntil, attackerId = -1;
    // An idle fighter can pause travel without playing a stun or cancelling a strike.
    private int stopTicks;
    // Contact gates voluntary movement only. Never change hurtResistantTime,
    // toughness, the strike clock, or the original launch and landing deadlines.
    private long beamUntil;
    private EntityEnergyAtt dbcWave;
    private boolean broken, left;
    private static final int RAISE = 5, BLOCK = 8;
    private int guard, guardCooldown, preparedFor = -1, trackedId = -1;
    private long guardReadyAt;
    private int riposteTarget = -1;
    private static final float GUARD_BREAK = .20F;

    // A single mob contact carries its result back to the attacker. No second hit
    // flash, launch or stale guard flag on a subsequent strike.
    static final class Strike extends EntityDamageSource {
        boolean blocked;
        private final boolean peacefulDuel;

        Strike(DbeMobEntity attacker, EntityLivingBase target) {
            super("mob", attacker);
            // Peaceful normally zeros mob damage before LivingHurtEvent. Let DBC
            // receive the original strike and apply its own defense and protection.
            peacefulDuel = target instanceof EntityPlayer
                    && target.worldObj.difficultySetting == net.minecraft.world.EnumDifficulty.PEACEFUL
                    && CombatRules.stat((EntityPlayer) target, "jrmcPwrtyp") == 1
                    && CombatRules.stat((EntityPlayer) target, "jrmcAccept") > 0
                    && CombatRules.bodyOf((EntityPlayer) target) > 0;
        }

        @Override
        public boolean isDifficultyScaled() {
            return !peacefulDuel && super.isDifficultyScaled();
        }
    }
    private double previousDistance;
    private float guardYaw;
    private float spent;
    private double pushX, pushZ;

    HitResponse(DbeMobEntity mob) { this.mob = mob; }

    boolean staggered() { return stun > 0; }
    boolean launched() { return staggered() && (playerLaunch || broken || "hit_heavy".equals(mob.getCurrentAction())); }
    boolean underBeam() { return mob.worldObj.getTotalWorldTime() < beamUntil; }
    // JRMCore can keep writing zero vertical velocity as the beam shrinks.
    // Keep testing the supporting block, without extending the movement lock.
    boolean checkBeamFooting() {
        return mob.onGround && (underBeam() || dbcWave != null);
    }
    boolean holdingGround() { return stopTicks > 0 || staggered() || underBeam(); }

    void beamContact() {
        if (!underBeam()) stopTravel(0);
        // Bridge either entity tick order and a single missed collision sample.
        beamUntil = mob.worldObj.getTotalWorldTime() + 3;
    }

    void dbcContact(EntityEnergyAtt wave) {
        if (!wave.shooterHolds || !wave.isContinuesWave() || wave.getShrink() != 0) return;
        dbcWave = wave;
        beamContact();
    }

    private void trackDbcWave() {
        if (dbcWave == null) return;
        // EnemyLock is optional. Match DBC's own per-axis lost-target test.
        double reach = dbcWave.getSize() + 1.0;
        // JRMCore's 20-tick damage clock may skip a pulse. Follow the actual
        // live projectile, including unloads and release between pulses.
        if (dbcWave.worldObj != mob.worldObj || mob.worldObj.getEntityByID(dbcWave.getEntityId()) != dbcWave
                || dbcWave.isDead || !dbcWave.hadTarget
                || dbcWave.shootingEntity == null || !dbcWave.shootingEntity.isEntityAlive()
                || Math.abs(mob.posX-dbcWave.posX) > reach || Math.abs(mob.posY-dbcWave.posY) > reach
                || Math.abs(mob.posZ-dbcWave.posZ) > reach) {
            dbcWave = null;
        } else if (dbcWave.shooterHolds && dbcWave.getShrink() == 0) beamContact();
    }
    boolean countering() { return counter > 0; }
    boolean preparing() { return guard > 0; }
    boolean occupied() { return staggered() || countering() || preparing(); }

    // Read a tell at range before committing. The five-tick windup is vulnerable.
    void anticipate(EntityLivingBase target) {
        if (target instanceof DbeMobEntity) {
            trackedId = -1;
            DbeMobEntity other = (DbeMobEntity)target;
            if (other.getAttackTarget() != mob || other.reaction.preparing()) return;
            double distance = mob.getDistanceToEntity(other);
            double approach = (mob.posX - other.posX) * (other.posX - other.prevPosX)
                            + (mob.posZ - other.posZ) * (other.posZ - other.prevPosZ);
            if (distance > DbeMobEntity.MELEE_ENTER_DISTANCE && distance <= 4.5
                    && approach > .15 * distance && !other.isCasting()) prepare(other);
            return;
        }
        if (!(target instanceof EntityPlayer)) { trackedId = -1; return; }
        double distance = mob.getDistanceToEntity(target);
        boolean rushing = trackedId == target.getEntityId() && target.isSprinting()
                && previousDistance - distance > .12;
        previousDistance = distance;
        trackedId = target.getEntityId();
        PlayerRead read = mob.duel.read;
        boolean fastReturn = (read.incoming() || read.headOn()) && !mob.mind.holdsBack();
        double range = fastReturn ? 7.5 : 6.5;
        boolean earlySwing = read.trades() && target.isSwingInProgress;
        if (distance >= (earlySwing ? 3 : 3.5) && distance <= range
                && (fastReturn || rushing || target.isSwingInProgress)) prepare(target);
    }

    // Called at the start of a visible heavy windup. A jab at point blank gives no warning.
    void heavyTell(DbeMobEntity attacker) {
        if (attacker.getAttackTarget() == mob && attacker.canLandStrike(mob)) prepare(attacker);
    }

    private void prepare(EntityLivingBase target) {
        if (guardCooldown > 0 || occupied() || holdingGround() || mob.isActionLocked() || mob.isSkillSuppressed()
                || mob.isAiFrozenForTest() || mob.getAttackTarget() != target || !CombatRules.canHit(mob, target)
                || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive() || mob.scriptedMode() != 0
                || mob.ki.charging() || mob.companion.rescue.active()
                || !facing(target, mob.rotationYaw) || !mob.canEntityBeSeen(target)) return;
        if (!mob.startAction("guard", RAISE + BLOCK)) return;
        guard = RAISE + BLOCK;
        // A windup may start on either side of the defender's tick in the entity list.
        guardReadyAt = mob.worldObj.getTotalWorldTime() + RAISE;
        guardCooldown = 100;
        preparedFor = target.getEntityId();
        guardYaw = mob.rotationYaw;
        mob.getNavigator().clearPathEntity();
    }

    void thrownBy(DbeMobEntity attacker, double dx, double dz) {
        clearPressure();
        counter = guard = slideTicks = 0;
        riposteTarget = -1;
        playerLaunch = true; // reuse the single wall/ground impact and recovery path
        stun = 16;
        react(attacker, true, 0, .5);
        spinningThrow = true;
        pushX = dx;
        pushZ = dz;
    }

    // Broly carries the victim himself. A second recoil impulse here would
    // move them off his hand or start a duplicate wall impact.
    void driveToss() {
        driveReaction(false);
        stun = 14;
        mob.startAction("hit_heavy",stun);
    }

    void driveReaction(boolean wall) {
        stopTravel(0);
        clearPressure();
        guard = counter = slideTicks = 0;
        spinningThrow = playerLaunch = broken = pendingSlip = false;
        pushX = pushZ = 0;
        guardCooldown = Math.max(guardCooldown, 35);
        stun = wall ? 12 : 0;
        if (wall) {
            mob.interruptForHit();
            mob.startAction("hit_wall",stun);
        }
    }

    void finisher(EntityLivingBase attacker, boolean rising) {
        if (broken || playerLaunch || !mob.isEntityAlive()) return;
        recoil(attacker, rising ? .15 : .72);
        mob.motionY = rising ? .55 : .14;
        mob.velocityChanged = true;
    }

    private boolean facing(EntityLivingBase attacker, float yaw) {
        double dx = attacker.posX - mob.posX, dz = attacker.posZ - mob.posZ;
        double rad = Math.toRadians(yaw);
        return dz * Math.cos(rad) - dx * Math.sin(rad) > Math.hypot(dx, dz) * .5;
    }

    boolean canBlock(net.minecraft.util.DamageSource source, float amount) {
        if (guard <= 0) return false;
        long elapsed = mob.worldObj.getTotalWorldTime() - guardReadyAt;
        if (elapsed < 0 || elapsed >= BLOCK || amount >= mob.getMaxHealth() * GUARD_BREAK
                || source.isProjectile() || source.isMagicDamage() || source.isUnblockable()
                || source.getEntity() != source.getSourceOfDamage()) return false;
        if (!(source.getEntity() instanceof EntityPlayer) && !(source instanceof Strike)) return false;
        EntityLivingBase attacker = (EntityLivingBase)source.getEntity();
        return attacker == mob.getAttackTarget() && attacker.getEntityId() == preparedFor
                && CombatRules.canHit(mob, attacker) && mob.getDistanceSqToEntity(attacker) <= 16
                && facing(attacker, guardYaw) && mob.canEntityBeSeen(attacker);
    }
    boolean preferMelee(EntityLivingBase target, double distance) {
        return target != null && attackerId == target.getEntityId() && mob.ticksExisted < meleeUntil && distance <= 10;
    }

    void hit(EntityLivingBase attacker, float damage, boolean direct, boolean blocked, float incoming) {
        if (damage <= 0) return;
        boolean player = attacker instanceof EntityPlayer;
        float fraction = damage / Math.max(1F, mob.getMaxHealth());
        if (broken || playerLaunch) {
            // The damage already landed. Keep the original arc and recovery deadline.
            mob.stopForImpact();
            if (player && direct && mob.getDistanceSqToEntity(attacker) <= 16)
                DbeKiImpact.contact(attacker, mob, DbeKiImpact.LIGHT, .72F);
            return;
        }
        boolean valid = CombatRules.canHit(mob, attacker);
        if (valid) guardCooldown = Math.max(guardCooldown, 35);
        if (player && valid) {
            EntityPlayer opponent = (EntityPlayer)attacker;
            if (direct) {
                if (attackerId != attacker.getEntityId()) {
                    clearPressure();
                    readUntil = 0;
                }
                attackerId = attacker.getEntityId();
                meleeUntil = mob.ticksExisted + 240;
            }
            boolean shatter = !blocked && spendPlayerStrain(fraction, direct);
            mob.duel.struck(opponent, shatter);
            if (!blocked) {
                playerHit(opponent, fraction, direct, shatter);
                return;
            }
        }

        int pause = blocked ? 6 : attacker instanceof DbeMobEntity ? 5 : 8;
        if (!valid && player && attacking()) return;
        stopTravel(pause);
        if (!valid) return;

        if (blocked) {
            if (player) DbeKiImpact.contact(attacker, mob, DbeKiImpact.GUARD, .72F);
            clearPressure();
            mob.startAction("guard_hit", pause);
            recoil(attacker, .024);
            mob.mind.tick(attacker);
            if (mob.getProfile().canTeleport && mob.ki.canPay(SkillRegistry.TELEPORT) && mob.mind.wantsRiposte(incoming))
                riposteTarget = attacker.getEntityId();
            return;
        }

        // Keep the NPC duel budget and timing independent of the player combo.
        spent += fraction;
        boolean shatter = spent >= .099999F;
        boolean heavy = fraction >= .05F;
        // Simultaneous NPC punches trade in the final two windup ticks.
        if (!shatter && direct && attacker instanceof DbeMobEntity && !heavy
                && mob.skillExecutor().castingMelee() && mob.castTimerTicks() <= 2) return;
        if (!shatter && fraction < FLINCH) {
            chip(attacker, pause);
            return;
        }
        clearPressure();
        broken = shatter;
        stun = broken ? NPC_BREAK : Math.min(24, 10 + Math.max(0, (int)Math.floor((fraction - .02F) / .005F)));
        if (!broken && !heavy && attacker instanceof DbeMobEntity) stun = 5;
        react(attacker, heavy, broken ? .96 : heavy ? .72 : .19, broken ? .40 : .29);
    }

    private void playerHit(EntityPlayer opponent, float fraction, boolean direct, boolean shatter) {
        double distanceSq = mob.getDistanceSqToEntity(opponent);
        if (direct && distanceSq <= 16)
            DbeKiImpact.contact(opponent, mob, shatter ? DbeKiImpact.HEAVY : DbeKiImpact.LIGHT, .72F);

        if (shatter) {
            clearPressure();
            if (direct && mob.getAttackTarget() == opponent && mob.strikeCommitted())
                mob.duel.read.interrupted();
            mob.skillExecutor().notePlayerBreak(opponent);
            stopTravel(PLAYER_BREAK);
            broken = playerLaunch = true;
            stun = PLAYER_BREAK;
            react(opponent, true, .78, .35);
            return;
        }

        boolean slip = false;
        if (direct && distanceSq < 25) slip = readCombo(opponent, fraction);
        else clearPressure();
        // A trade still deals damage and builds strain. Do not stop a dash,
        // queue a dodge, or freeze the attack clock before the break.
        if (attacking()) return;
        stopTravel(8);
        if (staggered()) return;
        if (slip && fraction < FLINCH) {
            sidestep(opponent);
            return;
        }
        pendingSlip = slip;
        if (slip) stopTicks = 4;
        recoil(opponent, .024);
    }

    private void stopTravel(int pause) {
        mob.stopForImpact();
        riposteTarget = -1;
        stopTicks = Math.max(stopTicks, pause);
        if (guard > 0 || counter > 0 || "guard_hit".equals(mob.getCurrentAction()) && mob.isActionLocked()) {
            guard = counter = 0;
            pushX = pushZ = 0;
            mob.cancelAction();
        }
    }

    private boolean attacking() {
        return mob.strikeCommitted() || mob.performingStrike() || mob.skillExecutor().isBusy()
                || mob.skillExecutor().isWaveActive() || mob.duel.followingThrough();
    }

    private boolean spendPlayerStrain(float fraction, boolean direct) {
        if (footing > 0) return false;
        // Cap ordinary punches only for toughness. Damage has already been applied.
        playerStrain += direct && fraction < PLAYER_HEAVY ? Math.min(.025F, fraction) : fraction;
        strainTicks = PRESSURE_WINDOW;
        return playerStrain >= .15F - 1e-6F;
    }

    // Only confirmed hits teach the defender a rhythm. Changing tempo gives
    // the player an extra opening. Do not reroll the threshold every punch.
    private boolean readCombo(EntityPlayer player, float fraction) {
        int gap = mob.ticksExisted - lastLight;
        if (gap >= PRESSURE_WINDOW) clearPressure();
        if (pressure >= 2 && Math.abs(gap - previousGap) >= 4) changedRhythm = true;
        previousGap = pressure == 0 ? 0 : gap;
        lastLight = mob.ticksExisted;
        if (fraction >= FLINCH) {
            boolean familiar = pressure >= 2 && mob.ticksExisted < readUntil
                && Math.abs(gap - familiarGap) <= 2;
            int adjustment = changedRhythm ? 1 : familiar ? -1 : 0;
            threshold = mob.mind.slipAfter(adjustment);
        } else if (threshold == 0) {
            threshold = 5 + mob.getRNG().nextInt(6);
        }
        return ++pressure >= threshold && counterCooldown == 0 && mob.getAttackTarget() == player;
    }

    private void react(EntityLivingBase attacker, boolean heavy, double impulse, double lift) {
        mob.interruptForHit();
        spinningThrow = collided = false;
        recoil(attacker, impulse);
        mob.motionY = broken || heavy ? lift : Math.min(0, mob.motionY);
        mob.velocityChanged = true;
        mob.startAction(broken ? "stagger" : heavy ? "hit_heavy" : nextFlinch(), stun);
    }

    private void chip(EntityLivingBase attacker, int pause) {
        if (stun > 0 || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive() || mob.scriptedMode() != 0) return;
        if (!mob.isActionLocked() || "recover".equals(mob.getCurrentAction())
                || "air_recover".equals(mob.getCurrentAction()) || "air_slip_up".equals(mob.getCurrentAction())
                || "air_slip_down".equals(mob.getCurrentAction())
                || "hit_left".equals(mob.getCurrentAction()) || "hit_right".equals(mob.getCurrentAction())) {
            mob.cancelAction();
            mob.startAction(nextFlinch(), pause);
        }
        recoil(attacker, .085);
    }

    private void sidestep(EntityLivingBase attacker) {
        Vec3 route = EscapeRoute.choose(mob, attacker);
        if (route == null) return;
        if (previousGap > 0 && !changedRhythm) {
            familiarGap = previousGap;
            readUntil = mob.ticksExisted + 240;
        } else readUntil = 0;
        clearPressure();
        playerStrain = 0;
        stopTicks = 0;
        counter = LIFT_STEP.length;
        counterCooldown = 80;
        mob.cancelAction();
        escape = route;
        if (route.yCoord == 0) mob.startAction("dodge", counter);
        else mob.startAction(route.yCoord > 0 ? "air_slip_up" : "air_slip_down", counter + 5);
        pushX = pushZ = 0;
        mob.auraBurst(9);
    }

    // Called after processing the previous punch. A newly committed counter gets
    // its full three-tick contact window, just like an ordinary attack.
    void tryRiposte() {
        if (riposteTarget == -1 || holdingGround()) return;
        int id = riposteTarget;
        riposteTarget = -1;
        EntityLivingBase target = mob.getAttackTarget();
        if (occupied() || !mob.isEntityAlive() || mob.isAiFrozenForTest() || mob.isSkillSuppressed()
                || mob.scriptedMode() != 0 || mob.companion.rescue.active() || !CombatRules.canHit(mob, target)
                || target.getEntityId() != id || mob.getDistanceSqToEntity(target) > 36
                || !mob.canEntityBeSeen(target) || !mob.ki.canPay(SkillRegistry.TELEPORT)
                || (target instanceof EntityPlayer && !mob.duel.open((EntityPlayer)target))) return;
        mob.guardRiposte(target);
    }

    // A rescue breaks even a high-health enemy's combo. Preserve an existing
    // launch or toughness break, and always push away from the protected player.
    void repelFrom(EntityPlayer player) {
        riposteTarget = -1;
        clearPressure();
        if (!launched()) {
            mob.interruptForHit();
            guard = counter = 0;
            stun = Math.max(stun, 10);
            mob.startAction("hit_heavy", stun);
            mob.motionY = Math.max(mob.motionY, .24);
        }
        recoil(player, broken ? .96 : .82);
        mob.velocityChanged = true;
    }

    private String nextFlinch() {
        left = !left;
        return left ? "hit_left" : "hit_right";
    }

    private void clearPressure() {
        pressure = threshold = previousGap = 0;
        pendingSlip = changedRhythm = false;
    }

    private void recoil(EntityLivingBase attacker, double impulse) {
        double dx = mob.posX - attacker.posX, dz = mob.posZ - attacker.posZ;
        double length = Math.max(.001, Math.hypot(dx, dz));
        pushX = dx / length * impulse;
        pushZ = dz / length * impulse;
    }

    // A second visual contact with terrain must not deal damage or extend the original stun.
    void touchDown(double fallingSpeed) {
        if (playerLaunch && !collided && fallingSpeed > .16 && mob.onGround) crash(true, 0, 0);
    }

    private void crash(boolean floor, double x, double z) {
        collided = true;
        double speed = Math.hypot(pushX, pushZ);
        if (floor && speed > .005) {
            // Use the incoming direction, never turn the slide toward a moving attacker.
            double start = broken ? .215 : .155;
            pushX *= start / speed;
            pushZ *= start / speed;
            slideTicks = Math.min(5, stun);
        } else {
            pushX = pushZ = 0;
            slideTicks = 0;
        }
        DbeKiImpact.terrain(mob, floor, x, z);
        mob.cancelAction();
        mob.startAction(floor ? "hit_floor" : "hit_wall", stun);
    }

    private void escapeStep() {
        int elapsed = LIFT_STEP.length - counter;
        boolean vertical = escape.yCoord != 0;
        double speed = vertical ? LIFT_STEP[elapsed] : .34 * Math.pow(.79, elapsed);
        double x = escape.xCoord * speed, y = escape.yCoord * speed, z = escape.zCoord * speed;
        boolean flying = mob.isFlightActive();
        if ((vertical && !flying) || !EscapeRoute.safeStep(mob, x, y, z, !flying)) {
            counter = 0;
            mob.cancelAction();
            return;
        }
        mob.moveInFlight(x, y, z);
    }

    void tick() {
        trackDbcWave();
        if (counter > 0) {
            escapeStep();
        } else if (slideTicks > 0) {
            if (EscapeRoute.safeStep(mob, pushX, 0, pushZ, true)) {
                mob.moveFromImpact(pushX, -.001, pushZ);
                slideTicks--;
            } else slideTicks = 0;
            pushX *= slideTicks > 0 ? .62 : 0;
            pushZ *= slideTicks > 0 ? .62 : 0;
        } else if (Math.abs(pushX) + Math.abs(pushZ) > .005) {
            double x = mob.posX, z = mob.posZ;
            mob.moveFromImpact(pushX, checkBeamFooting() ? -.001 : 0, pushZ);
            if (playerLaunch && !collided && mob.isCollidedHorizontally && Math.hypot(pushX, pushZ) >= .12) {
                double lostX = pushX - (mob.posX - x), lostZ = pushZ - (mob.posZ - z);
                if (Math.hypot(lostX, lostZ) > .01) crash(false, lostX, lostZ);
            }
            double drag = mob.isCollidedHorizontally ? 0 : spinningThrow ? .91 : .79;
            pushX *= drag;
            pushZ *= drag;
        }
        boolean trySlip = false;
        if (stopTicks > 0 && --stopTicks == 0 && !staggered()) {
            pushX = pushZ = 0;
            trySlip = pendingSlip;
        }
        if (strainTicks > 0 && --strainTicks == 0) playerStrain = 0;
        if (footing > 0) footing--;
        if (counterCooldown > 0) counterCooldown--;
        if (guardCooldown > 0) guardCooldown--;
        if (guard > 0) {
            EntityLivingBase target = mob.getAttackTarget();
            if (--guard == 0 || !CombatRules.canHit(mob, target) || target.getEntityId() != preparedFor) {
                guard = 0;
                mob.cancelAction();
                mob.startAction("recover", 7);
            }
        }
        if (stun > 0) {
            // Start bracing after the upward impulse. The animation spans the
            // remaining stun and the usual four recovery ticks, without extra i-frames.
            if (playerLaunch && stun == 7 && mob.isFlightActive() && !collided) {
                mob.cancelAction();
                mob.startAction("air_recover", stun + 3);
            }
            if (--stun == 0) {
                boolean recover = broken || "hit_heavy".equals(mob.getCurrentAction());
                pushX = pushZ = 0;
                slideTicks = 0;
                boolean airborne = playerLaunch && mob.isFlightActive()
                        && mob.isActionLocked() && "air_recover".equals(mob.getCurrentAction());
                if (!airborne) mob.cancelAction();
                if (playerLaunch) {
                    spinningThrow = playerLaunch = broken = false;
                    playerStrain = 0;
                    footing = 16;
                    if (!airborne) mob.startAction("recover", 4);
                } else {
                    if (broken) spent = 0;
                    broken = false;
                    if (recover) mob.startAction("recover", 6);
                }
            }
            return;
        }
        if (trySlip) {
            EntityLivingBase target = mob.getAttackTarget();
            if (!underBeam() && !attacking() && target instanceof EntityPlayer && target.getEntityId() == attackerId
                    && CombatRules.canHit(mob, target) && mob.getDistanceSqToEntity(target) < 25
                    && mob.canEntityBeSeen(target)) sidestep(target);
            if (counter == 0) clearPressure();
            return;
        }
        if (counter > 0 && --counter == 0) {
            // Finish the vertical pose before the flight controller can steer straight
            // back to the attacker's height. The ordinary hit path can interrupt it.
            if (escape.yCoord != 0) return;
            EntityLivingBase target = mob.getAttackTarget();
            mob.cancelAction();
            pushX = pushZ = 0;
            if (target instanceof EntityPlayer && target.getEntityId() == attackerId
                    && mob.getDistanceToEntity(target) <= DbeMobEntity.MELEE_ENTER_DISTANCE
                    && mob.air.aligned(target) && mob.canEntityBeSeen(target))
                mob.skillExecutor().use(SkillRegistry.MELEE_COMBO);
        }
    }
}
