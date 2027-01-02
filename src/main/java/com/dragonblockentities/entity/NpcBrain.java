package com.dragonblockentities.entity;

import com.dragonblockentities.combat.FlightApproach;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

/** Server-only target ownership and movement. Skills consume the selected target. */
public final class NpcBrain {
    public enum State { DEATH, ABSORB, STAGGER, GUARD, COUNTER, CHARGE, DASH, EVADE, RANGED, MELEE, FLY, ALERT, DISENGAGE, CHASE, FOLLOW, FOLLOW_AIR, RESCUE, IDLE, PURSUIT, SUPPORT }

    private final DbeMobEntity mob;
    private State state = State.IDLE;
    private int lastTargetId = -1, alertTicks, hiddenTicks, nextScan, nextPath;
    private double homeX, homeY, homeZ;
    private boolean homeSet;
    private int nextRecall;
    private DbeMobEntity interceptor;
    private int interceptUntil;

    public NpcBrain(DbeMobEntity mob) { this.mob = mob; }
    public State state() { return state; }

    void stopCombat() {
        setTarget(null);
        // A host may acquire its first target *after* a projectile raised the
        // shield. Reset pursuit without canceling that target-independent guard.
        // Detaching the host still explicitly interrupts all actions.
        boolean braced = mob.combatHost != null && KiBarrier.remaining(mob) > 0;
        if (!mob.reaction.staggered() && !braced) mob.interruptForHit();
        state = State.IDLE;
    }

    private void setTarget(EntityLivingBase target) {
        interceptor = null;
        if (target != mob.getAttackTarget()) mob.companion.rescue.stopFollowUp();
        mob.setAttackTarget(target);
        hiddenTicks = 0;
        nextPath = 0;
        mob.getNavigator().clearPathEntity();
        if (target == null) {
            lastTargetId = -1;
            mob.angerLevel = 0;
        } else {
            mob.angerLevel = DbeMobEntity.ANGER_KEEP_ALIVE + mob.getRNG().nextInt(DbeMobEntity.ANGER_KEEP_ALIVE_JITTER);
        }
    }

    void retaliate(EntityLivingBase attacker) {
        if (mob.companion.rescue.active() || !mob.getProfile().aggressive || mob.getProfile().trainer
                || !CombatRules.canHit(mob, attacker) || mob.getDistanceSqToEntity(attacker) > 64 * 64) return;
        EntityLivingBase old = mob.getAttackTarget();
        if (old == attacker || !(attacker instanceof EntityPlayer) && TitanBattle.dueling(mob)) return;
        // A companion who actually lands a close hit can draw a pursuer off the player.
        // Keep a committed cast intact and let the player keep an ongoing melee duel.
        boolean intercept = old instanceof EntityPlayer && attacker instanceof DbeMobEntity
            && ((DbeMobEntity) attacker).companion.belongsTo((EntityPlayer) old)
            && mob.getDistanceSqToEntity(attacker) <= 3 * 3 && mob.getDistanceSqToEntity(old) > 3 * 3;
        boolean busy = mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive();
        if (intercept && busy) {
            interceptor = (DbeMobEntity) attacker;
            interceptUntil = mob.ticksExisted + 40;
        } else if (!CombatRules.canHit(mob, old) || (!busy && (intercept || (mob.getDistanceSqToEntity(old) > 36
                && mob.getDistanceSqToEntity(attacker) < mob.getDistanceSqToEntity(old) * .6)))) {
            setTarget(attacker);
        }
    }

    private void checkInterception() {
        if (interceptor == null) return;
        EntityLivingBase target = mob.getAttackTarget();
        if (mob.ticksExisted > interceptUntil || !(target instanceof EntityPlayer)
                || interceptor.companion.owner() != target || interceptor.companion.waiting()
                || !CombatRules.canHit(mob, interceptor) || mob.getDistanceSqToEntity(target) <= 9
                || mob.getDistanceSqToEntity(interceptor) > 25) {
            interceptor = null;
        } else if (!mob.skillExecutor().isBusy() && !mob.skillExecutor().isWaveActive()
                && mob.canEntityBeSeen(interceptor)) {
            setTarget(interceptor);
        }
    }

