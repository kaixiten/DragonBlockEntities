package com.dragonblockentities.client;

import java.lang.reflect.Field;
import java.nio.DoubleBuffer;
import java.util.concurrent.atomic.AtomicReference;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.settings.GameSettings;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.WorldEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** The victim's client frames the two real actors. The camera never joins the world. */
public final class HakaiCamera {
    private static final class Cue {
        final int target, caster, dimension, ticks;

        Cue(int target, int caster, int dimension, int ticks) {
            this.target = target;
            this.caster = caster;
            this.dimension = dimension;
            this.ticks = ticks;
        }
    }

    // A private render anchor lets vanilla trace the third-person camera against
    // walls without borrowing the real player's rotation, interpolation or mouse.
    private static final class Anchor extends EntityLivingBase {
        DbeMobEntity casting;
        float bearing;

        Anchor(World world) {
            super(world);
            yOffset = 1.62F;
            noClip = true;
        }

        void aim(Vec3 at, float yaw, float pitch) {
            setPosition(at.xCoord, at.yCoord, at.zCoord);
            lastTickPosX = prevPosX = posX;
            lastTickPosY = prevPosY = posY;
            lastTickPosZ = prevPosZ = posZ;
            rotationYaw = prevRotationYaw = rotationYawHead = prevRotationYawHead = yaw;
            rotationPitch = prevRotationPitch = pitch;
        }

        @Override public float getEyeHeight() { return 0; }
        @Override public ItemStack getHeldItem() { return null; }
        @Override public ItemStack getEquipmentInSlot(int slot) { return null; }
        @Override public void setCurrentItemOrArmor(int slot, ItemStack stack) {}
        @Override public ItemStack[] getLastActiveItems() { return equipment; }
        private final ItemStack[] equipment = new ItemStack[5];
    }

    // Use the same interpolated positions for the arm's bearing and the camera.
    // A stationary mob's vanilla body yaw can trail its attack by almost a second.
    static Float castingYaw(DbeMobEntity mob) {
        Entity view = Minecraft.getMinecraft().renderViewEntity;
        if (!(view instanceof Anchor)) return null;
        Anchor shot = (Anchor)view;
        return shot.casting == mob ? shot.bearing : null;
    }

    private static final Cue STOP = new Cue(0, 0, 0, 0);
    private static final AtomicReference<Cue> PENDING = new AtomicReference<>();

    /** Only the client thread resolves the two entity IDs. */
    public static void start(int targetId, int casterId, int dimension, int ticks) {
        PENDING.set(ticks <= 0 || casterId < 0 ? STOP
                : new Cue(targetId, casterId, dimension, Math.min(ticks, 80)));
    }

    private EntityPlayer viewer;
    private DbeMobEntity caster;
    private Anchor anchor;
    private World world;
    private Cue cue;
    private int age, originalView, side;
    private GameSettings frameSettings;
    private EntityRenderer frameRenderer;
    private float originalDistance, previousDistance, partial;
    private boolean originalHudHidden, posingHead;
    private float headYaw, previousHeadYaw;
    private Vec3 camera, playerChest, casterChest;
    private final DoubleBuffer plane = BufferUtils.createDoubleBuffer(4);
    private final HakaiDissolve dissolve = new HakaiDissolve();
    private boolean clipSupported = true;
    private int clipDepth;

    private Field distance = cameraField("thirdPersonDistance", "field_78490_B");
    private final Field previous = cameraField("thirdPersonDistanceTemp", "thirdPersonDistancePrev", "field_78491_C");

