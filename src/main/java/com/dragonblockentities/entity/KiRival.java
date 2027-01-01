package com.dragonblockentities.entity;

import JinRyuu.JRMCore.JRMCoreH;
import JinRyuu.JRMCore.entity.EntityEnergyAtt;
import com.dragonblockentities.compat.CnpcIntegration;
import cpw.mods.fml.common.Loader;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;

/** Server-only view of already fired projectiles. Do not load the optional NPC+ classes on DBC-only installs. */
final class KiRival implements CnpcIntegration.Ray {
    final Entity shot;
    final EntityLivingBase caster;
    final boolean beam, spirit, field, disc, spiral, laser, barrage, heavy;
    private Vec3 end, direction;
    // NPC+ expanding rays keep their entity at the muzzle. DBC type 3, by
    // contrast, is a travelling projectile and leaves this origin null.
    Vec3 rayOrigin;
    double rayReach, rayStep, rayLimit;
    final float width, damage;
    final int rgb;
    double along;

    private KiRival(Entity e, EntityLivingBase owner, int kind, boolean bomb,
                    float size, float power, int color) {
        shot = e;
        caster = owner;
        barrage = kind == 6;
        heavy = kind == 5 || e.getEntityData().getInteger(PRESET) == 6;
        spiral = kind == 4;
        laser = kind == 3;
        disc = kind == 2;
        field = kind == 7 || kind == 8;
        beam = kind == 0 || laser || spiral;
        spirit = bomb;
        width = Math.max(.22f, Math.min(bomb ? 2.65f : 2f, size));
        damage = power;
        rgb = color & 0xffffff;
    }

    // The server's shot stores the slot, not the preset id of the charge entity.
    // Snapshot the preset at launch so switching slots never recolours an in-flight Death Ball.
    private static final String PRESET = "DBE_KiPreset";
    private static final java.lang.reflect.Field SLOT = findSlot();

    private static java.lang.reflect.Field findSlot() {
        try {
            java.lang.reflect.Field field = EntityEnergyAtt.class.getDeclaredField("technum");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | SecurityException ignored) {
            return null;
        }
    }

    static void remember(EntityEnergyAtt shot) {
        if (SLOT == null || !(shot.shootingEntity instanceof EntityPlayer)
                || !(shot.isLargeBlast() || shot.isBlast()) || shot.destroyer) return;
        try {
            int slot = SLOT.getByte(shot);
            if (slot < 4 || slot >= JRMCoreH.techNbt.length) return;
            String preset = JRMCoreH.getString((EntityPlayer)shot.shootingEntity, JRMCoreH.techNbt[slot]);
            if (shot.isLargeBlast() && "2".equals(preset)) shot.getEntityData().setInteger(PRESET, 2);
            if (shot.isBlast() && "6".equals(preset)) shot.getEntityData().setInteger(PRESET, 6);
        } catch (IllegalAccessException ignored) {
            // Unknown JRMCore revisions retain ordinary projectile collision.
        }
    }

    private static KiRival dbc(EntityEnergyAtt e) {
        if (!(e.shootingEntity instanceof EntityLivingBase) || e.getShrink() != 0
                || e.getType() < 0 || e.getType() > 8) return null;
        int c = e.getCol();
        // Type 0 remains a beam when the pack disables DBC's "ContinuesKiAttacks".
        int preset = e.getEntityData().getInteger(PRESET);
        float radius = preset == 2 ? .18f + 2.42f * (float)Math.sqrt(Math.min(100, Math.max(0, e.getPerc())) * .01f)
                : e.width * .55f;
        return new KiRival(e, (EntityLivingBase)e.shootingEntity, e.getType(), preset == 2,
                radius, (float)e.getDamage(), c >= 0 && c < JRMCoreH.techCol.length ? JRMCoreH.techCol[c] : 0x50cbff);
    }

    // EntityEnergyFM (artificial moon) is a separate entity, never an attack.
    static Entity source(Entity e) {
        if (e instanceof EntityEnergyAtt) return ((EntityEnergyAtt)e).shootingEntity;
        if (e instanceof DbeKiWave) return ((DbeKiWave)e).ownerLiving();
        if (e instanceof DbeKiBlast) return ((DbeKiBlast)e).ownerLiving();
        return CnpcIntegration.hooks().owner(e);
    }

    static boolean npcAttack(Entity e) { return CnpcIntegration.hooks().attack(e); }

    // Do not allocate an intermediate projectile snapshot during collision scans.
    private static final CnpcIntegration.ProjectileFactory<KiRival> NPC_SHOT =
            (shot, owner, kind, size, power, color) -> new KiRival(shot, owner, kind, false, size, power, color);

    @Override public void setRay(Vec3 origin, Vec3 tip, Vec3 travel, double reach, double step, double limit) {
        rayOrigin = origin;
        rayReach = reach;
        rayStep = step;
        rayLimit = limit;
        end = tip;
        direction = travel;
    }