    void interceptedBy(DbeMobEntity helper, EntityPlayer leader) {
        EntityLivingBase current = mob.getAttackTarget();
        if ((current == leader || current == null) && CombatRules.canHit(mob, helper)) setTarget(helper);
    }

    // Observe before resolving the old punch or dash. A hit on the helper still
    // takes precedence over rescue, but the request survives a short flinch.
    void checkRescue() {
        EntityPlayer leader = mob.companion.owner();
        CompanionRescue rescue = mob.companion.rescue;
        rescue.observe(leader);
        EntityLivingBase threat = rescue.threat();
        if (threat == null || mob.reaction.holdingGround() || mob.reaction.occupied()
                || mob.scriptedMode() == 1) return;
        if (!rescue.active()) {
            setTarget(threat);
            lastTargetId = threat.getEntityId();
            alertTicks = 0;
            rescue.begin(leader);
        }
    }

    private EntityLivingBase acquire(boolean playersOnly) {
        if (mob.combatHost != null) return null;
        if (mob.ticksExisted < nextScan || !mob.getProfile().aggressive || mob.getProfile().trainer) return null;
        nextScan = mob.ticksExisted + 10 + mob.getRNG().nextInt(5);
        EntityLivingBase best = null;
        double nearest = 48 * 48;
        Class<? extends EntityLivingBase> type = playersOnly ? EntityPlayer.class : EntityLivingBase.class;
        for (Object item : mob.worldObj.getEntitiesWithinAABB(type, mob.boundingBox.expand(48, 48, 48))) {
            EntityLivingBase other = (EntityLivingBase) item;
            double d = mob.getDistanceSqToEntity(other);
            if (d >= nearest || !CombatRules.canAcquire(mob, other) || !mob.canEntityBeSeen(other)) continue;
            best = other;
            nearest = d;
        }
        return best;
    }

    public State tick() {
        if (!homeSet) {
            homeX = mob.posX;
            homeY = mob.posY;
            homeZ = mob.posZ;
            homeSet = true;
        }
        // Decisions below read the previous state for follow hysteresis. Commit
        // only after all higher-priority reactions have had their opportunity.
        state = chooseState();
        return state;
    }

    private State chooseState() {
        if (!mob.isEntityAlive()) return State.DEATH;
        if (Hakai.isMarked(mob)) return State.STAGGER;
        if (mob.evasion.active()) return State.EVADE;
        if (mob.combatHost == null) checkInterception();
        if (mob.reaction.holdingGround()) return State.STAGGER;
        if (mob.reaction.countering()) return State.COUNTER;
        EntityPlayer leader = mob.companion.owner();
        boolean escortDuel = false;
        if (mob.companion.bound()) {
            State order = companionOrder(leader);
            if (order != null) return order;
            escortDuel = TitanBattle.escortDuel(mob, leader);
            if (!escortDuel && mob.getDistanceSqToEntity(leader) > 24 * 24) return recall(leader);
        }
        if (mob.scriptedMode() == 1) return State.ABSORB;
        if (mob.scriptedMode() == 2) return State.DASH;
        if (mob.scriptedMode() == 3) return State.EVADE;
        double homeDistance = leader == null ? mob.getDistanceSq(homeX, homeY, homeZ) : mob.getDistanceSqToEntity(leader);
        EntityLivingBase target = selectTarget(leader, escortDuel, homeDistance);
        if (target != null) return engage(target);
        if (leader != null) return follow(leader, homeDistance);
        return homeDistance > 4 ? State.DISENGAGE : State.IDLE;
    }

    /** A waiting or rescuing companion cannot also start another attack. */
    private State companionOrder(EntityPlayer leader) {
        if (leader == null || mob.companion.waiting()) {
            if (mob.getAttackTarget() != null || mob.scriptedMode() != 0 || mob.skillExecutor().isBusy()
                    || mob.skillExecutor().isWaveActive()) stopCombat();
            return State.IDLE;
        }
        if (mob.companion.rescue.active()) {
            EntityLivingBase threat = mob.companion.rescue.threat();
            if (mob.getAttackTarget() != threat) setTarget(threat);
            hiddenTicks = mob.canEntityBeSeen(threat) ? 0 : hiddenTicks + 1;
            return State.RESCUE;
        }
        return null;
    }

