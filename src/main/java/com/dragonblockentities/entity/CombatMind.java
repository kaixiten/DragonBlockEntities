package com.dragonblockentities.entity;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

/** Per-opponent assessment adapted from NinjinCombatMath and EntityDBCNinjin. Server only. */
final class CombatMind {
    enum Mood {
        // Refill at this many whole bars, refill goal, safe distance, first ranged opening in ticks.
        CONTEMPT(2, 3, 12, 160),
        CONFIDENT(1, 3, 11, 120),
        SERIOUS(1, 3, 10, 100),
        DESPERATE(2, 4, 10, 80),
        FEARFUL(3, 4, 14, 100);

        final int refillAt, refillTo, refillGap, opening;
        Mood(int refillAt, int refillTo, int refillGap, int opening) {
            this.refillAt = refillAt;
            this.refillTo = refillTo;
            this.refillGap = refillGap;
            this.opening = opening;
        }
    }
    private final DbeMobEntity mob;
    private Mood mood = Mood.SERIOUS;
    private int opponent = -1;
    private int nextCheck, peakBody, impatientAt, reassessAt;
    // One opponent, server ticks only. No extra state on a player or in saves.
    private int firstHit, unanswered, pressureUntil, answers;
    private float lostFraction;
    private int lastDisruption = -1000, cautiousUntil;

    CombatMind(DbeMobEntity mob) { this.mob = mob; }

    private void reset() {
        mood = Mood.SERIOUS;
        nextCheck = peakBody = impatientAt = reassessAt = 0;
        firstHit = unanswered = pressureUntil = answers = cautiousUntil = 0;
        lostFraction = 0;
        lastDisruption = -1000;
    }

    // A bad exchange changes the next choice, never the current hit or recovery.
    // A single hard hit or harmless chip damage is not enough to change tactics.
    void tookHit(EntityPlayer player, float damage) {
        if (opponent != player.getEntityId() || damage <= 0) return;
        int now = mob.ticksExisted;
        if (unanswered == 0 || now - firstHit > 80) {
            unanswered = 0;
            lostFraction = 0;
            firstHit = now;
        }
        answers = 0;
        unanswered++;
        lostFraction += damage / Math.max(1F, mob.getMaxHealth());
        if (unanswered < 3 || lostFraction < .10F) return;
        pressureUntil = now + (mood == Mood.DESPERATE ? 60 : mood == Mood.FEARFUL ? 120 : 90);
        unanswered = 0;
        if (mood == Mood.CONTEMPT) {
            // A player who cut through the apparent stat gap has earned respect.
            impatientAt = 0;
            reassessAt = now + 400;
            mood = Mood.SERIOUS;
        }
    }

    void connected(EntityLivingBase target) {
        if (target.getEntityId() != opponent || !(target instanceof EntityPlayer)) return;
        mob.evasion.connected((EntityPlayer)target);
        unanswered = 0;
        if (underPressure() && ++answers >= 2) pressureUntil = 0;
    }

    boolean underPressure() { return mob.ticksExisted < pressureUntil; }

