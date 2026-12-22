package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/** Public build policy. Estimate momentum from this duel's exchanges, without
 * reading a player's DBC progression, inventory, attributes or NBT. */
final class CombatMind {
    enum Mood { SERIOUS, CONFIDENT, DESPERATE, FEARFUL, CONTEMPT }

    private final DbeMobEntity self;
    private int opponent = -1;
    private int start, pressureEnd, resetEnd, nextDecay;
    private int score;

    CombatMind(DbeMobEntity fighter) { self = fighter; }

    void tick(EntityLivingBase target) {
        int id = target == null ? -1 : target.getEntityId();
        int now = self.ticksExisted;
        if (id != opponent) {
            opponent = id;
            start = now;
            score = 0;
            pressureEnd = resetEnd = now;
            nextDecay = now + 60;
        }
        if (now >= nextDecay) {
            score -= Integer.signum(score);
            nextDecay = now + 60;
        }
    }

    private boolean tracks(EntityLivingBase target) {
        return target != null && target.getEntityId() == opponent;
    }

    void tookHit(EntityPlayer player, float damage) {
        if (!tracks(player) || damage <= 0) return;
        score = Math.max(-5, score - 1);
        pressureEnd = self.ticksExisted + 12;
    }

    void connected(EntityLivingBase target) {
        if (tracks(target)) score = Math.min(5, score + 1);
    }

    void disrupted(EntityLivingBase target) {
        if (tracks(target)) resetEnd = self.ticksExisted + 24;
    }

    Mood mood() {
        if (self.getHealth() < self.getMaxHealth() * .24F) return Mood.DESPERATE;
        if (score <= -3) return Mood.FEARFUL;
        if (score >= 4) return Mood.CONTEMPT;
        return score >= 2 ? Mood.CONFIDENT : Mood.SERIOUS;
    }

    boolean underPressure() { return self.ticksExisted < pressureEnd; }
    boolean cautious() { return self.ticksExisted < resetEnd || mood() == Mood.FEARFUL; }
    boolean impatient() { return self.ticksExisted - start > 240; }
    boolean holdsBack() { return mood() == Mood.CONTEMPT && !impatient(); }
    boolean wantsPursuit() { return !holdsBack() && !cautious() && !needsKi(); }
    boolean wantsPressure() { return wantsPursuit() && (score > 0 || impatient()); }
    boolean safeToCommit(double gap) { return !underPressure() && gap > (cautious() ? 15 : 8); }
    int slipAfter(int adjustment) { return Math.max(1, (cautious() ? 2 : 4) + adjustment); }
    boolean wantsRiposte(float incoming) { return incoming > 0 && !cautious() && self.getRNG().nextInt(4) == 0; }
    boolean needsKi() { return !self.ki.empowered() && self.ki.amount() < 2 * CombatKi.BAR; }
    int refillTarget() { return (impatient() ? 4 : 3) * CombatKi.BAR; }
    int refillDistance() { return cautious() ? 16 : 10; }
    boolean planUltimate(int engaged, double gap) { return engaged > 100 && safeToCommit(gap) && gap < 38; }
    int rangedDelay(boolean exchanged) { return (exchanged ? 32 : 54) + (cautious() ? 14 : 0); }
    int volleyDelay(int base) { return Math.max(8, base - 4 * score); }
    double preferredDistance() { return needsKi() ? refillDistance() : cautious() ? 8 : 2.6; }
    boolean wantsRush(double gap) { return wantsPursuit() && gap > 3 && gap < 12; }

    boolean wantsThrow(EntityLivingBase target, int jabs, int lastMove, int elapsed) {
        return tracks(target) && jabs >= 2 && lastMove != SkillRegistry.GRAB.id
            && elapsed >= 3 && !cautious() && self.getRNG().nextInt(4) == 0;
    }

    Skill finisher(EntityLivingBase target, int jabs, int lastMove) {
        if (!tracks(target) || jabs < 2) return null;
        Skill end = cautious() || lastMove == SkillRegistry.UPPERCUT.id
            ? SkillRegistry.PUSH_KICK : SkillRegistry.UPPERCUT;
        return self.ki.canPay(end) && self.skillExecutor().ready(end) ? end : null;
    }
}
