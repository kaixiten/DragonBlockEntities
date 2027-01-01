package com.dragonblockentities.client;

import JinRyuu.DragonBC.common.DBCKiTech;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.MeleePause;
import com.dragonblockentities.entity.ThrowControl;
import com.dragonblockentities.skill.SkillRegistry;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MovementInput;

/** Suppress one local movement update, leaving turning, damage and server impulses intact. */
public final class MeleeInput {
    private EntityPlayerSP victim;
    private MovementInput saved;
    private final MovementInput idle = new MovementInput();
    private EntityPlayerSP carried;
    private int coast;
    private double vx, vy, vz;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            if (victim != null && victim.movementInput == idle) victim.movementInput = saved;
            if (victim == null && coast == 0) carried = null;
            victim = null;
            saved = null;
            return;
        }
        EntityPlayerSP local = Minecraft.getMinecraft().thePlayer;
        if (local == null) MeleePause.consume(null);
        if (carried == null) return;
        if (carried != local || !local.isEntityAlive() || local.isRiding() || local.onGround
                || local.isCollidedHorizontally || ThrowControl.justDodged(local)) {
            carried = null;
            coast = 0;
            return;
        }
        vx = local.motionX;
        vy = local.motionY;
        vz = local.motionZ;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void afterFlight(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || carried == null) return;
        // FloatKi replaces velocity even while hovering with no keys down.
        // Keep this tick's actual momentum, including drag and collisions.
        // Do this before ordinary travel, never replay an old launch vector.
        if (carried == Minecraft.getMinecraft().thePlayer && DBCKiTech.floating
                && (coast > 0 || ThrowControl.holderOf(carried) != null)) {
            carried.motionX = vx;
            carried.motionY = vy;
            carried.motionZ = vz;
        }
        if (coast > 0 && --coast == 0) carried = null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void beforeTravel(TickEvent.PlayerTickEvent event) {
        if (!event.side.isClient() || event.phase != TickEvent.Phase.START || victim != null) return;
        EntityPlayerSP local = Minecraft.getMinecraft().thePlayer;
        if (local == null || event.player != local) return;
        boolean paused = MeleePause.consume(local);
        DbeMobEntity holder = ThrowControl.holderOf(local);
        if (paused && carried == local && coast == 0 && DBCKiTech.floating && local.motionY > 0
                && local.motionX * local.motionX + local.motionZ * local.motionZ > 1) {
            // A confirmed release gets three more airborne steps, with input
            // already restored. A missed or interrupted grab has no impulse.
            coast = 3;
        } else if (holder != null || paused || coast == 0) {
            carried = holder != null && !holder.holdingForHakai() ? local : null;
            coast = 0;
        }
        if ((!paused && holder == null) || local.movementInput == null) return;
        if (!paused && holder.holdingForHakai()) {
            local.motionX = local.motionZ = 0;
            local.motionY = local.onGround ? -.001 : 0;
        } else if (!paused && holder.getCastingSkill() == SkillRegistry.GRAB.id && local.motionY < 0) {
            // The spin only lifts or holds. Between server velocity updates vanilla
            // gravity otherwise compounds on the client and breaks a valid grip.
            // Keep the lift, release impulse and all movement after a dodge intact.
            local.motionY = 0;
            local.fallDistance = 0;
        }
        // JRMCore installs MoveInputJRMC and can apply flight at client tick START.
        // Intercept after that installation and restore the same object at END.
        victim = local;
        saved = victim.movementInput;
        victim.movementInput = idle;
        victim.moveForward = victim.moveStrafing = 0;
    }
}
