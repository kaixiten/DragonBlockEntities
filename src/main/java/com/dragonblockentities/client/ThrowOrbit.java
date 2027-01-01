package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.ThrowControl;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraftforge.client.event.MouseEvent;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraftforge.client.event.RenderPlayerEvent;
import org.lwjgl.opengl.GL11;

/** Draw a held player's model on the grab arc, without moving their viewpoint or changing their aim. */
public final class ThrowOrbit {
    private EntityPlayer drawn;
    private int depth;

    // Keep only the last displayed pose to let the model unwind after release.
    // No camera, player data or entity references are stored in the pose.
    private static final Map<EntityLivingBase, Pose> POSES = new WeakHashMap<>();

    private static final class Pose {
        double outX, outZ, rise, turn, lean, reach, side;
        double handHeight, handReach, handSide, launchYaw, holdRadius;
        int sampled = -10, driveStart = -10, holderId;
        int seen;
        boolean releasing;
    }

    // Render order can put the victim first. Reuse only the last tick's model-local
    // grip and rotate it with the current arm direction, never last frame's world angle.
    static void hands(DbeMobEntity holder, double side, double height, double reach) {
        Entity target = holder.gripPartner();
        if (!(target instanceof EntityLivingBase) || reach < .1 && !holder.carryingForDrive()) return;
        Pose pose = POSES.computeIfAbsent((EntityLivingBase)target, k -> new Pose());
        if ((holder.carryingForDrive() || holder.tossing()) && (pose.holderId != holder.getEntityId()
                || target.ticksExisted - pose.sampled > 1)) {
            pose.driveStart = target.ticksExisted;
            pose.holderId = holder.getEntityId();
        }
        pose.handHeight = height;
        pose.handReach = reach;
        pose.handSide = side;
        pose.sampled = target.ticksExisted;
    }

    private static double ease(double t) {
        t = Math.max(0, Math.min(1, t));
        return t*t*(3-2*t);
    }

    private static double lerp(double from, double to, float partial) {
        return from+(to-from)*partial;
    }

    static boolean pushNpc(DbeMobEntity target, double x, double y, double z, float partial) {
        Entity partner = target.gripPartner();
        DbeMobEntity holder = partner instanceof DbeMobEntity && ("grabbed".equals(target.getCurrentAction())
                || "hit_heavy".equals(target.getCurrentAction()) || ((DbeMobEntity)partner).holdingForHakai())
                ? (DbeMobEntity)partner : null;
        return push(target, holder, x, y, z, partial);
    }

