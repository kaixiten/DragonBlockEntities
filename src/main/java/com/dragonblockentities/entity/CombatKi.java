package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import com.dragonblockentities.skill.SkillCategory;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;

/** The server owns the five bars. Only completed overcharge opens the ultimate. */
public final class CombatKi {
    public static final int BAR = 20, FULL = 5 * BAR, OVERCHARGE = 40, EMPOWERED = 160;
    private final DbeMobEntity mob;
    private int energy = 3 * BAR, extra, remaining, rest, targetId = -1, engaged;
    private static final int CHARGE_WARMUP = 24, RESUME_TICKS = 100;
    private int chargeGoal;
    private int nextStrikeGain, nextHurtGain, nextSetup;
    private boolean launchFocus;
    private int savedExtra, resumeUntil;
    private boolean resumed;

    CombatKi(DbeMobEntity mob) { this.mob = mob; }

    static int cost(Skill skill) {
        if (skill.ultimate()) return FULL;
        // The finishing wave continues the same paid cast.
        if (skill == SkillRegistry.KAIOKEN_ATTACK) return cost(SkillRegistry.KI_WAVE);
        // Only the light interrupt is priced per shot. A barrage is one major technique.
        if (skill == SkillRegistry.QUICK_SHOT) return BAR / 4;
        return skill.category == SkillCategory.RANGED ? 3 * BAR : BAR;
    }

    boolean charging() { return chargeGoal > 0; }
    void absorb(int gained) {
        if (gained > 0) energy = Math.min(FULL, energy + Math.min(FULL, gained));
    }
    boolean empowered() { return remaining > 0; }
    int amount() { return energy; }
    boolean ultimateReady() { return empowered() && energy == FULL; }
    boolean showingPower() { return ultimateReady() && remaining > EMPOWERED - 40; }

    // One focus tick is one point. Separate gates bound both incoming beam
    // ticks and multi-target melee to a fraction of deliberate charging.
    private static final int CONTACT_INTERVAL = 8;

    void landedMelee() {
        if (mob.worldObj.isRemote || mob.ticksExisted < nextStrikeGain) return;
        nextStrikeGain = mob.ticksExisted + CONTACT_INTERVAL;
        energy = Math.min(FULL, energy + 2);
    }

    void tookDamage() {
        if (mob.worldObj.isRemote || mob.ticksExisted < nextHurtGain) return;
        nextHurtGain = mob.ticksExisted + CONTACT_INTERVAL;
        energy = Math.min(FULL, energy + 1);
    }

    // A confirmed finisher can buy space for focus. Do not queue it behind
    // a long cooldown or abandon every knockback chase.
    boolean canSetUpPower() {
        if (mob.getProfile().role.ordinary()) return false;
        return engaged >= 160 && (mob.ticksExisted >= nextSetup || canResume()) && rest <= 20
            && !charging() && !empowered() && !mob.mind.holdsBack()
            && !mob.isSkillSuppressed() && !mob.companion.rescue.active()
            && mob.skillExecutor().ready(mob.skillExecutor().ultimate());
    }

    private void setRemaining(int ticks) {
        remaining = ticks;
        if (ticks == 0) launchFocus = false;
        mob.syncEmpowered(ticks > 0);
    }

    boolean canPay(Skill skill) {
        if (mob.getProfile().role.ordinary())
            return mob.getProfile().role == CombatRole.HERCULE && skill.category == SkillCategory.MELEE;
        return !charging() && energy >= cost(skill) && (!skill.ultimate() || empowered());
    }

    void spendBar() {
        clearProgress();
        energy -= BAR;
        rest = Math.max(rest, 20);
    }

    void pay(Skill skill) {
        if (mob.getProfile().role.ordinary()) return;
        clearProgress();
        energy -= cost(skill);
        // The aura is timed. Spending a bar on a counter doesn't erase the mode,
        // but only a full reserve can launch the ultimate.
        if (skill.ultimate()) setRemaining(0);
        rest = Math.max(rest, skill.category == SkillCategory.MELEE ? 20 : 40);
    }

    void save(NBTTagCompound tag) { tag.setInteger("DbeKi", energy); }
    void load(NBTTagCompound tag) {
        setRemaining(0);
        clearProgress();
        extra = 0;
        chargeGoal = 0;
        if (tag.hasKey("DbeKi")) energy = Math.max(0, Math.min(FULL, tag.getInteger("DbeKi")));
    }

