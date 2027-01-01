package com.dragonblockentities.entity;

import JinRyuu.JRMCore.JRMCoreH;
import net.minecraft.entity.player.EntityPlayer;

/** A single finishing kick. Only the attacker keeps state, never a player tick hook. */
final class KickLaunch {
    private static final double BRAKED_TRAVEL = 10.3;
    private final DbeMobEntity mob;
    private double originX, originZ, dirX, dirZ, advanced;
    private int targetId, started, lastStep;
    private boolean braking, flightCarry, trackedHurtWindow;

    KickLaunch(DbeMobEntity mob) { this.mob = mob; }

    static boolean turbo(EntityPlayer p) {
        return JRMCoreH.StusEfcts(3, JRMCoreH.getString(p, "jrmcStatusEff"));
    }

    void begin(EntityPlayer p) { begin(p, .04); }

    void beginCombo(EntityPlayer p, boolean earned) {
        if (!earned) {
            begin(p);
            return;
        }
        // Enders set a velocity floor, never an extra additive hit. The skill
        // combo can also end in a descending hammer or a rising uppercut.
        String move = mob.getCurrentAction();
        boolean flying = AerialCombat.playerFlying(p);
        boolean rising = "pair_launch".equals(move) || "uppercut".equals(move);
        boolean drive = "pair_finish_drive".equals(move) || "push_kick".equals(move);
        boolean hammer = "air_hammer".equals(move);
        double vertical = hammer ? Math.min(0, -.75 - p.motionY)
                : Math.max(0, (rising ? .74 : flying ? .09 : drive ? .60 : .68) - p.motionY);
        begin(p, vertical, flying ? 3.14 : rising ? 2.64 : drive ? 2.96 : 2.80, true);
    }

    void begin(EntityPlayer p, double lift) { begin(p, lift, 3.14, false); }

    private void begin(EntityPlayer p, double lift, double speed, boolean combo) {
        braking = flightCarry = false;
        if (!CombatRules.canHit(mob, p)) return;
        double x = p.posX - mob.posX, z = p.posZ - mob.posZ;
        double distance = Math.hypot(x, z);
        if (distance < .1) {
            if (!combo) return;
            // At exact overlap, the final step can put the centres in either
            // order. Send the hit along the attacker's facing instead.
            double facing = Math.toRadians(mob.rotationYaw);
            dirX = -Math.sin(facing);
            dirZ = Math.cos(facing);
        } else {
            dirX = x / distance;
            dirZ = z / distance;
        }
        targetId = p.getEntityId();
        originX = p.posX;
        originZ = p.posZ;
        advanced = 0;
        started = lastStep = mob.ticksExisted;
        flightCarry = combo && AerialCombat.playerFlying(p);
        braking = flightCarry || turbo(p);
        // DBC can accept a hit in Body without setting vanilla invulnerability.
        // Only confirmed combo ends are eligible for that path. If a window
        // was present, its early cancellation still ends the carry as before.
        trackedHurtWindow = !combo || p.hurtResistantTime > 0;
        // Ordinary ground recoil coasts for about 15 blocks. Flight and turbo can brake
        // between packets, so deliver its shorter impulse in bounded steps.
        impulse(p, braking ? 3.15 : speed, lift);
        if (combo) MeleePause.preserveLaunch(p);
    }

    private void impulse(EntityPlayer p, double speed, double lift) {
        double forward = p.motionX * dirX + p.motionZ * dirZ;
        double add = Math.max(0, speed - forward);
        p.addVelocity(add * dirX, lift, add * dirZ);
        p.velocityChanged = true;
    }

    void tick() {
        if (!braking) return;
        int now = mob.ticksExisted;
        braking = false;
        if (now - started > 10 || now - lastStep > 3 || mob.reaction.occupied()
                || !(mob.getAttackTarget() instanceof EntityPlayer)) return;
        EntityPlayer p = (EntityPlayer)mob.getAttackTarget();
        if (p.getEntityId() != targetId || (trackedHurtWindow && p.hurtResistantTime <= 0)
                || !CombatRules.canHit(mob, p)
                || !mob.canEntityBeSeen(p) || !(flightCarry ? AerialCombat.playerFlying(p) : turbo(p))) return;
        double x = p.posX - originX, z = p.posZ - originZ;
        double along = x * dirX + z * dirZ;
        double moved = along - advanced;
        // Wait for an actual movement sample. A wall, reversal, side escape
        // or teleport ends the impulse. There is no extra damage or teleport.
        if (moved < -.05 || moved > 3.85 || Math.abs(x * dirZ - z * dirX) > .85) return;
        if (moved < .02) { braking = true; return; }
        double left = BRAKED_TRAVEL - along;
        if (left < .05 || moved < 1.2 || !mob.worldObj.getCollidingBoundingBoxes(p,
                p.boundingBox.getOffsetBoundingBox(dirX * .18, 0, dirZ * .18)).isEmpty()) return;
        advanced = along;
        lastStep = now;
        impulse(p, Math.min(left, 1.65 + left * .18), 0);
        braking = true;
    }
}
