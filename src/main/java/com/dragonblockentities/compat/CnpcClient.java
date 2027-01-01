package com.dragonblockentities.compat;

import com.dragonblockentities.client.DbeGeoRenderer;
import com.dragonblockentities.entity.DbeMobEntity;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import noppes.npcs.client.renderer.RenderNPCInterface;
import noppes.npcs.entity.EntityCustomNpc;
import org.lwjgl.opengl.GL11;

public final class CnpcClient {
    private float partial;
    private final java.util.Map<EntityCustomNpc,String> finishing = new java.util.WeakHashMap<>();
    private final java.util.List<EntityCustomNpc> visible = new java.util.ArrayList<>();
    // Local movement is immediate but vanilla interpolates remote entities several
    // ticks behind. Draw the last confirmed separation for this runner only.
    // Never move the client entity, its hitbox or its ray-trace target.
    private static final java.util.Map<EntityCustomNpc, Offset> chase = new java.util.WeakHashMap<>();
    private static final class Offset {
        CnpcCombat.Frame prev, now;
        int tick;
        boolean kick;
        void accept(CnpcCombat.Frame f, int t, boolean kicking) {
            prev = now == null || !now.key.equals(f.key) || t-tick > 2 || (kicking && !kick) ? f : now;
            kick = kicking;
            now = f;
            tick = t;
        }
    }

    static void register() {
        CnpcClient client = new CnpcClient();
        MinecraftForge.EVENT_BUS.register(client);
        FMLCommonHandler.instance().bus().register(client);
    }

    @SubscribeEvent
    public void transformation(net.minecraftforge.event.entity.living.LivingEvent.LivingUpdateEvent event) {
        if (!(event.entityLiving instanceof EntityCustomNpc) || !event.entityLiving.worldObj.isRemote) return;
        EntityCustomNpc npc = (EntityCustomNpc)event.entityLiving;
        int left = CnpcModels.chargingTicks(npc);
        if (left > 0) com.dragonblockentities.client.FormEffects.charge(npc, left);
    }