    private static boolean push(EntityLivingBase target, DbeMobEntity holder,
                                double x, double y, double z, float partial) {
        if (holder != null && holder.holdingForHakai() && holder.gripPartner() == target) {
            double dx = lerp(holder.lastTickPosX-target.lastTickPosX, holder.posX-target.posX, partial);
            double dz = lerp(holder.lastTickPosZ-target.lastTickPosZ, holder.posZ-target.posZ, partial);
            double length = Math.hypot(dx, dz);
            if (length < .1) return false;
            double rise = holder.hakaiLift(partial);
            float yaw = target.prevRenderYawOffset
                    + MathHelper.wrapAngleTo180_float(target.renderYawOffset-target.prevRenderYawOffset)*partial;
            // Lift at the collar. Feet hang slightly forward, independent of the user's mouse.
            double collar = y + target.height * .65;
            GL11.glPushMatrix();
            GL11.glTranslated(x, collar + rise, z);
            GL11.glRotated(38 * rise, -dz/length, 0, dx/length);
            GL11.glRotated(yaw - Math.toDegrees(Math.atan2(-dx, dz)), 0, 1, 0);
            GL11.glTranslated(-x, -collar, -z);
            return true;
        }
        if (holder != null && (holder.tossing() || holder.getCastingSkill()==com.dragonblockentities.skill.SkillRegistry.BROLY_GRAB.id)) {
            // The local player's predicted stride can be a full tick ahead of
            // the tracked hand. Align only the visible body, never the camera.
            if (!(holder.tossing() || holder.carryingForDrive()) || holder.gripPartner()!=target) return false;
            double angle = Math.toRadians(holder.rotationYawHead);
            Pose hand = POSES.get(target);
            // The grip watcher can arrive one frame before the carrier has rendered.
            // Stay at the server position until the gripping palm has a valid transform.
            if (hand == null || hand.holderId != holder.getEntityId()
                    || target.ticksExisted - hand.sampled > 1) return false;
            double blend = ease((target.ticksExisted - hand.driveStart + partial) / 2.0);
            double reach = hand.handReach + (holder.tossing() ? Math.min(target.width * .46, .055 * holder.height) : .12);
            double side = hand.handSide;
            double height = hand.handHeight;
            double handX = lerp(holder.lastTickPosX,holder.posX,partial) - Math.sin(angle)*reach - Math.cos(angle)*side;
            double handZ = lerp(holder.lastTickPosZ,holder.posZ,partial) + Math.cos(angle)*reach - Math.sin(angle)*side;
            double feet = lerp(holder.lastTickPosY,holder.posY,partial) + Math.max(-.16,height-target.height*(holder.tossing() ? .52 : .90));
            double ox = handX-lerp(target.lastTickPosX,target.posX,partial);
            double oz = handZ-lerp(target.lastTickPosZ,target.posZ,partial);
            GL11.glPushMatrix();
            GL11.glTranslated(ox*blend,(feet-lerp(target.lastTickPosY,target.posY,partial)+target.yOffset)*blend,oz*blend);
            return true;
        }
        Pose pose = POSES.get(target);
        double shiftX = 0, shiftZ = 0, weight = 1;
        if (holder != null && holder.isCasting() && holder.gripPartner() == target && !holder.isDead) {
            double dx = lerp(target.lastTickPosX-holder.lastTickPosX, target.posX-holder.posX, partial);
            double dz = lerp(target.lastTickPosZ-holder.lastTickPosZ, target.posZ-holder.posZ, partial);
            double distance = Math.hypot(dx,dz);
            if (distance < .1 || distance > 1.8) return false;
            if (pose == null) {
                pose = new Pose();
                POSES.put(target,pose);
            }
            // The NPC's feet already travel around the caster. Only players need the visual orbit.
            double angle = target instanceof EntityPlayer ? Math.toRadians(holder.grabYaw(partial)) : 0;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double radialX = dx*cos - dz*sin, radialZ = dx*sin + dz*cos;
            shiftX = radialX-dx;
            shiftZ = radialZ-dz;
            pose.outX = radialX/distance;
            pose.outZ = radialZ/distance;
            pose.seen = target.ticksExisted;
            pose.releasing = holder.castTimerTicks() <= 4;
            pose.launchYaw = target instanceof EntityPlayer ? Math.atan2(-dx,dz) : Math.toRadians(holder.rotationYaw);
            pose.holdRadius = distance;
            pose.lean = ease(holder.grabLift(partial));
            double feet = lerp(target.lastTickPosY-holder.lastTickPosY,target.posY-holder.posY,partial)-target.yOffset;
            boolean sampled = pose.seen - pose.sampled <= 1;
            pose.rise = (sampled ? pose.handHeight : 1.58) - feet - target.height*.12;
            pose.reach = (sampled ? pose.handReach : .47) + .08 - distance;
            pose.side = sampled ? pose.handSide : 0;
            // Turn the rendered body toward the holder before laying it back. The NPC renderer
            // already faces its grip partner. Do not write the user's actual yaw or pitch.
            if (target instanceof EntityPlayer) {
                float yaw = target.prevRenderYawOffset
                        + MathHelper.wrapAngleTo180_float(target.renderYawOffset-target.prevRenderYawOffset)*partial;
                double align = MathHelper.wrapAngleTo180_double(yaw - Math.toDegrees(Math.atan2(dx,-dz)));
                pose.turn = MathHelper.wrapAngleTo180_double(align*pose.lean - Math.toDegrees(angle));
            }
        } else {
            if (pose == null) return false;
            double age = target.ticksExisted - pose.seen - 1 + partial;
            // A successful UI dodge on the release hit cancels the launch.
            // Let its animation take over instead of unwinding an absent throw.
            if (!pose.releasing || age < 0 || age >= 8 || target.isDead || target.ridingEntity != null
                    || target instanceof EntityPlayer && ThrowControl.justDodged((EntityPlayer)target)) {
                POSES.remove(target);
                return false;
            }
            // At separation the body lies across the flight line. Carry the remaining
            // quarter-turn into the flight, then lower the feet to recover upright.
            weight = 1-ease((age-2)/6);
            double sweep = 1-Math.pow(Math.max(0,1-age/3.5),2);
            double facing = pose.launchYaw + Math.PI*.5*(1-sweep);
            pose.outX = -Math.sin(facing);
            pose.outZ = Math.cos(facing);
            if (target instanceof EntityPlayer) {
                double offset = pose.holdRadius*(1-sweep);
                shiftX = (Math.sin(pose.launchYaw)-Math.cos(pose.launchYaw))*offset;
                shiftZ = (-Math.sin(pose.launchYaw)-Math.cos(pose.launchYaw))*offset;
                pose.turn = MathHelper.wrapAngleTo180_double(target.renderYawOffset-Math.toDegrees(facing)-180);
            }
        }

        // Pivot at the ankles: feet in the hands, head pointing out along the throw radius.
        double lift = pose.lean*weight;
        double ankle = y+target.height*.12;
        GL11.glPushMatrix();
        GL11.glTranslated(x + shiftX + lift*(pose.reach*pose.outX - pose.side*pose.outZ),
                ankle + pose.rise*lift, z + shiftZ + lift*(pose.reach*pose.outZ + pose.side*pose.outX));
        GL11.glRotated(88*lift, pose.outZ, 0, -pose.outX);
        GL11.glRotated(pose.turn*weight, 0, 1, 0);
        GL11.glTranslated(-x, -ankle, -z);
        return true;
    }