    boolean aimingUltimate(double distance) {
        if (mob.getProfile().role.ordinary()) return false;
        return ultimateReady() && distance <= mob.skillExecutor().ultimate().maxRange
            && (mob.mind.planUltimate(engaged, distance)
                || launchFocus && distance >= Math.min(16, Math.max(10, mob.duel.powerGap() - 2))
                    && !mob.mind.holdsBack() && !mob.mind.underPressure());
    }

    boolean canLaunch(double distance) {
        return aimingUltimate(distance) && !showingPower() && !mob.duel.closingIn();
    }

    private boolean canHoldPosition() {
        return mob.onGround || mob.hasFlightAbility() || mob.hasLandingSupport(mob.boundingBox);
    }

    // A knockback can buy a few ticks for a nearly ready charge. Don't
    // give up pursuit for a long cooldown or for a newly acquired target.
    boolean chargeReadyWithin(int ticks) {
        return engaged + ticks >= CHARGE_WARMUP && rest <= ticks;
    }

    private void clearProgress() {
        savedExtra = resumeUntil = 0;
    }

    private boolean canResume() {
        return savedExtra > 0 && energy == FULL && mob.ticksExisted < resumeUntil;
    }

    // Reserve one partial retry only against the same opponent. A second
    // interruption, a ki expense or losing the fight invalidates the credit.
    private void breakFocus(EntityLivingBase target, boolean recover) {
        if (target instanceof EntityPlayer && target == mob.getAttackTarget()
                && target.getEntityId() == targetId && CombatRules.canHit(mob, target)) {
            mob.mind.disrupted(target);
            if (!resumed && chargeGoal == FULL && energy == FULL && extra >= 2) {
                savedExtra = extra / 2;
                resumeUntil = mob.ticksExisted + RESUME_TICKS;
            }
        }
        stop(recover);
    }

    // This is resource gathering, never the windup of a paid skill. Damage
    // and hit reactions still resolve normally even when we choose to finish.
    void onDamage(EntityLivingBase attacker, boolean bareStrike, double lost, double maximum) {
        if (!charging() || lost <= 0) return;
        if (bareStrike && attacker instanceof EntityPlayer && attacker == mob.getAttackTarget()
                && attacker.getEntityId() == targetId && chargeGoal == FULL && energy == FULL
                && maximum > 0 && lost <= maximum * .01
                && mob.mind.finishFocus((EntityPlayer)attacker, OVERCHARGE - extra, mob.getDistanceToEntity(attacker))
                && PlayerMelee.lightImpact((EntityPlayer)attacker, mob, true, lost, maximum) <= .2) return;
        breakFocus(attacker, false);
    }

    // A player knocked back by a beam can still be in hit recovery. The
    // attack window stays closed, but we can use that time to finish charging.
    private boolean powerRefill(EntityLivingBase target, double distance) {
        return target instanceof EntityPlayer && distance >= 16 && distance <= 40
                && (mob.mind.needsKi() || canResume() || mob.pursuit.chasingRunner(target))
                && !mob.mind.underPressure() && !mob.duel.closingIn()
                && !mob.duel.followingThrough() && canSetUpPower();
    }

    // Share the same decision with navigation so it won't fly out of a safe gap
    // between skill decisions. No energy is gained until the focus animation starts.
    boolean holdForCharge(EntityLivingBase target, double distance) {
        // A dash lasts longer than the last few ticks of warmup. Reserve a safe
        // gap only for a depleted fighter. Re-evaluate danger on every tick.
        int anticipate = 0;
        if (mob.mind.needsKi()) {
            // A running NPC+ host can cross the last safe block before the
            // normal four-tick check. Brake earlier only at the edge of a
            // valid opening during initial warmup, never during cooldown.
            anticipate = mob.combatHost != null && rest == 0 && distance <= mob.duel.chargeDistance() + 1 ? 9 : 4;
        }
        return plannedCharge(target, distance, anticipate) > 0;
    }

    int plannedCharge(EntityLivingBase target, double distance) {
        return plannedCharge(target, distance, 0);
    }

