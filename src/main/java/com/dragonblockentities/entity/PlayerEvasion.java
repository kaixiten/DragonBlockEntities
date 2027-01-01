package com.dragonblockentities.entity;

import java.util.WeakHashMap;
import com.dragonblockentities.skill.SkillRegistry;
import JinRyuu.JRMCore.Ds;
import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import JinRyuu.JRMCore.entity.EntityPunch;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;

/** The current opponent's melee attacks trigger an earned sequence. Only passive forms evade ki. */
final class PlayerEvasion {
    static final int EARN = 5, FINISH = 8, WINDOW = 8;
    // Displacement per tick; the animation only contributes the weight shift.
    private static final double[] STEP = {.16, .34, .34, .16};
    // Plant the leading foot before contact, including a tick for packet interpolation.
    private static final double[] DRIVE = {.22, .29, .28, .21};
    private static final int IMPACT = DRIVE.length + 1;
    private enum Phase { FREE, READY, SLIP, FLANK, ADVANCE, STRIKE, REAR }

    private final DbeMobEntity mob;
    private Phase phase = Phase.FREE;
    private int hits, opponent = -1, avoided, age;
    private int approachTicks, lastContact, readTicks;
    private boolean circleLeft;
    private boolean launched;
    private double launchX, launchZ;
    private boolean left = true, spontaneous, pressureRead;
    private double dx, dz;
    private double readX, readZ, awayX, awayZ;
    // One roll per projectile, even when several live waves overlap this fighter.
    private WeakHashMap<Entity,Boolean> shots;

    PlayerEvasion(DbeMobEntity mob) { this.mob = mob; }

    static boolean angel(String key) {
        FighterRules rules = FighterRules.get(key);
        return rules != null && rules.evasion == FighterRules.Evasion.ANGEL;
    }

    static int passivePercent(SelectedRoster.Look look) {
        return look == null ? 0 : look.rules.evasion.percent;
    }

    int passivePercent() { return passivePercent(SelectedRoster.get(mob.currentModelKey())); }
    boolean active() { return phase != Phase.FREE; }
    boolean ready() { return phase == Phase.READY; }

    // The first five contacts have already dealt damage. Only a new melee
    // input can trigger a step, and it still needs an unobstructed lane.
    void readPressure(EntityPlayer player) {
        hits = avoided = 0;
        opponent = player.getEntityId();
        spontaneous = false;
        pressureRead = true;
        mob.commitStrike(player);
        changePhase(Phase.READY);
    }
    // Five hits unlock the read. Allow one more linked pair before
    // yielding initiative, without delaying a read in a natural opening.
    boolean finishPair() { return !active() && hits >= EARN && !mob.duel.pressingString(mob.getAttackTarget()); }

    // Called only for a confirmed, unblocked contact, never for a visual tap.
    void connected(EntityPlayer player) {
        if (mob.getProfile().role.ordinary()) return;
        if (active() || passivePercent() > 0 || player != mob.getAttackTarget() || !CombatRules.canHit(mob, player)) return;
        if (opponent != player.getEntityId()) hits = 0;
        opponent = player.getEntityId();
        lastContact = mob.ticksExisted;
        hits = Math.min(EARN + 2, hits + 1);
    }

    private boolean available() {
        return mob.isEntityAlive() && !mob.beingThrown() && !mob.tossing()
            && !mob.isCasting() && !mob.skillExecutor().isBusy() && !mob.skillExecutor().isWaveActive()
            && !mob.ki.charging() && !mob.companion.rescue.active() && mob.scriptedMode() == 0
            && !mob.reaction.holdingGround() && !mob.reaction.occupied()
            && !mob.duel.lights.active() && !mob.duel.launch.pursuing();
    }

    // Some DBC damage sources report the player directly, even at melee range.
    static boolean isKi(DamageSource source) {
        Entity direct = source.getSourceOfDamage();
        return direct instanceof EntityEnergyAtt || direct instanceof DbeKiBlast || direct instanceof DbeKiWave
            || Ds.DS_ENERGY_ATTACK.equals(source.damageType) || Ds.DS_CAUSE_EN_EXPLOSION.equals(source.damageType);
    }

