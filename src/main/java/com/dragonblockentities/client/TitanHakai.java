package com.dragonblockentities.client;

import java.nio.DoubleBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.TitanBattle;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.world.WorldEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Render-only counterpart to a destroyer's synchronized grip. Never owns the viewer. */
public final class TitanHakai {
    private static final Map<Integer, Mark> MARKS = new HashMap<>();
    private final DoubleBuffer plane = BufferUtils.createDoubleBuffer(4);
    private HakaiDissolve dissolve;
    private Entity clipped;
    private float partial;
    private boolean clipSupported = true;

    private static final class Mark {
        final DbeMobEntity caster;
        final EntityLivingBase victim;
        final HakaiPattern.Size size;
        final double bearing;
        int released = -1, missing;
        double x,y,z;
        boolean visible, spent;

        Mark(DbeMobEntity caster, EntityLivingBase victim) {
            this.caster = caster;
            this.victim = victim;
            size = HakaiPattern.size(victim.width, victim.height, victim.getEyeHeight());
            bearing = Math.atan2(caster.posX-victim.posX, victim.posZ-caster.posZ);
            move(1);
        }

        void move(float f) {
            x = victim.lastTickPosX + (victim.posX-victim.lastTickPosX)*f;
            y = victim.boundingBox.minY + (victim.lastTickPosY-victim.posY)*(1-f) + size.base;
            z = victim.lastTickPosZ + (victim.posZ-victim.lastTickPosZ)*f;
        }

        boolean holding() {
            return released<0 && !caster.isDead && !victim.isDead && caster.holdingForHakai()
                    && caster.gripPartner()==victim && caster.worldObj==victim.worldObj;
        }
    }

    // Living updates supply identity even when the caster is behind the camera. A reused
    // numeric entity id must never pass an old mask to a different body.
    @SubscribeEvent
    public void observe(LivingEvent.LivingUpdateEvent event) {
        if (!(event.entityLiving instanceof DbeMobEntity)) return;
        DbeMobEntity caster = (DbeMobEntity)event.entityLiving;
        if (!caster.worldObj.isRemote || !caster.holdingForHakai()) return;
        Entity target = caster.gripPartner();
        if (!(target instanceof EntityLivingBase) || target.isDead || !TitanBattle.isTitan(target)) return;
        int id = target.getEntityId();
        Mark old = MARKS.get(id);
        if (old==null || old.victim!=target || old.caster!=caster) {
            if (caster.worldObj.getEntityByID(id)!=target) return;
            retireCopies(caster.worldObj,id,target);
            MARKS.put(id, new Mark(caster, (EntityLivingBase)target));
        }
    }

    // On re-tracking, WorldClient replaces its id mapping even if a Titan has
    // refused setDead(). Its previous object can still draw and tick. Entity
    // equality uses the numeric id, so compare object identity explicitly.
    // Never match by position, display name, or proximity to another target.
    private static void retireCopies(World world, int id, Entity current) {
        for (Object item : world.loadedEntityList) {
            Entity prior=(Entity)item;
            if (prior!=current && prior.worldObj==world && prior.getEntityId()==id
                    && prior.getClass()==current.getClass()) prior.isDead=true;
        }
    }

