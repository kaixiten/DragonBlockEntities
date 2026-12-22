package com.dragonblockentities.entity;

import java.util.WeakHashMap;

import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillCategory;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/** Shared observation and move selection. Only players have a group attack window. */
final class CombatDuel {
    private static final class Window {
        int attack, technique, ranged, attacker;
    }
    // Attackers sharing a victim must leave one another's windup and recovery clear.
    private static final WeakHashMap<EntityPlayer, Window> WINDOWS = new WeakHashMap<>();
    private static Window window(EntityPlayer p) {
        Window w = WINDOWS.get(p);
        if (w == null) WINDOWS.put(p, w = new Window());
        return w;
    }

    // Only the original attacker may start a six-tick tell during its own
    // pursuit. No impact or other attack is allowed before the opening.
    boolean canWindUpHammer(EntityPlayer p) {
        return launch.hammering() && p == mob.getAttackTarget() && !p.capabilities.disableDamage
            && window(p).attack - p.ticksExisted <= 6;
    }

    void interrupted(EntityPlayer p) {
        // Do not hold the entire group off for the unused part of a 15-second cast.
        Window w = window(p);
        w.attack = Math.min(w.attack, p.ticksExisted + 14);
        w.technique = Math.min(w.technique, p.ticksExisted + 45);
        w.ranged = Math.min(w.ranged, p.ticksExisted + 100);
    }

    private final DbeMobEntity mob;
    private int opponent = -1, since, lastJab, jabs, lightMoves, rangedTicks, lastMove;
    private static final String[] PAIRS = {
        "pair_straights", "pair_hook_cross", "pair_roundhouse", "pair_power", "pair_launch"
    };
    private boolean exchanged;
    private int openerUntil, openerRoll;
    private Skill lastRefillShot;
    private int regroupUntil, nextRetreat, closingUntil;
    private boolean withdrew, spaced;
    private int followUntil;
    private int contactAt = -100;
    private boolean checkingLaunch, continueMelee;
    private double contactX, contactZ;
    private int interceptUntil;
    private double lastX, lastY, lastZ, lateral, retreat;

    final LaunchPursuit launch;
    final LightPursuit lights;
    final PlayerRead read;

    CombatDuel(DbeMobEntity mob) {
        this.mob = mob;
        launch = new LaunchPursuit(mob);
        lights = new LightPursuit(mob);
        read = new PlayerRead(mob);
    }

    boolean pursue(EntityPlayer p) {
        return launch.pursuing() ? launch.pursue(p, window(p).attack - p.ticksExisted) : followShot(p);
    }

    // A confirmed launch can buy space for a single ranged follow-up. The original
    // attacker's technique cooldown and the group's windows still apply in full.
    void afterLaunch(EntityPlayer p) {
        if (p.getEntityId() == opponent && mob.mind.wantsPursuit()) {
            exchanged = true;
            followUntil = mob.ticksExisted + 62;
            spaced = false;
        }
    }

    private boolean followShot(EntityPlayer p) {
        int now = mob.ticksExisted;
        if (followUntil == 0) return false;
        double gap = mob.getDistanceToEntity(p);
        Window w = window(p);
        SkillExecutor executor = mob.skillExecutor();
        if (now >= followUntil || gap < 9 || gap > 32 || !mob.canEntityBeSeen(p)
                || !mob.mind.wantsPursuit() || mob.ki.charging() || mob.ki.aimingUltimate(gap)
                || mob.reaction.occupied() || mob.isSkillSuppressed() || !executor.rangedReady()
                || closingIn() || read.crossing() || !CombatRules.canHit(mob,p)
                || p.ticksExisted < w.ranged || w.technique - p.ticksExisted > followUntil - now) {
            followUntil = 0;
            return false;
        }
        Skill wave = mob.getProfile().style.wave;
        Skill shot = gap >= 15 && mob.mind.safeToCommit(gap) && Math.abs(retreat) < .10 && lateral < .09
                && mob.ki.canPay(wave) && executor.ready(wave) ? wave : SkillRegistry.QUICK_SHOT;
        if (gap > shot.maxRange || !executor.ready(shot) || !mob.ki.canPay(shot)) {
            followUntil = 0;
            return false;
        }
        if (mob.isActionLocked() || mob.scriptedMode() != 0 || !open(p)) return true;
        if (p.ticksExisted < w.technique) {
            if (!spaced && w.technique - p.ticksExisted > 10) {
                spaced = true;
                mob.resetSpacing(p);
            }
            return true;
        }
        if (p.hurtTime > 0 || mob.ticksExisted - since < (shot == SkillRegistry.QUICK_SHOT
                ? 40 : mob.mind.rangedDelay(true)) || shot == wave && rangedTicks < 16) return true;
        followUntil = 0;
        if (!executor.use(shot)) return false;
        if (shot == SkillRegistry.QUICK_SHOT) read.pressed();
        return true;
    }

