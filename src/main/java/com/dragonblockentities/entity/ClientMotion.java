package com.dragonblockentities.entity;

import com.dragonblockentities.combat.MotionTiming;
import com.dragonblockentities.presentation.FighterEffects;
import com.dragonblockentities.skill.Skill;
import net.minecraft.util.MathHelper;

/**
 * Local interpolation and pose history. Only allocated for client-side actors.
 * The tracker supplies position and rotation, the server still owns all contacts.
 */
final class ClientMotion {
    private int heardCast = -1;
    private int punchHold, replyHold, glideGrace;
    private float slope, previousSlope, glow, previousGlow;
    private float guardLean, previousGuardLean;
    private float yaw, previousYaw;
    private boolean steering;

    boolean holdPunch() { return punchHold > 0; }
    boolean holdReply() { return replyHold > 0; }
    int grace() { return glideGrace; }
    boolean steering() { return steering; }
    float slope() { return slope; }
    float slope(float partial) { return previousSlope + (slope - previousSlope) * partial; }
    float glow(float partial) { return previousGlow + (glow - previousGlow) * partial; }
    float guardLean(float partial) { return previousGuardLean + (guardLean - previousGuardLean) * partial; }
    float yaw(float partial) { return previousYaw + (yaw - previousYaw) * partial; }

    /** Called just before vanilla travel. Return the remaining interpolation ticks. */
    int beforeTravel(DbeMobEntity mob, int ticks, double x, double y, double z, float yaw, float pitch,
                     double trackedAltitude) {
        int cast = mob.getCastingSkill();
        if (cast != heardCast) {
            heardCast = cast;
            Skill charge = mob.chargingKiSkill();
            if (charge != null && !mob.kaiokenWave()) FighterEffects.current().charge(mob, charge);
        }

        // The lock and clip packets can arrive in either order. An unknown
        // clip alone must not look like the first frame of a hit.
        boolean locked = mob.isActionLocked();
        String action = locked ? mob.getCurrentAction() : null;
        boolean impact = MotionTiming.impact(action, mob.hurtTime, mob.maxHurtTime);
        if (ticks > 0 && locked && (mob.holdingForHakai() || mob.getDistanceSq(x, y, z) > 1
                && ("guard_hit".equals(action) || "rush_jabs".equals(action) || mob.blinkReply()
                || TimeSkip.ACTION.equals(action) || "flank_punch".equals(action)))) {
            snap(mob, x, y, z, yaw, pitch);
            ticks = 0;
        }
        boolean flying = mob.stateBit(EntitySync.FLYING);
        if (ticks > 1) {
            boolean disrupted = impact || mob.beingThrown() || mob.kaiokenActive();
            boolean glide = !disrupted && mob.flyingPose() && mob.steadyGlide();
            ticks = MotionTiming.steps(ticks, glide ? mob.getDistanceSq(x, y, z) : 0D,
                    glide, disrupted, flying || mob.performingPair(), action);
        }
        if (impact) mob.motionX = mob.motionZ = 0;
        if (flying && ticks == 0 && mob.hasFlightAbility()) {
            if (Math.abs(mob.posY - trackedAltitude) > .125) mob.setPosition(mob.posX, trackedAltitude, mob.posZ);
        }
        return ticks;
    }

    private static void snap(DbeMobEntity mob, double x, double y, double z, float yaw, float pitch) {
        mob.setPositionAndRotation(x, y, z, yaw, pitch);
        mob.lastTickPosX = mob.prevPosX = mob.posX;
        mob.lastTickPosY = mob.prevPosY = mob.posY;
        mob.lastTickPosZ = mob.prevPosZ = mob.posZ;
        mob.prevRenderYawOffset = mob.renderYawOffset = mob.prevRotationYawHead =
                mob.rotationYawHead = mob.prevRotationYaw = mob.rotationYaw;
        mob.limbSwingAmount = mob.prevLimbSwingAmount = 0;
        mob.motionX = mob.motionY = mob.motionZ = 0;
    }

    /** Use the distance vanilla actually moved, never the target's head pitch. */
    void afterTravel(DbeMobEntity mob) {
        double flat = Math.hypot(mob.posX - mob.prevPosX, mob.posZ - mob.prevPosZ);
        String action = mob.isActionLocked() ? mob.getCurrentAction() : null;
        boolean dash = mob.flyingPose() && ("dash_front".equals(action) || "flight_punch".equals(action)
                || "flank_dash".equals(action));
        if (mob.blinkReply()) replyHold = 9;
        else if (mob.isActionLocked() || flat > .45 || mob.flyingPose() || mob.hurtTime > 0) replyHold = 0;
        else if (replyHold > 0) replyHold--;

        if (mob.preparingFlyingPunch() || dash && "dash_front".equals(action)) punchHold = 3;
        else if (mob.isActionLocked() || flat > .32 || Math.abs(mob.posY - mob.prevPosY) > .7) punchHold = 0;
        else if (punchHold > 0) punchHold--;

        boolean glide = mob.steadyGlide() || dash || mob.preparingFlyingPunch() && glow > 0;
        previousGuardLean = guardLean;
        if (KiBarrier.ACTION.equals(action) && mob.flyingPose()) {
            double climb = Math.atan2(mob.posY - mob.prevPosY, Math.max(.01, flat));
            double lean = MathHelper.clamp_double(.93 - climb*.80, .16, 1.23) * Math.min(1, flat/.50);
            guardLean += .36F * (lean - guardLean);
        } else guardLean = 0;
        previousGlow = glow;
        if (glide && flat > .22 && flat < 2.8) glow = Math.min(1, glow + .62F);
        else if (!glide || glideGrace <= 1) glow = Math.max(0, glow - (mob.isActionLocked() && !dash ? .85F : .44F));
        double inclination = glide && flat > .08 ? Math.atan2(mob.posY - mob.prevPosY, flat) : glide ? slope : 0;
        previousSlope = slope;
        slope += .32F * (MathHelper.clamp_double(inclination, -.47, .56) - slope);
        steer(mob, flat, glide);
    }

    private void steer(DbeMobEntity mob, double flat, boolean glide) {
        boolean turning = mob.flyingPose() && mob.flightPoseAllowed() && flat < 3;
        if (!turning) glideGrace = 0;
        else if (mob.stateBit(EntitySync.FLYING) && mob.chaseFlight() && flat > .12) glideGrace = 5;
        else if (glideGrace > 0) glideGrace--;
        if (!steering) yaw = mob.renderYawOffset;
        previousYaw = yaw;
        steering = turning;
        float wanted = glide && flat > .17 ? (float)Math.toDegrees(Math.atan2(mob.prevPosX - mob.posX, mob.posZ - mob.prevPosZ))
                : glide ? yaw : mob.rotationYawHead;
        float turn = MathHelper.wrapAngleTo180_float(wanted - yaw);
        yaw += Math.max(-32F, Math.min(32F, .58F * turn));
    }
}
