package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import com.dragonblockentities.skill.SkillCategory;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.nbt.NBTTagCompound;

/** The server owns the five bars. Only an uninterrupted charge at full power opens the ultimate. */
public final class CombatKi {
    public static final int BAR = 20, FULL = 5 * BAR, OVERCHARGE = 40, EMPOWERED = 160;
    private final DbeMobEntity mob;
    private int energy = 3 * BAR, extra, remaining, rest, targetId = -1, engaged;
    private int chargeGoal;

    CombatKi(DbeMobEntity mob) { this.mob = mob; }

    static int cost(Skill skill) {
        if (skill.ultimate()) return FULL;
        // Only the light interrupt is priced per shot. A barrage is one major technique.
        if (skill == SkillRegistry.QUICK_SHOT) return BAR / 4;
        return skill.category == SkillCategory.RANGED ? 3 * BAR : BAR;
    }

    boolean charging() { return chargeGoal > 0; }
    boolean empowered() { return remaining > 0; }
    int amount() { return energy; }
    boolean ultimateReady() { return empowered() && energy == FULL; }
    boolean showingPower() { return ultimateReady() && remaining > EMPOWERED - 40; }

    private void setRemaining(int ticks) {
        remaining = ticks;
        mob.syncEmpowered(ticks > 0);
    }

    boolean canPay(Skill skill) {
        return !charging() && energy >= cost(skill) && (!skill.ultimate() || empowered());
    }

    void spendBar() {
        energy -= BAR;
        rest = Math.max(rest, 20);
    }

    void pay(Skill skill) {
        energy -= cost(skill);
        // The aura is timed. Spending a bar on a counter doesn't erase the mode,
        // but only a full reserve can launch the ultimate.
        if (skill.ultimate()) setRemaining(0);
        rest = Math.max(rest, skill.category == SkillCategory.MELEE ? 20 : 40);
    }

    void save(NBTTagCompound tag) { tag.setInteger("DbeKi", energy); }
    void load(NBTTagCompound tag) {
        setRemaining(0);
        extra = 0;
        chargeGoal = 0;
        if (tag.hasKey("DbeKi")) energy = Math.max(0, Math.min(FULL, tag.getInteger("DbeKi")));
    }

    boolean aimingUltimate(double distance) {
        return ultimateReady() && mob.mind.planUltimate(engaged, distance);
    }

    boolean canLaunch(double distance) {
        return aimingUltimate(distance) && !showingPower() && !mob.duel.closingIn();
    }

    // Share the same decision with navigation so it won't fly out of a safe gap
    // between skill decisions. No energy is gained until the focus animation starts.
    int plannedCharge(EntityLivingBase target, double distance) {
        if (target == null || target.getEntityId() != targetId || rest > 0 || charging() || empowered()
                || distance < mob.mind.refillDistance() || mob.duel.closingIn() || mob.isActionLocked()
                || mob.reaction.holdingGround() || mob.reaction.occupied() || mob.scriptedMode() != 0
                || mob.isSkillSuppressed() || mob.skillExecutor().isBusy() || mob.skillExecutor().isWaveActive()) return 0;
        if (mob.mind.planUltimate(engaged, distance) && mob.skillExecutor().ready(mob.getProfile().style.ultimate))
            return FULL;
        return mob.mind.needsKi() ? mob.mind.refillTarget() : 0;
    }

    boolean tryCharge(EntityLivingBase target, double distance) {
        if (engaged < 24 || target != mob.getAttackTarget() || !CombatRules.canHit(mob, target)
                || !mob.canEntityBeSeen(target)) return false;
        int goal = plannedCharge(target, distance);
        if (goal == 0) return false;
        if (!mob.startAction("ki_focus", FULL + OVERCHARGE + 2)) return false;
        chargeGoal = goal;
        mob.getNavigator().clearPathEntity();
        mob.motionX = mob.motionY = mob.motionZ = 0;
        mob.playSound("jinryuudragonbc:DBC3.force", .45F, .75F);
        return true;
    }

    void stop(boolean recover) {
        if (!charging()) return;
        chargeGoal = 0;
        extra = 0;
        rest = 60;
        mob.cancelAction();
        if (recover) mob.startAction("recover", 10);
    }

    void tick() {
        if (rest > 0) rest--;
        if (remaining > 0 && --remaining == 0) {
            mob.syncEmpowered(false);
            rest = Math.max(rest, 80);
        }
        EntityLivingBase target = mob.getAttackTarget();
        int id = CombatRules.canHit(mob, target) ? target.getEntityId() : -1;
        if (id != targetId || id < 0) {
            targetId = id;
            engaged = 0;
            if (empowered()) setRemaining(0);
            stop(false);
            return;
        }
        engaged++;
        if (!charging()) return;
        // Don't chase a moving threshold during a normal refill. Reconsider the
        // much longer overcharge if the opponent closes or the match-up changes.
        double gap = mob.getDistanceToEntity(target);
        if (gap < 6 && mob.canEntityBeSeen(target)) mob.mind.disrupted(target);
        if (mob.isSkillSuppressed() || mob.reaction.occupied() || !mob.canEntityBeSeen(target)
                || (chargeGoal == FULL && !mob.mind.planUltimate(engaged, gap))
                || gap < 6 || !mob.isActionLocked()
                || !"ki_focus".equals(mob.getCurrentAction())) {
            stop(true);
            return;
        }
        if (energy < FULL) {
            energy++;
            if (chargeGoal < FULL && energy >= chargeGoal) {
                stop(true);
                mob.duel.refilled(target);
            }
        } else if (++extra >= OVERCHARGE) {
            stop(true);
            setRemaining(EMPOWERED);
            mob.playSound("jinryuudragonbc:DBC3.force", .8F, 1.25F);
        }
    }
}