    @SubscribeEvent
    public void clearUse(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player != null && player.isUsingItem() && ThrowControl.holderOf(player) != null)
            player.clearItemInUse();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPress(MouseEvent event) {
        // Suppress predicted swings. Always pass releases, camera motion and menu input.
        if (!event.buttonstate || event.button < 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        int key = event.button - 100;
        if (mc.currentScreen == null && mc.thePlayer != null
                && (key == mc.gameSettings.keyBindAttack.getKeyCode() || key == mc.gameSettings.keyBindUseItem.getKeyCode())
                && ThrowControl.holderOf(mc.thePlayer) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void before(RenderPlayerEvent.Pre event) {
        EntityPlayer player = event.entityPlayer;
        // A custom renderer can delegate to RenderPlayer, firing nested events.
        if (drawn != null) {
            if (drawn == player) depth++;
            return;
        }
        if (player.worldObj != Minecraft.getMinecraft().theWorld) return;
        DbeMobEntity holder = ThrowControl.holderOf(player);
        float partial = event.partialRenderTick;
        if (push(player,holder,lerp(player.lastTickPosX,player.posX,partial)-RenderManager.renderPosX,
                lerp(player.lastTickPosY,player.posY,partial)-RenderManager.renderPosY-player.yOffset,
                lerp(player.lastTickPosZ,player.posZ,partial)-RenderManager.renderPosZ,partial)) {
            drawn = player;
            depth = 1;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void after(RenderPlayerEvent.Post event) {
        if (drawn == event.entityPlayer && --depth == 0) {
            GL11.glPopMatrix();
            drawn = null;
        }
    }
}
