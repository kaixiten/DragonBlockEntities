package com.dragonblockentities.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** Short-lived visual at the server's contact point. No damage or terrain edits. */
public final class DbeKiImpact extends Entity {
    public static final byte KI = 0, LIGHT = 1, HEAVY = 2, GUARD = 3, WALL = 4, FLOOR = 5;

    public DbeKiImpact(World world) {
        super(world);
        noClip = true;
        ignoreFrustumCheck = true;
        renderDistanceWeight = 6;
    }

    static void spawn(World world, Vec3 point, float radius, int rgb) {
        if (world.isRemote) return;
        DbeKiImpact effect = new DbeKiImpact(world);
        effect.setPosition(point.xCoord, point.yCoord, point.zCoord);
        effect.dataWatcher.updateObject(20, radius);
        effect.dataWatcher.updateObject(21, rgb);
        world.spawnEntityInWorld(effect);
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
        target.worldObj.spawnEntityInWorld(effect);
    }

    static void terrain(EntityLivingBase target, boolean floor, double x, double z) {
        if (target.worldObj.isRemote) return;
        double offset = floor ? 0 : target.width * .45 / Math.max(.001, Math.hypot(x, z));
        DbeKiImpact effect = new DbeKiImpact(target.worldObj);
        effect.setPositionAndRotation(target.posX + x * offset,
            target.boundingBox.minY + (floor ? .08 : target.height * .55), target.posZ + z * offset,
            (float)Math.toDegrees(Math.atan2(x, -z)), floor ? -90 : 0);
        effect.dataWatcher.updateObject(22, floor ? FLOOR : WALL);
        target.worldObj.spawnEntityInWorld(effect);
        CombatSounds.crash(target, floor);
    }

    @Override
    protected void entityInit() {
        dataWatcher.addObject(20, 1F);
        dataWatcher.addObject(21, 0xffffff);
        dataWatcher.addObject(22, KI);
    }

    public float radius() { return dataWatcher.getWatchableObjectFloat(20); }
    public int color() { return dataWatcher.getWatchableObjectInt(21); }
    public byte kind() { return dataWatcher.getWatchableObjectByte(22); }
    public boolean terrainHit() { return kind() == WALL || kind() == FLOOR; }
    public int duration() {
        if (kind() == KI) return Math.min(32, 9 + (int) (radius() * 3));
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