    private void focus(int id) {
        if (opponent == id) return;
        lights.clear();
        launch.clear();
        clearContact();
        read.reset();
        opponent = id;
        since = mob.ticksExisted;
        exchanged = false;
        openerUntil = 0;
        lastRefillShot = null;
        followUntil = interceptUntil = regroupUntil = nextRetreat = closingUntil = 0;
        jabs = rangedTicks = lastMove = 0;
        lateral = retreat = 0;
    }

    void tick(EntityLivingBase target) {
        if (target == null) {
            focus(-1);
            return;
        }
        focus(target.getEntityId());
        double distance = mob.getDistanceToEntity(target);
        boolean visible = mob.canEntityBeSeen(target);
        if (target instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer)target;
            read.observe(player, visible, distance);
            launch.observe(player);
            checkContact(player);
        }
        if (distance < 10 || !visible) rangedTicks = 0;
        else rangedTicks++;
        if (target instanceof EntityPlayer ? distance > 4
                || mob.ticksExisted - lastJab > 14 && !mob.footwork.waitingOnSample(target)
                : mob.ticksExisted - lastJab > 24) jabs = 0;
        // Sample on the server AI tick. Player movement packets and mob ticks need not align.
        if (rangedTicks >= 2) {
            double dx = target.posX - lastX, dz = target.posZ - lastZ;
            double x = target.posX - mob.posX, z = target.posZ - mob.posZ;
            double y = mob.air.active() ? target.posY - mob.posY : 0;
            double dy = mob.air.active() ? target.posY - lastY : 0;
            retreat = (dx * x + dy * y + dz * z) / distance;
            lateral = mob.air.active()
                ? Math.sqrt(Math.max(0, dx*dx + dy*dy + dz*dz - retreat*retreat))
                : Math.abs(dx * z - dz * x) / distance;
            if (retreat < -.12) closingUntil = mob.ticksExisted + 6;
        } else lateral = retreat = 0;
        lastX = target.posX;
        lastY = target.posY;
        lastZ = target.posZ;
    }

    private void clearContact() {
        contactAt = -100;
        checkingLaunch = continueMelee = false;
    }

    void contact(EntityPlayer p, boolean ender) {
        if (mob.getAttackTarget() != p) return;
        contactAt = mob.ticksExisted;
        contactX = p.posX - mob.posX;
        contactZ = p.posZ - mob.posZ;
        if (ender) mob.footwork.start(p, 0, true);
        checkingLaunch = ender;
        continueMelee = false;
    }

    private void checkContact(EntityPlayer p) {
        int age = mob.ticksExisted - contactAt;
        if (age > (mob.footwork.waitingOnSample(p) ? 22 : 14) || mob.reaction.occupied() || !CombatRules.canHit(mob, p)
                || !mob.canEntityBeSeen(p) || mob.scriptedMode() != 0) {
            clearContact();
            return;
        }
        double x = p.posX - mob.posX, z = p.posZ - mob.posZ;
        double gap = mob.getDistanceToEntity(p);
        // A vanish behind the attacker breaks its line before it can retarget.
        // A real counter hit takes priority over the missed-swing recovery.
        if (gap <= 5 && contactX*x + contactZ*z < -.4 * Math.hypot(contactX, contactZ)) {
            if (mob.skillExecutor().inPlayerCombo() || mob.skillExecutor().castingMelee())
                mob.skillExecutor().cancelCast();
            launch.clear();
            regroupUntil = 0;
            recover(p, 14);
            return;
        }
        if (!checkingLaunch) return;
        if (gap > 3.25) {
            clearContact();
            return;
        }
        // A wall or resisted finisher may leave the target in range. Resume
        // light attacks after the animation without clearing technique cooldowns.
        if (age >= 7 && gap <= DbeMobEntity.MELEE_ENTER_DISTANCE && mob.air.aligned(p)
                && !mob.skillExecutor().isBusy() && !launch.kicking()) {
            launch.clear();
            regroupUntil = 0;
            checkingLaunch = false;
            continueMelee = true;
        }
    }

    boolean closingIn() { return read.approaching() || mob.ticksExisted < closingUntil; }

    // Includes the short gap between the end of a jab and the next windup.
    boolean followingThrough() {
        return lights.active() || launch.pursuing() || launch.kicking() || continueMelee
                || checkingLaunch || jabs > 0 && mob.ticksExisted - lastJab <= 14;
    }

    void struck(EntityPlayer player, boolean broken) {
        if (mob.getAttackTarget() == player) {
            focus(player.getEntityId());
            exchanged = true;
        }
        if (!broken) return;
        lights.clear();
        launch.clear();
        clearContact();
        followUntil = interceptUntil = regroupUntil = 0;
        jabs = 0;
    }

    void intercepted() {
        read.pressed();
        interceptUntil = mob.ticksExisted + 12;
    }

    boolean settleIntercept(EntityPlayer p) {
        if (interceptUntil == 0) return false;
        if (mob.ticksExisted > interceptUntil || mob.reaction.occupied() || mob.isSkillSuppressed()
                || !CombatRules.canHit(mob, p) || !mob.canEntityBeSeen(p)) {
            interceptUntil = 0;
            return false;
        }
        if (mob.isActionLocked() || mob.scriptedMode() != 0) return false;
        interceptUntil = 0;
        if (mob.getDistanceToEntity(p) <= 3.3 && mob.air.aligned(p)) return false;
        // A reversal or a steep climb beats the committed rush. No immediate second rush.
        if (!mob.resetSpacing(p)) mob.startAction("recover", 6);
        return true;
    }

    void knockedBack() {
        if (!mob.mind.needsKi() || mob.ki.empowered()) return;
        regroupUntil = mob.ticksExisted + 38;
        withdrew = false;
    }

    boolean waitingToRefill(double gap) {
        return mob.ticksExisted < regroupUntil && mob.mind.needsKi() && !mob.ki.empowered()
                && !closingIn() && !mob.isSkillSuppressed() && gap >= mob.mind.refillDistance();
    }

    // Confirm separation after the contact animation. A wall or a rushing opponent spoils the opening.
    void regroup() {
        if (mob.ticksExisted >= regroupUntil || mob.isActionLocked() || mob.scriptedMode() != 0
                || mob.skillExecutor().isBusy() || mob.ki.charging() || mob.isSkillSuppressed()) return;
        EntityLivingBase target = mob.getAttackTarget();
        if (!mob.mind.needsKi() || mob.ki.empowered() || !CombatRules.canHit(mob, target)
                || !mob.canEntityBeSeen(target) || mob.reaction.occupied() || closingIn()) {
            regroupUntil = 0;
            return;
        }
        double gap = mob.getDistanceToEntity(target);
        double desired = mob.mind.refillDistance();
        if (!withdrew && gap >= 4 && gap < desired && (mob.onGround || mob.air.active())) {
            withdrew = true;
            mob.withdrawForKi(target, Math.min(6, desired + .5 - gap));
            return;
        }
        // The action lock can expire before the energy cooldown. Keep the gap
        // for the remaining few ticks instead of chasing through our own opening.
        if (waitingToRefill(gap) && !mob.ki.tryCharge(target, gap)) return;
        regroupUntil = 0;
    }

    // Closing the gap ourselves is not an incoming attack. A retreat to
    // recharge after a knockback is handled separately by regroup().
    boolean threatened() { return closingIn() || mob.hurtTime > 0; }

    boolean keepDistance(EntityLivingBase p) {
        double gap = mob.getDistanceToEntity(p);
        double desired = mob.mind.preferredDistance();
        if (!mob.mind.holdsBack() && (mob.mind.mood() != CombatMind.Mood.FEARFUL || !threatened()
                || gap < 4 || gap >= mob.mind.refillDistance() || !(mob.onGround || mob.air.active()) || mob.ticksExisted < nextRetreat)) return false;
        if (gap > desired + 4) return false;
        mob.getNavigator().clearPathEntity();
        mob.getMoveHelper().setMoveTo(mob.posX, mob.posY, mob.posZ, 0);
        if (gap < desired - 1 && (mob.onGround || mob.air.active()) && mob.ticksExisted >= nextRetreat && !mob.isActionLocked()) {
            nextRetreat = mob.ticksExisted + (mob.mind.holdsBack() ? 24 : 100);
            mob.withdrawForKi(p, Math.min(4, desired - gap));
        }
        return true;
    }

    // Bridge only a small retreat after a hit or a sustained backpedal.
    // A sidestep, a missed opening punch or an opponent rushing back in is not a hit confirm.
    boolean driveOpening(EntityPlayer p) {
        // A drive has a five-tick tell. Reserve those ticks for the original
        // striker when the target moves outside normal punch range.
        boolean link = jabs == 1 && lightMoves == 2 && !p.capabilities.disableDamage
                && window(p).attacker == mob.getEntityId() && mob.ticksExisted - lastJab >= 5;
        if (!mob.mind.wantsPursuit() || (!open(p) && !link) || closingIn() || PlayerRead.blocking(p)
                || p.getEntityId() != opponent || launch.pursuing() || launch.kicking()) return false;
        if (jabs == 1) return mob.ticksExisted - lastJab <= 14;
        return jabs == 0 && mob.ticksExisted - since >= 12 && read.backingAway();
    }

    boolean open(EntityPlayer p) {
        Window w = window(p);
        return !p.capabilities.disableDamage && (p.ticksExisted >= w.attack
                || lights.rear() && opponent == p.getEntityId() && w.attacker == mob.getEntityId()
                || continueMelee && opponent == p.getEntityId() && w.attacker == mob.getEntityId());
    }

    boolean mayUse(EntityPlayer p, Skill skill) {
        Window w = window(p);
        return open(p) && p.ticksExisted >= w.technique
            && (skill.category != SkillCategory.RANGED || p.ticksExisted >= w.ranged)
            && mob.getDistanceToEntity(p) <= (skill == SkillRegistry.MELEE_COMBO ? 10 : skill.maxRange)
            && mob.skillExecutor().ready(skill) && mob.ki.canPay(skill);
    }

    void started(EntityLivingBase target, Skill skill) {
        focus(target.getEntityId());
        if (mob.ticksExisted < openerUntil && skill != null && skill.category == SkillCategory.RANGED)
            lastRefillShot = skill;
        openerUntil = 0;
        followUntil = 0;
        if (skill != null) {
            lastMove = skill.id;
            jabs = 0;
        }
        if (!(target instanceof EntityPlayer)) return;
        EntityPlayer p = (EntityPlayer)target;
        Window w = window(p);
        w.attacker = mob.getEntityId();
        continueMelee = false;
        if (skill != null && (skill.category != SkillCategory.MELEE || skill == SkillRegistry.GRAB
                || skill == SkillRegistry.BROLY_GRAB)) clearContact();
        if (skill == null) {
            w.attack = p.ticksExisted + ("drive_punch".equals(mob.getCurrentAction()) ? 12 : 10);
            return;
        }
        boolean ranged = skill.category == SkillCategory.RANGED;
        int end = p.ticksExisted + Math.max(skill.animTicks, skill.castTicks + (skill.shots - 1) * skill.shotInterval);
        w.attack = end + (ranged ? 10 : 16);
        w.technique = end + 45;
        if (ranged) w.ranged = end + mob.mind.volleyDelay(100);
    }

    private void pause(EntityPlayer p, int ticks) {
        clearContact();
        lights.clear();
        jabs = 0;
        Window w = window(p);
        w.attack = Math.max(w.attack, p.ticksExisted + ticks);
    }

    // Contact without damage ends the chain, but the current swing still follows through.
    void resisted(EntityPlayer p) {
        launch.clear();
        mob.resetJab();
        pause(p, 14);
    }

    void recover(EntityPlayer p, int ticks) {
        pause(p, ticks);
        mob.cancelAction();
        mob.startAction("recover", ticks);
    }

    void jabResult(EntityLivingBase target, boolean landed) {
        if (target != mob.getAttackTarget()) return;
        focus(target.getEntityId());
        if (target instanceof EntityPlayer && (lights.rear() || "push_kick".equals(mob.getCurrentAction())
                || "pair_launch".equals(mob.getCurrentAction()))) {
            EntityPlayer p = (EntityPlayer)target;
            if (!landed) {
                recover(p, 14);
                return;
            }
            exchanged = true;
            mob.mind.connected(p);
            jabs = 0;
            clearContact();
            launch.clear();
            followUntil = interceptUntil = regroupUntil = 0;
            window(p).attack = p.ticksExisted + (lights.rear() ? 28 : 22);
            lights.hit(p);
            return;
        }
        if (launch.kicking() && target instanceof EntityPlayer) {
            if (landed) mob.mind.connected(target);
            launch.clear();
            jabs = 0;
            EntityPlayer p = (EntityPlayer)target;
            if (landed) window(p).attack = Math.max(window(p).attack, p.ticksExisted + 16);
            else recover(p, 14);
            return;
        }
        if (!landed) {
            jabs = 0;
            if (target instanceof EntityPlayer) recover((EntityPlayer)target, 14);
            return;
        }
        exchanged = true;
        mob.mind.connected(target);
        if (jabs == 0) lightMoves = 0;
        boolean pair = mob.performingPair();
        lightMoves += pair ? 2 : 1;
        if (target instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer)target;
            contact(p, false);
            // Another attack with a three-tick tell cannot land before tick ten.
            if (pair) window(p).attack = Math.max(window(p).attack, p.ticksExisted + 7);
        }
        lastJab = mob.ticksExisted;
        jabs++;
    }

    // Each pair has a light visual contact at tick two and one actual strike
    // at tick seven. Only that confirmed strike advances the chain.
    String pairAction(EntityPlayer p) {
        if (opponent != p.getEntityId() || !keepPunching(p)) return null;
        int moves = jabs == 0 ? 0 : lightMoves;
        return moves <= 8 ? PAIRS[moves / 2] : null;
    }

    // Begin winding up the next pair while the previous hit's protection
    // runs out. Only this attacker may use the earlier opening.
    boolean canLinkPair(EntityPlayer p) {
        int age = mob.ticksExisted - lastJab;
        return jabs > 0 && age >= 3 && age <= 14 && !p.capabilities.disableDamage && !mob.mind.holdsBack()
                && window(p).attacker == mob.getEntityId() && pairAction(p) != null;
    }

    boolean secondJab(EntityPlayer p) {
        return opponent == p.getEntityId() && (jabs & 1) != 0;
    }

    boolean tenthLight(EntityPlayer p) {
        return opponent == p.getEntityId() && jabs > 0 && lightMoves == 9;
    }

    // Stick to ordinary attacks against a neutral opponent. Keep contextual
    // skills for an active threat, deliberate escape, guard or aerial opening.
    private boolean keepPunching(EntityPlayer p) {
        if (tenthLight(p) || jabs > 0 && lightMoves == 8) return true;
        if (p.isSwingInProgress || p.isSprinting() || PlayerRead.blocking(p) || mob.mind.underPressure()
                || mob.air.canHammer(p) || read.fatigued()) return false;
        return mob.footwork.recoiling(p) || mob.footwork.waitingOnSample(p) || (!read.backingAway() && Math.abs(p.posY - mob.posY) <= .3);
    }

    // Return true when the decision consumed this opening, including a pause.
    boolean tryCrush(EntityLivingBase target, double gap) {
        if (gap > SkillRegistry.BROLY_GRAB.maxRange || !mob.skillExecutor().ready(SkillRegistry.BROLY_GRAB)
                || mob.isActionLocked() || mob.mind.holdsBack() || mob.ki.ultimateReady()
                || mob.skillExecutor().isBusy() || lights.active() || jabs > 0 || mob.ticksExisted - since < 12
                || mob.mind.mood()==CombatMind.Mood.FEARFUL && mob.ki.amount()<2*CombatKi.BAR) return false;
        boolean guard = target instanceof EntityPlayer ? PlayerRead.blocking((EntityPlayer)target)
                : target instanceof DbeMobEntity && ((DbeMobEntity)target).reaction.preparing();
        // A near wall turns the grab into a finisher. In open space only spend
        // the bar on a guard, a committed attack or to relieve pressure.
        if (!guard && !target.isSwingInProgress && !mob.mind.underPressure()
                && !mob.drive.wallAhead(target)) return false;
        return mob.skillExecutor().use(SkillRegistry.BROLY_GRAB);
    }

    boolean melee(EntityLivingBase target) {
        EntityPlayer player = target instanceof EntityPlayer ? (EntityPlayer)target : null;
        if (mob.mind.holdsBack() || (player != null && !open(player))) return true;
        if (player != null && jabs > 0 && keepPunching(player)) return false;
        boolean opening = jabs == 0;
        if (tryCrush(target,mob.getDistanceToEntity(target))) return true;
        if (mob.mind.wantsThrow(target, jabs, lastMove, mob.ticksExisted - since)
                && mob.skillExecutor().use(SkillRegistry.GRAB)) return true;
        Skill move = mob.mind.finisher(target, jabs, lastMove);
        if (move != null && mob.skillExecutor().use(move)) {
            if (opening || move == SkillRegistry.SWEEP
                    || move == SkillRegistry.UPPERCUT && read.climbs()) read.adjusted();
            return true;
        }
        // A failed technique choice does not erase a player's confirmed hits.
        if (player == null && jabs >= 2) jabs = 0;
        return false;
    }

    private boolean available(EntityLivingBase target, Skill skill, double distance) {
        if (distance < skill.minRange || distance > skill.maxRange) return false;
        // Keep one full counter in reserve for a fearful fighter's ordinary ranged moves.
        if (mob.mind.mood() == CombatMind.Mood.FEARFUL && !skill.ultimate()
                && mob.ki.amount() < CombatKi.cost(skill) + CombatKi.BAR) return false;
        return target instanceof EntityPlayer ? mayUse((EntityPlayer)target, skill)
            : mob.skillExecutor().ready(skill) && mob.ki.canPay(skill);
    }

    // A single, straight, low-damage shot. All the normal PvE group and ki
    // windows still apply. A healing opponent in dash range is pursued instead.
    boolean quickShot(EntityLivingBase target, double distance) {
        if (!(target instanceof EntityPlayer) || target.getEntityId() != opponent
                || !mob.mind.wantsPressure() || mob.ticksExisted - since < 40 || closingIn()
                || target.hurtTime > 0 || mob.reaction.preferMelee(target, distance)) return false;
        PlayerRead.Recovery gain = read.recovery();
        return (gain == PlayerRead.Recovery.KI || gain == PlayerRead.Recovery.HEALTH && distance > 14)
                && available(target, SkillRegistry.QUICK_SHOT, distance);
    }

    // Roll once per completed refill, not on each navigation and casting query.
    // Keep reading the opponent throughout recovery and discard an unused opening.
    void refilled(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer) || target.getEntityId() != opponent) return;
        openerUntil = mob.ticksExisted + 140;
        openerRoll = mob.getRNG().nextInt(100);
    }

    // A second technique gets a lane while the signature is cooling down, or
    // on a long, steady approach. The same PvE windows and reserve apply.
    private Skill alternateShot(EntityLivingBase target, double gap, Skill avoid) {
        Skill signature = mob.getProfile().style.wave;
        for (int id : mob.getProfile().rangedSkills) {
            Skill s = SkillRegistry.byId(id);
            if (s == signature || s == avoid || s.ultimate() || s == SkillRegistry.QUICK_SHOT
                    || s == SkillRegistry.KI_BARRAGE || s == SkillRegistry.KI_DISK
                    || s == SkillRegistry.SPECIAL_BEAM_CANNON || s == SkillRegistry.KI_BIG) continue;
            if (available(target, s, gap)) return s;
        }
        return null;
    }

    private Skill refillOpener(EntityLivingBase target, double gap, int observed) {
        CombatMind mind = mob.mind;
        FightingStyle style = mob.getProfile().style;
        boolean wary = mind.mood() == CombatMind.Mood.FEARFUL;
        boolean pressing = mind.impatient() || mind.mood() == CombatMind.Mood.DESPERATE;
        boolean crossing = lateral > .12 || read.crossing();
        boolean moving = crossing || retreat > .10 || target.posY > mob.posY + 2;
        // At short range, or when the lane is unsafe, let navigation close for melee.
        if (gap < (wary ? 16 : pressing ? 14 : 13)) return null;
        if (gap < 19 && !wary && !crossing && openerRoll < (pressing ? 45 : 23)) return null;
        Skill preferred = style.preferredShot(gap, lateral, retreat, observed);
        Skill first;
        if (crossing && gap <= 26) first = SkillRegistry.KI_DISK;
        else if (moving && openerRoll < (wary ? 50 : 32)) first = SkillRegistry.KI_BARRAGE;
        else if (preferred != null && openerRoll >= 45) first = preferred;
        else if (!moving && observed >= 160 && gap >= 21 && openerRoll >= 78)
            first = SkillRegistry.SPECIAL_BEAM_CANNON;
        else if (openerRoll < (mind.mood() == CombatMind.Mood.CONFIDENT ? 65 : 42))
            first = SkillRegistry.KI_BIG;
        else first = style.wave;

        // Do not repeat the previous opening shot. A cooldown or an empty reserve
        // can rule out all of them, in which case resume the approach.
        if (first != lastRefillShot && available(target, first, gap)) return first;
        if (style.wave != lastRefillShot && available(target, style.wave, gap)) return style.wave;
        if (lastRefillShot != SkillRegistry.KI_BIG && available(target, SkillRegistry.KI_BIG, gap))
            return SkillRegistry.KI_BIG;
        return moving ? null : alternateShot(target, gap, lastRefillShot);
    }

    Skill ranged(EntityLivingBase target, double distance) {
        return rangedTicks >= 16 ? aim(target, distance) : null;
    }

    // Movement may pause briefly to observe a firing lane, but never for a
    // technique still on cooldown, an invalid target, or a closing opponent.
    Skill aim(EntityLivingBase target, double distance) {
        CombatMind mind = mob.mind;
        int duration = mob.ticksExisted - since;
        if (opponent != target.getEntityId() || distance < 10 || rangedTicks == 0 || closingIn()
                || target.hurtTime > 0 || mob.reaction.preferMelee(target, distance)) return null;
        if (mind.holdsBack())
            return duration >= 100 && available(target, SkillRegistry.KI_BARRAGE, distance) ? SkillRegistry.KI_BARRAGE : null;
        FightingStyle style = mob.getProfile().style;
        if (mob.ki.aimingUltimate(distance))
            return mob.ki.canLaunch(distance) && available(target, style.ultimate, distance)
                ? style.ultimate : null;
        if (duration < mind.rangedDelay(exchanged) || !mind.safeToCommit(distance)) return null;

        if (mob.ticksExisted < openerUntil) return refillOpener(target, distance, duration);
        boolean barrage = available(target, SkillRegistry.KI_BARRAGE, distance);
        if (mind.mood() == CombatMind.Mood.CONTEMPT && !mind.impatient())
            return distance >= 12 && barrage ? SkillRegistry.KI_BARRAGE : null;
        // Read actual movement. A fearful opponent keeps one bar for a defensive move.
        boolean cautious = mind.mood() == CombatMind.Mood.FEARFUL;
        boolean pressing = mind.impatient() || mind.mood() == CombatMind.Mood.DESPERATE;
        if (cautious && distance < 14) return null;
        if (distance <= 24 && lateral > .15 && available(target, SkillRegistry.KI_DISK, distance))
            return SkillRegistry.KI_DISK;
        if (cautious || target.posY > mob.posY + 2 || retreat > .12)
            return barrage ? SkillRegistry.KI_BARRAGE : null;
        if (mind.impatient() && barrage) return SkillRegistry.KI_BARRAGE;
        if (duration >= 140 && lateral < .07 && (distance >= 22 || !available(target, style.wave, distance))) {
            Skill extra = alternateShot(target, distance, null);
            if (extra != null) return extra;
        }
        Skill preferred = style.preferredShot(distance, lateral, retreat, duration);
        if (preferred != null && available(target, preferred, distance)) return preferred;
        if (duration >= (pressing ? 140 : 200) && distance >= (pressing ? 19 : 22) && lateral < .08
                && available(target, SkillRegistry.SPECIAL_BEAM_CANNON, distance)) return SkillRegistry.SPECIAL_BEAM_CANNON;
        if (mind.mood() == CombatMind.Mood.CONFIDENT && distance < 20 && distance >= 12
                && available(target, SkillRegistry.KI_BIG, distance)) return SkillRegistry.KI_BIG;
        if (distance >= (pressing ? 13 : 15) && available(target, style.wave, distance)) return style.wave;
        if (distance >= 12 && duration >= 120 && available(target, SkillRegistry.KI_BIG, distance)) return SkillRegistry.KI_BIG;
        return barrage && (pressing || distance >= 15) ? SkillRegistry.KI_BARRAGE : null;
    }
}
