package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

/** Server-only target ownership and movement. Skills consume the selected target. */
public final class NpcBrain {
    public enum State { DEATH, ABSORB, STAGGER, GUARD, COUNTER, CHARGE, DASH, EVADE, RANGED, MELEE, FLY, ALERT, DISENGAGE, CHASE, FOLLOW, FOLLOW_AIR, RESCUE, IDLE, PURSUIT }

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
        if (!mob.reaction.staggered()) mob.interruptForHit();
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
        if (mob.isAiFrozenForTest() || mob.companion.rescue.active() || !mob.getProfile().aggressive || mob.getProfile().trainer
                || !CombatRules.canHit(mob, attacker) || mob.getDistanceSqToEntity(attacker) > 64 * 64) return;
        EntityLivingBase old = mob.getAttackTarget();
        if (old == attacker) return;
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
        if (mob.ticksExisted < nextScan || !mob.getProfile().aggressive || mob.getProfile().trainer) return null;
        nextScan = mob.ticksExisted + 10 + mob.getRNG().nextInt(5);
        EntityLivingBase best = null;
        double nearest = 48 * 48;
        for (Object item : mob.worldObj.getEntitiesWithinAABB(EntityLivingBase.class,
                mob.boundingBox.expand(48, 48, 48))) {
            EntityLivingBase other = (EntityLivingBase) item;
            if (playersOnly && !(other instanceof EntityPlayer)) continue;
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
        if (!mob.isEntityAlive()) return state = State.DEATH;
        checkInterception();
        if (mob.reaction.holdingGround()) return state = State.STAGGER;
        if (mob.reaction.countering()) return state = State.COUNTER;
        EntityPlayer leader = mob.companion.owner();
        if (mob.companion.bound()) {
            if (leader == null || mob.companion.waiting()) {
                if (mob.getAttackTarget() != null || mob.scriptedMode() != 0 || mob.skillExecutor().isBusy()
                        || mob.skillExecutor().isWaveActive()) stopCombat();
                return state = State.IDLE;
            }
            if (mob.companion.rescue.active()) {
                EntityLivingBase threat = mob.companion.rescue.threat();
                if (mob.getAttackTarget() != threat) setTarget(threat);
                hiddenTicks = mob.canEntityBeSeen(threat) ? 0 : hiddenTicks + 1;
                return state = State.RESCUE;
            }
            if (mob.getDistanceSqToEntity(leader) > 24 * 24) {
                if (mob.getAttackTarget() != null || mob.isCasting() || mob.skillExecutor().isWaveActive()) stopCombat();
                if (mob.ticksExisted >= nextRecall) {
                    nextRecall = mob.ticksExisted + 20;
                    if (mob.companion.placeNear(leader)) return state = State.IDLE;
                }
                return state = State.FOLLOW_AIR;
            }
        }
        if (mob.scriptedMode() == 1) return state = State.ABSORB;
        if (mob.scriptedMode() == 2) return state = State.DASH;
        if (mob.scriptedMode() == 3) return state = State.EVADE;

        EntityLivingBase target = mob.getAttackTarget();
        double homeDistance = leader == null ? mob.getDistanceSq(homeX, homeY, homeZ) : mob.getDistanceSqToEntity(leader);
        if (target != null) {
            if (mob.canEntityBeSeen(target)) hiddenTicks = 0;
            else hiddenTicks++;
            // Repeated launches can carry both fighters well beyond the spawn
            // leash. Keep a live player duel tied to the actual gap and sight.
            boolean playerDuel = leader == null && target instanceof EntityPlayer;
            if (!CombatRules.canHit(mob, target) || mob.getDistanceSqToEntity(target) > 64 * 64
                    || (!playerDuel && homeDistance > 72 * 72) || hiddenTicks > 80
                    || (leader != null && leader.getDistanceSqToEntity(target) > 28 * 28)) {
                setTarget(null);
                nextScan = mob.ticksExisted + 5;
                target = null;
            }
        }
        if (leader != null) {
            EntityLivingBase assist = mob.companion.assist(leader, target);
            if (target != assist) setTarget(assist);
            target = assist;
            if (target == null) {
                if (mob.isActionLocked() || mob.skillExecutor().isWaveActive()) return state = State.IDLE;
                if (mob.canEntityBeSeen(leader) && (homeDistance > 12 * 12
                        || leader.posY > mob.posY + 2 || (!leader.onGround && !mob.onGround))) {
                    return state = State.FOLLOW_AIR;
                }
                double stop = state == State.FOLLOW ? 2.6 : 5;
                if (state == State.FOLLOW && homeDistance <= 25 && mob.getNavigator().noPath()
                        && mob.ticksExisted < nextPath) return state = State.IDLE;
                return state = homeDistance > stop * stop ? State.FOLLOW : State.IDLE;
            }
        } else if (target == null && !mob.skillExecutor().isBusy()) {
            // A player can re-enter sight or approach a returning fighter anywhere.
            // Keep the original home limit only for acquiring other mobs.
            target = acquire(homeDistance >= 64 * 64);
            if (target != null) setTarget(target);
        }
        if (target == null) {
            return state = homeDistance > 4 ? State.DISENGAGE : State.IDLE;
        }
        mob.angerLevel = Math.max(mob.angerLevel, DbeMobEntity.ANGER_KEEP_ALIVE);
        if (lastTargetId != target.getEntityId()) {
            lastTargetId = target.getEntityId();
            alertTicks = 6;
            nextPath = 0;
        }
        if (mob.reaction.preparing()) return state = State.GUARD;
        if (target instanceof EntityPlayer && mob.duel.lights.active()
                && mob.duel.lights.tick((EntityPlayer)target)) return state = State.PURSUIT;
        // Keep a clear firing lane while the player has time to close in or find cover.
        if (mob.ki.charging() || (hiddenTicks == 0 && !mob.isSkillSuppressed()
                && mob.ki.aimingUltimate(mob.getDistanceToEntity(target)))) return state = State.CHARGE;
        if (mob.skillExecutor().castingMelee() || mob.skillExecutor().inPlayerCombo()) return state = State.MELEE;
        if (mob.isCasting() || mob.skillExecutor().isWaveActive()) return state = State.RANGED;
        if (alertTicks > 0) {
            alertTicks--;
            return state = State.ALERT;
        }
        if (target instanceof EntityPlayer && mob.duel.pursue((EntityPlayer)target)) return state = State.PURSUIT;
        if (target instanceof EntityPlayer && mob.duel.settleIntercept((EntityPlayer)target))
            return state = State.EVADE;
        mob.reaction.anticipate(target);
        if (mob.reaction.preparing()) return state = State.GUARD;
        double dist = mob.getDistanceToEntity(target);
        if (hiddenTicks == 0 && mob.duel.waitingToRefill(dist)) return state = State.CHARGE;
        if (hiddenTicks == 0 && dist> DbeMobEntity.MELEE_ENTER_DISTANCE && mob.duel.tryCrush(target,dist))
            return state = State.MELEE;
        if (hiddenTicks == 0 && mob.skillExecutor().canQuickShot(target, dist)) return state = State.RANGED;
        if (hiddenTicks == 0 && mob.skillExecutor().tryDrive(target, dist)) return state = State.MELEE;
        if (hiddenTicks == 0 && mob.skillExecutor().wantsIntercept(target, dist))
            return state = mob.air.active() ? State.FLY : State.CHASE;
        if (hiddenTicks == 0 && mob.skillExecutor().tryFlightPunch(target, dist)) return state = State.MELEE;
        if (hiddenTicks == 0 && dist >= 10) {
            if (mob.ki.plannedCharge(target, dist) > 0) return state = State.CHARGE;
            if (mob.skillExecutor().liningUp(target, dist)) return state = State.RANGED;
        }
        if (target instanceof EntityPlayer && mob.mind.holdsBack() && hiddenTicks == 0 && dist <= 16)
            return state = State.CHASE;
        if (hiddenTicks == 0 && dist <= DbeMobEntity.MELEE_ENTER_DISTANCE && mob.air.aligned(target))
            return state = State.MELEE;
        if (mob.air.active()) return state = State.FLY;
        boolean high = target instanceof EntityPlayer && !target.onGround
            ? target.posY > mob.posY + 1.6
            : target.posY > mob.posY + 1.1 || (!target.onGround && !mob.onGround);
        if (hiddenTicks == 0 && mob.canUseFlight() && (high || (dist > 12 && mob.flightReady()))) {
            return state = State.FLY;
        }
        return state = State.CHASE;
    }

