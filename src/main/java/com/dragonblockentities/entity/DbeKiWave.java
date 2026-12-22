package com.dragonblockentities.entity;

import cpw.mods.fml.common.registry.IEntityAdditionalSpawnData;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EntityDamageSourceIndirect;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** Server-authoritative channel. The launch direction stays fixed, only the visible reach changes. */
public class DbeKiWave extends Entity implements IEntityAdditionalSpawnData {
    private static final int DW_LENGTH = 20, DW_WIDTH = 21, DW_MAIN = 22, DW_BORDER = 23;
    private static final int DW_YAW = 24, DW_PITCH = 25, DW_OWNER = 26, DW_SPIRAL = 29;
    public static final float MAX_RANGE = 64;
    private double muzzleHeight() { return isSpiral() ? .765 : .65; }
    private double muzzleForward() { return isSpiral() ? .64 : 1.1; }
    private int ownerId = -1, targetId = -1, life = 23;
    private int visualSkillId;

    void setVisualSkillId(int id) { visualSkillId = id; }
    public int visualSkillId() { return visualSkillId; }
    private float damage, previousLength = -1, clientLength = -1;
    private double startX, startY, startZ;
    private EntityLivingBase blocker;
    private int nextHit;
    private boolean hitWall;
    private boolean pressingNpc;

    public DbeKiWave(World world) {
        super(world);
        setSize(.6F, .6F);
        noClip = true;
        ignoreFrustumCheck = true;
        renderDistanceWeight = 4;
    }

    @Override
    protected void entityInit() {
        dataWatcher.addObject(DW_LENGTH, 0);
        dataWatcher.addObject(DW_WIDTH, 90);
        dataWatcher.addObject(DW_MAIN, 0x4FC3FF);
        dataWatcher.addObject(DW_BORDER, 0xffffff);
        dataWatcher.addObject(DW_YAW, 0);
        dataWatcher.addObject(DW_PITCH, 0);
        dataWatcher.addObject(DW_OWNER, -1);
        dataWatcher.addObject(DW_SPIRAL, 0);
    }

    public void setSpiral(boolean spiral) { dataWatcher.updateObject(DW_SPIRAL, spiral ? 1 : 0); }
    public boolean isSpiral() { return dataWatcher.getWatchableObjectInt(DW_SPIRAL) != 0; }

    public void setup(EntityLivingBase owner, EntityLivingBase target, float width, float damage,
                      int mainRgb, int borderRgb, int life) {
        setup(owner, target, width, damage, mainRgb, borderRgb, life, null);
    }

