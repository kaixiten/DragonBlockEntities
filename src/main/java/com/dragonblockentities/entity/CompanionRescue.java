package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** Transient, server-side rescue order. Never restore a pending attack from a save. */
final class CompanionRescue {
    private static final int CHAIN = 30, RESPONSE = 26, COOLDOWN = 60;
    private final DbeMobEntity mob;
    private int leaderId = -1, observedHit, lastHit, expires, readyAt;
    private float health;
    private int body;
    private EntityLivingBase previous, threat;
    private boolean committed;
    private static final String[] FOLLOW_UP = {"pair_straights", "pair_hook_cross", "pair_roundhouse"};
    private int coveredEnemy = -1, nextPair, linkUntil;

    CompanionRescue(DbeMobEntity mob) { this.mob = mob; }

    void reset() {
        coveredEnemy = -1;
        leaderId = -1;
        previous = threat = null;
        committed = false;
    }

    private boolean valid(EntityPlayer player, EntityLivingBase enemy) {
        return CombatRules.canAcquire(mob, enemy) && player.getDistanceSqToEntity(enemy) <= 24 * 24;
    }

    // RESCUE reserves the helper for melee. Hand an unreachable airborne
    // attacker back to normal targeting, where ranged attacks are available.
    private boolean reachable(EntityPlayer player, EntityLivingBase enemy) {
        return valid(player, enemy) && (enemy.onGround || mob.hasFlightAbility()
            || Math.abs(enemy.boundingBox.minY - mob.boundingBox.minY) <= DbeMobEntity.MELEE_ENTER_DISTANCE);
    }

    // Sample even while stunned or casting. Vanilla also updates revenge on a fully
    // absorbed/cancelled hit, so require a real loss of health, absorption or DBC Body.
    void observe(EntityPlayer player) {
        if (player == null || mob.companion.berserk() || mob.companion.waiting() || DbeMobEntity.isProtectedPlayer(player)) {
            reset();
            return;
        }
        int now = mob.ticksExisted;
        int stamp = player.func_142015_aE();
        float hp = player.getHealth() + player.getAbsorptionAmount();
        int currentBody = CombatRules.bodyOf(player);
        if (leaderId != player.getEntityId()) reset();
        boolean hit = leaderId == player.getEntityId() && stamp != observedHit
            && (hp < health || (currentBody >= 0 && currentBody < body));
        leaderId = player.getEntityId();
        health = hp;
        body = currentBody;
        observedHit = stamp;
        if (threat != null && (now >= expires || !reachable(player, threat))) {
            threat = null;
            committed = false;
        }
        if (previous != null && (now - lastHit > CHAIN || !reachable(player, previous))) previous = null;
        EntityLivingBase attacker = player.getAITarget();
        if (!hit || !reachable(player, attacker)) return;
        if (previous != null && threat == null && now >= readyAt) {
            // A ranged hit during a pile-up must not lure the helper away from the brawler.
            threat = player.getDistanceSqToEntity(previous) <= 9 && player.getDistanceSqToEntity(attacker) > 9
                ? previous : attacker;
            expires = now + RESPONSE;
        }
        previous = attacker;
        lastHit = now;
    }

    EntityLivingBase threat() { return threat; }

    boolean active() { return committed; }

    void begin(EntityPlayer player) {
        coveredEnemy = -1;
        committed = true;
        readyAt = mob.ticksExisted + COOLDOWN;
        expires = mob.ticksExisted + RESPONSE;
        mob.prepareRescue();
        if (mob.getProfile().canTeleport && (mob.getDistanceSqToEntity(threat) > 3 * 3
                || mob.getDistanceSqToEntity(player) < 1.5 * 1.5 || !mob.canEntityBeSeen(threat))
                && player.canEntityBeSeen(threat)) {
            tryFlank(player);
        }
        mob.faceEntity(threat, 180, 90);
        mob.rotationYawHead = mob.renderYawOffset = mob.rotationYaw;
    }