    public void tickMovement() {
        boolean follow = state == State.FOLLOW || state == State.FOLLOW_AIR;
        EntityLivingBase target = follow ? mob.companion.owner() : mob.getAttackTarget();
        if (state == State.DISENGAGE) {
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
            return;
        }
        if (target == null || state == State.GUARD || state == State.STAGGER || state == State.ABSORB || state == State.EVADE || state == State.DASH) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        // The hook and knee have their own step. No pathing or free turn between impacts.
        if (mob.skillExecutor().inPlayerCombo() || mob.duel.launch.flanking()) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        if (!mob.strikeCommitted() && !mob.skillExecutor().isWaveActive() && !mob.skillExecutor().aimCommitted()) {
            mob.faceEntity(target, 35, 25);
            mob.rotationYawHead = mob.rotationYaw;
            mob.renderYawOffset += MathHelper.wrapAngleTo180_float(mob.rotationYaw - mob.renderYawOffset) * .55F;
        }
        if (mob.air.active()) {
            mob.getNavigator().clearPathEntity();
            return;
        }
        if (state == State.CHASE && hiddenTicks == 0 && mob.duel.keepDistance(target)) return;
        if (state == State.FOLLOW) {
            // Aim beside and behind the player. Avoid walking into their line of fire.
            if (mob.ticksExisted >= nextPath) {
                nextPath = mob.ticksExisted + 10;
                double yaw = Math.toRadians(target.rotationYaw);
                double x = target.posX + Math.cos(yaw) * 2.5 + Math.sin(yaw) * 1.5;
                double z = target.posZ + Math.sin(yaw) * 2.5 - Math.cos(yaw) * 1.5;
                if (!mob.getNavigator().tryMoveToXYZ(x, target.boundingBox.minY, z, 1)
                        && mob.getDistanceSqToEntity(target) > 25)
                    mob.getNavigator().tryMoveToEntityLiving(target, 1);
            }
            return;
        }
        if (state != State.CHASE && !(state == State.RESCUE && hiddenTicks > 0) && !(state == State.MELEE
                && mob.getDistanceToEntity(target) > DbeMobEntity.MELEE_STOP_DISTANCE)) {
            mob.getNavigator().clearPathEntity();
            nextPath = 0;
            return;
        }
        if (mob.isActionLocked() && state != State.MELEE) return;
        if (mob.ticksExisted >= nextPath) {
            nextPath = mob.ticksExisted + 7 + mob.getRNG().nextInt(4);
            mob.getNavigator().tryMoveToEntityLiving(target, 1);
        }
        if (mob.getNavigator().noPath() && hiddenTicks == 0) {
            mob.getMoveHelper().setMoveTo(target.posX, target.posY, target.posZ, 1);
        }
    }
}