    void setup(EntityLivingBase owner, EntityLivingBase target, float width, float damage,
               int mainRgb, int borderRgb, int life, Vec3 aim) {
        this.ownerId = owner.getEntityId();
        this.targetId = target == null ? -1 : target.getEntityId();
        this.life = Math.max(5, life);
        this.damage = damage;
        dataWatcher.updateObject(DW_OWNER, ownerId);
        setWidth100(width);
        setMainRgb(mainRgb);
        setBorderRgb(borderRgb);
        Vec3 dir = owner.getLook(1);
        if (aim != null) {
            dir = Vec3.createVectorHelper(aim.xCoord - owner.posX, aim.yCoord - owner.posY - owner.height * muzzleHeight(),
                aim.zCoord - owner.posZ).normalize();
        } else if (target != null) {
            double lead = Math.min(5, owner.getDistanceToEntity(target) / 4);
            dir = Vec3.createVectorHelper(target.posX + target.motionX * lead - owner.posX,
                target.posY + target.height * .6 - (owner.posY + owner.height * muzzleHeight()),
                target.posZ + target.motionZ * lead - owner.posZ).normalize();
        }
        dataWatcher.updateObject(DW_YAW, (int) Math.round(Math.toDegrees(Math.atan2(dir.xCoord, dir.zCoord)) * 100));
        dataWatcher.updateObject(DW_PITCH, (int) Math.round(-Math.toDegrees(Math.asin(
            MathHelper.clamp_double(dir.yCoord, -1, 1))) * 100));
        Vec3 origin = beamOrigin(1);
        startX = origin.xCoord;
        startY = origin.yCoord;
        startZ = origin.zCoord;
        setPosition(startX, startY, startZ);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (worldObj.isRemote) {
            previousLength = clientLength < 0 ? 0 : clientLength;
            clientLength = waveLength();
            return;
        }
        EntityLivingBase owner = ownerLiving();
        if (owner == null || !owner.isEntityAlive() || ticksExisted > life) {
            setDead();
            return;
        }
        Vec3 from = beamOrigin(1);
        setPosition(from.xCoord, from.yCoord, from.zCoord);
        Vec3 dir = beamDir();
        float reach = Math.min(MAX_RANGE, waveLength() + (isSpiral() ? 5F : 3.6F));
        Vec3 to = from.addVector(dir.xCoord * reach, dir.yCoord * reach, dir.zCoord * reach);
        // The visual root is in front of the hands. Include the gap up to the chest in the sweep.
        Vec3 chest = Vec3.createVectorHelper(owner.posX, owner.posY + owner.height * muzzleHeight(), owner.posZ);
        KiContact hit = KiContact.trace(this, owner, chest, to, isSpiral() ? .14 : waveWidth() * .62);
        if (hit == null) {
            setLength100(reach);
            blocker = null;
            hitWall = false;
            return;
        }
        setLength100((float) Math.max(0, chest.distanceTo(hit.point) - muzzleForward()));
        boolean first = hit.victim == null ? !hitWall : hit.victim != blocker;
        hitWall = hit.victim == null;
        blocker = hit.victim;
        if (first) {
            DbeKiImpact.spawn(worldObj, hit.point, Math.max(.7F, waveWidth() * 2), mainRgb());
            worldObj.playSoundEffect(hit.point.xCoord, hit.point.yCoord, hit.point.zCoord,
                "jinryuudragonbc:DBC3.force", .8F, 1);
        }
        // Damage is sampled every five ticks and vanilla may reject an entire
        // sample. After the first real hit, use the actual swept contact in
        // between, never the intended target or the remaining spell duration.
        if (first || blocker == null) pressingNpc = false;
        if (pressingNpc) ((DbeMobEntity)blocker).reaction.beamContact();
        if (blocker == null || (!first && ticksExisted < nextHit)) return;
        nextHit = ticksExisted + 5;
        float before = blocker.getHealth();
        if (blocker.attackEntityFrom(new EntityDamageSourceIndirect("mob", this, owner).setProjectile(), first ? damage : damage * .4F)) {
            if (blocker instanceof DbeMobEntity) {
                DbeMobEntity npc = (DbeMobEntity)blocker;
                if (!pressingNpc && npc.isEntityAlive() && !npc.isAiFrozenForTest() && npc.getHealth() < before) {
                    pressingNpc = true;
                    npc.reaction.beamContact();
                }
                return;
            }
            double push = first ? .35 : .06;
            blocker.addVelocity(dir.xCoord * push, dir.yCoord * push + .04, dir.zCoord * push);
        }
    }

