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

    void interrupted(EntityPlayer p, Skill interrupted) {
        if (opponent == p.getEntityId()) sidestepUntil = 0;
        // Do not hold the entire group off for the unused part of a 15-second cast.
        Window w = window(p);
        if (w.attacker != mob.getEntityId()) return;
        w.attack = Math.min(w.attack, p.ticksExisted + 14);
        w.technique = Math.min(w.technique, p.ticksExisted + 45);
        // The prior shooter's ranged window can outlive a later melee opener.
        if (interrupted.category == SkillCategory.RANGED)
            w.ranged = Math.min(w.ranged, p.ticksExisted + 100);
    }

    private final DbeMobEntity mob;
    private int opponent = -1, since, lastJab, jabs, rangedTicks, lastMove;
    private boolean linkedLight;
    private static final int HIGH_TARGET_TICKS = 12;
    private int highTicks, nextGroundStep;
    private static final String[] PAIRS = {
        "pair_straights", "pair_hook_cross", "pair_roundhouse", "pair_power", "pair_launch"
    };
    private FighterCombo combo;
    private boolean exchanged;
    private int openerUntil, openerRoll;
    private Skill lastRefillShot;
    private int regroupUntil, nextRetreat, closingUntil;
    private static final int POWER_OPENING_TICKS = 48;
    private boolean withdrew, regroupForPower;
    private int followUntil;
    private int insideTicks, fireUntil, nextBreakaway, tryGrabAfter;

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
        if (mob.isActionLocked() || mob.scriptedMode() != 0) return true;
        // A queued shot must not reserve movement while still on cooldown.
        // Recheck it on approach and let other decisions consume the opening.
        if (!open(p) || p.ticksExisted < w.technique || p.hurtTime > 0
                || mob.ticksExisted - since < (shot == SkillRegistry.QUICK_SHOT
                ? 40 : mob.mind.rangedDelay(true)) || shot == wave && rangedTicks < 16) return false;
        followUntil = 0;
        if (!executor.use(shot)) return false;
        if (shot == SkillRegistry.QUICK_SHOT) read.pressed();
        return true;
    }

    // PlayerCombat's third light leaves five stun ticks. A jab pressed on
    // tick six connects on tick eight. Wind up again after that contact.
    private static final int REPLY_TICKS = 9;
    private int replyUntil, sidestepUntil;

    private void focus(int id) {
        if (opponent == id) return;
        replyUntil = sidestepUntil = 0;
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
        regroupForPower = withdrew = false;
        jabs = rangedTicks = lastMove = highTicks = nextGroundStep = 0;
        linkedLight = false;
        combo = null;
        insideTicks = fireUntil = nextBreakaway = tryGrabAfter = 0;
        lateral = retreat = 0;
    }

    void tick(EntityLivingBase target) {
        if (target == null) {
            mob.pursuit.observe(null, false);
            focus(-1);
            return;
        }
        focus(target.getEntityId());
        double distance = mob.getDistanceToEntity(target);
        boolean visible = mob.canEntityBeSeen(target);
        mob.pursuit.observe(target, visible);
        if (target instanceof EntityPlayer) {
            EntityPlayer player = (EntityPlayer)target;
            read.observe(player, visible, distance);
            if (visible && distance <= 4) insideTicks = Math.min(80, insideTicks + 1);
            else if (!visible || distance >= 9) insideTicks = 0;
            launch.observe(player);
            checkContact(player);
        }
        // A normal jump must not trigger a retreat. Remember only continuous
        // sight of this opponent, including while taking a step on solid ground.
        if (!visible || mob.isSkillSuppressed() || !aboveGroundReach(target) || !hasGroundShot()) {
            highTicks = nextGroundStep = 0;
        } else if (highTicks < HIGH_TARGET_TICKS) highTicks++;
        if (distance < 10 || !visible) rangedTicks = 0;
        else rangedTicks++;
        // The link deadline applies to starting the next pair. Its windup
        // can run past that deadline, especially after a reply or late landing.
        // A miss, block or interruption still breaks the chain on resolution.
        if (target instanceof EntityPlayer ? distance > 4
                || mob.ticksExisted - lastJab > chainWindow() && !mob.footwork.waitingOnSample(target)
                    && !(mob.performingPair() && mob.strikeCommitted())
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
        if (mob.getProfile().role.ordinary()) return;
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
                || checkingLaunch || jabs > 0 && mob.ticksExisted - lastJab <= chainWindow();
    }

    void struck(EntityPlayer player, boolean broken) {
        if (mob.getAttackTarget() == player) {
            focus(player.getEntityId());
            exchanged = true;
        }
        if (!broken) return;
        fireUntil = 0;
        read.clearParries();
        replyUntil = sidestepUntil = 0;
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

    void thrown(EntityPlayer player, double dx, double dz) {
        // Offer the throw follow-up before reserving the same opening for a
        // refill. A clean throw later in combat is still a chance to attack.
        if (!lights.afterThrow(player, dx, dz)) {
            knockedBack();
            return;
        }
        regroupUntil = 0;
        regroupForPower = false;
    }

    void knockedBack() {
        if (mob.getProfile().role.ordinary()) return;
        regroupForPower = mob.getAttackTarget() instanceof EntityPlayer && powerGap() >= 10 && mob.ki.canSetUpPower();
        if (!regroupForPower && (!mob.mind.needsKi() || mob.ki.empowered())) return;
        if (regroupForPower) {
            followUntil = 0;
            launch.clear();
            lights.clear();
        }
        regroupUntil = mob.ticksExisted + (regroupForPower ? POWER_OPENING_TICKS : 38);
        withdrew = false;
    }

    boolean powerOpening() {
        return regroupForPower && mob.ticksExisted < regroupUntil;
    }

    int chargeDistance() {
        return powerOpening() ? 10 : mob.mind.refillDistance();
    }

    // A custom NPC may lose its target well before the DBE 64-block leash.
    int powerGap() {
        return Math.min(18, mob.hostAggroRange - 2);
    }

    // Once committed, allow the opponent to move around within the lane.
    // A player actually breaking away still gets pursuit before combat drops.
    boolean withinPowerRange(double gap) {
        // A hit can push the player beyond the host's acquisition range
        // without losing aggro. Limit our own retreat, not an existing target.
        return gap <= 48;
    }

    private boolean canWithdraw() {
        // A flying NPC+ host can skim a solid surface at zero vertical speed
        // without ever setting onGround. Keep the same swept route checks.
        return mob.onGround || mob.air.active()
                || mob.combatHost != null && mob.hasLandingSupport(mob.boundingBox);
    }

    boolean unsafeToCharge(double gap) {
        return closingIn() && (!powerOpening() || gap < 16);
    }

    boolean waitingToRefill(double gap) {
        return mob.ticksExisted < regroupUntil && mob.ki.chargeReadyWithin(regroupForPower ? 12 : 4)
                && (regroupForPower || mob.mind.needsKi()) && !mob.ki.empowered()
                && !unsafeToCharge(gap) && !mob.isSkillSuppressed() && gap >= chargeDistance();
    }

    // Confirm separation after the contact animation. A wall or a rushing opponent spoils the opening.
    void regroup() {
        if (mob.ticksExisted >= regroupUntil || mob.isActionLocked() || mob.scriptedMode() != 0
                || mob.skillExecutor().isBusy() || mob.ki.charging() || mob.isSkillSuppressed()) return;
        EntityLivingBase target = mob.getAttackTarget();
        if ((regroupForPower ? !mob.ki.canSetUpPower() || mob.mind.underPressure() : !mob.mind.needsKi())
                || mob.ki.empowered() || !CombatRules.canHit(mob, target)
                || !mob.canEntityBeSeen(target) || mob.reaction.occupied()
                || (regroupForPower ? !withinPowerRange(mob.getDistanceToEntity(target)) : closingIn())) {
            regroupUntil = 0;
            return;
        }
        double gap = mob.getDistanceToEntity(target);
        // Start the retreat while the victim still has outward momentum.
        // Budget space for their return without delaying or disabling their controls.
        double desired = Math.min(mob.hostAggroRange - 2, regroupForPower ? 30 : mob.mind.refillDistance());
        if (!withdrew && (gap >= 4 || regroupForPower) && gap < desired && canWithdraw()) {
            withdrew = true;
            mob.withdrawForKi(target, Math.min(regroupForPower ? 12 : 6, desired + .5 - gap));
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

    boolean aboveGroundReach(EntityLivingBase target) {
        return target.boundingBox.minY > mob.boundingBox.minY && !mob.hasFlightAbility() && !mob.air.aligned(target);
    }

    private boolean hasGroundShot() {
        MobProfile profile = mob.getProfile();
        for (int id : profile.skills)
            if (id == SkillRegistry.KI_BARRAGE.id || id == profile.style.wave.id) return true;
        return false;
    }

    boolean facingHighTarget() { return highTicks >= HIGH_TARGET_TICKS; }

    private boolean holdGroundRange(EntityLivingBase target) {
        // Keep following a route that actually climbs towards a reachable opponent.
        if (target.onGround && !mob.getNavigator().noPath()) {
            net.minecraft.pathfinding.PathPoint end = mob.getNavigator().getPath().getFinalPathPoint();
            if (end != null && end.yCoord > mob.boundingBox.minY + .5) return false;
        }
        // Only add horizontal separation when the height alone is insufficient.
        double range = Math.max(12, mob.mind.refillDistance());
        if (mob.mind.cautious()) range = Math.max(16, mob.mind.refillDistance() + 3);
        double height = target.posY - mob.posY;
        double desired = Math.sqrt(Math.max(0, (range + .5) * (range + .5) - height * height));
        double gap = Math.hypot(target.posX - mob.posX, target.posZ - mob.posZ);
        if (gap > desired + 4 || mob.ticksExisted < nextGroundStep) return false;
        // At the foot of a pillar, walking the final few blocks hides the
        // opponent behind the lip before observation can finish. Stop short
        // only for a standing target. No retreat until the height is confirmed.
        if (!facingHighTarget() && (!target.onGround || gap > 4)) return false;
        if (facingHighTarget() && gap < desired - .25 && !mob.isActionLocked() && !mob.reaction.occupied()
                && !mob.footwork.active() && !mob.strikeCommitted()
                && !mob.stepOutForShot(target, Math.min(4, desired - gap))) {
            // A corner can block all three directions. Give navigation a chance
            // to leave it before probing again, without starting a blind dash.
            nextGroundStep = mob.ticksExisted + 15;
            return false;
        }
        mob.getNavigator().clearPathEntity();
        mob.getMoveHelper().setMoveTo(mob.posX, mob.posY, mob.posZ, 0);
        return true;
    }

    boolean keepDistance(EntityLivingBase p) {
        if (mob.getProfile().role.ordinary()) return false;
        if (mob.pursuit.chasingRunner(p)) return false;
        if (highTicks > 0 && (facingHighTarget() || p.onGround)) return holdGroundRange(p);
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
        boolean link = jabs == 1 && !p.capabilities.disableDamage
                && window(p).attacker == mob.getEntityId() && mob.ticksExisted - lastJab >= 5;
        if (!mob.mind.wantsPursuit() || (!open(p) && !link) || closingIn() || PlayerRead.blocking(p)
                || p.getEntityId() != opponent || launch.pursuing() || launch.kicking()) return false;
        if (jabs == 1) return mob.ticksExisted - lastJab <= 14;
        return jabs == 0 && mob.ticksExisted - since >= 12 && read.backingAway();
    }

    void recoverParry(EntityPlayer p) {
        Window w = window(p);
        if (w.attacker == mob.getEntityId()) w.attack = Math.min(w.attack, p.ticksExisted);
    }

    boolean open(EntityPlayer p) {
        Window w = window(p);
        return !p.capabilities.disableDamage && (p.ticksExisted >= w.attack
                || lights.rear() && opponent == p.getEntityId() && w.attacker == mob.getEntityId()
                || continueMelee && opponent == p.getEntityId() && w.attacker == mob.getEntityId());
    }

    boolean ownsExchange(EntityPlayer p) {
        return opponent == p.getEntityId() && window(p).attacker == mob.getEntityId();
    }

    // Include the defender's response time even when the counter uses a short basic clip.
    void reserveCounter(EntityPlayer p, int ticks) {
        if (!ownsExchange(p)) return;
        Window w = window(p);
        w.attack = Math.max(w.attack, p.ticksExisted + ticks);
    }

    // After a stopped launch let the owner start winding up during recovery.
    // The opponent can still interrupt or guard before the next impact.
    void shortenRecovery(EntityPlayer p, int ticks) {
        if (!ownsExchange(p)) return;
        Window w = window(p);
        w.attack = Math.min(w.attack, p.ticksExisted + Math.max(0, ticks));
    }

    boolean mayUse(EntityPlayer p, Skill skill) {
        Window w = window(p);
        // Only the thrower's confirmed back kick can link the flying punch.
        // Its eight-tick windup may overlap recovery, never the contact.
        boolean linked = skill == SkillRegistry.FLIGHT_PUNCH && lights.chasingKick()
                && ownsExchange(p) && p.ticksExisted + skill.castTicks >= w.attack;
        return (linked || open(p) && p.ticksExisted >= w.technique)
            && (skill.category != SkillCategory.RANGED || p.ticksExisted >= w.ranged)
            && mob.getDistanceToEntity(p) <= (skill == SkillRegistry.MELEE_COMBO ? 10 : skill.maxRange)
            && mob.skillExecutor().ready(skill) && mob.ki.canPay(skill);
    }

    void started(EntityLivingBase target, Skill skill) {
        focus(target.getEntityId());
        replyUntil = sidestepUntil = 0;
        if (mob.ticksExisted < openerUntil && skill != null && skill.category == SkillCategory.RANGED)
            lastRefillShot = skill;
        openerUntil = 0;
        followUntil = 0;
        if (skill != null) {
            if (skill == SkillRegistry.GRAB) read.clearParries();
            lastMove = skill.id;
            jabs = 0;
        }
        if (!(target instanceof EntityPlayer)) return;
        EntityPlayer p = (EntityPlayer)target;
        Window w = window(p);
        w.attacker = mob.getEntityId();
        continueMelee = false;
        if (skill != null && (skill.category != SkillCategory.MELEE || skill == SkillRegistry.GRAB
                || skill == SkillRegistry.BROLY_GRAB || skill == SkillRegistry.GIANT_TOSS
                || skill == SkillRegistry.GIANT_STOMP || skill == SkillRegistry.KAIOKEN_ATTACK
                || skill == SkillRegistry.WOLF_FANG)) clearContact();
        if (skill == null) {
            w.attack = p.ticksExisted + ("drive_punch".equals(mob.getCurrentAction()) ? 12
                    : mob.timingForAction(mob.getCurrentAction()).interval);
            if (mob.getProfile().role.ordinary()) w.attack = Math.max(w.attack, p.ticksExisted + 16);
            return;
        }
        boolean ranged = skill.category == SkillCategory.RANGED;
        int end = p.ticksExisted + Math.max(skill.animTicks, skill.castTicks + (skill.shots - 1) * skill.shotInterval);
        w.attack = end + (ranged ? 10 : 16);
        // Once the technique has finished, use part of the remaining attack
        // lock to change angle. Keep the player's full response window.
        if (skill.category == SkillCategory.MELEE)
            sidestepUntil = mob.ticksExisted + (w.attack - p.ticksExisted);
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
        // A blocked skill (e.g. power_punch) bypasses checkedPunch.
        // Finish its current animation before using the remaining lock.
        if (ownsExchange(p)) replyUntil = mob.ticksExisted + 14;
    }

    // A contact rejected by damage immunity ends the string too. Re-angle
    // during recovery, never reset hurt resistance or cancel a defender's stun.
    void checkedPunch(EntityPlayer p, boolean blocked) {
        String move = mob.getCurrentAction();
        if (!ownsExchange(p) || !(mob.performingPair() || "lead_jab".equals(move)
                || "cross_punch".equals(move))) {
            resisted(p);
            return;
        }
        launch.clear();
        mob.resetJab();
        // A checked finisher still leaves the full punish window. Allow
        // the swing to finish, then shift once and settle into stance.
        boolean heavy = FighterCombo.finisher(move) || "pair_power".equals(move);
        int recovery = blocked || heavy ? 14 : 9;
        pause(p, recovery);
        replyUntil = mob.ticksExisted + recovery;
        sidestepUntil = mob.ticksExisted + 7;
    }

    void recover(EntityPlayer p, int ticks) {
        pause(p, ticks);
        mob.cancelAction();
        mob.startAction("recover", ticks);
    }

    // The longer reservation made when blinking includes stun on a hit.
    // A successful turn earns an interrupt, but there is no hitstun to wait out.
    void missedReversal(EntityPlayer p) {
        int recovery = 10;
        shortenRecovery(p, recovery);
        recover(p, recovery);
    }

    // Flying out of the approach lane can end a jab's pose before its impact
    // tick. The attacker still owes the original windup and full recovery.
    void missedPunch(EntityPlayer p, int windupLeft) {
        String move = mob.getCurrentAction();
        boolean quick = MeleeTiming.forMove(mob.currentModelKey(), move) == MeleeTiming.FIGHTER
                && !"pair_power".equals(move) && !FighterCombo.finisher(move);
        recover(p, (quick ? 4 : 14) + windupLeft);
    }

    void jabResult(EntityLivingBase target, boolean landed) {
        if (mob.getProfile().role.ordinary()) { jabs = 0; return; }
        if (target != mob.getAttackTarget()) return;
        focus(target.getEntityId());
        if (target instanceof EntityPlayer && (lights.rear() || "push_kick".equals(mob.getCurrentAction())
                || FighterCombo.finisher(mob.getCurrentAction()))) {
            EntityPlayer p = (EntityPlayer)target;
            if (!landed) {
                recover(p, 14);
                return;
            }
            boolean complete = completedChain(p);
            exchanged = true;
            mob.mind.connected(p);
            jabs = 0;
            clearContact();
            launch.clear();
            followUntil = interceptUntil = regroupUntil = 0;
            // Even a wall-bound target gets a reply after the 14-tick heavy
            // stun. A chase and an earned read run inside this interval.
            window(p).attack = p.ticksExisted + 18;
            if (lights.rear() && "vanish_kick".equals(mob.getCurrentAction())) {
                lights.afterKick(p);
            } else if (mob.ki.canSetUpPower()) {
                mob.kickLaunch.beginCombo(p, complete);
                knockedBack();
            } else lights.hit(p, complete);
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
            if (target instanceof EntityPlayer) missedPunch((EntityPlayer)target, 0);
            return;
        }
        exchanged = true;
        mob.mind.connected(target);
        boolean pair = mob.performingPair();
        linkedLight = pair;
        if (target instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer)target;
            // A planted approach jab can also open the chain. Decide only
            // after a real contact, including when the first clip was lead_jab.
            if (jabs == 0 && fighterChain()) combo = FighterCombo.choose(mob, p, combo);
            contact(p, false);
            // A linked clip contributes exactly one confirmed contact.
            String move = mob.getCurrentAction();
            MeleeTiming timing = MeleeTiming.forMove(mob.currentModelKey(), move);
            if ((jabs == 2 || jabs == 7 && pair) && (timing == MeleeTiming.FIGHTER || pair && fighterChain()) && ownsExchange(p)) {
                replyUntil = mob.ticksExisted + REPLY_TICKS;
                reserveCounter(p, REPLY_TICKS);
            } else if (pair) window(p).attack = Math.max(window(p).attack, p.ticksExisted + timing.hit);
        }
        lastJab = mob.ticksExisted;
        jabs++;
    }

    // Preserve the four ticks of slack for a late landing on slower attacks.
    private int chainWindow() {
        int normal = mob.performingPair() ? MeleeTiming.forMove(mob.currentModelKey(), mob.getCurrentAction()).interval + 4 : 14;
        return Math.max(normal, replyUntil - lastJab);
    }

    private boolean fighterChain() {
        SelectedRoster.Look look = SelectedRoster.get(mob.currentModelKey());
        return look != null && look.meleeBank.fighterCombo();
    }

    // Five real hits earn the old defensive read. Wait to use it while a
    // clean extension is possible, unless the opponent actually fights back.
    boolean pressingString(EntityLivingBase target) {
        if (!(target instanceof EntityPlayer) || !linkedLight || jabs < 5 || scheduledMove(jabs) == null
                || !fighterChain() || opponent != target.getEntityId() || target.isSwingInProgress
                || mob.isSkillSuppressed() || mob.mind.holdsBack()) return false;
        EntityPlayer p = (EntityPlayer)target;
        return ownsExchange(p) && !PlayerRead.blocking(p) && mob.canEntityBeSeen(p)
                && mob.getDistanceToEntity(p) <= DbeMobEntity.MELEE_ENTER_DISTANCE && mob.air.aligned(p)
                && (mob.ticksExisted - lastJab <= chainWindow() || mob.footwork.waitingOnSample(p));
    }

    // Only confirmed hits advance the visual string. This also handles a
    // planted approach jab in place of the normal first punch.
    int linkedBeat(EntityPlayer p) {
        return opponent == p.getEntityId() && jabs > 0 && scheduledMove(jabs) != null
                && fighterChain() ? jabs : 0;
    }

    String pairAction(EntityPlayer p) {
        if (mob.getProfile().role.ordinary()) return null;
        if (opponent != p.getEntityId() || !keepPunching(p)) return null;
        return scheduledMove(jabs);
    }

    private String scheduledMove(int moves) {
        if (!fighterChain()) return moves < PAIRS.length ? PAIRS[moves] : null;
        return (combo == null ? FighterCombo.INSIDE : combo).move(moves);
    }

    // Begin winding up the next pair while the previous hit's protection
    // runs out. Only this attacker may use the earlier opening.
    boolean canLinkPair(EntityPlayer p) {
        if (mob.getProfile().role.ordinary() || mob.ticksExisted < replyUntil) return false;
        int age = mob.ticksExisted - lastJab;
        MeleeTiming timing = mob.timingForAction(mob.getCurrentAction());
        return jabs > 0 && age >= timing.interval - timing.hit && age <= chainWindow() && !p.capabilities.disableDamage && !mob.mind.holdsBack()
                && window(p).attacker == mob.getEntityId() && pairAction(p) != null;
    }

    boolean followingDrop(EntityPlayer p) {
        return opponent == p.getEntityId() && jabs > 0 && mob.ticksExisted - lastJab <= chainWindow()
                && mob.air.descendingPastStrike(p);
    }

    boolean secondJab(EntityPlayer p) {
        return opponent == p.getEntityId() && (jabs & 1) != 0;
    }

    boolean finishingLight(EntityPlayer p) {
        return opponent == p.getEntityId() && jabs > 0
                && FighterCombo.finisher(scheduledMove(jabs));
    }

    // Use the same predicate during damage resolution and after a confirmed hit.
    // A standalone kick, a borrowed opener or a previous target cannot earn a launch.
    boolean completedChain(EntityPlayer p) {
        return linkedLight && mob.getAttackTarget() == p && finishingLight(p)
                && mob.getCurrentAction().equals(scheduledMove(jabs)) && ownsExchange(p);
    }

    // Stick to ordinary attacks against a neutral opponent. Keep contextual
    // skills for an active threat, deliberate escape, guard or aerial opening.
    private boolean keepPunching(EntityPlayer p) {
        // Protect a clean string through the reply gaps. A standalone
        // jab can still earn an uppercut, hook or other contextual finisher.
        if (linkedLight && jabs > 0 && mob.ticksExisted - lastJab <= chainWindow() && !PlayerRead.blocking(p)
                && mob.getDistanceToEntity(p) <= DbeMobEntity.MELEE_ENTER_DISTANCE && mob.air.aligned(p)) return true;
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

    boolean tryKaioken(EntityLivingBase target, double gap) {
        if (gap < 2.5 || gap > SkillRegistry.KAIOKEN_ATTACK.maxRange || !mob.skillExecutor().ready(SkillRegistry.KAIOKEN_ATTACK)
                || jabs > 0 || lights.active() || mob.mind.holdsBack() || mob.ki.ultimateReady()
                || mob.footwork.active() || launch.pursuing() || mob.companion.rescue.active()) return false;
        // The first dash has five steps before its last active frame. Close
        // normally until the running opponent will actually be in reach.
        if (target instanceof EntityPlayer && !KaiokenAttack.canReach(gap, target.width, mob.pursuit.retreatSpeed(target)))
            return false;
        return mob.skillExecutor().use(SkillRegistry.KAIOKEN_ATTACK);
    }

    boolean tryGiant(EntityLivingBase target, double gap) {
        SelectedRoster.Look look = SelectedRoster.get(mob.currentModelKey());
        if (look == null || !look.giant() || mob.isActionLocked() || lights.active() || jabs > 0
                || mob.mind.holdsBack() || mob.ki.ultimateReady() || !GiantCombat.grounded(mob)) return false;
        if (gap <= GiantCombat.reach(mob) && mob.skillExecutor().use(SkillRegistry.GIANT_TOSS)) return true;
        return mob.skillExecutor().use(SkillRegistry.GIANT_STOMP);
    }

    // Decide *between* exchanges, before steering back into punch range.
    // No last-moment tracking: the grab catches on frame five, and the
    // retreat commits to a straight collision-checked lane.
    boolean changeRange(EntityPlayer p) {
        int now = mob.ticksExisted;
        if (p.getEntityId() != opponent || mob.isActionLocked() || mob.isSkillSuppressed()
                || p.capabilities.disableDamage || mob.mind.holdsBack()
                || mob.strikeCommitted() || mob.footwork.active()
                || mob.skillExecutor().isBusy() || mob.ki.ultimateReady() || mob.reaction.occupied()
                || lights.active() || launch.pursuing() || launch.kicking() || regroupUntil > now
                || mob.scriptedMode() != 0 || !CombatRules.canHit(mob, p)) return false;
        double gap = mob.getDistanceToEntity(p);
        Skill snap = SkillRegistry.QUICK_SHOT;
        SkillExecutor skills = mob.skillExecutor();
        // The opponent's recovery protects them from another hit. It does not
        // prevent us from using the separation to gather ki. Keep committed
        // follow-ups intact and don't retreat again from a fleeing target.
        boolean canAttack = p.hurtTime <= 0 && open(p);
        boolean separated = gap >= 10 && (!canAttack || mob.pursuit.chasingRunner(p) || gap >= powerGap() - 1);
        if ((separated || canAttack && now >= nextBreakaway) && gap <= 40 && powerGap() >= 10
                && !followingThrough() && !closingIn() && !mob.mind.underPressure()
                && mob.hurtTime == 0 && !mob.reaction.holdingGround() && mob.ki.canSetUpPower()) {
            boolean retreat = !separated && canWithdraw();
            if (retreat && mob.ki.chargeReadyWithin(12) && withdrawTo(p, powerGap())) {
                regroupForPower = withdrew = true;
                regroupUntil = now + POWER_OPENING_TICKS;
                nextBreakaway = now + 80;
                fireUntil = insideTicks = 0;
                return true;
            }
            if (gap >= 10 && mob.ki.chargeReadyWithin(12)) {
                regroupForPower = withdrew = true;
                regroupUntil = now + POWER_OPENING_TICKS;
                if (!mob.ki.chargeReadyWithin(0)) {
                    // Let the brain choose CHARGE, never RANGED, while we wait.
                    fireUntil = 0;
                    return false;
                }
                if (mob.ki.tryCharge(p, gap)) {
                    fireUntil = 0;
                    return true;
                }
                regroupUntil = 0;
            }
        }
        if (!canAttack) return false;
        boolean firing = now < fireUntil;
        if (firing) fireUntil = 0;
        // A foe sprinting back in shouldn't suppress every ranged decision.
        // At distance prefer the fighter's own technique against a steady foe.
        // Keep a closing flight continuous. A planned breakaway, a resource
        // opening or a player who actually escapes may still prompt ranged fire.
        boolean distant = gap >= 12 && rangedTicks >= 5 && now - since >= 18
                && !mob.pursuit.gainingInFlight(p)
                && (exchanged || read.approaching() || gap >= 18 && rangedTicks >= 16);
        if (skills.rangedReady() && (firing || distant) && !followingThrough()) {
            Skill wave = mob.getProfile().style.wave;
            if (gap >= 12 && !read.approaching() && Math.abs(retreat) < .14 && lateral < .16
                    && !mob.mind.underPressure() && available(p, wave, gap)
                    && (exchanged || mob.mind.safeToCommit(gap)) && skills.use(wave)) return true;
            if (available(p, snap, gap) && skills.use(snap)) {
                read.pressed();
                return true;
            }
        }
        // A legitimate counter, evasion, loss of reach or sight can still break a
        // string. Do not let our own grab/withdrawal win the exact link tick.
        if (followingThrough() || !exchanged || insideTicks < 18 || !mob.air.aligned(p) || read.backingAway()) return false;
        if (now >= tryGrabAfter && gap <= SkillRegistry.GRAB.maxRange && gap >= .5
                && (jabs == 0 || jabs >= 2) && lastMove != SkillRegistry.GRAB.id
                && available(p, SkillRegistry.GRAB, gap)) {
            tryGrabAfter = now + 10;
            if (skills.use(SkillRegistry.GRAB)) return true;
        }
        if (insideTicks < 42 || now < nextBreakaway || gap > 4 || gap < .45
                || !mob.air.active() && !mob.onGround || !skills.rangedReady()
                || !available(p, snap, 14)) return false;
        // Budget one attempt, even if the route is blocked. Ordinary melee
        // stays available immediately and the shot is only paid on startup.
        nextBreakaway = now + 120;
        if (!withdrawTo(p, Math.min(mob.hostAggroRange - 2, mob.air.active() ? 17 : 14))) return false;
        fireUntil = now + 25;
        insideTicks = 0;
        return true;
    }

    private boolean withdrawTo(EntityPlayer p, double radius) {
        double dx = mob.posX - p.posX, dz = mob.posZ - p.posZ;
        double flat = Math.hypot(dx, dz);
        if (flat < .4) return false;
        double dy = mob.posY - p.posY;
        double distance = Math.sqrt(Math.max(0, radius * radius - dy * dy)) - flat;
        if (distance <= 0) return false;
        int steps = (int)Math.ceil(distance * 2);
        for (int i = 1; i <= steps; ++i) {
            double scale = distance * i / (flat * steps);
            if (!EscapeRoute.safeStep(mob, dx * scale, 0, dz * scale, !mob.air.active())) return false;
        }
        mob.withdrawForKi(p, distance);
        return mob.scriptedMode() == 3;
    }

    boolean takingFiringLane() { return fireUntil > mob.ticksExisted; }

    boolean melee(EntityLivingBase target) {
        EntityPlayer player = target instanceof EntityPlayer ? (EntityPlayer)target : null;
        CombatRole role = mob.getProfile().role;
        if (role.ordinary()) {
            if (player != null && !open(player)) return true;
            if (role != CombatRole.HERCULE || mob.getRNG().nextInt(4) != 0) return false;
            int[] kit = mob.getProfile().skills;
            return kit.length > 0 && mob.skillExecutor().use(SkillRegistry.byId(kit[mob.getRNG().nextInt(kit.length)]));
        }
        if (mob.mind.holdsBack()) return true;
        if (player != null && !open(player)) {
            // Settle back into stance in range. No dodge frames or guard:
            // the player can interrupt, while a moving target still gets pursued.
            int reply = replyUntil - mob.ticksExisted;
            if (reply > 0 && jabs > 0 && ownsExchange(player) && !mob.isActionLocked()
                    && !mob.strikeCommitted() && !mob.reaction.occupied()) {
                // The opener has no legacy pose. During the read, finish the
                // preceding blow instead of previewing the next one.
                if (reply > 1) mob.startAction("recover", reply, linkedBeat(player) - 1);
                return true;
            }
            // One four-tick step at most. A follow-up, interruption or
            // shortened group window can supersede the original reservation.
            if (sidestepUntil > mob.ticksExisted && ownsExchange(player)
                    && window(player).attack - player.ticksExisted >= 4
                    && !lights.active() && !launch.pursuing() && !launch.kicking()
                    && !mob.isSkillSuppressed() && !mob.reaction.occupied()
                    && !mob.footwork.active() && !mob.strikeCommitted() && !mob.isActionLocked()
                    && !mob.companion.rescue.active() && mob.getDistanceToEntity(player) <= 2.5) {
                sidestepUntil = 0;
                if (!read.expectsGuard() || !mob.ki.canPay(SkillRegistry.GRAB) || !mob.stepInside(player, true))
                    mob.resetSpacing(player);
            }
            // Finish a checked swing in stance, within the attack lock that
            // already exists. A player can hit or move away throughout it.
            if (reply > 0 && jabs == 0 && ownsExchange(player) && !mob.isActionLocked()
                    && !mob.strikeCommitted() && !mob.reaction.occupied() && !mob.footwork.active()) {
                int remaining = window(player).attack - player.ticksExisted;
                if (remaining > 1) mob.startAction("recover", Math.min(remaining, reply));
            }
            return true;
        }
        if (role == CombatRole.ROSHI && mob.onGround && jabs != 1
                && mob.skillExecutor().use(SkillRegistry.DRUNKEN_FIST)) return true;
        if (player != null && jabs > 0 && keepPunching(player)) return false;
        boolean opening = jabs == 0;
        if (opening && player != null && read.expectsGuard() && !read.backingAway()
                && mob.skillExecutor().use(SkillRegistry.GRAB)) {
            read.adjusted();
            return true;
        }
        if (opening && mob.skillExecutor().use(SkillRegistry.WOLF_FANG)) return true;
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

    // Short, low-damage pressure. All the normal PvE group and ki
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
        CombatRole role = mob.getProfile().role;
        if (role.ordinary()) return null;
        if (role == CombatRole.DESTROYER && !mob.ki.aimingUltimate(distance)
                && available(target, SkillRegistry.HAKAI_BLAST, distance)) return SkillRegistry.HAKAI_BLAST;
        if (mind.holdsBack() && role != CombatRole.ROSHI)
            return duration >= 100 && available(target, SkillRegistry.KI_BARRAGE, distance) ? SkillRegistry.KI_BARRAGE : null;
        FightingStyle style = mob.getProfile().style;
        if (mob.ki.aimingUltimate(distance)) {
            Skill ultimate = mob.skillExecutor().ultimate();
            return mob.ki.canLaunch(distance) && available(target, ultimate, distance) ? ultimate : null;
        }
        if (duration < mind.rangedDelay(exchanged) || !mind.safeToCommit(distance)) return null;
        if (role == CombatRole.ROSHI) {
            boolean shock = available(target, SkillRegistry.THUNDER_SHOCK, distance);
            if (shock && (lastMove == SkillRegistry.KI_WAVE.id || lateral > .12)) return SkillRegistry.THUNDER_SHOCK;
            if (available(target, SkillRegistry.KI_WAVE, distance)) return SkillRegistry.KI_WAVE;
            return shock ? SkillRegistry.THUNDER_SHOCK : null;
        }

        // A broad fan covers a sidestep or a long firing lane. Respect the
        // existing danger, team, energy, line of sight and ultimate decisions.
        if (lastMove != SkillRegistry.KI_RAIN.id && (distance >= 18 || lateral > .12 || retreat > .12)
                && (distance >= 14 || mind.mood() != CombatMind.Mood.FEARFUL)
                && available(target, SkillRegistry.KI_RAIN, distance)) return SkillRegistry.KI_RAIN;
        boolean barrage = available(target, SkillRegistry.KI_BARRAGE, distance);
        if (facingHighTarget()) {
            if (mind.mood() == CombatMind.Mood.FEARFUL && distance < 14) return null;
            // The normal refill opener can choose to close for melee, which
            // is impossible here. Alternate only when the opponent stays put.
            if ((!barrage || lastMove == SkillRegistry.KI_BARRAGE.id && lateral < .12)
                    && available(target, style.wave, distance)) return style.wave;
            return barrage ? SkillRegistry.KI_BARRAGE : null;
        }
        if (mob.ticksExisted < openerUntil) return refillOpener(target, distance, duration);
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