    boolean avoids(DamageSource source) {
        if (!(source.getEntity() instanceof EntityPlayer)) return false;
        EntityPlayer player = (EntityPlayer)source.getEntity();
        Entity direct = source.getSourceOfDamage();
        if (isKi(source)) return avoidsShot(player, direct == player ? null : direct);
        boolean melee = direct instanceof EntityPunch || (direct == player && !source.isProjectile()
            && !source.isMagicDamage() && !source.isExplosion() && !"thorns".equals(source.damageType));
        return melee && mob.getDistanceSqToEntity(player) <= 25 && trySlip(player);
    }

    boolean avoidsShot(EntityPlayer player, Entity shot) {
        // KiContact also calls this before damage. A melee slip must never skip a beam collision.
        if (passivePercent() == 0) return false;
        if (shot == null) return trySlip(player);
        if (shots == null) shots = new WeakHashMap<>();
        Boolean decision = shots.get(shot);
        if (decision != null) return decision;
        boolean dodged = trySlip(player);
        shots.put(shot, dodged);
        return dodged;
    }

    private boolean trySlip(EntityPlayer player) {
        if (mob.getProfile().role.ordinary()) return false;
        if (!CombatRules.canHit(mob, player) || !player.isEntityAlive()) return false;
        if (active()) {
            if (spontaneous || player != mob.getAttackTarget() || player.getEntityId() != opponent) return false;
            // Repeated clicks during one step cannot speed up the counter.
            if (phase == Phase.SLIP || phase == Phase.STRIKE && age < IMPACT) return true;
            if (!ready() || !mob.canEntityBeSeen(player)) return false;
        } else {
            int chance = passivePercent();
            if (chance == 0 || !available() || mob.getRNG().nextInt(100) >= chance) return false;
        }
        double x = player.posX - mob.posX, z = player.posZ - mob.posZ, gap = Math.hypot(x,z);
        if (gap < .4) {
            double yaw = Math.toRadians(mob.rotationYaw);
            x = -Math.sin(yaw);
            z = Math.cos(yaw);
            gap = 1;
        }
        // Step along a chord. Pure tangent steps would drift out of punching range.
        double width = Math.min(gap * .8, avoided == 0 ? .60 : 1.14);
        double forward = width * width / (2 * gap);
        double lateral = Math.sqrt(width * width - forward * forward);
        boolean side = left;
        if (!route(x/gap,z/gap,forward,lateral,side)) {
            side = !side;
            if (!route(x/gap,z/gap,forward,lateral,side)) return false;
        }
        spontaneous = !active();
        if (!spontaneous) {
            avoided++;
            // Measure the player's movement, not the gap created by our sidestep.
            readX = player.posX;
            readZ = player.posZ;
            awayX = x/gap;
            awayZ = z/gap;
        }
        left = !side;
        play(Phase.SLIP, side ? "evade_left" : "evade_right", STEP.length);
        mob.commitStrike(player);
        CombatSounds.dodge(mob);
        return true;
    }

    private boolean route(double x, double z, double forward, double lateral, boolean side) {
        // Minecraft yaw zero faces +Z. Local left is +X.
        double offset = side ? lateral : -lateral;
        dx = x * forward + z * offset;
        dz = z * forward - x * offset;
        for (int i=1; i<=5; i++)
            if (!EscapeRoute.safeStep(mob, dx*i/5, 0, dz*i/5, !mob.isFlightActive())) return false;
        return true;
    }

    private void changePhase(Phase next) {
        mob.cancelAction();
        mob.getNavigator().clearPathEntity();
        mob.motionX = mob.motionZ = 0;
        age = 0;
        phase = next;
    }

    private void play(Phase next, String action, int duration) {
        changePhase(next);
        // The normal action clock also decrements on the tick of a phase change.
        mob.startAction(action, duration + 1);
    }

    void stop() {
        String action = active() && mob.isActionLocked() ? mob.getCurrentAction() : null;
        if (action != null && (action.startsWith("evade_")
                || ready() && "angle_step".equals(action)
                || phase == Phase.FLANK && "flank_dash".equals(action))) mob.cancelAction();
        phase = Phase.FREE;
        hits = avoided = age = 0;
        spontaneous = launched = pressureRead = false;
        opponent = -1;
    }

    private boolean move(double fraction) {
        double x = dx * fraction, z = dz * fraction;
        boolean ground = !mob.isFlightActive();
        if (!EscapeRoute.safeStep(mob, x, 0, z, ground)) return false;
        mob.moveFromImpact(x, ground ? -.001 : 0, z);
        return true;
    }