    private State recall(EntityPlayer leader) {
        if (mob.getAttackTarget() != null || mob.isCasting() || mob.skillExecutor().isWaveActive()) stopCombat();
        if (mob.ticksExisted >= nextRecall) {
            nextRecall = mob.ticksExisted + 20;
            if (mob.companion.placeNear(leader)) return State.IDLE;
        }
        return mob.hasFlightAbility() ? State.FOLLOW_AIR : State.FOLLOW;
    }

    private EntityLivingBase selectTarget(EntityPlayer leader, boolean escortDuel, double homeDistance) {
        EntityLivingBase target = mob.getAttackTarget();
        if (target != null) {
            if (mob.canEntityBeSeen(target)) hiddenTicks = 0;
            else hiddenTicks++;
            // Repeated launches can carry both fighters well beyond the spawn
            // leash. Keep a live player duel tied to the actual gap and sight.
            boolean giantDuel = escortDuel || leader == null && TitanBattle.match(mob, target) && TitanBattle.qualifies(mob);
            boolean followBeyondHome = giantDuel || leader == null && target instanceof EntityPlayer;
            if (!CombatRules.canHit(mob, target)
                    || (giantDuel ? !TitanBattle.inPursuitRange(mob, target) : mob.getDistanceSqToEntity(target) > 64 * 64)
                    || (!followBeyondHome && homeDistance > 72 * 72) || hiddenTicks > 80
                    || (leader != null && !escortDuel && leader.getDistanceSqToEntity(target) > 28 * 28)) {
                setTarget(null);
                nextScan = mob.ticksExisted + 5;
                target = null;
            }
        }
        if (mob.squad.active()) {
            EntityLivingBase shared = mob.squad.focus(target);
            if (shared != target) setTarget(shared);
            target = shared;
        }
        if (leader != null) {
            EntityLivingBase assist = mob.companion.assist(leader, target);
            if (target != assist) setTarget(assist);
            target = assist;
        } else if (target == null && !mob.skillExecutor().isBusy()) {
            // A player can re-enter sight or approach a returning fighter anywhere.
            // Keep the original home limit only for acquiring other mobs.
            target = acquire(homeDistance >= 64 * 64);
            if (target != null) setTarget(target);
        }
        return target;
    }

    private State follow(EntityPlayer leader, double homeDistance) {
        if (mob.isActionLocked() || mob.skillExecutor().isWaveActive()) return State.IDLE;
        // A grounded companion in formation need not raycast just to rule out flight.
        if (mob.hasFlightAbility() && (homeDistance > 12 * 12 || leader.posY > mob.posY + 2 || mob.air.landing(leader)
                || (!leader.onGround && !mob.onGround)) && mob.canEntityBeSeen(leader)) {
            return State.FOLLOW_AIR;
        }
        PartyMember slot = mob.companion.party;
        double gap = mob.getDistanceSq(slot.x(leader), leader.boundingBox.minY, slot.z(leader));
        double stop = state == State.FOLLOW ? .92 : 1.65;
        if (state == State.FOLLOW && homeDistance <= 25 && mob.getNavigator().noPath()
                && mob.ticksExisted < nextPath) return State.IDLE;
        return gap > stop * stop ? State.FOLLOW : State.IDLE;
    }

    private State engage(EntityLivingBase target) {
        mob.angerLevel = Math.max(mob.angerLevel, DbeMobEntity.ANGER_KEEP_ALIVE);
        if (lastTargetId != target.getEntityId()) {
            lastTargetId = target.getEntityId();
            alertTicks = target instanceof EntityPlayer && hiddenTicks == 0
                    && mob.mind.wantsPressure() && mob.getDistanceSqToEntity(target) <= 100 ? 2 : 6;
            nextPath = 0;
        }
        State committed = committedAction(target);
        if (committed != null) return committed;
        if (stillAlert(target)) return State.ALERT;
        if (hiddenTicks == 0 && TimeSkip.tryStart(mob,target)) return State.MELEE;
        if (hiddenTicks == 0 && DbeHammer.tryStart(mob,target)) return State.RANGED;
        if (hiddenTicks == 0 && mob.duel.powerOpening() && mob.duel.waitingToRefill(mob.getDistanceToEntity(target)))
            return State.CHARGE;
        if (hiddenTicks == 0 && mob.pursuit.chasingRunner(target)
                && mob.getDistanceToEntity(target) > DbeMobEntity.MELEE_ENTER_DISTANCE)
            return pursuitMovement(target);
        if (target instanceof EntityPlayer && mob.duel.pursue((EntityPlayer)target)) return State.PURSUIT;
        if (target instanceof EntityPlayer && mob.duel.settleIntercept((EntityPlayer)target))
            return State.EVADE;
        mob.reaction.anticipate(target);
        if (mob.reaction.preparing()) return State.GUARD;
        double dist = mob.getDistanceToEntity(target);
        if (hiddenTicks == 0) {
            State opening = visibleOpening(target, dist);
            if (opening != null) return opening;
        }
        return approach(target, dist);
    }