    // Count distinct interrupted preparations. Losing sight or cancelling our
    // own action does not teach the NPC anything about the player.
    void disrupted(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer) || target.getEntityId() != opponent) return;
        int now = mob.ticksExisted;
        if (now - lastDisruption < 8) return;
        if (now - lastDisruption <= 320) cautiousUntil = now + 180;
        lastDisruption = now;
    }

    boolean cautious() { return mob.ticksExisted < cautiousUntil; }

    boolean safeToCommit(double gap) {
        if (underPressure() && mob.ki.amount() < 4 * CombatKi.BAR) return false;
        return !cautious() || gap >= Math.max(16, refillDistance() + 3);
    }

    int slipAfter(int adjustment) {
        if (mood == Mood.FEARFUL || mob.getHealth() <= mob.getMaxHealth() * .20F) return 3;
        int punches = mood == Mood.CONFIDENT ? 5 : 4;
        return Math.max(3, Math.min(5, punches + adjustment));
    }

    boolean wantsPursuit() {
        return !underPressure() && !needsKi() && wantsPressure();
    }

    // A quarter-bar shot can still interrupt recovery when a chase would be too costly.
    boolean wantsPressure() {
        return !mob.getProfile().role.ordinary() && !holdsBack() && !mob.ki.ultimateReady()
            && (mood == Mood.SERIOUS || mood == Mood.DESPERATE || mood == Mood.CONFIDENT);
    }

    Mood mood() { return mood; }
    boolean holdsBack() { return impatientAt > mob.ticksExisted && !mob.getProfile().role.ordinary(); }
    boolean impatient() { return impatientAt > 0 && !holdsBack(); }

    private static Mood compare(double attack, double health, double opponentAttack, double opponentHealth,
                        double fraction, boolean emptyKi) {
        return classify(attack / 2, health / 3, opponentAttack, opponentHealth, fraction, emptyKi);
    }

    private static Mood classify(double attack, double health, double opponentAttack, double opponentHealth,
                                 double fraction, boolean emptyKi) {
        double ratio = Math.sqrt((attack / Math.max(1, opponentAttack)) * (health / Math.max(1, opponentHealth)));
        if (!Double.isFinite(ratio)) return Mood.SERIOUS;
        if (fraction < .30) ratio *= 1.25;
        if (emptyKi) ratio *= 1.15;
        if (ratio >= 2) return Mood.CONTEMPT;
        if (ratio >= 1.2) return Mood.CONFIDENT;
        if (ratio >= .7) return Mood.SERIOUS;
        if (ratio >= .35) return Mood.DESPERATE;
        return Mood.FEARFUL;
    }

    static double attack(DbeMobEntity fighter) {
        double value = fighter.getEntityData().getDouble("jrmcSpawnInitiatedCAT");
        return value > 0 ? value : fighter.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
    }

    static double health(DbeMobEntity fighter) {
        double value = fighter.getEntityData().getDouble("jrmcSpawnInitiatedCHP");
        return value > 0 ? value : fighter.getMaxHealth();
    }

    static int bodyLimit(EntityPlayer p, NBTTagCompound saved) {
        int con = saved.getInteger("jrmcCnsI");
        int cap = 0;
        if (con > 0) {
            try {
                cap = JinRyuu.JRMCore.JRMCoreH.stat(p, 2,
                    saved.hasKey("jrmcPwrtyp", 99) ? saved.getInteger("jrmcPwrtyp") : 1,
                    2, con, saved.getInteger("jrmcRace"), saved.getInteger("jrmcClass"), 0F);
            } catch (RuntimeException | LinkageError ignored) {
                // Older DBC installs can lack the stat overload or fully initialized data.
            }
        }
        return cap;
    }

    static double activePower(EntityPlayer p) {
        if (p instanceof EntityPlayerMP) {
            try {
                double power = Clash.punchPower((EntityPlayerMP)p);
                if (power > 0 && Double.isFinite(power)) return power;
            } catch (RuntimeException | LinkageError unavailable) {
                // Characters can be targeted before DBC has populated their attributes.
            }
        }
        return 0;
    }

    static double fallbackPower(EntityPlayer p) {
        double strength = p.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        int raw = CombatRules.stat(p, "jrmcStrI");
        if (raw <= 0) raw = CombatRules.stat(p, "jrmcStr");
        if (strength <= 1.5 && raw > 0) strength = raw * .5;
        return strength;
    }

    void tick(EntityLivingBase target) {
        int id = target == null ? -1 : target.getEntityId();
        if (opponent != id) {
            reset();
            opponent = id;
        }
        int now = mob.ticksExisted;
        if (target == null || now < nextCheck) return;
        nextCheck = now + 40;
        if (target instanceof DbeMobEntity) {
            // Same stat scale for two DBE fighters.
            DbeMobEntity other = (DbeMobEntity) target;
            mood = classify(attack(mob), health(mob), attack(other), health(other),
                other.getHealth() / Math.max(1F, other.getMaxHealth()), other.ki.amount() == 0);
            return;
        }
        if (!(target instanceof EntityPlayer)) return;
        EntityPlayer p = (EntityPlayer) target;
        NBTTagCompound data = p.getEntityData();
        NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        if (!saved.hasKey("jrmcBdy", 99)) saved = data;
        double hp = p.getHealth(), max = p.getMaxHealth();
        if (saved.hasKey("jrmcBdy", 99)) {
            int body = saved.getInteger("jrmcBdy");
            int cap = bodyLimit(p, saved);
            peakBody = Math.max(peakBody, body);
            if (cap > 0 || peakBody > 0) {
                hp = Math.max(0, body);
                max = Math.max(body, cap > 0 ? cap : peakBody);
            }
        }
        double fraction = hp / Math.max(1, max);
        boolean emptyKi = saved.hasKey("jrmcEnrgy", 99) && saved.getInteger("jrmcEnrgy") <= 0;
        double power = 0;
        if (p instanceof EntityPlayerMP && saved.hasKey("jrmcBdy", 99)) {
            power = activePower(p);
        }
        if (power > 0 && Double.isFinite(power)) {
            // Release, forms and weights are already in this number. The legacy
            // raw-strength and vanilla-health allowances would count them twice.
            mood = classify(attack(mob), health(mob), power, max, fraction, emptyKi);
        } else {
            double strength = fallbackPower(p);
            mood = compare(attack(mob), health(mob), strength, max, fraction, emptyKi);
        }

        // A sustained advantage below 40% starts a 25s reprieve. Recovering to 60%
        // resets it, with a minute of normal fighting before another reprieve.
        if (impatientAt != 0 && (fraction >= .60 || mood != Mood.CONTEMPT)) {
            impatientAt = 0;
            reassessAt = now + 1200;
        }
        if (mood == Mood.CONTEMPT) {
            if (now < reassessAt) mood = Mood.SERIOUS;
            else if (fraction < .40 && impatientAt == 0) impatientAt = now + 500;
        }
    }

    // A block itself costs nothing. Decide once at contact, using the incoming
    // damage before reduction, then recheck affordability and position at launch.
    boolean wantsRiposte(float incoming) {
        int bars = mob.counterEnergy.amount() / CounterEnergy.BAR;
        if (!mob.counterEnergy.ready() || holdsBack()) return false;
        boolean danger = mob.getHealth() <= mob.getMaxHealth() * .20F;
        boolean heavy = incoming >= mob.getMaxHealth() * .05F;
        if (danger || impatient()) return true;
        switch (mood) {
            case CONTEMPT: return heavy && bars >= 3;
            case CONFIDENT: return heavy || bars >= 3;
            case SERIOUS: return heavy || bars >= 2;
            case DESPERATE: return true;
            case FEARFUL: return heavy;
            default: return false;
        }
    }

    // Impatience ends the reprieve, but a weak opponent still does not warrant an ultimate.
    int refillDistance() {
        int normal = impatient() ? 10 : mood.refillGap;
        return cautious() ? normal + (mood == Mood.FEARFUL ? 4 : mood == Mood.DESPERATE ? 2 : 3) : normal;
    }
    int refillTarget() { return (impatient() ? 3 : mood.refillTo) * CombatKi.BAR; }
    boolean needsKi() {
        if (mob.getProfile().role.ordinary()) return false;
        int bars = impatient() ? 1 : mood.refillAt;
        return mob.ki.amount() / CombatKi.BAR <= bars;
    }

    boolean planUltimate(int engaged, double gap) {
        if (holdsBack() || gap < 16 || underPressure() || cautious() && gap < 23) return false;
        float hp = mob.getHealth() / Math.max(1F, mob.getMaxHealth());
        switch (mood) {
            case CONFIDENT: return gap >= 18 && engaged >= 360 && (hp <= .50F || engaged >= 800);
            case SERIOUS: return engaged >= 240 && (hp <= .65F || engaged >= 600);
            case DESPERATE: return engaged >= 160 && (hp <= .75F || engaged >= 400);
            case FEARFUL: return gap >= 22 && engaged >= 320 && hp <= .35F;
            default: return false;
        }
    }

    // Starting a long charge needs open space. Finishing the last few ticks
    // can be worth a trade, unless the opponent is rushing in or we are at risk.
    boolean finishFocus(EntityPlayer player, int ticksLeft, double gap) {
        if (opponent != player.getEntityId() || underPressure() || holdsBack()
                || mob.getHealth() <= mob.getMaxHealth() * .20F || mob.reaction.underBeam()
                || mob.duel.read.headOn() || mob.duel.read.incoming()
                || player.isSwingInProgress && player.getHeldItem() != null) return false;
        int window;
        switch (mood) {
            case CONTEMPT: window = 12; break;
            case CONFIDENT: window = 10; break;
            case SERIOUS: window = 6; break;
            case DESPERATE: window = 3; break;
            default: window = 1;
        }
        if (cautious()) window = Math.max(1, window / 2);
        if (gap >= 6 && !mob.duel.closingIn()) window += 4;
        return ticksLeft <= window;
    }

    int rangedDelay(boolean exchanged) {
        if (holdsBack()) return 100;
        if (impatient()) return 60;
        return exchanged ? Math.max(40, mood.opening / 2) : mood.opening;
    }

    boolean wantsRush(double gap) {
        if (mob.getProfile().role.ordinary()) return false;
        if (holdsBack() || underPressure() || mood == Mood.FEARFUL) return false;
        if (impatient() || mood == Mood.DESPERATE) return gap < 13;
        if (mood == Mood.CONTEMPT) return gap < 8;
        return gap < mob.getProfile().style.rushRange;
    }

    // A read can change the very first attack. No free hit, resource or cooldown.
    private Skill learnedOpener(EntityPlayer p) {
        PlayerRead read = mob.duel.read;
        if (!read.canAdjust() || !mob.canEntityBeSeen(p) || !mob.air.aligned(p)) return null;
        double dy = p.posY - mob.posY;
        if ((read.expectsGuard() || read.guards() && PlayerRead.blocking(p))
                && mob.duel.mayUse(p, SkillRegistry.MELEE_HEAVY))
            return SkillRegistry.MELEE_HEAVY;
        if (read.climbs() && dy >= -.15 && dy <= 1 && mob.duel.mayUse(p, SkillRegistry.UPPERCUT))
            return SkillRegistry.UPPERCUT;
        if (read.sidesteps() && dy >= -.55 && dy <= .48 && mob.duel.mayUse(p, SkillRegistry.SWEEP))
            return SkillRegistry.SWEEP;
        return null;
    }

    // A clinch is a different opening from an ordinary jab at full reach.
    boolean wantsThrow(EntityLivingBase target, int jabs, int lastMove, int elapsed) {
        if (holdsBack() || mob.ki.ultimateReady() || lastMove == SkillRegistry.GRAB.id
                || !mob.skillExecutor().ready(SkillRegistry.GRAB) || !mob.ki.canPay(SkillRegistry.GRAB)
                || mob.getDistanceToEntity(target) > SkillRegistry.GRAB.maxRange) return false;
        if (target instanceof DbeMobEntity) {
            // Only switch from the normal finishers in a clinch, or catch a point-blank refill.
            if (mood == Mood.CONTEMPT && !impatient()) return false;
            if (mood == Mood.FEARFUL && mob.ki.amount() < 2 * CombatKi.BAR) return false;
            return mob.getDistanceToEntity(target) <= 1.4
                    && (jabs > 0 || elapsed >= 40 || ((DbeMobEntity)target).ki.charging());
        }
        if (!(target instanceof EntityPlayer) || jabs > 1) return false;
        EntityPlayer p = (EntityPlayer)target;
        if (jabs == 0 && wantsPressure() && !mob.footwork.recoiling(p)
                && mob.pursuit.speed(p) < .32 && !PlayerRead.blocking(p)
                && mob.getDistanceToEntity(p) <= (elapsed >= 30 ? 1.72 : 1.38)) return true;
        if (elapsed < 25) return false;
        PlayerRead read = mob.duel.read;
        if (PlayerRead.blocking(p) && read.guards() && lastMove == SkillRegistry.MELEE_HEAVY.id) return true;
        if (mood == Mood.CONTEMPT && !impatient()) return false;
        if (mood == Mood.FEARFUL && mob.ki.amount() < 2 * CombatKi.BAR) return false;
        return p.isSwingInProgress && (read.trades() || underPressure()
                || elapsed >= 60 && mob.getDistanceToEntity(p) <= 1.5);
    }

    Skill finisher(EntityLivingBase target, int jabs, int lastMove) {
        if (holdsBack()) return null;
        if (jabs == 0) return target instanceof EntityPlayer ? learnedOpener((EntityPlayer)target) : null;
        // A step into punching range is not an opponent rushing inside our guard.
        boolean close = target.isSprinting() || mob.getDistanceToEntity(target) < (target instanceof EntityPlayer ? 1.10 : 1.35);
        boolean high = !mob.footwork.recoiling(target)
                && (target.posY > mob.posY + .3 || (!target.onGround && target.motionY > .12));
        boolean blocking = target instanceof EntityPlayer && PlayerRead.blocking((EntityPlayer)target);
        if (mood == Mood.CONTEMPT && !impatient())
            return jabs >= 2 && mob.ki.amount() >= 2 * CombatKi.BAR ? SkillRegistry.PUSH_KICK : null;
        if (mood == Mood.FEARFUL) {
            // A stationary, stronger player doesn't demand an immediate disengage.
            // Keep the early defensive kick when actually rushed or pressured.
            if (target instanceof EntityPlayer && jabs == 1 && !underPressure() && !mob.duel.closingIn()
                    && !blocking && !target.isSprinting()) return null;
            return SkillRegistry.PUSH_KICK;
        }
        if (underPressure() && !high && !blocking && mob.skillExecutor().ready(SkillRegistry.PUSH_KICK))
            return SkillRegistry.PUSH_KICK;
        if (high) return SkillRegistry.UPPERCUT;
        if (target instanceof EntityPlayer && mob.air.canHammer(target)) return SkillRegistry.AIR_SMASH;
        PlayerRead read = mob.duel.read;
        if (target instanceof EntityPlayer && read.canAdjust()) {
            if (blocking && read.guards()) return SkillRegistry.MELEE_HEAVY;
            if (read.sidesteps() && mob.skillExecutor().ready(SkillRegistry.SWEEP))
                return SkillRegistry.SWEEP;
            if (read.climbs() && mob.skillExecutor().ready(SkillRegistry.UPPERCUT))
                return SkillRegistry.UPPERCUT;
        }
        if (blocking) return SkillRegistry.MELEE_HEAVY;
        Skill signature = mob.getProfile().style.afterContact(mob, lastMove, close);
        if (signature != null) return signature;
        if (target instanceof EntityPlayer && (read.fatigued() || read.backingAway()) && wantsPursuit()) {
            // Keep pressure on a tired or backpedalling opponent while still in reach.
            if (mob.skillExecutor().ready(SkillRegistry.MELEE_COMBO)) return SkillRegistry.MELEE_COMBO;
            return null;
        }
        if (target instanceof EntityPlayer && mob.air.active() && !needsKi() && !close
                && lastMove != SkillRegistry.MELEE_COMBO.id && mob.skillExecutor().ready(SkillRegistry.MELEE_COMBO))
            return SkillRegistry.MELEE_COMBO;
        if (close || needsKi()) return SkillRegistry.PUSH_KICK;
        if (impatient() || mood == Mood.DESPERATE)
            return lastMove == SkillRegistry.MELEE_COMBO.id ? SkillRegistry.MELEE_HEAVY : SkillRegistry.MELEE_COMBO;
        if (mood == Mood.CONFIDENT && (!(target instanceof EntityPlayer) || lastMove != SkillRegistry.MELEE_HEAVY.id))
            return SkillRegistry.MELEE_HEAVY;
        if (jabs < 2 && target instanceof EntityPlayer) return null;
        // Change the end of the next confirmed string. A whiff never earns a launcher.
        if (target instanceof EntityPlayer && lastMove == SkillRegistry.MELEE_HEAVY.id
                && mob.skillExecutor().ready(SkillRegistry.UPPERCUT)) return SkillRegistry.UPPERCUT;
        return lastMove == SkillRegistry.MELEE_HEAVY.id ? SkillRegistry.PUSH_KICK : SkillRegistry.MELEE_HEAVY;
    }

    int volleyDelay(int base) {
        if (holdsBack()) return base;
        if (impatient()) return Math.round(base * .85F);
        switch (mood) {
            case CONTEMPT: return Math.round(base * 1.8F);
            case CONFIDENT: return Math.round(base * 1.2F);
            case DESPERATE: return Math.round(base * .7F);
            case FEARFUL: return Math.round(base * 1.3F);
            default: return base;
        }
    }

    double preferredDistance() {
        if (impatient()) return 8.5;
        switch (mood) {
            case CONTEMPT: return 12;
            case DESPERATE: return 7.5;
            case FEARFUL: return 15;
            default: return 10;
        }
    }
}
