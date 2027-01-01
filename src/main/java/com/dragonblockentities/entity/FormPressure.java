package com.dragonblockentities.entity;

import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import cpw.mods.fml.common.Loader;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.Vec3;

/** Server-side pressure during the transformation windup only. No explosion or damage. */
public final class FormPressure {
    private static final double RADIUS = 4;
    private static final double SCAN = RADIUS + 8; // Include the next tick of fast shots.
    private FormPressure() {}

    // CombatMind's geometric mean without situational low-health / empty-ki mood modifiers.
    static boolean immune(double attack, double body, double npcAttack, double npcBody) {
        return attack * body >= 25D * Math.max(1, npcAttack) * Math.max(1, npcBody);
    }

    private static boolean affected(EntityLivingBase npc, EntityPlayer p, double attack, double hp) {
        if (!CombatRules.canHit(npc, p) || Clash.locked(p)) return false;
        NBTTagCompound data = p.getEntityData();
        NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        if (!saved.hasKey("jrmcBdy", 99)) saved = data;
        boolean dbc = saved.hasKey("jrmcBdy", 99);
        double power = dbc ? CombatMind.activePower(p) : 0;
        double limit = dbc ? CombatMind.bodyLimit(p, saved) : 0;
        return !immune(power > 0 ? power : CombatMind.fallbackPower(p),
                limit > 0 ? limit : p.getMaxHealth(), attack, hp);
    }

    public static void pulse(EntityLivingBase npc, double attack, double hp) {
        if (npc.worldObj.isRemote || !npc.isEntityAlive()) return;
        Vec3 center = middle(npc);
        boolean cnpc = Loader.isModLoaded("customnpcs");
        // One live attribute read per player and tick, including an entire barrage.
        Map<EntityPlayer, Boolean> players = new HashMap<>();
        for (Object obj : npc.worldObj.getEntitiesWithinAABBExcludingEntity(npc, npc.boundingBox.expand(SCAN, SCAN, SCAN))) {
            Entity e = (Entity)obj;
            if (e.isDead) continue;
            if (e instanceof EntityPlayer) {
                EntityPlayer p = (EntityPlayer)e;
                Vec3 delta = middle(p).addVector(-center.xCoord, -center.yCoord, -center.zCoord);
                if (p.ridingEntity != null || delta.dotProduct(delta) > RADIUS*RADIUS || !npc.canEntityBeSeen(p)
                        || !players.computeIfAbsent(p, key -> affected(npc,key,attack,hp))) continue;
                push(p, delta.xCoord, delta.yCoord, delta.zCoord);
            } else if (!(e instanceof EntityLivingBase)) {
                KiRival shot = KiRival.read(e, cnpc);
                if (shot == null || shot.field || !(shot.caster instanceof EntityPlayer)
                        || !players.computeIfAbsent((EntityPlayer)shot.caster, key -> affected(npc,key,attack,hp))) continue;
                repel(shot, center);
            }
        }
    }

    private static Vec3 middle(Entity e) {
        return Vec3.createVectorHelper(e.posX, e.boundingBox.minY + e.height * .5, e.posZ);
    }

    private static void push(EntityPlayer p, double x, double y, double z) {
        double horizontal = Math.sqrt(x*x + z*z);
        if (horizontal < .001) {
            x = Math.sin(Math.toRadians(p.rotationYaw));
            z = -Math.cos(Math.toRadians(p.rotationYaw));
            horizontal = 1;
        }
        x /= horizontal;
        z /= horizontal;
        // Replace incoming movement, never stack impulses on a departing player.
        if (p.motionX*x + p.motionZ*z > .75) return;
        p.motionX = x * 1.55;
        p.motionZ = z * 1.55;
        p.motionY = y < -1.3 ? -.6 : Math.max(.55, Math.min(1.3, .55 + y*.25));
        p.velocityChanged = true;
    }

    private static void repel(KiRival rival, Vec3 center) {
        Entity e = rival.shot;
        EntityEnergyAtt dbc = e instanceof EntityEnergyAtt ? (EntityEnergyAtt)e : null;
        // DBC lets a pack configure continuous fire by attack type. Single
        // laser and spiral shots have a beam visual but are still deflectable.
        // A type-0 wave stays a beam even if the pack disables sustained damage.
        boolean beam = dbc == null ? rival.beam : dbc.isWave() || dbc.isContinuesWave() || dbc.shooterHolds;
        Vec3 head = rival.head();
        Vec3 from = beam ? middle(rival.caster) : head;
        Vec3 to = head.addVector(e.motionX, e.motionY, e.motionZ);
        double dx = to.xCoord-from.xCoord, dy = to.yCoord-from.yCoord, dz = to.zCoord-from.zCoord;
        double x = from.xCoord-center.xCoord, y = from.yCoord-center.yCoord, z = from.zCoord-center.zCoord;
        double radius = RADIUS + rival.width;
        double a = dx*dx + dy*dy + dz*dz, b = x*dx + y*dy + z*dz;
        double c = x*x + y*y + z*z - radius*radius;
        // First entry into the sphere. An already outgoing blast must not bounce twice.
        if (b >= 0 && !(beam && c <= 0 && a < 1e-8)) return;
        double det = b*b - a*c;
        if (det < 0) return;
        double t = c <= 0 ? 0 : (-b - Math.sqrt(det)) / a;
        if (!(t <= 1)) return;
        Vec3 hit = from.addVector(t*dx, t*dy, t*dz);
        if (e.worldObj.rayTraceBlocks(center.addVector(0,0,0), hit) != null
                || t > 0 && e.worldObj.rayTraceBlocks(from.addVector(0,0,0), hit) != null) return;
        if (beam) {
            e.setDead();
        } else {
            x += t*dx;
            y += t*dy;
            z += t*dz;
            double scale = Math.sqrt(a / (x*x + y*y + z*z));
            if (!Double.isFinite(scale)) return;
            if (t > 0) e.setPosition(hit.xCoord, hit.yCoord, hit.zCoord);
            e.motionX = x*scale;
            e.motionY = y*scale;
            e.motionZ = z*scale;
            if (dbc != null) {
                dbc.motionXStart = e.motionX;
                dbc.motionYStart = e.motionY;
                dbc.motionZStart = e.motionZ;
            }
            if (e instanceof DbeKiBlast) ((DbeKiBlast)e).stopTracking();
            e.velocityChanged = true;
        }
        DbeKiImpact.spawn(e.worldObj, hit, Math.min(1.4F, .55F + rival.width), rival.rgb);
    }
}