    // The read overlaps the victim's recovery. A long pursuit has already
    // spent that time, so don't add another full wait on arrival.
    private void beginRead(EntityLivingBase target) {
        changePhase(Phase.READY);
        readTicks = Math.max(5, 12 - (mob.ticksExisted - lastContact));
        circleLeft = !circleLeft;
        pressure(target);
        mob.commitStrike(target);
    }

    // One burst with a braking step. Keep the read live for an actual reply.
    // This step has no dodge frames and must not count toward the counter.
    private static final double[] PRESSURE_STEP = { .36, .64, .57, .30, .10 };
    private void pressure(EntityLivingBase target) {
        double x = target.posX - mob.posX, z = target.posZ - mob.posZ;
        double gap = Math.hypot(x, z);
        boolean ground = !mob.isFlightActive();
        if (gap < .1 || mob.mind.holdsBack()) return;
        boolean closing = gap > DbeMobEntity.MELEE_ENTER_DISTANCE;
        if (age >= PRESSURE_STEP.length && !closing) return;
        double burst = age < PRESSURE_STEP.length ? PRESSURE_STEP[age] : .42;
        double step = Math.max(-.24, Math.min(burst * 1.48, (gap - 1.40) * .78)) / gap;
        // Probe at sole height. The downward bias is for the actual move
        // only, otherwise solid ground looks like a wall to safeStep().
        double y = ground ? 0 : Math.max(-.23, Math.min(.23, (target.posY - mob.posY) * .32));
        double side = closing ? 0 : (circleLeft ? burst : -burst) / gap;
        for (int attempt = 0; attempt < (closing ? 1 : 2); attempt++, side = -side) {
            double sx = x*step + z*side, sz = z*step - x*side;
            if (!EscapeRoute.safeStep(mob, sx/3, y/3, sz/3, ground)
                    || !EscapeRoute.safeStep(mob, 2*sx/3, 2*y/3, 2*sz/3, ground)
                    || !EscapeRoute.safeStep(mob, sx, y, sz, ground)) continue;
            if (attempt != 0) circleLeft = !circleLeft;
            if (!mob.isActionLocked()) {
                mob.startAction(closing ? "evade_advance" : "angle_step", readTicks - age + 1);
                mob.soundRush(false);
            }
            mob.moveFromImpact(sx, ground ? -.001 : y, sz);
            return;
        }
    }

    private void windUp(EntityLivingBase target) {
        double x = target.posX-mob.posX, z = target.posZ-mob.posZ;
        double gap = Math.max(.1, Math.hypot(x,z));
        // The player may have backed away. Approach on foot along the
        // original line. Never blink or deliver melee damage across the gap.
        if (gap > 3.32 && phase != Phase.ADVANCE) {
            approachTicks = (int)Math.ceil((gap-3.20)/.54);
            dx = x/gap * (gap-3.20)/approachTicks;
            dz = z/gap * (gap-3.20)/approachTicks;
            play(Phase.ADVANCE, "evade_advance", approachTicks);
            return;
        }
        if (gap > 4.4) { stop(); return; }
        mob.commitStrike(target);
        double reach = Math.max(0,Math.min(2.2,gap-1.12));
        dx = x/gap*reach;
        dz = z/gap*reach;
        play(Phase.STRIKE, "evade_counter", 12);
    }

    // Transfer weight out of a slip without gaining reach. Each chord
    // keeps the same radius, and the player can still interrupt on time.
    private static final double[] RESET_STEP = { .065, .095, .085, .055, .03 };
    private void settleSlip(EntityPlayer player) {
        if (age < 1 || age > RESET_STEP.length || mob.isFlightActive() || !mob.onGround
                || !player.onGround || Math.abs(player.posY - mob.posY) > .55) return;
        double x = player.posX - mob.posX, z = player.posZ - mob.posZ;
        double radiusSq = x*x + z*z;
        if (radiusSq < .81 || radiusSq > 6.25) return;
        double length = RESET_STEP[age-1];
        double forward = length*length / (2 * radiusSq);
        double side = Math.sqrt(forward * (2 - forward)) * (left ? -1 : 1);
        double sx = x*forward + z*side, sz = z*forward - x*side;
        if (!EscapeRoute.safeStep(mob, sx, 0, sz, true)) return;
        if (!mob.isActionLocked()) mob.startAction("angle_step", WINDOW-age+1);
        mob.moveFromImpact(sx, -.001, sz);
    }