    static KiRival read(Entity e, boolean npc) {
        if (e instanceof EntityEnergyAtt) return dbc((EntityEnergyAtt)e);
        if (e instanceof DbeKiBlast) {
            DbeKiBlast b = (DbeKiBlast)e;
            return b.available() ? new KiRival(e, b.ownerLiving(), b.isDisc() ? 2 : 1, b.isSpirit(),
                    b.visualSize() * (b.isSpirit() ? .88f : .60f), b.power(), b.outerRgb()) : null;
        }
        if (e instanceof DbeKiWave) {
            DbeKiWave w = (DbeKiWave)e;
            if (!w.available() || w.waveLength() <= 0) return null;
            KiRival rival = new KiRival(e, w.ownerLiving(), w.isSpiral() ? 4 : 0, false,
                    w.waveWidth(), w.power(), w.mainRgb());
            rival.direction = w.headDirection();
            rival.end = w.head();
            return rival;
        }
        return npc ? CnpcIntegration.hooks().projectile(e, NPC_SHOT) : null;
    }

    Vec3 rayDirection() { return direction; }

    Vec3 head() {
        return end != null ? end : Vec3.createVectorHelper(shot.posX, shot.posY, shot.posZ);
    }

    static KiRival first(Entity incoming, EntityLivingBase owner, Vec3 from, Vec3 dir, double reach, double radius,
                         KiContact barrier) {
        if (barrier != null) reach = Math.min(reach, from.distanceTo(barrier.point));
        double scanRadius = 2 + radius;
        AxisAlignedBB scan = incoming.boundingBox.getOffsetBoundingBox(from.xCoord-incoming.posX,
                from.yCoord-incoming.posY,from.zCoord-incoming.posZ)
                .addCoord(dir.xCoord * reach, dir.yCoord * reach, dir.zCoord * reach)
                .expand(scanRadius, scanRadius, scanRadius);
        KiRival nearest = null;
        boolean npc = Loader.isModLoaded("customnpcs");
        for (Object o : incoming.worldObj.getEntitiesWithinAABBExcludingEntity(incoming, scan)) {
            Entity e = (Entity)o;
            if (e.isDead || e instanceof EntityLivingBase) continue;
            KiRival candidate = read(e, npc);
            if (candidate == null || candidate.caster == null || Clash.locked(candidate.caster)
                    || !(candidate.damage > 0 || candidate.field) || !Float.isFinite(candidate.width) || !Float.isFinite(candidate.damage)
                    || !candidate.caster.isEntityAlive() || !CombatRules.canHit(owner, candidate.caster)
                    || !CombatRules.canHit(candidate.caster, owner)
                    || !DbeKiBlast.permits(incoming, candidate.caster) || !DbeKiBlast.permits(e, owner)) continue;
            Vec3 travel = candidate.direction != null ? candidate.direction : Vec3.createVectorHelper(e.motionX, e.motionY, e.motionZ);
            if (travel.lengthVector() < .001 && candidate.beam) travel = candidate.caster.getLookVec();
            if (!candidate.field && travel.normalize().dotProduct(dir) > -.78) continue;
            Vec3 head = candidate.head();
            Vec3 offset = Vec3.createVectorHelper(head.xCoord - from.xCoord, head.yCoord - from.yCoord, head.zCoord - from.zCoord);
            double along = offset.dotProduct(dir);
            double combined = radius + candidate.width;
            if (along < -.1 || along > reach + combined || nearest != null && along >= nearest.along
                    || offset.dotProduct(offset) - along * along > combined * combined) continue;
            if (incoming.worldObj.rayTraceBlocks(from.addVector(0,0,0), head) != null) continue;
            candidate.along = along;
            nearest = candidate;
        }
        return nearest;
    }

    // Detached attacks collide once. Only a surviving original entity may still apply its native damage.
    boolean collide(Entity incoming, float power, float size) {
        int edge = ClashPower.compare(power, damage);
        if (edge != 0) {
            (edge > 0 ? shot : incoming).setDead();
            return incoming.isDead;
        }
        double ratio = strength(damage, width) / strength(power, size);
        if (ratio <= 1.08) shot.setDead();
        if (ratio >= .92) incoming.setDead();
        if (!spiral && !(incoming instanceof DbeKiWave && ((DbeKiWave)incoming).isSpiral()))
            DbeKiImpact.spawn(incoming.worldObj, head(), Math.min(2, width + size), rgb,
                    disc || incoming instanceof DbeKiBlast && ((DbeKiBlast)incoming).isDisc()
                            ? DbeKiImpact.CUT : DbeKiImpact.KI);
        return incoming.isDead;
    }

    static double strength(float damage, float size) {
        return Math.sqrt(Math.max(.01, damage)) * Math.sqrt(.5 + size);
    }
}
