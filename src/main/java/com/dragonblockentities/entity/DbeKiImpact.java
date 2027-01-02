package com.dragonblockentities.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** Short-lived contact effects. */
public final class DbeKiImpact extends Entity {
    public static final byte KI = 0, LIGHT = 1, HEAVY = 2, GUARD = 3, WALL = 4, FLOOR = 5, ROCK = 6;

    public static final byte FISTS = 7, CUT = 8, VOLLEY = 9, NOVA = 10;
    public static final byte SKIP_TELL = 11, SKIP_FIELD = 12, BARRIER_BREAK = 13;
    public static final byte RAIN_CONTACT = 14;
    public static final int RAIN_GUARD = 0x91FFA4, RAIN_GLINT = 0x81EAFF, RAIN_BODY = 0xFFAD24;
    static final int RAIN_INTERCEPT = 0x63DDFF;

    public DbeKiImpact(World world) {
        super(world);
        noClip = true;
        ignoreFrustumCheck = true;
        renderDistanceWeight = 6;
    }

    static void spawn(World world, Vec3 point, float radius, int rgb) {
        spawn(world, point, radius, rgb, KI);
    }

    static void spawn(World world, Vec3 point, float radius, int rgb, byte style) {
        spawn(world, point, radius, rgb, style, 0, 0);
    }

    static void rain(World world, Vec3 point, Vec3 normal, int color) {
        float yaw = (float)Math.toDegrees(Math.atan2(normal.xCoord, normal.zCoord));
        float pitch = (float)-Math.toDegrees(Math.atan2(normal.yCoord, Math.hypot(normal.xCoord, normal.zCoord)));
        float radius = color == RAIN_GLINT || color == RAIN_INTERCEPT ? .41F : color == RAIN_BODY ? .59F : .54F;
        spawn(world, point, radius, color, RAIN_CONTACT, yaw, pitch);
    }

    private static void spawn(World world, Vec3 point, float radius, int rgb, byte style, float yaw, float pitch) {
        if (world.isRemote) return;
        DbeKiImpact effect = new DbeKiImpact(world);
        effect.setPositionAndRotation(point.xCoord, point.yCoord, point.zCoord, yaw, pitch);
        effect.dataWatcher.updateObject(20, radius);
        effect.dataWatcher.updateObject(21, rgb);
        effect.dataWatcher.updateObject(22, style);
        world.spawnEntityInWorld(effect);
    }

    static void exchange(EntityLivingBase mob, EntityLivingBase player, ExchangeBeat hit, boolean left) {
        double dx = mob.posX - player.posX, dz = mob.posZ - player.posZ;
        double side = ((left ^ hit.outgoing) ? .12 : -.12) / Math.max(.01, Math.hypot(dx, dz));
        DbeKiImpact effect = new DbeKiImpact(mob.worldObj);
        // JBRA can shorten the player's collision box without shortening the
        // rendered forearms. Meet between the two shoulder lines, not at the belt.
        double reach = Math.min((mob.height + player.height) * .5, Math.min(mob.height, player.height) * 1.32);
        double y = (mob.boundingBox.minY + player.boundingBox.minY) * .5
                + reach * hit.height;
        // A low punch still meets the opponent's guard. Give hooks and
        // rising kicks distinct tangents for the client to trail.
        y += reach * (hit.height < .7 ? .085 : .025);
        double fraction = hit.outgoing ? .57 : .43;
        float angle = "roundhouse".equals(hit.sound) ? -31F : hit.height < .7 ? 19F : left ? 9F : -8F;
        effect.setPositionAndRotation(player.posX + dx * fraction + dz * side, y,
                player.posZ + dz * fraction - dx * side, (float)Math.toDegrees(Math.atan2(-dx, dz)) + (hit.outgoing ? 0 : 180), angle);
        effect.dataWatcher.updateObject(20, hit.accent ? 1.36F : 1F);
        effect.dataWatcher.updateObject(21, hit.outgoing ? 0x19bbff : 0xff8116);
        effect.dataWatcher.updateObject(22, FISTS);
        mob.worldObj.spawnEntityInWorld(effect);
        CombatSounds.exchangeContact(effect, hit, left);
    }

    /** Anchor the effect to the near face of the victim before knockback moves it. */
    static void contact(EntityLivingBase attacker, EntityLivingBase target, byte kind, float height) {
        contact(attacker, target, kind, height, false);
    }