    private void awaitNextPunch(EntityPlayer player) {
        double x=player.posX-readX, z=player.posZ-readZ;
        double retreat=x*awayX+z*awayZ;
        if (retreat>.32 && retreat>.55*Math.hypot(x,z)) {
            // A reposition must never occupy the action slot for the dash.
            if ("angle_step".equals(mob.getCurrentAction())) mob.cancelAction();
            if (mob.pursuit.beginReadDash(player)) {
                phase=Phase.FLANK;
                age=0;
                return;
            }
        } else settleSlip(player);
        // Four ticks of slip plus eight of recovery cover a normal light
        // re-input. Give a committed swing a short chance to reach contact.
        if (age<WINDOW || age<WINDOW+3 && player.isSwingInProgress && player.swingProgressInt<3) return;
        stop();
        if (!mob.isSkillSuppressed() && !mob.companion.rescue.active() && mob.contest==null
                && !mob.reaction.holdingGround()) mob.closeRiposte(player,false);
    }

    void tick() {
        if (!active() && hits == 0) return;
        EntityLivingBase target = mob.getAttackTarget();
        if ((!spontaneous && (!(target instanceof EntityPlayer)
                || target.getEntityId()!=opponent || !CombatRules.canHit(mob,target)))) {
            stop();
            return;
        }
        if (!active()) {
            // Finish a committed combo, pursuit or skill before offering the opening.
            if (hits >= EARN && !mob.isActionLocked() && available() && !mob.duel.pressingString(target) && mob.getDistanceSqToEntity(target) <= 64
                    && mob.canEntityBeSeen(target)) {
                beginRead(target);
            }
            return;
        }
        // Only the read's own footwork may run concurrently with READY.
        boolean locked = mob.isActionLocked();
        String action = locked ? mob.getCurrentAction() : null;
        boolean interrupted = phase == Phase.REAR ? !"vanish_kick".equals(action)
            : phase == Phase.FLANK ? !"flank_dash".equals(action)
            : ready() ? locked && !"angle_step".equals(action) && !"evade_advance".equals(action)
            : action == null || !action.startsWith("evade_");
        if (interrupted
                || (!spontaneous && (mob.getDistanceSqToEntity(target)>24*24 || !mob.canEntityBeSeen(target)))) {
            stop();
            return;
        }
        age++;
        switch (phase) {
            case READY:
                if (avoided == 0) {
                    int limit = pressureRead ? WINDOW : readTicks;
                    // Keep circling through the usual kick arc. An actual
                    // climb should go back to the flight controller instead.
                    if (mob.getDistanceSqToEntity(target) > 64 || !mob.isFlightActive() && Math.abs(target.posY - mob.posY) > 1.6
                            || age >= limit && !(age < limit + 3 && target.isSwingInProgress && target.swingProgressInt < 3)) {
                        stop();
                        break;
                    }
                    if (!pressureRead && age < readTicks) pressure(target);
                    mob.commitStrike(target);
                } else {
                    mob.commitStrike(target);
                    awaitNextPunch((EntityPlayer)target);
                }
                break;
            case FLANK:
                EntityPlayer runner=(EntityPlayer)target;
                if (!mob.pursuit.stepReadDash(runner,age)) { stop(); break; }
                if (age>=2 && mob.pursuit.behind(runner) && mob.getDistanceSqToEntity(runner)<=1.55*1.55
                        && mob.air.aligned(runner)) {
                    stop();
                    mob.finishReadDash(runner);
                } else if (age>=6) stop();
                break;
            case SLIP:
                move(STEP[age-1]);
                if (age < STEP.length) break;
                if (spontaneous) { stop(); break; }
                mob.commitStrike(target);
                if (avoided < (pressureRead ? 3 : FINISH)) {
                    changePhase(Phase.READY);
                } else windUp(target);
                break;
            case ADVANCE:
                if (!move(1)) stop();
                else if (age == approachTicks || mob.getDistanceToEntity(target) <= 3.32) windUp(target);
                break;
            case STRIKE:
                if (age <= DRIVE.length) move(DRIVE[age-1]);
                if (age == IMPACT-2) CombatSounds.swing(mob,false);
                if (age == IMPACT) strike((EntityPlayer)target);
                if (launched && age == IMPACT+3) brake((EntityPlayer)target);
                if (age == 12 && (!launched || !startRear((EntityPlayer)target))) stop();
                break;
            case REAR:
                if (age == 4 && !rearHit((EntityPlayer)target)) { stop(); break; }
                if (age == 7) brake((EntityPlayer)target);
                if (age >= 14) spin((EntityPlayer)target);
                break;
            default: break;
        }
    }

