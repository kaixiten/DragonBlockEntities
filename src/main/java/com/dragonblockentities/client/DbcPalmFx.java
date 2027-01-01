package com.dragonblockentities.client;

import JinRyuu.JRMCore.JRMCoreH;
import JinRyuu.JRMCore.client.config.jrmc.JGConfigClientSettings;
import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import JinRyuu.JRMCore.entity.EntityEng;
import JinRyuu.JRMCore.entity.EntityJRMCexpl;
import JinRyuu.JRMCore.entity.RenderJRMCexpl;
import JinRyuu.JRMCore.entity.RenderEnergyAttackKi;
import JinRyuu.JRMCore.entity.RenderEnergyAttackKiCharge;
import com.dragonblockentities.skill.SkillRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.opengl.GL11;

/** Client visuals only. DBC owns charge, release, trajectory, and damage. */
public final class DbcPalmFx extends Render {
    private static java.util.function.BiFunction<EntityPlayer,Float,double[]> hands;

    /** Optional animated hand anchor supplied by the player combat renderer. */
    public static void bindHands(java.util.function.BiFunction<EntityPlayer,Float,double[]> provider) {
        hands = provider;
    }
    private static java.util.function.BiFunction<EntityPlayer,Float,Vec3[]> splitHands;

    public static void bindSplitHands(java.util.function.BiFunction<EntityPlayer,Float,Vec3[]> provider) {
        splitHands = provider;
    }

    private final KiWaveFx wave = new KiWaveFx();
    private final KiStream stream = new KiStream();
    private final KiWaveExit exit = new KiWaveExit();
    private final KiSpecialBeamCharge special = new KiSpecialBeamCharge();
    // Remember the last rendered position in world space. A DBC projectile can
    // first arrive several blocks away from the palm, especially for discs.
    private static final class Windup {
        double x, y, z;
        float radius, fraction, light, launched;
        int tick, type, chargeId, color;
    }
    private final WeakHashMap<EntityPlayer, Windup> raised = new WeakHashMap<>();
    private final WeakHashMap<EntityEnergyAtt, Windup> thrown = new WeakHashMap<>();
    private final WeakHashMap<EntityEnergyAtt, Vec3> released = new WeakHashMap<>();
    private Render chargeRenderer, beamRenderer, explosionRenderer;
    private final WeakHashMap<EntityEnergyAtt, KiOrbTrail> trails = new WeakHashMap<>();
    private KiPalette lastLight;
    private int lastOwner, lastTick;
    private float lastPartial, lastRadius, lastPower;

