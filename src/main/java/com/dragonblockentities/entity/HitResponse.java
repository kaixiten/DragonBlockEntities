package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import JinRyuu.JRMCore.JRMCoreConfig;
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
    private static final float NPC_BREAK_FRACTION = .099999F;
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
    private long comboEnd, comboLimit, reprieve;
    // Contact gates voluntary movement only. Never change hurtResistantTime,
    // toughness, the strike clock, or the original launch and landing deadlines.
    private long beamUntil;
    private EntityEnergyAtt dbcWave;
    private Vec3 dbcDirection;
    private double forceX,forceY,forceZ;
    private int forceTicks;
    private boolean broken, left;
    private static final int RAISE = 5, BLOCK = 8;
    private int guard, guardCooldown, preparedFor = -1;
    // A light tap is evidence of contact even if the target's float HP did not change.
    // Allow the next normal (10+ tick) punch to meet the guard.
    private static final int TAP_GUARD = 15;
    private boolean tapGuard, tapReply;
    private long guardReadyAt;
    private int riposteTarget = -1;
    // This read survives ordinary stagger. It counts paid, direct hits only.
    private int stringSource = -1, stringHits;
    private long lastStringHit, braceAfter, slipAfter;
    private long breakAt;
    // A paid escape or a caught recovery buys the attacker ONE clean
    // follow-up. Six linked taps precede the lift, send and finisher.
    private int replyPlayer = -1, replyTaps;
    private long replyBy, lastReply, punishReady;

    private void yieldReply(EntityPlayer p) {
        replyPlayer = p.getEntityId();
        // An intervening throw lasts almost three seconds. A clean
        // return after release still counts, provided it is the same foe.
        replyBy = mob.worldObj.getTotalWorldTime() + 120;
        lastReply = 0;
        replyTaps = 0;
    }

    private boolean cleanReply(EntityPlayer p, long now) {
        if (replyPlayer != p.getEntityId() || replyBy == 0) return false;
        boolean expired = replyTaps == 0 ? now > replyBy : now - lastReply > 7;
        if (expired || replyTaps >= 6) {
            replyBy = 0;
            return false;
        }
        if (now != lastReply) replyTaps++;
        lastReply = now;
        breakAt = 0;
        turnGuardUntil = 0;
        stringHits = pressureHits = 0;
        return true;
    }

    private long turnGuardUntil;
    private long readAfter;
    private int pressureHits;
    private boolean stringSlip;
    private boolean closeGuard, closeCounter;
    private int linkVictim = -1, linkShield, linkHurt, linkRevenge;
    private long linkTime;
    private static final float GUARD_BREAK = .20F;
    static final float BLOCKED_FRACTION = .35F;

    static boolean breaksGuard(float incoming, float maximum) {
        return incoming >= maximum * GUARD_BREAK;
    }

    // A single mob contact carries its result back to the attacker. No second hit
    // flash, launch or stale guard flag on a subsequent strike.
    static final class Strike extends EntityDamageSource {
        private final DbeMobEntity source;
        final boolean light;
        boolean blocked, resisted;
        private final boolean guarding;
        private final boolean peacefulDuel;

        Strike(DbeMobEntity attacker, EntityLivingBase target) {
            this(attacker, target, lightMove(attacker.getCurrentAction()));
        }

        private static boolean lightMove(String move) {
            return "lead_jab".equals(move) || "cross_punch".equals(move)
                    || move != null && move.startsWith("pair_") && !FighterCombo.finisher(move)
                    || "rush_jabs".equals(move) || "rush_kick".equals(move);
        }

        Strike(DbeMobEntity attacker, EntityLivingBase target, boolean light) {
            super("mob", attacker.combatHost == null ? attacker : attacker.combatHost);
            source = attacker;
            this.light = light;
            guarding = target instanceof EntityPlayer && PlayerRead.blocking((EntityPlayer)target);
            // Peaceful normally zeros mob damage before LivingHurtEvent. Let DBC
            // receive the original strike and apply its own defense and protection.
            peacefulDuel = target instanceof EntityPlayer
                    && target.worldObj.difficultySetting == net.minecraft.world.EnumDifficulty.PEACEFUL
                    && CombatRules.stat((EntityPlayer) target, "jrmcPwrtyp") == 1
                    && CombatRules.stat((EntityPlayer) target, "jrmcAccept") > 0
                    && CombatRules.bodyOf((EntityPlayer) target) > 0;
        }

        // Test actual DBC Body / health loss, never just attackEntityFrom's return
        // value. Leading sparks, throws and ki projectiles do not enter this path.
        boolean melee(EntityLivingBase victim, float damage) {
            if (!(victim instanceof net.minecraft.entity.player.EntityPlayerMP))
                return TitanBattle.hit(victim, this, damage);
            net.minecraft.entity.player.EntityPlayerMP player = (net.minecraft.entity.player.EntityPlayerMP)victim;
            if (!guarding && Clash.meet(player, source, false)) return false;
            double before = CombatRules.vitality(player);
            boolean casting = (light || FighterCombo.finisher(source.getCurrentAction())) && PlayerMelee.executingSkill(player);
            double vx = player.motionX, vy = player.motionY, vz = player.motionZ;
            boolean velocityPending = player.velocityChanged;
            // Mirror the player's combo rule only for the next confirmed basic
            // strike by this fighter. Keep vanilla protection against everyone else.
            HitResponse react = source.reaction;
            int shield = player.hurtResistantTime;
            long now = player.worldObj.getTotalWorldTime();
            long age = now - react.linkTime;
            boolean basic = MeleeTiming.forMove(source.currentModelKey(), source.getCurrentAction()) == MeleeTiming.FIGHTER;
            boolean link = basic && player.getEntityId() == react.linkVictim && age >= 6 && age < 10
                    && player.maxHurtResistantTime == 20 && shield > 10 && shield <= react.linkShield - age + 1
                    // hurtTime is a visual timer. Movement packets can advance it at
                    // a different rate. Match the actual revenge event and shield.
                    && player.hurtTime <= react.linkHurt && player.func_142015_aE() == react.linkRevenge
                    && player.getAITarget() == getEntity();
            boolean accepted;
            Runnable restore = casting ? PlayerMelee.protectWindup(player, this) : null;
            try {
                if (link) player.hurtResistantTime = 10;
                accepted = player.attackEntityFrom(this, damage);
            } finally {
                if (link && player.hurtResistantTime == 10) player.hurtResistantTime = shield;
                if (restore != null) restore.run();
            }
            react.linkVictim = -1;
            // A DBC guard can allow chip damage without firing a custom
            // parry event. That contact must not advance or launch the string.
            // A technique may still read a guarding opponent and wind up
            // a guard-breaker. Check the guard again on its final impact.
            if (guarding && (source.performingPair() || !light && source.skillExecutor().inPlayerCombo()))
                blocked = true;
            if (blocked) source.duel.read.parried(player);
            double after = CombatRules.vitality(player);
            if (!blocked && !guarding && after < before) {
                if (player == source.getAttackTarget()) source.duel.read.clearParries();
                source.ki.landedMelee();
                if (!player.isEntityAlive()) return accepted;
                boolean ender = FighterCombo.finisher(source.getCurrentAction());
                boolean earnedLaunch = ender && source.duel.completedChain(player);
                double scale = earnedLaunch ? 1 : casting ? 0 : !light && !ender ? 1
                        : PlayerMelee.lightImpact(player, source, false, before - after, PlayerMelee.maxVitality(player, before));
                // Keep the lead blows compact. No accumulating vertical pop or flight drift.
                if (light && source.performingPair()) scale = Math.min(scale, .42);
                resisted = scale == 0;
                if (scale < 1) {
                    // Attenuate only this hit's velocity change. Preserve flight
                    // and the target's own movement during a protected skill.
                    player.motionX = vx + (player.motionX - vx) * scale;
                    double blendedY = vy + (player.motionY - vy) * scale;
                    player.motionY = light && !resisted && !velocityPending
                            ? source.air.flightY(player, blendedY) : blendedY;
                    player.motionZ = vz + (player.motionZ - vz) * scale;
                    if (resisted) player.velocityChanged = velocityPending;
                }
                // A fighter who absorbs the blow without flinching still took damage.
                if (basic) {
                    react.linkTime = now;
                    react.linkVictim = player.getEntityId();
                    react.linkShield = player.hurtResistantTime;
                    react.linkHurt = player.hurtTime;
                    react.linkRevenge = player.func_142015_aE();
                }
                if (scale == 1) MeleePause.queue(player);
                PlayerMelee.landed(player, source, light, scale);
            }
            return accepted;
        }

        @Override
        public boolean isDifficultyScaled() {
            return !peacefulDuel && super.isDifficultyScaled();
        }
    }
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
    boolean holdingGround() { return stopTicks > 0 || staggered() || underBeam() || forceTicks>0; }
    boolean canHoldGuardHeight() { return !staggered() && !underBeam() && forceTicks == 0; }

    void kiImpulse(double x,double y,double z,boolean stream) {
        if (playerLaunch || spinningThrow || broken) return;
        if (stream) {
            if (!underBeam()) stopTravel(0);
            // The lock bridges one missing collision sample. Displacement
            // itself requires a fresh beam contact every tick.
            beamUntil=mob.worldObj.getTotalWorldTime()+3;
        } else stopTravel(0);
        pushX=pushZ=0;
        slideTicks=0;
        forceX=x; forceY=y; forceZ=z;
        forceTicks=stream?1:6;
        if (!mob.isActionLocked() && !attacking()) mob.startAction("hit_heavy",stream?8:6);
    }

    void dbcContact(EntityEnergyAtt wave, Vec3 direction) {
        dbcWave = wave;
        dbcDirection=direction;
        KiImpulse.apply(mob,direction,.42,.01,true);
    }

    private EntityEnergyAtt trackDbcWave() {
        if (dbcWave == null) return null;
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
        } else if (dbcWave.shooterHolds && dbcWave.getShrink() == 0) {
            KiImpulse.apply(mob,dbcDirection,.42,.01,true);
            // DBC nearly stops a held shot after contact. Leaving its nose
            // behind would repeatedly lose the target and restart the shot.
            if (JRMCoreConfig.ContinuesEnergyAttackTargetSlowdown && !JRMCoreConfig.ContinuesEnergyAttackEnemyLock
                    && Math.abs(dbcWave.motionX)+Math.abs(dbcWave.motionY)+Math.abs(dbcWave.motionZ)<.15)
                return dbcWave;
        }
        return null;
    }
    boolean countering() { return counter > 0; }
    boolean preparing() { return guard > 0; }
    boolean occupied() { return staggered() || countering() || preparing() || mob.evasion.active(); }

    // Read a tell at range before committing. The five-tick windup is vulnerable.
    void anticipate(EntityLivingBase target) {
        if (target instanceof DbeMobEntity) {
            DbeMobEntity other = (DbeMobEntity)target;
            if (other.getAttackTarget() != mob || other.reaction.preparing()) return;
            double distance = mob.getDistanceToEntity(other);
            double approach = (mob.posX - other.posX) * (other.posX - other.prevPosX)
                            + (mob.posZ - other.posZ) * (other.posZ - other.prevPosZ);
            if (distance > DbeMobEntity.MELEE_ENTER_DISTANCE && distance <= 4.5
                    && approach > .15 * distance && !other.isCasting()) prepare(other);
            return;
        }
        if (!(target instanceof EntityPlayer)) return;
        if (mob.evasion.passivePercent() > 0) return;
        double distance = mob.getDistanceToEntity(target);
        PlayerRead read = mob.duel.read;
        // The NPC closing in from behind is not the player rushing at us.
        boolean rushing = target.isSprinting() && read.approaching();
        boolean fastReturn = (read.incoming() || read.headOn()) && !mob.mind.holdsBack();
        double range = fastReturn ? 7.5 : 6.5;
        // A stationary opponent can keep swinging after a knockback. Don't
        // brace outside the four-block block check unless they are closing in.
        boolean swing = target.isSwingInProgress && (distance <= 4 || read.approaching());
        boolean earlySwing = read.trades() && swing;
        if (distance >= (earlySwing ? 3 : 3.5) && distance <= range
                && (fastReturn || rushing || swing)) prepare(target);
    }

    // Called at the start of a visible heavy windup. A jab at point blank gives no warning.
    void heavyTell(DbeMobEntity attacker) {
        if (attacker.getAttackTarget() == mob && attacker.canLandStrike(mob)) prepare(attacker);
    }

    private void prepare(EntityLivingBase target) {
        if (mob.getProfile().role.ordinary()) return;
        if (guardCooldown > 0 || occupied() || holdingGround() || mob.isActionLocked() || mob.isSkillSuppressed()
                || mob.getAttackTarget() != target || !CombatRules.canHit(mob, target)
                || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive() || mob.scriptedMode() != 0
                || mob.ki.charging() || mob.companion.rescue.active()
                || !facing(target, mob.rotationYaw) || !mob.canEntityBeSeen(target)) return;
        if (!mob.startAction("guard", RAISE + BLOCK)) return;
        closeGuard = false;
        tapGuard = false;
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
        return dx * dx + dz * dz < .04 || dz * Math.cos(rad) - dx * Math.sin(rad) > Math.hypot(dx, dz) * .5;
    }

    boolean canBlock(net.minecraft.util.DamageSource source, float amount) {
        if (guard <= 0) return false;
        long elapsed = mob.worldObj.getTotalWorldTime() - guardReadyAt;
        if (elapsed < 0 || elapsed >= (tapGuard ? TAP_GUARD : BLOCK) || breaksGuard(amount, mob.getMaxHealth())
                || source.isProjectile() || source.isMagicDamage() || source.isUnblockable() || PlayerEvasion.isKi(source)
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

    // True means the host must keep its own pre-hit movement. A bare punch
    // never adds to the weapon/finisher break meter, even after repeated hits.
    private boolean lightTap(EntityPlayer player, boolean blocked) {
        if (!CombatRules.canHit(mob, player) || mob.getDistanceSqToEntity(player) > 16
                || mob.getAttackTarget() != player || !mob.canEntityBeSeen(player)) return true;
        DbeKiImpact.contact(player, mob, blocked ? DbeKiImpact.GUARD : DbeKiImpact.LIGHT, .65F);
        mob.duel.struck(player, false);
        noteMelee(player);
        if (blocked) {
            stopTravel(2, true);
            closeGuard = tapGuard = false;
            clearPressure();
            mob.startAction("guard_hit", 3);
            riposteTarget = player.getEntityId();
            closeCounter = tapReply = true;
            stringHits = 0;
            return true;
        }
        if (mob.getProfile().role.ordinary() || !facing(player, mob.rotationYaw)
                || guardCooldown > 0 || occupied() || holdingGround() || attacking() || broken || playerLaunch
                || mob.isCasting() || mob.ki.charging() || mob.grab.held() || mob.contest != null || underBeam()
                || mob.isSkillSuppressed() || mob.scriptedMode() != 0 || mob.companion.rescue.active()
                || mob.isActionLocked() || !mob.startAction("guard", TAP_GUARD + 1)) return true;
        closeGuard = tapGuard = true;
        guard = TAP_GUARD + 1;
        guardReadyAt = mob.worldObj.getTotalWorldTime() + 1;
        guardCooldown = 42;
        guardYaw = mob.rotationYaw;
        preparedFor = player.getEntityId();
        mob.getNavigator().clearPathEntity();
        return true;
    }

    boolean hit(EntityLivingBase attacker, float damage, boolean direct, boolean blocked, float incoming, boolean bare) {
        if (bare && direct && attacker instanceof EntityPlayer && mob.comboContact == null
                && damage <= .001F * mob.getMaxHealth()) return lightTap((EntityPlayer)attacker, blocked);
        if (!bare || !direct || blocked || !(attacker instanceof EntityPlayer) || mob.comboContact != null) {
            hit(attacker, damage, direct, blocked, incoming);
            return false;
        }
        if (!(damage > 0) || !CombatRules.canHit(mob, attacker)) return true;
        EntityPlayer player = (EntityPlayer)attacker;
        double distanceSq = mob.getDistanceSqToEntity(player);
        if (distanceSq <= 16) DbeKiImpact.contact(player, mob, DbeKiImpact.LIGHT, .72F);
        mob.duel.struck(player, false);
        if (broken || playerLaunch || staggered() || attacking() || mob.isCasting() || mob.ki.charging()
                || mob.grab.held() || mob.contest != null || mob.evasion.active() || countering() || underBeam())
            return true;
        double scale = PlayerMelee.lightImpact(player, mob, true, damage, mob.getMaxHealth());
        if (scale == 0) return true;
        guardCooldown = Math.max(guardCooldown, 35);
        noteMelee(player);
        float fraction = damage / Math.max(1F, mob.getMaxHealth());
        boolean slip = distanceSq < 25 && readCombo(player, fraction);
        int pause = Math.max(1, (int)Math.round((slip ? 4 : 5) * scale));
        stopTravel(pause);
        readString(player, true);
        if (mob.evasion.active() || guard > 0 || countering() || staggered()) return false;
        if (slip && fraction < FLINCH) {
            sidestep(player);
            return false;
        }
        pendingSlip = slip;
        if (!mob.isActionLocked()) mob.startAction(nextFlinch(), pause);
        recoil(player, .085 * scale);
        return false;
    }

    private void noteMelee(EntityPlayer opponent) {
        if (attackerId != opponent.getEntityId()) {
            clearPressure();
            readUntil = 0;
        }
        attackerId = opponent.getEntityId();
        meleeUntil = mob.ticksExisted + 240;
    }

    // Damage, threat and meter gain have already been applied. Let a fighter
    // close through light scatter, but keep counting it towards the same break
    // budget as any other unguarded NPC hit. Hovering alone is not a dash.
    boolean rideThroughRain(float damage) {
        if (!(damage > 0) || !mob.chaseFlight() || !mob.isFlightActive()
                || occupied() || holdingGround() || broken || playerLaunch) return false;
        float fraction = damage / Math.max(1F, mob.getMaxHealth());
        if (fraction >= FLINCH || spent + fraction >= NPC_BREAK_FRACTION) return false;
        spent += fraction;
        guardCooldown = Math.max(guardCooldown, 35);
        return true;
    }

    void hit(EntityLivingBase attacker, float damage, boolean direct, boolean blocked, float incoming) {
        if (damage <= 0) return;
        breakAt = 0;
        if (direct && mob.comboContact != null && mob.comboContact.player == attacker) {
            mob.comboContact.blocked = blocked;
            // Resolve once after the player's complete damage transaction (including DBC).
            if (!blocked) return;
        }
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
            if (direct) noteMelee(opponent);
            boolean shatter = !blocked && spendPlayerStrain(fraction, direct);
            mob.duel.struck(opponent, shatter);
            if (!blocked) {
                playerHit(opponent, fraction, direct, shatter);
                return;
            }
        }

        boolean punish = blocked && closeGuard && player;
        tapGuard = tapReply = false;
        closeGuard = false;
        int pause = punish ? 3 : blocked ? 6 : attacker instanceof DbeMobEntity ? 5 : 8;
        if (!valid && player && attacking()) return;
        stopTravel(pause, valid && blocked && direct);
        if (!valid) return;

        if (blocked) {
            if (player) DbeKiImpact.contact(attacker, mob, DbeKiImpact.GUARD, .72F);
            clearPressure();
            mob.startAction("guard_hit", pause);
            recoil(attacker, .024);
            mob.mind.tick(attacker);
            closeCounter = punish;
            stringHits = 0;
            if (punish || mob.getProfile().canTeleport && mob.counterEnergy.ready() && mob.mind.wantsRiposte(incoming))
                riposteTarget = attacker.getEntityId();
            return;
        }

        // Keep the NPC duel budget and timing independent of the player combo.
        spent += fraction;
        boolean shatter = spent >= NPC_BREAK_FRACTION;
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

    // A turn can be read against ordinary punches. The first linked
    // PlayerCombat reply has its own bounded window above.
    void sawKickTurn(EntityPlayer p) {
        if (p.getEntityId() == stringSource && mob.getDistanceSqToEntity(p) <= 6.25)
            turnGuardUntil = mob.worldObj.getTotalWorldTime() + 12;
    }

    // Connected combo attacks break an existing wind-up even on high-HP opponents.
    // A tight string earns a brace sooner than staggered attacks. The
    // longer pressure count survives a block, but never crosses opponents.
    private void readString(EntityPlayer p, boolean light) {
        if (mob.getProfile().role.ordinary()) return;
        long now = mob.worldObj.getTotalWorldTime();
        breakAt = 0;
        if (!light || mob.getAttackTarget() != p || mob.grab.held() || mob.contest != null
                || mob.isSkillSuppressed() || mob.scriptedMode() != 0
                || mob.companion.rescue.active() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || underBeam() || playerLaunch || broken || mob.evasion.active() || mob.getDistanceSqToEntity(p) > 16
                || !CombatRules.canHit(mob, p) || !mob.canEntityBeSeen(p)) {
            stringHits = 0;
            turnGuardUntil = 0;
            return;
        }
        if (stringSource == p.getEntityId() && now == lastStringHit) return;
        if (stringSource != p.getEntityId()) turnGuardUntil = 0;
        if (stringSource != p.getEntityId() || now - lastStringHit > 40) pressureHits = 0;
        long beat = now - lastStringHit;
        if (stringSource != p.getEntityId() || beat > 13) stringHits = 0;
        stringSource = p.getEntityId();
        lastStringHit = now;
        boolean read = ++pressureHits >= 5 && now >= readAfter && mob.evasion.passivePercent() == 0;
        ++stringHits;
        boolean turnGuard = turnGuardUntil > now && stringHits == 2 && beat <= 7 && now >= braceAfter
                && mob.getDistanceSqToEntity(p) <= 6.25 && facing(p, mob.rotationYaw);
        if (stringHits >= 2) turnGuardUntil = 0;
        // Take the third light in full. A deliberate pause or a heavy ender beats this read.
        if (stringHits == 3 && beat <= 10 && !read && canBreakString(p)) {
            breakAt = now + 2;
            return;
        }
        if (!turnGuard && stringHits < (beat <= 3 ? 3 : 4) && !read) return;
        // A second uninterrupted sequence can be stepped out of even while
        // brace is cooling down. Verify both the lane and the return reach.
        Vec3 step = null;
        if (!read && now < braceAfter) {
            if (now < slipAfter || mob.getDistanceSqToEntity(p) > 6.25) return;
            double x = mob.posX - p.posX, z = mob.posZ - p.posZ;
            double len = Math.max(.01, Math.hypot(x,z));
            if (len <= .01) return;
            for (int sign : new int[] { left ? 1 : -1, left ? -1 : 1 }) {
                double dx = (sign*z*.48 + x*.48)/len, dz = (-sign*x*.48 + z*.48)/len;
                if (Math.hypot(x+dx*1.3, z+dz*1.3) <= DbeMobEntity.MELEE_ENTER_DISTANCE && EscapeRoute.clear(mob, dx, 0, dz)) {
                    step = Vec3.createVectorHelper(dx,0,dz);
                    break;
                }
            }
            if (step == null) return;
        }
        stringHits = 0;
        mob.cancelAction();
        clearPressure();
        stun = counter = stopTicks = 0;
        comboEnd = comboLimit = 0;
        pushX = pushZ = 0;
        pendingSlip = false;
        if (read) {
            readAfter = now + 110;
            pressureHits = guard = 0;
            closeGuard = false;
            yieldReply(p);
            mob.evasion.readPressure(p);
            return;
        }
        if (step != null) {
            slipAfter = now + 42;
            guard = 0;
            attackerId = p.getEntityId();
            counter = LIFT_STEP.length;
            escape = step;
            stringSlip = true;
            mob.startAction("dodge", counter);
            CombatSounds.dodge(mob);
            return;
        }
        braceAfter = now + 36;
        mob.commitStrike(p);
        closeGuard = true;
        tapGuard = false;
        guard = 1 + BLOCK;
        guardReadyAt = now + 1;
        guardCooldown = Math.max(guardCooldown, guard);
        preparedFor = p.getEntityId();
        guardYaw = mob.rotationYaw;
        mob.startAction("guard", guard);
    }

    // Only the next direct light from the opponent being read can whiff.
    // No immunity to a charged hit, projectile, other attacker or an interrupted step.
    boolean slipsLight(net.minecraft.util.DamageSource source) {
        if (!stringSlip || counter <= 0 || mob.comboContact == null || !mob.comboContact.light
                || !mob.isActionLocked() || !"dodge".equals(mob.getCurrentAction())
                || source.getSourceOfDamage() != source.getEntity() || source.isProjectile()
                || source.isMagicDamage() || source.isUnblockable() || PlayerEvasion.isKi(source)) return false;
        EntityPlayer p = mob.comboContact.player;
        return source.getEntity() == p && p == mob.getAttackTarget() && p.getEntityId() == attackerId;
    }

    // Repeated hits share a deadline, so holding attack cannot refresh stun forever.
    boolean combo(EntityPlayer opponent, String effect, int duration, double scale) {
        long now = mob.worldObj.getTotalWorldTime();
        if (mob.grab.held() || mob.contest != null || now < reprieve) return false;
        boolean tap = "TAP".equals(effect);
        if (tap) duration = (int)Math.round(duration * scale);
        if (opponent != mob.getAttackTarget() || opponent.getEntityId() != replyPlayer || !tap)
            replyBy = 0;
        if (tap && now >= punishReady && opponent == mob.getAttackTarget() && mob.isActionLocked()
                && ("recover".equals(mob.getCurrentAction()) || "air_recover".equals(mob.getCurrentAction()))) {
            yieldReply(opponent);
            punishReady = now + 100;
        }
        if (now > comboEnd || comboLimit == 0) comboLimit = now + 56;
        if (now >= comboLimit) {
            reprieve = now + 12;
            return false;
        }
        comboEnd = Math.min(comboLimit, now + duration);
        if (comboEnd == comboLimit || "FINISH".equals(effect) || "DOWN".equals(effect))
            reprieve = comboEnd + 9;
        clearPressure();
        mob.duel.struck(opponent, true);
        if (mob.evasion.active()) mob.evasion.stop();
        mob.stopForImpact();
        mob.interruptForHit();
        guard = counter = slideTicks = stopTicks = strainTicks = 0;
        playerStrain = 0;
        guardCooldown = 16;
        riposteTarget = -1;
        meleeUntil = mob.ticksExisted + 240;
        attackerId = opponent.getEntityId();
        stun = (int)(comboEnd - now);
        broken = spinningThrow = collided = playerLaunch = false;
        double speed = .105, lift = 0;
        String pose = nextFlinch();
        switch (effect) {
            case "LIFT":   speed = .08; lift = .55; playerLaunch = true; break;
            case "SEND":   speed = .47; lift = .36; playerLaunch = true; break;
            case "FINISH": speed = 1.24; lift = .42; playerLaunch = true; break;
            case "DOWN":   speed = .54; lift = -1.15; playerLaunch = true; break;
            case "CRUSH":  speed = 1.16; lift = .30; playerLaunch = true; break;
            case "STUN":   pose = "stagger"; break;
            case "HEAVY":  speed = .29; lift = .135; pose = "hit_heavy"; break;
        }
        recoil(opponent, speed * scale);
        mob.motionY = lift;
        mob.velocityChanged = true;
        mob.startAction(playerLaunch ? "hit_heavy" : pose, stun);
        if (!tap || !cleanReply(opponent, now)) readString(opponent, tap);
        return true;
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
        readString(opponent, direct && fraction < PLAYER_HEAVY);
        if (mob.evasion.active() || guard > 0 || countering() || staggered()) return;
        if (slip && fraction < FLINCH) {
            sidestep(opponent);
            return;
        }
        pendingSlip = slip;
        if (slip) stopTicks = 4;
        recoil(opponent, .024);
    }

    private void stopTravel(int pause) {
        stopTravel(pause, false);
    }

    private void stopTravel(int pause, boolean guarded) {
        mob.stopForImpact(guarded && canHoldGuardHeight());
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
        if (mob.getProfile().role.ordinary()) return false;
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
        stringSlip = false;
        escape = route;
        if (route.yCoord == 0) mob.startAction("dodge", counter);
        else mob.startAction(route.yCoord > 0 ? "air_slip_up" : "air_slip_down", counter + 5);
        CombatSounds.dodge(mob);
        pushX = pushZ = 0;
        mob.auraBurst(9);
    }

    private boolean canBreakString(EntityPlayer p) {
        return (stun > 0 || stopTicks > 0) && !playerLaunch && !broken && !spinningThrow
                && !underBeam() && forceTicks == 0 && guard == 0 && counter == 0 && !mob.evasion.active()
                && !mob.grab.held() && mob.contest == null && !mob.companion.rescue.active()
                && !mob.isSkillSuppressed() && mob.scriptedMode() == 0
                && !mob.strikeCommitted() && !mob.skillExecutor().isBusy() && !mob.skillExecutor().isWaveActive()
                && mob.isEntityAlive() && mob.getAttackTarget() == p && CombatRules.canHit(mob, p)
                && mob.getDistanceSqToEntity(p) <= 16 && mob.canEntityBeSeen(p)
                && mob.getProfile().canTeleport && mob.counterEnergy.ready();
    }

    private boolean tryBreakString() {
        if (breakAt == 0) return false;
        long now = mob.worldObj.getTotalWorldTime();
        if (now < breakAt) return false;
        boolean onTime = now == breakAt;
        breakAt = 0;
        EntityLivingBase target = mob.getAttackTarget();
        if (!onTime || !(target instanceof EntityPlayer) || target.getEntityId() != stringSource
                || !canBreakString((EntityPlayer)target)) return false;
        // Release only the contact lock for the existing blink collision check.
        // A blocked route must not buy a free escape or change the stagger clock.
        int oldStun = stun, oldStop = stopTicks;
        stun = stopTicks = 0;
        if (!mob.breakStringWithKick((EntityPlayer)target)) {
            stun = oldStun;
            stopTicks = oldStop;
            return false;
        }
        comboEnd = comboLimit = 0;
        pushX = pushZ = 0;
        slideTicks = stringHits = pressureHits = 0;
        yieldReply((EntityPlayer)target);
        riposteTarget = -1;
        clearPressure();
        return true;
    }

    // Called after processing the previous punch. A newly committed counter gets
    // its full three-tick contact window, just like an ordinary attack.
    void tryRiposte() {
        if (mob.getProfile().role.ordinary()) return;
        if (tryBreakString()) return;
        if (riposteTarget == -1 || holdingGround()) return;
        int id = riposteTarget;
        boolean close = closeCounter;
        boolean tap = tapReply;
        tapReply = false;
        riposteTarget = -1;
        closeCounter = false;
        EntityLivingBase target = mob.getAttackTarget();
        if (occupied() || !mob.isEntityAlive() || mob.isSkillSuppressed()
                || mob.scriptedMode() != 0 || mob.companion.rescue.active() || !CombatRules.canHit(mob, target)
                || target.getEntityId() != id || mob.getDistanceSqToEntity(target) > 36
                || !mob.canEntityBeSeen(target) || !close && !mob.counterEnergy.ready()) return;
        if (target instanceof EntityPlayer) {
            if (close) mob.duel.recoverParry((EntityPlayer)target);
            if (!mob.duel.open((EntityPlayer)target)) return;
        }
        if (close) {
            if (!facing(target, guardYaw)) return;
            if ("guard_hit".equals(mob.getCurrentAction())) mob.cancelAction();
            if (target instanceof EntityPlayer) yieldReply((EntityPlayer)target);
            if (tap && target instanceof EntityPlayer) {
                mob.punishTap((EntityPlayer)target);
                return;
            }
            if (mob.skillExecutor().use(SkillRegistry.GRAB)) return;
            mob.closeRiposte(target, false);
        } else mob.guardRiposte(target);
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
        if (turnGuardUntil != 0) {
            EntityLivingBase target = mob.getAttackTarget();
            if (turnGuardUntil <= mob.worldObj.getTotalWorldTime() || target == null
                    || target.getEntityId() != stringSource || mob.getDistanceSqToEntity(target) > 16
                    || !mob.canEntityBeSeen(target)) turnGuardUntil = 0;
        }
        EntityEnergyAtt held=trackDbcWave();
        if (forceTicks>0 && (playerLaunch || broken || !KiImpulse.movable(mob))) forceTicks=0;
        if (forceTicks>0) {
            // Bypass voluntary travel locks, but still sweep the real bounding box.
            mob.motionX=mob.motionY=mob.motionZ=0;
            double x=mob.posX, y=mob.posY, z=mob.posZ;
            mob.moveFromImpact(forceX,forceY,forceZ);
            if (held!=null) {
                // Follow only the displacement allowed by block collision.
                Vec3 from=Vec3.createVectorHelper(held.posX,held.posY,held.posZ);
                Vec3 to=from.addVector(mob.posX-x,mob.posY-y,mob.posZ-z);
                if (mob.worldObj.rayTraceBlocks(from,to)==null)
                    held.setPosition(to.xCoord,to.yCoord,to.zCoord);
            }
            forceTicks--;
            forceX*=.76;
            forceZ*=.76;
            forceY=forceY*.80-(mob.isFlightActive()?0:.045);
        } else if (counter > 0) {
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
                tapGuard = false;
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
            if (stringSlip) {
                stringSlip = false;
                if (target instanceof EntityPlayer && target.getEntityId() == attackerId
                        && CombatRules.canHit(mob, target) && !mob.isSkillSuppressed()
                        && mob.scriptedMode() == 0 && !underBeam() && mob.canEntityBeSeen(target)) {
                    mob.getLookHelper().setLookPositionWithEntity(target, 90, 60);
                    mob.closeRiposte(target, true);
                }
                return;
            }
            if (target instanceof EntityPlayer && target.getEntityId() == attackerId
                    && mob.getDistanceToEntity(target) <= DbeMobEntity.MELEE_ENTER_DISTANCE
                    && mob.air.aligned(target) && mob.canEntityBeSeen(target))
                mob.skillExecutor().use(SkillRegistry.MELEE_COMBO);
        }
    }
}