    static void contact(EntityLivingBase attacker, EntityLivingBase target, byte kind, float height, boolean lead) {
        if (target.worldObj.isRemote) return;
        double dx = attacker.posX - target.posX, dz = attacker.posZ - target.posZ;
        // Guard feedback does not change DBC's damage rules.
        if (target instanceof net.minecraft.entity.player.EntityPlayer
                && PlayerRead.blocking((net.minecraft.entity.player.EntityPlayer)target))
            kind = GUARD;
        CombatSounds.contact(attacker, target, kind, lead);
        boolean guard = kind == GUARD;
        if (guard) height = .79F;
        double offset = Math.min(.48, (target.width * .5 + (guard ? .22 : .07)) / Math.max(.01, Math.hypot(dx, dz)));
        DbeKiImpact effect = new DbeKiImpact(target.worldObj);
        // Send the contact normal with the standard spawn rotation. Keep it fixed
        // after knockback, even if either fighter turns before the client draws it.
        float yaw = (float)Math.toDegrees(Math.atan2(dx, -dz));
        float pitch = height >= .84F ? -38F : height < .6F ? 8F : 0;
        effect.setPositionAndRotation(target.posX + dx * offset, target.boundingBox.minY + target.height * height,
            target.posZ + dz * offset, yaw, pitch);
        effect.dataWatcher.updateObject(22, kind);
        if (kind == HEAVY && attacker instanceof DbeMobEntity && ((DbeMobEntity)attacker).flyingPose()
                && "vanish_kick".equals(((DbeMobEntity)attacker).getCurrentAction()))
            effect.dataWatcher.updateObject(23, target.getEntityId());
        target.worldObj.spawnEntityInWorld(effect);
    }

    static void terrain(EntityLivingBase target, boolean floor, double x, double z) {
        terrain(target,floor,x,z,false);
    }

    static void terrain(EntityLivingBase target, boolean floor, double x, double z, boolean rock) {
        if (target.worldObj.isRemote) return;
        double offset = floor ? 0 : target.width * .45 / Math.max(.001, Math.hypot(x, z));
        DbeKiImpact effect = new DbeKiImpact(target.worldObj);
        effect.setPositionAndRotation(target.posX + x * offset,
            target.boundingBox.minY + (floor ? .08 : target.height * .55), target.posZ + z * offset,
            (float)Math.toDegrees(Math.atan2(x, -z)), floor ? -90 : 0);
        effect.dataWatcher.updateObject(22, rock ? ROCK : floor ? FLOOR : WALL);
        if (rock) {
            effect.dataWatcher.updateObject(20, 15.6F);
            effect.renderDistanceWeight = 12;
        }
        target.worldObj.spawnEntityInWorld(effect);
        CombatSounds.crash(target, floor);
    }

    @Override
    protected void entityInit() {
        dataWatcher.addObject(20, 1F);
        dataWatcher.addObject(21, 0xffffff);
        dataWatcher.addObject(22, KI);
        dataWatcher.addObject(23, -1);
    }

    public int sweptPlayer() { return dataWatcher.getWatchableObjectInt(23); }
    public float radius() { return dataWatcher.getWatchableObjectFloat(20); }
    public int color() { return dataWatcher.getWatchableObjectInt(21); }
    public byte kind() { return dataWatcher.getWatchableObjectByte(22); }
    public boolean terrainHit() { return kind() == WALL || kind() == FLOOR || kind() == ROCK; }
    public int duration() {
        if (kind() == BARRIER_BREAK) return 14;
        if (kind() == RAIN_CONTACT && (color() == RAIN_BODY || color() == RAIN_GUARD)) return 11;
        if (kind() == SKIP_TELL) return 6;
        if (kind() == SKIP_FIELD) return 12;
        if (kind() == FISTS) return radius() > 1 ? 8 : 6;
        if (kind() == CUT || kind() == VOLLEY || kind() == RAIN_CONTACT) return 6;
        if (kind() == NOVA) return Math.min(36, 14 + (int)(radius() * 3));
        if (kind() == KI) return Math.min(32, 9 + (int) (radius() * 3));
        if (kind() == ROCK) return 96;
        if (terrainHit()) return 32; // visual only; the initial strike still ends after eight ticks
        return kind() == HEAVY ? 8 : kind() == GUARD ? 7 : 6;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (ticksExisted >= duration()) setDead();
    }

    @Override public boolean writeToNBTOptional(NBTTagCompound tag) { return false; }
    @Override protected void writeEntityToNBT(NBTTagCompound tag) {}
    @Override protected void readEntityFromNBT(NBTTagCompound tag) {}
}