    /** Honor existing guards, assists, casts and chained contacts before picking a new move. */
    private State committedAction(EntityLivingBase target) {
        if (mob.reaction.preparing()) return State.GUARD;
        if (KiBarrier.remaining(mob) > 0) {
            // Prefer closing behind a live barrier to holding a ranged lane.
            // Target selection, squad orders and loss of sight still apply.
            alertTicks = 0;
            if (hiddenTicks > 0) return State.CHASE;
            if (mob.getDistanceToEntity(target) <= DbeMobEntity.MELEE_ENTER_DISTANCE
                    && Math.abs(mob.posY - target.posY) <= .79 && mob.air.aligned(target)) return State.MELEE;
            return mob.hasFlightAbility() && !mob.isRiding() ? State.FLY : State.CHASE;
        }
        if (mob.squad.active() && target instanceof EntityPlayer && hiddenTicks==0
                && mob.squad.support((EntityPlayer)target)) return State.SUPPORT;
        if (mob.hammer != null || mob.isActionLocked() && DbeHammer.THROW.equals(mob.getCurrentAction()))
            return State.RANGED;
        if (hiddenTicks == 0 && Hakai.tryStart(mob, target)) return State.RANGED;
        if (hiddenTicks == 0 && TitanBattle.match(mob, target) && !mob.getProfile().role.ordinary()
                && !mob.isCasting() && !mob.skillExecutor().isWaveActive() && !mob.ki.charging()) {
            if (Hakai.isMarked(target)) return State.ALERT;
            double surface = TitanBattle.reach(mob, target);
            TitanBattle.engage(mob, target);
            if (surface <= DbeMobEntity.MELEE_ENTER_DISTANCE) return State.MELEE;
            if (mob.hasFlightAbility() && (surface < 10 || TitanBattle.qualifies(mob))) return State.FLY;
        }
        if (mob.getProfile().role.ordinary()) {
            if (alertTicks > 0) {
                alertTicks--;
                return State.ALERT;
            }
            return OrdinaryCombat.choose(mob, target, hiddenTicks == 0);
        }
        if (target instanceof EntityPlayer && mob.duel.lights.active()
                && mob.duel.lights.tick((EntityPlayer)target)) return State.PURSUIT;
        // Keep a clear firing lane while the player has time to close in or find cover.
        if (mob.ki.charging() || (hiddenTicks == 0 && !mob.isSkillSuppressed()
                && mob.ki.aimingUltimate(mob.getDistanceToEntity(target)))) return State.CHARGE;
        if (mob.skillExecutor().castingMelee() || mob.skillExecutor().inPlayerCombo()) return State.MELEE;
        if (mob.isCasting() || mob.skillExecutor().isWaveActive()) return State.RANGED;
        if (hiddenTicks == 0 && target instanceof EntityPlayer && mob.duel.changeRange((EntityPlayer)target))
            return mob.ki.charging() ? State.CHARGE : mob.scriptedMode() == 3 ? State.EVADE
                    : mob.skillExecutor().castingMelee() ? State.MELEE : State.RANGED;
        if (hiddenTicks == 0 && target instanceof EntityPlayer && mob.tryBackKick((EntityPlayer)target))
            return State.MELEE;
        return null;
    }

    private boolean stillAlert(EntityLivingBase target) {
        if (alertTicks > 0) {
            // Six idle ticks can cost most of the 64-block leash in DBC flight.
            // Break alert only on confirmed fast movement away from the fighter.
            if (hiddenTicks == 0 && mob.pursuit.pullingAway(target)
                    && mob.getDistanceSqToEntity(target) > 36 && !mob.mind.holdsBack()) {
                alertTicks = 0;
            } else {
                alertTicks--;
                return true;
            }
        }
        return false;
    }