    public EntityLivingBase ownerLiving() {
        int id = ownerId >= 0 ? ownerId : dataWatcher.getWatchableObjectInt(DW_OWNER);
        Entity e = id < 0 || worldObj == null ? null : worldObj.getEntityByID(id);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    public EntityLivingBase targetLiving() {
        Entity e = targetId < 0 ? null : worldObj.getEntityByID(targetId);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    // ---------------------------------------------------------------- 视觉参数

    public float waveLength() {
        return dataWatcher.getWatchableObjectInt(DW_LENGTH) / 100.0F;
    }

    public void setLength100(float v) {
        dataWatcher.updateObject(DW_LENGTH, Integer.valueOf(MathHelper.clamp_int((int)(v * 100.0F), 0, (int)(MAX_RANGE * 100.0F))));
    }

    public float waveWidth() {
        return dataWatcher.getWatchableObjectInt(DW_WIDTH) / 100.0F;
    }

    public void setWidth100(float v) {
        dataWatcher.updateObject(DW_WIDTH, Integer.valueOf(MathHelper.clamp_int((int)(v * 100.0F), 10, 400)));
    }

    public int mainRgb() {
        return dataWatcher.getWatchableObjectInt(DW_MAIN);
    }

    public void setMainRgb(int rgb) {
        dataWatcher.updateObject(DW_MAIN, Integer.valueOf(rgb & 0xFFFFFF));
    }

    public int borderRgb() {
        return dataWatcher.getWatchableObjectInt(DW_BORDER);
    }

    public void setBorderRgb(int rgb) {
        dataWatcher.updateObject(DW_BORDER, Integer.valueOf(rgb & 0xFFFFFF));
    }

    /** 光柱朝向 yaw（度）：发射瞬间锁定，定向同步（不受位置包频率影响）。 */
    public float beamYaw() {
        return dataWatcher.getWatchableObjectInt(DW_YAW) / 100.0F;
    }

    /** 光柱俯仰（度，正值朝下）：和渲染用的 {@code glRotatef(-pitch, 1, 0, 0)} 对应。 */
    public float beamPitch() {
        return dataWatcher.getWatchableObjectInt(DW_PITCH) / 100.0F;
    }

    public Vec3 beamDir() {
        double yaw = Math.toRadians(beamYaw()), pitch = Math.toRadians(beamPitch());
        double flat = Math.cos(pitch);
        return Vec3.createVectorHelper(Math.sin(yaw) * flat, -Math.sin(pitch), Math.cos(yaw) * flat);
    }

    public Vec3 beamOrigin(float partial) {
        EntityLivingBase owner = ownerLiving();
        if (owner == null) return Vec3.createVectorHelper(startX, startY, startZ);
        Vec3 d = beamDir();
        return Vec3.createVectorHelper(
            owner.lastTickPosX + (owner.posX - owner.lastTickPosX) * partial + d.xCoord * muzzleForward(),
            owner.lastTickPosY + (owner.posY - owner.lastTickPosY) * partial + owner.height * muzzleHeight() + d.yCoord * muzzleForward(),
            owner.lastTickPosZ + (owner.posZ - owner.lastTickPosZ) * partial + d.zCoord * muzzleForward());
    }

    public float renderLength(float partial) {
        return clientLength < 0 ? waveLength() : previousLength + (clientLength - previousLength) * partial;
    }

    public float remainingTicks(float partial) { return Math.max(0, life - ticksExisted - partial); }

    // A channel belongs to a live cast. Never reattach it to a recycled entity id on chunk reload.
    @Override public boolean writeToNBTOptional(NBTTagCompound tag) { return false; }
    @Override protected void writeEntityToNBT(NBTTagCompound tag) {}
    @Override protected void readEntityFromNBT(NBTTagCompound tag) { setDead(); }

    @Override
    public void writeSpawnData(ByteBuf buf) {
        buf.writeInt(ownerId);
        buf.writeInt(Math.max(1, life - ticksExisted));
        buf.writeFloat(beamYaw());
        buf.writeFloat(beamPitch());
        buf.writeFloat(waveWidth());
        buf.writeInt(mainRgb());
        buf.writeInt(borderRgb());
        buf.writeFloat((float) startX);
        buf.writeFloat((float) startY);
        buf.writeFloat((float) startZ);
        // The animation is shared by several techniques. Send the visual
        // identifier once at spawn, independent of the caster's next action.
        buf.writeByte(visualSkillId);
    }

    @Override
    public void readSpawnData(ByteBuf buf) {
        ownerId = buf.readInt();
        life = buf.readInt();
        dataWatcher.updateObject(DW_OWNER, Integer.valueOf(ownerId));
        float yaw = buf.readFloat();
        float pitch = buf.readFloat();
        dataWatcher.updateObject(DW_YAW, Integer.valueOf(Math.round(yaw * 100.0F)));
        dataWatcher.updateObject(DW_PITCH, Integer.valueOf(Math.round(pitch * 100.0F)));
        setWidth100(buf.readFloat());
        setMainRgb(buf.readInt());
        setBorderRgb(buf.readInt());
        this.startX = buf.readFloat();
        this.startY = buf.readFloat();
        this.startZ = buf.readFloat();
        visualSkillId = buf.isReadable() ? buf.readUnsignedByte() : 0;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean canAttackWithItem() {
        return false;
    }
}