    // Wait for Forge to finish building the render map. Leave other mods' renderers alone.
    @SubscribeEvent
    public void install(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || Minecraft.getMinecraft().theWorld == null) return;
        FMLCommonHandler.instance().bus().unregister(this);
        RenderManager manager = RenderManager.instance;
        chargeRenderer = manager.entityRenderMap.get(EntityEng.class);
        beamRenderer = manager.entityRenderMap.get(EntityEnergyAtt.class);
        explosionRenderer = manager.entityRenderMap.get(EntityJRMCexpl.class);
        setRenderManager(manager);
        MinecraftForge.EVENT_BUS.register(this);
        if (chargeRenderer != null && chargeRenderer.getClass() == RenderEnergyAttackKiCharge.class)
            manager.entityRenderMap.put(EntityEng.class, this);
        if (explosionRenderer != null && explosionRenderer.getClass() == RenderJRMCexpl.class)
            manager.entityRenderMap.put(EntityJRMCexpl.class, this);
        if (beamRenderer != null && beamRenderer.getClass() == RenderEnergyAttackKi.class) {
            manager.entityRenderMap.put(EntityEnergyAtt.class, this);
        }
    }

    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
        if (entity instanceof EntityJRMCexpl) {
            EntityJRMCexpl boom = (EntityJRMCexpl)entity;
            if (boom.type == 1 || boom.type == 2 || boom.type == 10) {
                if (!JGConfigClientSettings.CLIENT_DA7) return;
                float radius = Math.min(36, Math.max(.55F, boom.explsiz));
                float duration = Math.min(36, 11 + radius * 3);
                float age = boom.ticksExisted + partial;
                if (age >= duration) return;
                try (KiRenderState ignored = new KiRenderState()) {
                    GL11.glTranslated(x, y, z);
                    int rim = boom.type == 10 ? 0xaa54ff : boom.type == 1 ? 0xff8238 : 0xffb64b;
                    KiExplosionFx.draw(radius, age, duration, 0xfff1c0, rim, true, boom.getEntityId());
                }
            } else explosionRenderer.doRender(entity, x, y, z, yaw, partial);
        } else if (entity instanceof EntityEng) {
            EntityEng e = (EntityEng)entity;
            if (e.user != null && e.getType() >= 0 && e.getType() <= 8) charge(e, partial);
            else chargeRenderer.doRender(entity, x, y, z, yaw, partial);
        } else {
            EntityEnergyAtt e = (EntityEnergyAtt)entity;
            if (e.getType() < 0 || e.getType() > 8 || e.getShrink() != 0 || !(e.shootingEntity instanceof EntityPlayer)) {
                beamRenderer.doRender(entity, x, y, z, yaw, partial);
            } else if (e.isWave() || e.isSpiral() || e.isLaser()) {
                launch(e, x, y, z, partial);
            } else if (!(e.isDisk() || e.isLargeBlast()) || !throwShot(e, x, y, z, partial)) {
                projectile(e, x, y, z, partial);
            }
        }
    }

    private void projectile(EntityEnergyAtt e, double x, double y, double z, float partial) {
        float light = JGConfigClientSettings.CLIENT_Ki_Visibility * .1F;
        float scale = JGConfigClientSettings.CLIENT_Ki_Scale * .1F;
        if (scale <= 0 || light <= 0) return;
        float age = e.ticksExisted + partial;
        KiPalette colors = palette(e.getCol(), e.getCol2(), e.destroyer, light);
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
            if (e.isShield() || e.isExplosion()) {
                field(Math.max(.4f, e.getSize() * .5f) * scale, colors, age, e.isExplosion());
                return;
            }
            float radius = scale * MathHelper.clamp_float(e.width * .48F,
                    e.isBarrage() ? .12f : .24f, e.isLargeBlast() ? 6 : e.isBarrage() ? .37f : 1.65f);
            KiOrbTrail trail = trails.computeIfAbsent(e, key -> new KiOrbTrail());
            trail.observe(e.ticksExisted, false, e.posX, e.posY, e.posZ);
            stream.begin(ActiveRenderInfo.objectX - x, ActiveRenderInfo.objectY - y, ActiveRenderInfo.objectZ - z);
            trail.append(stream, x + RenderManager.renderPosX, y + RenderManager.renderPosY, z + RenderManager.renderPosZ, radius);
            stream.draw(KiStream.Kind.COMET, colors, radius, 0, age, light, false);
            KiOrbCard.drawRound(radius, colors, 0);
            if (e.isLargeBlast()) gather(colors, radius, .74f, age);
        }
    }

    // The user remains visible through the shell. Radial attacks pulse out from the
    // centre, shields keep a stable rim and rotating intersecting meridians.
    private static void field(float r, KiPalette colors, float age, boolean burst) {
        float[] glow = colors.glow;
        float power = colors.innerAlpha;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        KiSphere.draw(r, glow[0], glow[1], glow[2], power * (burst ? .18f : .09f));
        for (int i = 0; i < 3; i++) {
            float phase = (age * .06f + i / 3f) % 1;
            float radius = r * (burst ? .25f + .75f * phase : 1);
            GL11.glPushMatrix();
            GL11.glRotatef(age * 2 + i * 60, 0, 1, 0);
            GL11.glRotatef(burst ? i * 13 - 13 : 64, 1, 0, 0);
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int j = 0; j <= 48; j++) {
                double u = Math.cos(j * Math.PI / 24) * radius, v = Math.sin(j * Math.PI / 24) * radius;
                GL11.glColor4f(glow[0], glow[1], glow[2], 0);
                GL11.glVertex3d(u * .91, 0, v * .91);
                GL11.glColor4f(glow[0], glow[1], glow[2], power * (burst ? 1 - phase : .72f));
                GL11.glVertex3d(u, 0, v);
            }
            GL11.glEnd();
            GL11.glPopMatrix();
        }
    }

    private static boolean firstPerson(EntityPlayer p) {
        Minecraft mc = Minecraft.getMinecraft();
        return p == mc.renderViewEntity && mc.gameSettings.thirdPersonView == 0;
    }

    private static boolean spirit(EntityEng e) {
        return e.isLargeBlast() && e.getPartid() == 1;
    }

    private static void blade(float radius, KiPalette colors, float age) {
        GL11.glRotatef(age * 28, 0, 1, 0);
        KiDiscFx.draw(radius, .07F, colors, 1, age);
    }

    private boolean throwShot(EntityEnergyAtt e, double x, double y, double z, float partial) {
        EntityPlayer player = (EntityPlayer)e.shootingEntity;
        Windup from = thrown.get(e);
        if (from == null && e.ticksExisted <= 2) {
            Windup previous = raised.get(player);
            if (previous != null && previous.type == e.getType() && player.ticksExisted - previous.tick <= 6) {
                from = raised.remove(player);
                from.launched = e.ticksExisted + partial;
                thrown.put(e, from);
            }
        }
        // Other large blasts (e.g. Death Ball) must keep their own visuals.
        if (from == null && !e.isDisk()) return false;
        if (!e.isDisk()) {
            // Forge can send the replacement spawn a tick before the vanilla destroy packet.
            for (Object o : e.worldObj.getEntitiesWithinAABB(
                    com.dragonblockentities.entity.DbeKiBlast.class, e.boundingBox.expand(7, 7, 7))) {
                com.dragonblockentities.entity.DbeKiBlast orb = (com.dragonblockentities.entity.DbeKiBlast)o;
                if (orb.inClash() && orb.ownerLiving() == player && orb.isSpirit()) return true;
            }
        }
        float light = JGConfigClientSettings.CLIENT_Ki_Visibility * .1F;
        float scale = JGConfigClientSettings.CLIENT_Ki_Scale * .1F;
        if (light <= 0 || scale <= 0) return true;
        float age = e.ticksExisted + partial;
        float radius = e.isDisk() ? Math.max(.28F, Math.min(1.25F, e.width * .27F)) : from.radius;
        radius *= scale;
        if (!e.isDisk() && Math.abs(e.motionY) < .15) {
            // DBC launches from chest level. Keep the visible lower rim clear of the casting floor.
            y += Math.max(0, radius - .68F);
        }
        if (from != null && age - from.launched < 2.4F && !firstPerson(player)) {
            double t = KiOrbCard.smooth(0, 2.4F, age - from.launched);
            x += (from.x - RenderManager.renderPosX - x) * (1 - t);
            y += (from.y - RenderManager.renderPosY - y) * (1 - t);
            z += (from.z - RenderManager.renderPosZ - z) * (1 - t);
            radius += (from.radius - radius) * (1 - t);
        }
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(x, y, z);
            if (e.isDisk()) blade(radius, palette(e.getCol(), light), age);
            else KiSpiritBombFx.draw(radius, age, light);
        }
        return true;
    }

    // EntityEng's own position is tick-snapped. Use the interpolated player and
    // ModelBipedBody's two-arm pitch limit for both the orb and beam base.
    private static Vec3 palm(EntityPlayer p, float partial, boolean both, boolean first) {
        float yaw = p.prevRotationYawHead + MathHelper.wrapAngleTo180_float(p.rotationYawHead - p.prevRotationYawHead) * partial;
        double a = Math.toRadians(yaw);
        double pitch = Math.toRadians(p.prevRotationPitch + (p.rotationPitch - p.prevRotationPitch) * partial);
        if (both && !first) pitch = Math.max(-.5, Math.min(.5, pitch));
        double size = first ? 1 : p.height / 1.8;
        double reach = (first ? 1.06 : both ? .79 : .78) * size;
        double side = both ? 0 : .22 * size;
        double drop = first ? .34 : 0;
        double fwd = Math.cos(pitch) * reach - Math.sin(pitch) * drop;
        double x = p.lastTickPosX + (p.posX - p.lastTickPosX) * partial - RenderManager.renderPosX;
        double y = p.lastTickPosY + (p.posY - p.lastTickPosY) * partial - RenderManager.renderPosY;
        double z = p.lastTickPosZ + (p.posZ - p.lastTickPosZ) * partial - RenderManager.renderPosZ;
        if (first) {
            // JBRA shifts the eye independently of posY when the model changes size.
            x = ActiveRenderInfo.objectX;
            y = ActiveRenderInfo.objectY;
            z = ActiveRenderInfo.objectZ;
        }
        double base = first ? 0 : p.height * .742 - p.yOffset - (p.isSneaking() ? .13 * size : 0);
        if (!first && hands != null) {
            double[] point = hands.apply(p, partial);
            if (point != null) {
                float body = p.prevRenderYawOffset + MathHelper.wrapAngleTo180_float(p.renderYawOffset - p.prevRenderYawOffset) * partial;
                a = Math.toRadians(body);
                fwd = point[2];
                side = point[0];
                base = point[1] - p.yOffset - (p.isSneaking() ? .13 * size : 0);
                pitch = 0;
            }
        }
        return Vec3.createVectorHelper(x - Math.sin(a) * fwd - Math.cos(a) * side,
            y + base - Math.sin(pitch) * reach - Math.cos(pitch) * drop, z + Math.cos(a) * fwd - Math.sin(a) * side);
    }

    private static KiPalette palette(int index, float light) {
        int rgb = index > 0 && index < JRMCoreH.techCol.length ? JRMCoreH.techCol[index] : 0x50cbff;
        return new KiPalette(0xffffff, rgb, true, light, light);
    }

    private static KiPalette palette(int index, int secondary, boolean destroyer, float light) {
        if (destroyer) return new KiPalette(0xe7c1ff, 0x9a36ff, true, light, light);
        if (secondary < 0 || secondary >= JRMCoreH.techCol3.length) return palette(index, light);
        int primary = index >= 0 && index < JRMCoreH.techCol.length ? JRMCoreH.techCol[index] : 0xffffff;
        return new KiPalette(primary, JRMCoreH.techCol3[secondary], true, light, light);
    }

    private void charge(EntityEng e, float partial) {
        float light = JGConfigClientSettings.CLIENT_Ki_Charge_Visibility * .1F;
        float scale = JGConfigClientSettings.CLIENT_Ki_Charge_Scale * .1F;
        if (light <= 0 || scale <= 0) return;
        boolean first = firstPerson(e.user);
        float age = e.ticksExisted + partial;
        // Remote players send the charge entity, but not their private charge meter.
        float fraction = e.user == Minecraft.getMinecraft().thePlayer
            ? Math.min(1, Math.max(0, JRMCoreH.cast) * .01F) : Math.min(1, age / 100);
        float power = (float)Math.sqrt(fraction);
        float progress = (.14F + .86F * power) * KiOrbCard.smooth(0, 5, age);
        float radius = Math.max(.26F, Math.min(.56F, .26F + e.getSize() * .095F))
            * scale * (.68F + .32F * power) * (first ? .39F : 1);
        Vec3 h = palm(e.user, partial, e.isWave(), first);
        KiPalette colors = palette(e.getColor(), e.getColor2(), e.destroyer, light);
        if (e.isShield() || e.isExplosion()) {
            EntityPlayer p = e.user;
            try (KiRenderState ignored = new KiRenderState()) {
                GL11.glTranslated(p.lastTickPosX + (p.posX - p.lastTickPosX) * partial - RenderManager.renderPosX,
                    p.lastTickPosY + (p.posY - p.lastTickPosY) * partial - p.yOffset + p.height * .5 - RenderManager.renderPosY,
                    p.lastTickPosZ + (p.posZ - p.lastTickPosZ) * partial - RenderManager.renderPosZ);
                field(e.getSize() * scale * (.16f + .34f * progress), colors, age, e.isExplosion());
            }
            return;
        }
        if (e.isLargeBlast() && !spirit(e)) radius *= 1.56f;
        if (spirit(e) || e.isDisk()) {
            Windup point = raised.computeIfAbsent(e.user, key -> new Windup());
            if (point.chargeId != e.getEntityId()) {
                point.chargeId = e.getEntityId();
                point.fraction = 0;
            }
            // The client resets its meter on key-up before the entity despawns.
            point.fraction = Math.max(point.fraction, fraction);
            power = (float)Math.sqrt(point.fraction);
            float swell = KiOrbCard.smooth(0, 7, age);
            if (spirit(e)) {
                radius = (.18F + 2.42F * power) * scale * swell;
                h.xCoord = e.user.lastTickPosX + (e.user.posX - e.user.lastTickPosX) * partial - RenderManager.renderPosX;
                h.zCoord = e.user.lastTickPosZ + (e.user.posZ - e.user.lastTickPosZ) * partial - RenderManager.renderPosZ;
                h.yCoord = e.user.lastTickPosY + (e.user.posY - e.user.lastTickPosY) * partial - RenderManager.renderPosY
                    - e.user.yOffset + e.user.height * 1.43F + radius;
            } else {
                radius = (.21F + .86F * power) * scale * swell * (first ? .4F : 1);
                if (!first) h.yCoord += .34F * e.user.height / 1.8F;
            }
            point.x = h.xCoord + RenderManager.renderPosX;
            point.y = h.yCoord + RenderManager.renderPosY;
            point.z = h.zCoord + RenderManager.renderPosZ;
            point.radius = radius;
            point.type = e.getType();
            point.tick = e.user.ticksExisted;
            point.light = light;
            point.color = e.getColor();
            try (KiRenderState ignored = new KiRenderState()) {
                GL11.glTranslated(h.xCoord, h.yCoord, h.zCoord);
                if (e.isDisk()) blade(radius, colors, age);
                else {
                    KiSpiritBombFx.draw(radius, age, light);
                    DbeSpiritMoteRenderer.renderSpiritStream(age, 6, light * swell, radius);
                }
            }
            return;
        }
        // Two lights are a single charge. Keep its damage, launch and first-person view unchanged.
        if (e.isWave() && !first && splitHands != null) {
            Vec3[] tips = splitHands.apply(e.user, partial);
            if (tips != null) {
                for (Vec3 tip : tips) try (KiRenderState ignored = new KiRenderState()) {
                    GL11.glTranslated(tip.xCoord, tip.yCoord, tip.zCoord);
                    wave.charge(colors, radius * .68F, progress, age, 1, SkillRegistry.KI_WAVE.id);
                    if (progress > .1F) gather(colors, radius * .68F, progress, age);
                }
                return;
            }
        }
        if (e.isWave() && e.user == Minecraft.getMinecraft().thePlayer) {
            lastLight = colors;
            lastOwner = e.user.getEntityId();
            lastTick = e.user.ticksExisted;
            lastPartial = partial;
            lastRadius = radius;
            lastPower = progress;
        }
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(h.xCoord, h.yCoord, h.zCoord);
            if (e.isSpiral()) {
                special.draw(.19F * scale * progress * (first ? .6F : 1), progress, age, e.getEntityId(), light);
                return;
            } else if (e.isWave()) {
                wave.charge(colors, radius, progress, age, first ? .55F : 1, SkillRegistry.KI_WAVE.id);
            } else {
                KiOrbCard.drawRound(radius * .78F * progress, colors, progress);
            }
            if (progress > .1F) gather(colors, radius, progress, age);
        }
    }

    // The local charge disappears before the server's projectile arrives. Leave
    // only a short fading palm light, never a predicted projectile or damage.
    @SubscribeEvent
    public void afterglow(RenderWorldLastEvent event) {
        // The local charge can disappear a tick before the projectile reaches
        // the client. Preserve its last world-space position until the handoff.
        EntityPlayer local = Minecraft.getMinecraft().thePlayer;
        Windup point = raised.get(local);
        if (local != null && point != null && !local.isDead && !firstPerson(local)) {
            float gap = local.ticksExisted - point.tick + event.partialTicks;
            if (gap >= 1 && gap < 3) {
                float fade = 1 - KiOrbCard.smooth(2, 3, gap);
                try (KiRenderState ignored = new KiRenderState()) {
                    GL11.glTranslated(point.x - RenderManager.renderPosX, point.y - RenderManager.renderPosY,
                        point.z - RenderManager.renderPosZ);
                    if (point.type == 2) blade(point.radius * fade, palette(point.color, point.light), gap);
                    else KiSpiritBombFx.draw(point.radius * fade, gap, point.light);
                }
            }
        }
        if (lastLight == null) return;
        EntityPlayer p = Minecraft.getMinecraft().thePlayer;
        if (p == null || p.isDead || p.getEntityId() != lastOwner || p.getHeldItem() != null) {
            lastLight = null;
            return;
        }
        float elapsed = (p.ticksExisted - lastTick) + (event.partialTicks - lastPartial);
        if (elapsed < 0 || elapsed >= 3) {
            lastLight = null;
            return;
        }
        if (elapsed == 0) return;
        float fade = 1 - KiOrbCard.smooth(.5F, 3, elapsed);
        Vec3 h = palm(p, event.partialTicks, true, firstPerson(p));
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(h.xCoord, h.yCoord, h.zCoord);
            wave.charge(lastLight, lastRadius * fade, lastPower, p.ticksExisted + event.partialTicks,
                fade, SkillRegistry.KI_WAVE.id);
        }
    }

    // Thin streaks shrink into the centre. Phases use game time, never frame count.
    private static void gather(KiPalette colors, float radius, float progress, float age) {
        KiLight.faceCamera();
        GL11.glScalef(radius, radius, radius);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLES);
        for (int i = 0; i < 15; i++) {
            double t = age * (.045 + (i % 4) * .009) + i * .618;
            double a = i * 2.4 + Math.floor(t) * 1.75;
            t -= Math.floor(t);
            double r = .82 + (1 - t) * (1 - t) * 3.6;
            double u = Math.cos(a), v = Math.sin(a);
            float gain = (float)Math.sin(Math.PI * t) * progress * colors.glowAlpha;
            GL11.glColor4f(colors.glow[0], colors.glow[1], colors.glow[2], 0);
            GL11.glVertex3d(u * (r + .86), v * (r + .86), 0);
            GL11.glColor4f(1, 1, 1, gain);
            GL11.glVertex3d(u * r - v * .032, v * r + u * .032, 0);
            GL11.glVertex3d(u * r + v * .032, v * r - u * .032, 0);
        }
        GL11.glEnd();
    }

    private void launch(EntityEnergyAtt e, double x, double y, double z, float partial) {
        float light = JGConfigClientSettings.CLIENT_Ki_Visibility * .1F;
        float scale = JGConfigClientSettings.CLIENT_Ki_Scale * .1F;
        if (light <= 0 || scale <= 0) return;
        EntityPlayer p = (EntityPlayer)e.shootingEntity;
        if (p == Minecraft.getMinecraft().thePlayer) lastLight = null;
        boolean first = firstPerson(p);
        Vec3 h = palm(p, partial, e.isWave(), first);
        // A non-continuous DBC wave has shooterHolds=false even on its first frame.
        // Freeze the emitting end on release. A late observer only knows DBC's
        // saved origin and must not connect it to the player's new position.
        if (!e.shooterHolds) {
            Vec3 origin = released.get(e);
            if (origin == null) {
                origin = e.ticksExisted <= 2 && p.getDistanceSq(e.strtX(), e.strtY(), e.strtZ()) < 16
                    ? Vec3.createVectorHelper(h.xCoord + RenderManager.renderPosX,
                        h.yCoord + RenderManager.renderPosY, h.zCoord + RenderManager.renderPosZ)
                    : Vec3.createVectorHelper(e.strtX(), e.strtY(), e.strtZ());
                released.put(e, origin);
            }
            h = Vec3.createVectorHelper(origin.xCoord - RenderManager.renderPosX,
                origin.yCoord - RenderManager.renderPosY, origin.zCoord - RenderManager.renderPosZ);
        }
        double dx = x - h.xCoord, dy = y - h.yCoord, dz = z - h.zCoord;
        float length = (float)Math.sqrt(dx * dx + dy * dy + dz * dz);
        // Keep the native shrink pass's input up to date even when replacing its steady-state draw.
        e.dist = e.finalDist = e.getDistance(e.strtX(), e.strtY(), e.strtZ());
        float width = Math.max(.14F, Math.min(.68F, e.width * .34F)) * scale;
        float age = e.ticksExisted + partial;
        KiPalette colors = e.isSpiral() && !e.destroyer
                ? new KiPalette(0xffff00, 0xff00ff, true, light, light)
                : palette(e.getCol(), e.getCol2(), e.destroyer, light);
        try (KiRenderState ignored = new KiRenderState()) {
            GL11.glTranslated(h.xCoord, h.yCoord, h.zCoord);
            if (length < .05F) {
                wave.charge(colors, KiWaveFx.chargeRadius(width, first), 1, age, light, SkillRegistry.KI_WAVE.id);
                return;
            }
            if (e.isLaser() || e.isSpiral()) {
                double cx = ActiveRenderInfo.objectX - h.xCoord, cy = ActiveRenderInfo.objectY - h.yCoord,
                        cz = ActiveRenderInfo.objectZ - h.zCoord;
                float core = e.isSpiral() ? DbeKiWaveRenderer.PLAYER_CANNON_CORE * scale : width * .32f;
                exit.sample(length, core, 20, true);
                if (e.isSpiral() && length > .5f) {
                    for (int side = -1; side <= 1; side += 2) {
                        stream.begin(cx, cy, cz);
                        DbeKiWaveRenderer.spiral(stream, dx, dy, dz, length, side * DbeKiWaveRenderer.PLAYER_CANNON_ORBIT * scale, age, exit);
                        stream.draw(KiStream.Kind.SPIRAL, colors, core * .38F, 0, age, .72F * light, false);
                    }
                }
                stream.begin(cx, cy, cz);
                stream.add(0, 0, 0, 1);
                stream.add(dx, dy, dz, 1);
                stream.draw(KiStream.Kind.LASER, colors, core, 0, age, light, true);
                return;
            }
            exit.sample(length, width, 20, false);
            stream.begin(ActiveRenderInfo.objectX - h.xCoord, ActiveRenderInfo.objectY - h.yCoord,
                ActiveRenderInfo.objectZ - h.zCoord);
            stream.add(0, 0, 0, 1);
            stream.add(dx, dy, dz, 1);
            stream.drawWave(wave, colors, width, width * 3.1F, age, e.shooterHolds || age < 3,
                exit, first, SkillRegistry.KI_WAVE.id);
        }
    }

    @Override protected ResourceLocation getEntityTexture(Entity e) { return null; }
}