    // Stand to one side of the line of attack. Require a loaded, empty landing
    // spot and an unobstructed punch. If none works, let the brain approach normally.
    private void tryFlank(EntityPlayer player) {
        World world = mob.worldObj;
        double dx = player.posX - threat.posX, dz = player.posZ - threat.posZ;
        double bearing = Math.atan2(dz, dx);
        // Approach from the helper's side. Crossing the player's sight line at
        // point blank range can fill the screen with the helper's aura.
        int side = dx * (mob.posZ - threat.posZ) - dz * (mob.posX - threat.posX) < 0 ? -1 : 1;
        double y = threat.boundingBox.minY;
        boolean grounded = !mob.hasFlightAbility();
        if (grounded && Math.abs(y - mob.boundingBox.minY) > 1) return;
        for (int offset : new int[]{95, -95, 120, -120, 70, -70}) {
            double angle = bearing + Math.toRadians(side * offset);
            double x = threat.posX + Math.cos(angle) * 1.6, z = threat.posZ + Math.sin(angle) * 1.6;
            int ix = MathHelper.floor_double(x), iy = MathHelper.floor_double(y), iz = MathHelper.floor_double(z);
            if (!world.checkChunksExist(ix - 1, iy, iz - 1, ix + 1, iy + 2, iz + 1)) continue;
            AxisAlignedBB box = mob.boundingBox.getOffsetBoundingBox(x - mob.posX, y - mob.posY, z - mob.posZ);
            if (player.boundingBox.expand(.4, .1, .4).intersectsWith(box)
                    || !world.checkNoEntityCollision(box, mob) || !world.getCollidingBoundingBoxes(mob, box).isEmpty()
                    || world.isAnyLiquid(box) || world.func_147470_e(box)) continue;
            if (grounded ? !mob.hasLandingSupport(box) : threat.onGround
                    && world.getCollidingBoundingBoxes(mob, box.getOffsetBoundingBox(0, -.25, 0)).isEmpty()) continue;
            Vec3 eye = Vec3.createVectorHelper(x, y + mob.getEyeHeight(), z);
            Vec3 aim = Vec3.createVectorHelper(threat.posX, threat.posY + threat.getEyeHeight(), threat.posZ);
            if (world.rayTraceBlocks(eye, aim) != null) continue;
            mob.blinkTo(x, y, z);
            mob.motionX = mob.motionY = mob.motionZ = mob.fallDistance = 0;
            mob.playSound("jinryuudragonbc:DBC3.teleport", 1, 1);
            return;
        }
    }

    // The helper can take up the space it just opened, but cannot carry
    // the string over to a new target or restart it after a miss.
    String followUp(EntityLivingBase target) {
        if (coveredEnemy == -1 || target == null || target.getEntityId() != coveredEnemy) return null;
        EntityPlayer owner = mob.companion.owner();
        return mob.ticksExisted <= linkUntil && !mob.isSkillSuppressed() && owner != null
                && !mob.companion.waiting() && valid(owner, target) && mob.canEntityBeSeen(target)
                ? FOLLOW_UP[nextPair] : null;
    }

    void stopFollowUp() { coveredEnemy = -1; }

    private void link(DbeMobEntity enemy, int next) {
        if (next >= FOLLOW_UP.length || !enemy.isEntityAlive()) {
            stopFollowUp();
            return;
        }
        coveredEnemy = enemy.getEntityId();
        nextPair = next;
        // The target can travel several blocks during a toughness break.
        linkUntil = mob.ticksExisted + (enemy.reaction.launched() ? 20 : 12);
        mob.footwork.start(enemy, enemy.reaction.launched() ? 12 : 9, true);
    }

    // Only the actual contact frame can redirect or interrupt the attacker.
    void landed(EntityLivingBase target) {
        if (mob.performingPair() && target instanceof DbeMobEntity && target.getEntityId() == coveredEnemy) {
            link((DbeMobEntity)target, nextPair + 1);
            return;
        }
        if (!committed || target != threat) return;
        committed = false;
        threat = null;
        EntityPlayer player = mob.companion.owner();
        if (player == null || !valid(player, target)) return;
        if (target instanceof DbeMobEntity) {
            DbeMobEntity enemy = (DbeMobEntity) target;
            enemy.reaction.repelFrom(player);
            enemy.brain().interceptedBy(mob, player);
            if (!mob.getProfile().role.ordinary()) link(enemy, 0);
        } else {
            double dx = target.posX - player.posX, dz = target.posZ - player.posZ;
            double scale = .85 / Math.max(.01, Math.hypot(dx, dz));
            target.addVelocity(dx * scale, .22, dz * scale);
            target.velocityChanged = true;
        }
    }
}