    // The verdict is consumed on the client thread. Only a confirmed erasure
    // leaves ash. The vanilla destroy packet may arrive before this one, or
    // never be flushed to a dead observer waiting at the respawn screen.
    public static void erased(net.minecraft.client.multiplayer.WorldClient world, int id) {
        Entity mapped=world.getEntityByID(id);
        if (mapped!=null && !TitanBattle.isTitan(mapped)) return;
        Mark m=MARKS.get(id);
        Entity victim=mapped;
        if (m!=null && m.victim.worldObj==world && (mapped==null || mapped==m.victim)) {
            if (m.released<0) m.released=0;
            victim=m.victim;
        }
        if (victim==null) {
            for (Object item : world.loadedEntityList) {
                Entity e=(Entity)item;
                if (e.worldObj==world && e.getEntityId()==id && TitanBattle.isTitan(e)) {
                    victim=e;
                    break;
                }
            }
        }
        if (victim==null || victim.worldObj!=world) return;
        retireCopies(world,id,victim);
        victim.isDead=true;
        if (mapped==victim && world.getEntityByID(id)==victim) world.removeEntityFromWorld(id);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase!=TickEvent.Phase.END || MARKS.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isGamePaused()) return;
        Iterator<Mark> it = MARKS.values().iterator();
        while (it.hasNext()) {
            Mark m = it.next();
            if (mc.theWorld!=m.victim.worldObj) it.remove();
            else if (m.released>=0) {
                if (++m.released >= HakaiPattern.END-HakaiPattern.FINISH) it.remove();
            } else if (m.holding()) m.missing=0;
            else if (++m.missing>2) it.remove();
        }
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload e) {
        if (e.world.isRemote && !MARKS.isEmpty())
            MARKS.values().removeIf(m -> m.victim.worldObj == e.world);
    }

    @SubscribeEvent
    public void frame(TickEvent.RenderTickEvent e) {
        if (e.phase==TickEvent.Phase.START) partial=e.renderTickTime;
        else restore();
    }

    // A canceled Pre has no matching Post in Forge 1.7.10. Do not leave a
    // partial pass on the next model if another renderer short-circuits.
    @SubscribeEvent(priority=EventPriority.HIGHEST, receiveCanceled=true)
    public void begin(RenderLivingEvent.Pre event) {
        if (clipped!=null) restore();
        if (MARKS.isEmpty() || event.isCanceled() || DbeGeoRenderer.hudIcon(event.x,event.y,event.z)) return;
        Mark m=MARKS.get(event.entity.getEntityId());
        if (m==null || m.victim!=event.entity) return;
        // The client can still have a renderable entity for one tick after Erase.
        // Its grip flag can also clear before that message is consumed. Never draw
        // the unmasked body again in either gap. A canceled action times out in tick().
        if (m.released>=0 || m.spent) {
            event.setCanceled(true);
        } else if (m.holding() && !m.victim.isInvisible() && m.caster.hakaiAge(partial)>=HakaiPattern.BURNT) {
            m.visible=true;
            m.spent=true;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void before(RenderLivingEvent.Pre event) {
        if (MARKS.isEmpty() || clipped!=null || DbeGeoRenderer.hudIcon(event.x,event.y,event.z)) return;
        Mark m = MARKS.get(event.entity.getEntityId());
        if (m==null || m.victim!=event.entity || !m.holding() || m.victim.isInvisible()) return;
        m.visible=true;
        float t=m.caster.hakaiAge(partial);
        if (t<=4) return;
        double x=event.x, y=event.y+m.size.base, z=event.z;
        try {
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_TRANSFORM_BIT);
            clipped=event.entity;
            if (dissolve==null) dissolve=new HakaiDissolve(true);
            double angle=m.bearing;
            if (m.size.h>120) {
                float previous=m.victim.prevRenderYawOffset;
                float delta=net.minecraft.util.MathHelper.wrapAngleTo180_float(m.victim.renderYawOffset-previous);
                angle=Math.toRadians(previous+partial*delta);
            }
            boolean masked=dissolve.apply(t,x,y,z,Math.cos(angle),Math.sin(angle),m.size.w,m.size.h);
            // Alternate shader packs can occupy all fixed-function texture units.
            // In that case leave the program untouched and use a rising oblique cut.
            if (masked || t<13 || !clipSupported || GL11.glGetInteger(GL11.GL_MAX_CLIP_PLANES)<1
                    || GL11.glIsEnabled(GL11.GL_CLIP_PLANE0)) return;
            double slope=.23*Math.cos(m.bearing), side=.23*Math.sin(m.bearing);
            double h=y + m.size.h * (-.18 + 1.42 * HakaiPattern.smooth(13,31,t));
            plane.clear();
            plane.put(slope).put(1).put(side).put(-h-x*slope-z*side);
            plane.flip();
            GL11.glClipPlane(GL11.GL_CLIP_PLANE0,plane);
            GL11.glEnable(GL11.GL_CLIP_PLANE0);
        } catch (RuntimeException | LinkageError unavailable) {
            clipSupported=false;
            restore();
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void after(RenderLivingEvent.Post event) {
        if (event.entity==clipped) restore();
    }

    private void restore() {
        if (clipped!=null) {
            GL11.glPopAttrib();
            clipped=null;
        }
    }

    @SubscribeEvent
    public void draw(RenderWorldLastEvent event) {
        restore();
        if (MARKS.isEmpty()) return;
        RenderManager camera=RenderManager.instance;
        World world=Minecraft.getMinecraft().theWorld;
        float f=event.partialTicks;
        for (Mark m:MARKS.values()) {
            if (!m.visible || world!=m.victim.worldObj) continue;
            float age;
            if (m.released>=0) age=HakaiPattern.FINISH+m.released+f;
            else {
                if (!m.holding() || m.victim.isInvisible()) continue;
                age=m.caster.hakaiAge(f);
                m.move(f);
            }
            if (age<12) continue;
            try (KiRenderState ignored=new KiRenderState()) {
                HakaiAsh.pieces(age,m.size,m.bearing,m.x-camera.viewerPosX,m.y-camera.viewerPosY,m.z-camera.viewerPosZ);
            }
        }
    }
}