    private State pursuitMovement(EntityLivingBase target) {
        return mob.air.active() || mob.air.landing(target) ? State.FLY : State.CHASE;
    }

    private State visibleOpening(EntityLivingBase target, double dist) {
        if (mob.drive.tryRockSlam(target, dist)) return State.MELEE;
        if (mob.duel.waitingToRefill(dist)) return State.CHARGE;
        if (mob.duel.tryKaioken(target,dist)) return State.MELEE;
        if (dist <= com.dragonblockentities.skill.SkillRegistry.GIANT_STOMP.maxRange
                && mob.duel.tryGiant(target,dist)) return State.MELEE;
        if (dist> DbeMobEntity.MELEE_ENTER_DISTANCE && mob.duel.tryCrush(target,dist))
            return State.MELEE;
        if (mob.skillExecutor().canQuickShot(target, dist)) return State.RANGED;
        if (mob.skillExecutor().tryDrive(target, dist)) return State.MELEE;
        if (mob.skillExecutor().wantsIntercept(target, dist)) {
            // Commit a measured ground intercept before chase() spends this tick's
            // movement. Never stack it on top of a run or a previous dash step.
            if (!mob.air.active() && !mob.reaction.underBeam()
                    && mob.skillExecutor().tryRush(dist,target,false)) return State.DASH;
            return pursuitMovement(target);
        }
        if (mob.skillExecutor().tryFlightPunch(target, dist)) return State.MELEE;
        if (dist >= 10) {
            // Do not stop to begin a long windup while a fast target opens the gap.
            if (mob.pursuit.speed(target) > .55 && !mob.duel.read.approaching()
                    && mob.mind.wantsPursuit() && !mob.mind.holdsBack())
                return pursuitMovement(target);
            if (mob.ki.holdForCharge(target, dist)) {
                mob.brakeForCharge(target);
                return State.CHARGE;
            }
            if (mob.skillExecutor().liningUp(target, dist)) return State.RANGED;
        }
        // Give a weak opponent room without handing a zero-gravity NPC to
        // the ground navigator before its feet have reached the floor.
        if (mob.air.landing(target)) return State.FLY;
        if (target instanceof EntityPlayer && mob.mind.holdsBack() && dist <= 16)
            return State.CHASE;
        if (mob.tryStepJab(target, dist)) return State.MELEE;
        if (dist <= DbeMobEntity.MELEE_ENTER_DISTANCE && mob.air.aligned(target))
            return State.MELEE;
        return null;
    }

    private State approach(EntityLivingBase target, double dist) {
        if (mob.air.active()) return State.FLY;
        if (hiddenTicks != 0 || !mob.canUseFlight()) return State.CHASE;
        // A level runner stopping beyond twelve blocks used to select a
        // fixed-speed cruise, drop back onto the floor and restart the run.
        if (target instanceof EntityPlayer && mob.onGround && MovingTarget.grounded(target)
                && Math.abs(target.posY - mob.posY) <= .55 && !mob.isCollidedHorizontally
                && !AerialCombat.playerFlying((EntityPlayer)target)) return State.CHASE;
        FlightApproach plan = target.onGround
                ? FlightApproach.ground(mob.posY, target.posY, dist,
                        mob.pursuit.speed(target) > .55 || mob.pursuit.starting(target))
                : FlightApproach.air(mob.posY, target.posY, dist, target instanceof EntityPlayer, mob.onGround);
        return plan == FlightApproach.RISE || plan == FlightApproach.CRUISE && mob.flightReady()
                ? State.FLY : State.CHASE;
    }