    private static Field cameraField(String... names) {
        try {
            return ReflectionHelper.findField(EntityRenderer.class, names);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private boolean valid(Minecraft mc) {
        return cue != null && viewer != null && viewer == mc.thePlayer && viewer == mc.renderViewEntity
                && world != null && world == mc.theWorld && viewer.worldObj == world
                && viewer.getEntityId() == cue.target && viewer.dimension == cue.dimension
                && viewer.isEntityAlive() && !viewer.isPlayerSleeping() && mc.currentScreen == null
                && mc.gameSettings != null && !mc.gameSettings.debugCamEnable
                && mc.gameSettings.thirdPersonView == originalView && PENDING.get() != STOP
                && (caster == null || caster.isEntityAlive() && world.getEntityByID(cue.caster) == caster);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Cue next = PENDING.getAndSet(null);
        if (cue == null && next == null) return;
        restoreFrame();
        Minecraft mc = Minecraft.getMinecraft();
        if (next != null) {
            stop();
            if (next == STOP || mc.gameSettings == null) return;
            viewer = mc.thePlayer;
            world = mc.theWorld;
            cue = next;
            originalView = mc.gameSettings.thirdPersonView;
            age = 0;
        } else age++;
        if (!valid(mc) || age >= cue.ticks) { stop(); return; }
        if (caster == null) {
            // Tracking can lag a spawn by a few ticks. Never substitute a bystander.
            Entity actor = world.getEntityByID(cue.caster);
            if (actor instanceof DbeMobEntity) {
                caster = (DbeMobEntity)actor;
                anchor = new Anchor(world);
            } else if (actor != null || age >= 5) stop();
        }
    }

    private static Vec3 chest(EntityLivingBase actor, float alpha) {
        return Vec3.createVectorHelper(
                actor.posX + (actor.lastTickPosX - actor.posX) * (1 - alpha),
                actor.boundingBox.minY + (actor.lastTickPosY - actor.posY) * (1 - alpha) + actor.height * .64,
                actor.posZ + (actor.lastTickPosZ - actor.posZ) * (1 - alpha));
    }

    private MovingObjectPosition trace(Vec3 start, Vec3 end) {
        // World.rayTraceBlocks in 1.7.10 advances its first argument in-place.
        // Keep every probe independent of the camera, focus and other probes.
        return world.rayTraceBlocks(Vec3.createVectorHelper(start.xCoord, start.yCoord, start.zCoord), end);
    }

    // Test both sightlines in addition to the eight wall probes made by vanilla.
    private int visibility(Vec3 center, Vec3 eye) {
        int score = trace(center, eye) == null ? 2 : 0;
        if (trace(eye, playerChest) == null) score++;
        if (trace(eye, casterChest) == null) score++;
        return score;
    }

    private int compose(Minecraft mc, float t) {
        playerChest = chest(viewer, partial);
        casterChest = chest(caster, partial);
        double dx = playerChest.xCoord - casterChest.xCoord;
        double dz = playerChest.zCoord - casterChest.zCoord;
        double gap = Math.hypot(dx, dz);
        double ax = gap > .12 ? dx / gap : -Math.sin(Math.toRadians(caster.renderYawOffset));
        double az = gap > .12 ? dz / gap : Math.cos(Math.toRadians(caster.renderYawOffset));
        anchor.casting = caster;
        anchor.bearing = (float)Math.toDegrees(Math.atan2(-ax, az));

        // Ease into the gesture, hold for the flash, then show the dissolving body.
        // Start the pullback at contact so the feet are visible while the
        // two fronts are still travelling, not just after erasure.
        float push = KiOrbCard.smooth(0, .37F, t) * (1 - KiOrbCard.smooth(.395F, .685F, t));
        // Destroyer rigs extend up to 1.34 times their hitbox height including ears.
        double top = Math.max(playerChest.yCoord + viewer.height * .36, casterChest.yCoord + caster.height * .70);
        double bottom = Math.min(playerChest.yCoord - viewer.height * .64, casterChest.yCoord - caster.height * .64);
        double span = Math.max(1.4, top - bottom);
        double weight = .49 + .01 * push + .065 * KiOrbCard.smooth(.405F, .70F, t);
        Vec3 center = Vec3.createVectorHelper(casterChest.xCoord + dx * weight,
                bottom + span * (.521 + .182 * push), casterChest.zCoord + dz * weight);

        // Screen width bounds the push when the fighters are far apart or the window is narrow.
        double aspect = (double)mc.displayWidth / Math.max(1, mc.displayHeight);
        double halfWidth = gap * (1 - weight) + Math.max(viewer.width, caster.width) * .80 + .18;
        double halfHeight = Math.max(span * (.607 - .237 * push), halfWidth / Math.max(.3, aspect));
        double tangent = Math.tan(Math.toRadians(mc.gameSettings.fovSetting * .5));
        double angle = -.21 - .16 * KiOrbCard.smooth(0, .70F, t);
        double length = Math.max(1.15, halfHeight / Math.max(.20, tangent) + gap * .50 * Math.abs(Math.sin(angle)));
        double rise = .11 - .13 * push;
        double arm = length * Math.cos(rise);
        double back = arm * Math.sin(angle), across = arm * Math.cos(angle);
        Vec3 base = center.addVector(-ax * back, length * Math.sin(rise), -az * back);
        if (side == 0) side = 1;
        camera = base.addVector(-az * across * side, 0, ax * across * side);
        int score = visibility(center, camera);
        if (score < 4) {
            Vec3 other = base.addVector(az * across * side, 0, -ax * across * side);
            if (visibility(center, other) > score) {
                side = -side;
                camera = other;
            }
        }
        float yaw = (float)Math.toDegrees(Math.atan2(camera.xCoord - center.xCoord, center.zCoord - camera.zCoord));
        float pitch = (float)Math.toDegrees(rise);
        if (distance != null && previous != null) {
            frameRenderer = mc.entityRenderer;
            try {
                originalDistance = distance.getFloat(frameRenderer);
                previousDistance = previous.getFloat(frameRenderer);
                distance.setFloat(frameRenderer, (float)length);
                previous.setFloat(frameRenderer, (float)length);
                anchor.aim(center, yaw, pitch);
                return 1;
            } catch (IllegalAccessException | RuntimeException unavailable) {
                restoreDistance();
                distance = null;
            }
        }
        // Alternate renderers may replace the distance fields. Keep a detached viewpoint.
        MovingObjectPosition wall = trace(center, camera);
        if (wall != null) camera = wall.hitVec.addVector((center.xCoord - camera.xCoord) * .06,
                (center.yCoord - camera.yCoord) * .06, (center.zCoord - camera.zCoord) * .06);
        anchor.aim(camera, yaw, pitch);
        return 0;
    }

    @SubscribeEvent
    public void frame(TickEvent.RenderTickEvent event) {
        restoreFrame();
        if (caster == null || event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (!valid(mc) || mc.entityRenderer == null) { stop(); return; }
        partial = event.renderTickTime;
        int view = compose(mc, (age + partial) / cue.ticks);
        frameSettings = mc.gameSettings;
        originalHudHidden = frameSettings.hideGUI;
        frameSettings.hideGUI = true;
        frameSettings.thirdPersonView = view;
        mc.renderViewEntity = anchor;
        // ThrowOrbit aligns the body with the caster. Pose only the rendered
        // head relative to that body, independent of the mouse and original yaw.
        if (caster.holdingForHakai() && caster.gripPartner() == viewer) {
            headYaw = viewer.rotationYawHead;
            previousHeadYaw = viewer.prevRotationYawHead;
            viewer.rotationYawHead = viewer.renderYawOffset - 38 * side;
            viewer.prevRotationYawHead = viewer.prevRenderYawOffset - 38 * side;
            posingHead = true;
        }
    }

    private void restoreDistance() {
        if (frameRenderer == null) return;
        try {
            distance.setFloat(frameRenderer, originalDistance);
            previous.setFloat(frameRenderer, previousDistance);
        } catch (IllegalAccessException | RuntimeException unavailable) {
            distance = null;
        }
        frameRenderer = null;
    }

    private void restoreFrame() {
        if (frameSettings == null) return;
        if (posingHead) {
            viewer.rotationYawHead = headYaw;
            viewer.prevRotationYawHead = previousHeadYaw;
            posingHead = false;
        }
        clearClip();
        camera = playerChest = casterChest = null;
        frameSettings.thirdPersonView = originalView;
        frameSettings.hideGUI = originalHudHidden;
        frameSettings = null;
        restoreDistance();
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.renderViewEntity == anchor) {
            mc.renderViewEntity = mc.thePlayer;
            // Vanilla picked from the temporary viewpoint during renderWorld.
            if (mc.theWorld == world && mc.thePlayer == viewer && mc.playerController != null && mc.entityRenderer != null)
                mc.entityRenderer.getMouseOver(partial);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void clearSightline(RenderLivingEvent.Pre event) {
        if (camera == null || event.entity == viewer || event.entity == caster || event.entity.worldObj != world) return;
        AxisAlignedBB bounds = event.entity.boundingBox.expand(.10, .10, .10);
        if (bounds.calculateIntercept(playerChest, camera) != null || bounds.calculateIntercept(casterChest, camera) != null)
            event.setCanceled(true);
    }

    private void stop() {
        restoreFrame();
        viewer = null;
        caster = null;
        anchor = null;
        side = 0;
        world = null;
        cue = null;
    }

    @SubscribeEvent public void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        PENDING.set(STOP);
    }

    @SubscribeEvent public void unload(WorldEvent.Unload event) {
        if (event.world.isRemote && (world == null || event.world == world)) {
            PENDING.set(null);
            stop();
        }
    }

    @SubscribeEvent public void menu(GuiOpenEvent event) {
        if (event.gui != null) {
            PENDING.set(null);
            stop();
        }
    }

    private double feet(float partial) {
        return viewer.boundingBox.minY + (viewer.lastTickPosY - viewer.posY) * (1 - partial);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void before(RenderPlayerEvent.Pre event) {
        if (frameSettings == null || event.entityPlayer != viewer || !clipSupported) return;
        if (clipDepth > 0) {
            clipDepth++;
            return;
        }
        float partial = event.partialRenderTick;
        float tick = age + partial;
        if (tick < HakaiDissolve.START - 1.4F) return;
        try {
            // ThrowOrbit has already lifted and tilted the whole player. Generate
            // coordinates in that frame, before individual model parts rotate.
            double dx = casterChest.xCoord - playerChest.xCoord, dz = casterChest.zCoord - playerChest.zCoord;
            double gap = Math.max(.01, Math.hypot(dx, dz));
            double x = playerChest.xCoord - RenderManager.renderPosX;
            double y = feet(partial) - RenderManager.renderPosY;
            double z = playerChest.zCoord - RenderManager.renderPosZ;
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_TRANSFORM_BIT);
            clipDepth = 1;
            boolean masked = dissolve.apply(tick, x, y, z, dx/gap, dz/gap, viewer.width, viewer.height);
            // The main mask reaches the crown before it reaches the boots.
            // Clear tall headgear afterwards. A busy texture unit or external
            // shader can still use an oblique wipe from the caster's side.
            if (masked && tick < 24 || GL11.glGetInteger(GL11.GL_MAX_CLIP_PLANES) < 1
                    || GL11.glIsEnabled(GL11.GL_CLIP_PLANE0)) return;
            double limit = masked ? 1.5 - (tick - 24) * .19 : 1.65 - (tick - 14) * .135;
            double slope = masked ? 0 : 1.30;
            plane.clear();
            plane.put(-slope * dx/gap).put(-1).put(-slope * dz/gap)
                    .put(y + limit * viewer.height + slope * (x*dx + z*dz)/gap);
            plane.flip();
            GL11.glClipPlane(GL11.GL_CLIP_PLANE0, plane);
            GL11.glEnable(GL11.GL_CLIP_PLANE0);
        } catch (RuntimeException | LinkageError unsupported) {
            clipSupported = false;
            clearClip();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void after(RenderPlayerEvent.Post event) {
        if (event.entityPlayer != viewer) return;
        if (clipDepth > 1) clipDepth--;
        else clearClip();
    }

    private void clearClip() {
        if (clipDepth == 0) return;
        GL11.glPopAttrib();
        clipDepth = 0;
    }

    @SubscribeEvent
    public void draw(RenderWorldLastEvent event) {
        clearClip();
        if (frameSettings == null || cue == null || !viewer.isEntityAlive()) return;
        float partial = event.partialTicks;
        float t = (age + partial) / cue.ticks;
        RenderManager camera = RenderManager.instance;
        double x = viewer.lastTickPosX + (viewer.posX - viewer.lastTickPosX) * partial;
        double y = feet(partial);
        double z = viewer.lastTickPosZ + (viewer.posZ - viewer.lastTickPosZ) * partial;
        try (KiRenderState ignored = new KiRenderState()) {
            vignette(t);
            GL11.glTranslated(x - camera.viewerPosX, y + caster.hakaiLift(partial) - camera.viewerPosY, z - camera.viewerPosZ);
            float glow = KiOrbCard.smooth(.32F, .46F, t) * (1 - KiOrbCard.smooth(.50F, .65F, t));
            float flash = KiOrbCard.smooth(.36F, .45F, t) * (1 - KiOrbCard.smooth(.47F, .59F, t));
            double dx = casterChest.xCoord - playerChest.xCoord, dz = casterChest.zCoord - playerChest.zCoord;
            double gap = Math.max(.01, Math.hypot(dx, dz));
            double ax = dx/gap, az = dz/gap, yaw = Math.toRadians(camera.playerViewY);
            double frontX = viewer.width * (ax * HakaiDissolve.CONTACT + Math.sin(yaw) * .24);
            double frontZ = viewer.width * (az * HakaiDissolve.CONTACT - Math.cos(yaw) * .24);
            double chest = viewer.height * HakaiDissolve.COLLAR;
            light(0, chest, 0, viewer.width * .85F, viewer.height * .45F, .64F, .10F, .39F * glow);
            light(frontX, chest, frontZ, .26F, .38F, .69F, .14F, .74F * flash);
            light(frontX, chest, frontZ, .20F, .053F, 1, .84F, .92F * flash);
            double lift = caster.hakaiLift(partial);
            GL11.glTranslated(0, chest, 0);
            GL11.glRotated(38 * lift, -az, 0, ax);
            GL11.glTranslated(0, -chest, 0);
            float tick = age + partial;
            float elapsed = tick - HakaiDissolve.START;
            // Follow the two edges with separate soft glints. The upper one
            // dies as soon as it passes the crown; the lower one reaches the feet.
            double toward = Math.max(0, HakaiDissolve.CONTACT - elapsed * .07);
            double fx = viewer.width * (ax*toward + Math.sin(yaw) * .57);
            double fz = viewer.width * (az*toward - Math.cos(yaw) * .57);
            float start = KiOrbCard.smooth(0, 2.4F, elapsed);
            light(fx, chest + viewer.height * elapsed / 25, fz, viewer.width * .68F, .114F,
                    .79F, .22F, start * .80F * (1 - KiOrbCard.smooth(7.7F, 10, elapsed)));
            light(fx, chest - viewer.height * elapsed / 22, fz, viewer.width * .72F, .14F,
                    .75F, .19F, start * .83F * (1 - KiOrbCard.smooth(13, 15, elapsed)));
            shards(tick, viewer.height, viewer.width, ax, az, yaw);
        }
    }

    private static void light(double x, double y, double z, float width, float height,
                              float red, float green, float alpha) {
        if (alpha < .004F) return;
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, z);
        GL11.glScalef(width, height, width);
        KiLight.draw(0, 0, 0, 1, red, green, 1, alpha);
        GL11.glPopMatrix();
    }

    // Pull the eye toward the subject even against bright sand or a white training room.
    // No framebuffer capture or shaders. The world projection is restored before drawing FX.
    private static void vignette(float t) {
        float amount = KiOrbCard.smooth(0, .37F, t) * (1 - KiOrbCard.smooth(.82F, 1, t));
        if (amount <= 0) return;
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= 48; i++) {
            double a = Math.PI * i / 24;
            double x = Math.cos(a), y = Math.sin(a);
            GL11.glColor4f(.06F, .01F, .14F, 0);
            GL11.glVertex2d(.17 * x, .30 * y);
            GL11.glColor4f(.05F, .01F, .11F, .92F * amount);
            GL11.glVertex2d(1.30 * x, 1.70 * y);
        }
        GL11.glEnd();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
    }

    // Distribute fragments over the captured model. Each one leaves when the
    // same distance field that erases the skin reaches its starting point.
    private static void shards(float tick, float height, float width, double ax, double az, double yaw) {
        if (tick < HakaiDissolve.START - .5F) return;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBegin(GL11.GL_TRIANGLES);
        final int count = 368;
        double rightX = Math.cos(yaw), rightZ = Math.sin(yaw);
        for (int i = 0; i < count; i++) {
            double level = (i + .5) / count;
            double phase = i * 2.399963;
            double normal = Math.cos(phase), tangent = Math.sin(phase);
            double toward = (level > .75 ? .40 : level > .39 ? .27 : .22) * normal;
            double across = (level > .38 && level < .75 ? .54 : .36) * tangent;
            double start = HakaiDissolve.arrival(toward, level) + .45 * Math.sin(phase * 4);
            double age = (tick - start) / Math.min(32 - start, 4.8 + 1.2 * Math.sin(phase * 3));
            if (age <= 0 || age >= 1) continue;
            double drift = age * (.18 + .24 * age) * (1 + .45 * Math.cos(phase * 5));
            double u = width * toward + normal * drift;
            double v = width * across + tangent * drift;
            double x = ax*u - az*v;
            double z = az*u + ax*v;
            double y = height * level + (level - HakaiDissolve.COLLAR) * drift * .63
                    + age * (.24 * age + .10 * Math.sin(phase * 3));
            double size = (i % 5 == 0 ? .033 : .014) * (1 + .53 * Math.sin(phase * 7)) * (1 - age * age);
            float alpha = (float)Math.sin(age * Math.PI);
            GL11.glColor4f(.35F, .015F, .71F, alpha);
            GL11.glVertex3d(x - rightX*size, y - size, z - rightZ*size);
            GL11.glColor4f(1, .72F, 1, alpha);
            GL11.glVertex3d(x, y + size * 1.7, z);
            GL11.glColor4f(.80F, .18F, 1, alpha);
            GL11.glVertex3d(x + rightX*size, y - size * .5, z + rightZ*size);
        }
        GL11.glEnd();
    }
}