    @SubscribeEvent
    public void frame(TickEvent.RenderTickEvent event) {
        // RenderGlobal culls the lagging vanilla box before our render hook.
        // Bypass that check for the local opponent only during a live correction.
        for (EntityCustomNpc npc : visible) npc.ignoreFrustumCheck = false;
        visible.clear();
        if (event.phase != TickEvent.Phase.START) return;
        partial = event.renderTickTime;
        CnpcCombat.Frame next;
        while ((next = CnpcCombat.queue.poll()) != null) apply(next);
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) { chase.clear(); return; }
        java.util.Iterator<java.util.Map.Entry<EntityCustomNpc,Offset>> it = chase.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<EntityCustomNpc,Offset> e = it.next();
            EntityCustomNpc npc = e.getKey();
            Offset o = e.getValue();
            if (npc == null || npc.worldObj != mc.theWorld || npc.isDead || npc.ticksExisted-o.tick > 4
                    || o.now.target != mc.thePlayer.getEntityId()) {
                it.remove();
            } else if (!npc.ignoreFrustumCheck) {
                npc.ignoreFrustumCheck = true;
                visible.add(npc);
            }
        }
    }

    @SubscribeEvent
    public void menu(GuiScreenEvent.DrawScreenEvent.Pre event) {
        // NPC+ calls initGui directly after receiving data and changing model.
        CnpcEditor.update(event.gui, event.mouseX, event.mouseY);
    }

    @SubscribeEvent
    public void afterMenu(GuiScreenEvent.DrawScreenEvent.Post event) {
        CnpcEditor.afterDraw(event.gui);
    }

    // GuiInventory sets only the current body yaw and pitch, and renders
    // with a fixed partial of 1. Our proxy animates at the world frame rate.
    // Pin both ends of the gaze interpolation for this draw only.
    private static final class IconFacing {
        private final float yaw, prevYaw, pitch, prevPitch, body, prevBody, head, prevHead;

        IconFacing(DbeMobEntity m) {
            yaw = m.rotationYaw; prevYaw = m.prevRotationYaw;
            pitch = m.rotationPitch; prevPitch = m.prevRotationPitch;
            body = m.renderYawOffset; prevBody = m.prevRenderYawOffset;
            head = m.rotationYawHead; prevHead = m.prevRotationYawHead;
        }

        void restore(DbeMobEntity m) {
            m.rotationYaw = yaw; m.prevRotationYaw = prevYaw;
            m.rotationPitch = pitch; m.prevRotationPitch = prevPitch;
            m.renderYawOffset = body; m.prevRenderYawOffset = prevBody;
            m.rotationYawHead = head; m.prevRotationYawHead = prevHead;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void render(RenderLivingEvent.Pre event) {
        if (!(event.entity instanceof EntityCustomNpc) || !(event.renderer instanceof RenderNPCInterface)) return;
        EntityCustomNpc npc = (EntityCustomNpc)event.entity;
        DbeMobEntity mob = CnpcModels.model(npc);
        if (mob == null) return;
        Render render = RenderManager.instance.getEntityRenderObject(mob);
        if (render == null || render == event.renderer) return;
        event.setCanceled(true);
        if (npc.isInvisibleToPlayer(Minecraft.getMinecraft().thePlayer)) return;
        mob.ticksExisted = npc.ticksExisted;
        mob.setIdleDisabled(!CnpcModels.idleEnabled(npc));
        mob.setHostAttacking(npc.isAttacking());
        mob.setHealth(mob.getMaxHealth()*npc.getHealth()/Math.max(1F,npc.getMaxHealth()));
        mob.forms.previewWindup((int)Math.max(0L,npc.modelData.extra.getLong("DbeUntil")-npc.worldObj.getTotalWorldTime()),
                npc.modelData.extra.getString("DbeNext"));
        // NPC+ replaces the display entity on commit. Match the pending target
        // on the owning NPC, including chains with no pause between stages.
        if (mob.forms.friezaLine() && npc.modelData.extra.hasKey("DbeNext")) {
            if (mob.forms.returningToBase()) finishing.remove(npc);
            else if (mob.forms.remaining()>0) finishing.put(npc,npc.modelData.extra.getString("DbeNext"));
        } else if (mob.forms.key().equals(finishing.remove(npc))) {
            mob.forms.previewFinish();
        }
        String expression = npc.modelData.extra.getString("DbeExpression");
        net.minecraft.client.gui.GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        if (expression.isEmpty() && screen instanceof noppes.npcs.client.gui.player.GuiDialogInteract
                && ((noppes.npcs.client.gui.player.GuiDialogInteract)screen).npc == npc)
            expression = "talk";
        if (!expression.equals(mob.getEntityData().getString("DbeExpression")))
            mob.getEntityData().setString("DbeExpression", expression);
        mob.setPosition(npc.posX, npc.posY, npc.posZ);
        mob.prevPosX = npc.prevPosX;
        mob.prevPosY = npc.prevPosY;
        mob.prevPosZ = npc.prevPosZ;
        boolean icon = DbeGeoRenderer.hudIcon(event.x, event.y, event.z);
        if (!icon) {
            mob.prevRotationYaw = npc.prevRotationYaw;
            mob.rotationYaw = npc.rotationYaw;
            mob.prevRotationPitch = npc.prevRotationPitch;
            mob.rotationPitch = npc.rotationPitch;
            mob.prevRenderYawOffset = npc.prevRenderYawOffset;
            mob.renderYawOffset = npc.renderYawOffset;
            mob.prevRotationYawHead = npc.prevRotationYawHead;
            mob.rotationYawHead = npc.rotationYawHead;
        }
        mob.limbSwing = npc.limbSwing;
        mob.prevLimbSwingAmount = npc.prevLimbSwingAmount;
        mob.limbSwingAmount = npc.limbSwingAmount;
        mob.onGround = npc.onGround;
        mob.hurtTime = npc.hurtTime;
        mob.deathTime = npc.deathTime;
        mob.swingProgress = npc.swingProgress;
        mob.prevSwingProgress = npc.prevSwingProgress;
        mob.isSwingInProgress = npc.isSwingInProgress;
        double x = event.x, y = event.y, z = event.z;
        Offset o = icon ? null : chase.get(npc);
        if (o != null && !o.now.key.equals(mob.getProfile().registryName)) {
            chase.remove(npc);
            o = null;
        }
        Entity player = Minecraft.getMinecraft().thePlayer;
        if (o != null && player != null && o.now.target == player.getEntityId()) {
            int age = npc.ticksExisted-o.tick;
            if (age >= 0 && age <= 4) {
                if (o.kick && mob.flyingPose() && "vanish_kick".equals(mob.getCurrentAction())
                        && o.now.dx*o.now.dx + o.now.dz*o.now.dz > .01) {
                    // Don't blend the pre-blink facing through the sweep's hip turn.
                    float bearing = (float)Math.toDegrees(Math.atan2(o.now.dx, -o.now.dz));
                    mob.prevRenderYawOffset = mob.renderYawOffset = bearing;
                    mob.prevRotationYaw = mob.rotationYaw = bearing;
                    mob.prevRotationYawHead = mob.rotationYawHead = bearing;
                }
                float alpha = Math.min(1,age+partial);
                float blend = age <= 1 ? 1 : (5-age-partial)/3f;
                double px = player.lastTickPosX+(player.posX-player.lastTickPosX)*partial;
                double py = player.lastTickPosY+(player.posY-player.lastTickPosY)*partial-player.yOffset;
                double pz = player.lastTickPosZ+(player.posZ-player.lastTickPosZ)*partial;
                double cx = px+o.prev.dx+(o.now.dx-o.prev.dx)*alpha - RenderManager.renderPosX;
                // Ground fighters follow their own jumps and knockback, never the local player's ascent.
                double cy = mob.hasFlightAbility()
                        ? py+o.prev.dy+(o.now.dy-o.prev.dy)*alpha - RenderManager.renderPosY : y;
                double cz = pz+o.prev.dz+(o.now.dz-o.prev.dz)*alpha - RenderManager.renderPosZ;
                if (Math.abs(cx-x)+Math.abs(cy-y)+Math.abs(cz-z) < 24) {
                    x += (cx-x)*blend; y += (cy-y)*blend; z += (cz-z)*blend;
                }
            } else chase.remove(npc);
        }
        com.dragonblockentities.client.FlightTrack path = null;
        if (!icon && o == null) {
            path = com.dragonblockentities.client.FlightTrack.display(npc, mob, x,y,z,partial);
            if (path != null) { x=path.x; y=path.y; z=path.z; }
        }
        float size = npc.display.modelSize / 5f;
        IconFacing saved = icon ? new IconFacing(mob) : null;
        GL11.glPushMatrix();
        try {
            if (icon) {
                mob.rotationYaw = mob.prevRotationYaw = npc.rotationYaw;
                mob.rotationPitch = mob.prevRotationPitch = npc.rotationPitch;
                mob.rotationYawHead = mob.prevRotationYawHead = npc.rotationYawHead;
                // NPC+ standing rules may already have overwritten the GUI's
                // body angle. GuiInventory sets it to half the head turn.
                mob.renderYawOffset = mob.prevRenderYawOffset = npc.rotationYaw * .5F;
            }
            GL11.glTranslated(x, y, z);
            GL11.glScalef(size * npc.scaleX, size * npc.scaleY, size * npc.scaleZ);
            GL11.glTranslated(-event.x, -event.y, -event.z);
            if (render instanceof DbeGeoRenderer) {
                ((DbeGeoRenderer<?>)render).renderBody(mob, event.x, event.y, event.z, mob.rotationYaw, partial, path);
            } else render.doRender(mob, event.x, event.y, event.z, mob.rotationYaw, partial);
            if (!icon && mob.isActionLocked() && "ki_absorb".equals(mob.getCurrentAction()))
                com.dragonblockentities.client.DbeChargeRenderer.transferIntake(mob,npc,
                        size*npc.scaleX,size*npc.scaleY,size*npc.scaleZ,x-event.x,y-event.y,z-event.z);
        } finally {
            if (saved != null) saved.restore(mob);
            GL11.glPopMatrix();
        }
        // DBE hitboxes end below the tips of the hair. Keep the NPC's labels above the visual head.
        double nameY = y + .26 * size * npc.scaleY * mob.height;
        if (!icon) ((RenderNPCInterface)event.renderer).passSpecialRender(npc, x, nameY, z);
        // DBC draws its lock-on health bar from the host's Post event.
        if (!icon) com.dragonblockentities.client.KiSenseHealth.postHost(
            new RenderLivingEvent.Post(npc, event.renderer, x, y, z));
    }

    static void apply(CnpcCombat.Frame frame) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.theWorld.provider.dimensionId != frame.dimension) return;
        Entity entity = mc.theWorld.getEntityByID(frame.id);
        if (!(entity instanceof EntityCustomNpc)) return;
        DbeMobEntity mob = CnpcModels.model((EntityCustomNpc)entity);
        if (mob != null && mob.getProfile().registryName.equals(frame.key)) {
            mob.applyHostFrame(frame.state);
            CnpcModels.saveOutfit((EntityCustomNpc)entity,mob);
            if (mc.thePlayer != null && frame.target == mc.thePlayer.getEntityId()) {
                chase.computeIfAbsent((EntityCustomNpc)entity, ignored -> new Offset())
                    .accept(frame, entity.ticksExisted, mob.isActionLocked() && "vanish_kick".equals(mob.getCurrentAction()));
            } else chase.remove(entity); // Explicit stop or a different target. Never follow the old player.
        }
    }
}