    /** Apply the decision made by tick(). The action that owns a contact also owns its movement. */
    public void tickMovement() {
        boolean follow = state == State.FOLLOW || state == State.FOLLOW_AIR;
        EntityLivingBase target = follow ? mob.companion.owner() : mob.getAttackTarget();
        if (state == State.DISENGAGE) {
            returnHome();
            return;
        }
        if (target == null || state == State.GUARD || state == State.STAGGER
                || state == State.ABSORB || state == State.EVADE || state == State.DASH) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        if (state == State.SUPPORT) {
            mob.squad.move(target);
            return;
        }
        // The hook and knee have their own step. No pathing or free turn between impacts.
        if (mob.skillExecutor().inPlayerCombo() || mob.skillExecutor().usingWolfFang() || mob.duel.launch.flanking()
                || mob.strikeCommitted() && mob.pursuit.followingStrike()) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        if (state == State.CHASE && mob.getProfile().role == CombatRole.CIVILIAN) {
            retreat(target);
            return;
        }
        faceTarget(target);
        if (mob.air.active() || state == State.MELEE && TitanBattle.match(mob, target)) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        if (state == State.CHASE && hiddenTicks == 0 && !mob.getProfile().role.ordinary()) {
            if (mob.duel.keepDistance(target) || mob.pursuit.chase(target, false)) return;
        }
        if (state == State.FOLLOW) {
            followFormation(target);
            return;
        }
        if (!needsPath(target)) {
            mob.getNavigator().clearPathEntity();
            nextPath = 0;
            return;
        }
        if (mob.isActionLocked() && state != State.MELEE) return;
        if (mob.ticksExisted >= nextPath) {
            nextPath = mob.ticksExisted + 7 + mob.getRNG().nextInt(4);
            approach(target);
        }
        if (mob.getNavigator().noPath() && hiddenTicks == 0) {
            // A high destination would repeatedly trigger vanilla jumps under a hovering target.
            mob.getMoveHelper().setMoveTo(target.posX, mob.hasFlightAbility() ? target.posY : mob.posY, target.posZ, 1);
        }
    }

    private boolean needsPath(EntityLivingBase target) {
        return state == State.CHASE || state == State.RESCUE && (hiddenTicks > 0 || !mob.hasFlightAbility())
                || state == State.MELEE && mob.getDistanceToEntity(target) > DbeMobEntity.MELEE_STOP_DISTANCE;
    }

    private void returnHome() {
        if (mob.ticksExisted >= nextPath) {
            nextPath = mob.ticksExisted + 15;
            // A remote home lies outside the navigator's search range.
            // Give it reachable steps without requesting the distant chunk.
            double dx = homeX - mob.posX, dz = homeZ - mob.posZ;
            double distance = Math.hypot(dx, dz);
            if (distance > 32) {
                double scale = 16 / distance;
                mob.getNavigator().tryMoveToXYZ(mob.posX + dx * scale, mob.posY, mob.posZ + dz * scale, 1);
            } else {
                mob.getNavigator().tryMoveToXYZ(homeX, homeY, homeZ, 1);
            }
        }
    }

    private void retreat(EntityLivingBase target) {
        // MoveHelper turns only 30 degrees per tick. Forcing a 35 degree turn
        // toward the enemy here would steer a retreat back into the attack.
        if (!mob.isActionLocked() && mob.onGround && mob.ticksExisted >= nextPath) {
            nextPath = mob.ticksExisted + 8;
            OrdinaryCombat.retreat(mob, target);
        }
    }

    private void faceTarget(EntityLivingBase target) {
        if (!mob.strikeCommitted() && !mob.skillExecutor().isWaveActive() && !mob.skillExecutor().aimCommitted()) {
            mob.faceEntity(target, 35, 25);
            mob.rotationYawHead = mob.rotationYaw;
            mob.renderYawOffset += MathHelper.wrapAngleTo180_float(mob.rotationYaw - mob.renderYawOffset) * .55F;
        }
    }

    private void followFormation(EntityLivingBase target) {
        // Aim beside and behind the player. Avoid walking into their line of fire.
        if (mob.ticksExisted >= nextPath) {
            nextPath = mob.ticksExisted + 10;
            double x = mob.companion.party.x(target);
            double z = mob.companion.party.z(target);
            if (!mob.getNavigator().tryMoveToXYZ(x, navigationHeight(target), z, 1)
                    && mob.getDistanceSqToEntity(target) > 25)
                approach(target);
        }
    }

    private double navigationHeight(EntityLivingBase target) {
        return !target.onGround && !mob.hasFlightAbility() ? mob.boundingBox.minY : target.boundingBox.minY;
    }

    private void approach(EntityLivingBase target) {
        if (!target.onGround && !mob.hasFlightAbility())
            mob.getNavigator().tryMoveToXYZ(target.posX, mob.boundingBox.minY, target.posZ, 1);
        else mob.getNavigator().tryMoveToEntityLiving(target, 1);
    }
}