    private int plannedCharge(EntityLivingBase target, double distance, int lookAhead) {
        if (mob.getProfile().role.ordinary()) return 0;
        if (target == null || target.getEntityId() != targetId || !chargeReadyWithin(lookAhead) || charging() || empowered()
                || distance < mob.duel.chargeDistance() || mob.duel.unsafeToCharge(distance) || mob.isActionLocked()
                || mob.reaction.holdingGround() || mob.reaction.occupied() || mob.scriptedMode() != 0
                || mob.isSkillSuppressed() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()
                || !canHoldPosition()) return 0;
        if (mob.duel.powerOpening() && mob.duel.withinPowerRange(distance) && canSetUpPower()
                || powerRefill(target, distance)) return FULL;
        if (mob.pursuit.chasingRunner(target)) return 0;
        if (mob.mind.planUltimate(engaged, distance) && mob.skillExecutor().ready(mob.skillExecutor().ultimate()))
            return FULL;
        // A quick shot can leave 40–59 points, enough for melee but too
        // little for any ordinary ranged technique against a high opponent.
        boolean shortOfShot = mob.duel.facingHighTarget() && energy < cost(SkillRegistry.KI_BARRAGE);
        return mob.mind.needsKi() || shortOfShot ? mob.mind.refillTarget() : 0;
    }

    boolean tryCharge(EntityLivingBase target, double distance) {
        if (target != mob.getAttackTarget() || !CombatRules.canHit(mob, target)
                || !mob.canEntityBeSeen(target)) return false;
        int goal = plannedCharge(target, distance);
        if (goal == 0) return false;
        if (!mob.startAction("ki_focus", FULL + OVERCHARGE + 2)) return false;
        resumed = goal == FULL && canResume();
        extra = resumed ? savedExtra : 0;
        clearProgress();
        launchFocus = goal == FULL && (resumed || mob.duel.powerOpening() || powerRefill(target, distance));
        if (launchFocus) nextSetup = mob.ticksExisted + 300;
        chargeGoal = goal;
        mob.getNavigator().clearPathEntity();
        mob.motionX = mob.motionZ = 0;
        if (mob.hasFlightAbility()) mob.motionY = 0;
        mob.playSound("jinryuudragonbc:DBC3.force", .45F, .75F);
        return true;
    }

    void stop(boolean recover) {
        if (!charging()) return;
        chargeGoal = 0;
        extra = 0;
        resumed = false;
        if (!empowered()) launchFocus = false;
        rest = 60;
        if (mob.gatheringKi()) {
            mob.cancelAction();
            if (recover) mob.startAction("recover", 10);
        }
    }

    void tick() {
        if (rest > 0) rest--;
        if (remaining > 0 && --remaining == 0) {
            setRemaining(0);
            rest = Math.max(rest, 80);
        }
        EntityLivingBase target = mob.getAttackTarget();
        int id = CombatRules.canHit(mob, target) ? target.getEntityId() : -1;
        if (id != targetId || id < 0) {
            clearProgress();
            targetId = id;
            engaged = 0;
            if (empowered()) setRemaining(0);
            stop(false);
            return;
        }
        engaged++;
        if (savedExtra > 0 && !canResume()) clearProgress();
        if (!charging()) return;
        double gap = mob.getDistanceToEntity(target);
        if (!canHoldPosition() || (launchFocus ? !mob.duel.withinPowerRange(gap) : mob.pursuit.chasingRunner(target))
                || mob.isSkillSuppressed() || mob.reaction.occupied() || mob.reaction.underBeam()
                || !mob.canEntityBeSeen(target) || !mob.gatheringKi()) {
            stop(false);
            return;
        }
        boolean full = chargeGoal == FULL;
        boolean finishing = full && energy == FULL && target instanceof EntityPlayer;
        if (full && (mob.mind.holdsBack() || mob.mind.underPressure()
                || !launchFocus && !finishing && !mob.mind.planUltimate(engaged, gap))) {
            stop(true);
            return;
        }
        if (gap < (full ? 8 : 6) || full && gap < 12 && mob.duel.read.incoming()) {
            if (!finishing || !mob.mind.finishFocus((EntityPlayer)target, OVERCHARGE - extra, gap)) {
                breakFocus(target, true);
                return;
            }
        }
        if (energy < FULL) {
            energy++;
            if (chargeGoal < FULL && energy >= chargeGoal) {
                stop(true);
                mob.duel.refilled(target);
            }
        } else if (++extra >= OVERCHARGE) {
            setRemaining(EMPOWERED);
            stop(true);
            mob.playSound("jinryuudragonbc:DBC3.force", .8F, 1.25F);
        }
    }
}