    private void strike(EntityPlayer player) {
        // Respect the committed line, walls, DBC Body, guard and hurt resistance.
        if (!mob.canLandStrike(player)) return;
        double before = CombatRules.vitality(player);
        HitResponse.Strike hit = new HitResponse.Strike(mob,player);
        float damage = (float)mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue();
        hit.melee(player,damage);
        if (CombatRules.vitality(player) >= before || hit.blocked) return;
        DbeKiImpact.contact(mob,player,DbeKiImpact.HEAVY,.71F);
        if (mob.getProfile().canTeleport) launch(player);
        else mob.kickLaunch.begin(player);
        launched = true;
    }

    // Only a completed active read can branch into this pursuit. The kick has
    // its own cooldown. The second blink and the spin pay their normal costs.
    private boolean validFollow(EntityPlayer p) {
        return mob.getProfile().canTeleport && !mob.isSkillSuppressed() && !mob.companion.rescue.active()
            && !mob.grab.held() && !mob.skillExecutor().isBusy() && !mob.skillExecutor().isWaveActive()
            && mob.contest == null && !mob.reaction.holdingGround() && mob.scriptedMode() == 0
            && CombatRules.canHit(mob,p) && mob.canEntityBeSeen(p) && !PlayerRead.blocking(p)
            && mob.getDistanceSqToEntity(p) >= 4 && mob.getDistanceSqToEntity(p) < 24*24;
    }

    private boolean startRear(EntityPlayer p) {
        if (!validFollow(p) || !mob.beginReadKick(p)) return false;
        play(Phase.REAR,"vanish_kick",17);
        mob.commitStrike(p);
        return true;
    }

    private boolean rearHit(EntityPlayer p) {
        if (!mob.behindPlayer(p) || !mob.canLandStrike(p) || PlayerRead.blocking(p)) return false;
        double before = CombatRules.vitality(p);
        HitResponse.Strike hit = new HitResponse.Strike(mob,p);
        hit.melee(p,(float)mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue());
        if (hit.blocked || CombatRules.vitality(p) >= before || !CombatRules.canHit(mob,p)) return false;
        DbeKiImpact.contact(mob,p,DbeKiImpact.HEAVY,.75F);
        launch(p);
        return true;
    }

    // Unlike a standalone finisher, this launch has a short airborne coast.
    // Decelerate only the outbound component during the confirmed hit reaction.
    private void launch(EntityPlayer p) {
        double x = p.posX - mob.posX, z = p.posZ - mob.posZ;
        double length = Math.max(.05, Math.hypot(x,z));
        launchX = x / length;
        launchZ = z / length;
        p.motionX = launchX * 1.45;
        p.motionZ = launchZ * 1.45;
        p.motionY = .13;
        p.velocityChanged = true;
    }

    private void brake(EntityPlayer p) {
        if (p.hurtResistantTime <= 0 || p.getAITarget() != null && p.getAITarget() != mob || p.ridingEntity != null) return;
        double speed = launchX * p.motionX + launchZ * p.motionZ;
        if (speed >= 0 && !p.onGround || speed > .12) {
            p.motionX -= launchX * Math.max(0,speed - .12);
            p.motionZ -= launchZ * Math.max(0,speed - .12);
            p.velocityChanged = true;
        }
    }

    private void spin(EntityPlayer p) {
        if (!validFollow(p) || mob.ki.amount() < CombatKi.cost(SkillRegistry.GRAB) + CombatKi.cost(SkillRegistry.TELEPORT)
                || !SpinThrow.available(p,false) || SpinThrow.alreadyHeld(p)
                || !mob.skillExecutor().ready(SkillRegistry.GRAB) || !mob.ki.canPay(SkillRegistry.GRAB)
                || !mob.skillExecutor().ready(SkillRegistry.TELEPORT) || !mob.ki.canPay(SkillRegistry.TELEPORT)) {
            stop();
            return;
        }
        if (Math.abs(p.motionY) > .14 && age < 16) return;
        stop();
        mob.cancelAction();
        if (!mob.moveBehind(p,true,1.10)) return;
        mob.playSound("jinryuudragonbc:DBC3.teleport",1,1);
        mob.skillExecutor().payForPursuit();
        mob.commitStrike(p);
        mob.skillExecutor().use(SkillRegistry.GRAB);
    }
}
