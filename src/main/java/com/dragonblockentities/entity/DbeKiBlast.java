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

/**
 * 气功弹：本 mod <b>自己的</b>弹幕实体（飞行 / 追踪 / 碰撞 / 伤害 / 寿命），
 * 外观由 {@code client/DbeKiBlastRenderer} 画成 DragonMineZ 那种"实心核 + 球体 + 光环 + 电火花"。
 *
 * <p><b>为什么自己写：</b>原来是借 NPC+（CustomNPC-Plus）的 {@code EntityAbilityOrb}，只换渲染器 ——
 * 那样 NPC+ 就一直是运行前置，而且它还带来过"NPC+ 没作为 mod 加载 → 弹幕 tick 时脚本钩子 NPE 崩服"的坑。
 * 现在弹幕逻辑完全自己控制，不需要 NPC+，也不需要 DBC 的弹幕实体。</p>
 *
 * <p>同步：飞行/伤害在服务端算；客户端靠实体追踪（updateFrequency=1 + sendVelocityUpdates）拿位置和速度，
 * 视觉参数（大小/颜色）走 dataWatcher，所以中途进来的玩家也能看到正确的球。</p>
 */
public class DbeKiBlast extends Entity implements IEntityAdditionalSpawnData {

    private static final int DW_SIZE = 20;
    private static final int DW_OUTER = 21;
    private static final int DW_INNER = 22;
    private static final int DW_BEAM = 23;
    /** 1 = 气元斩，客户端渲染成有厚度的旋转圆盘而不是球。 */
    private static final int DW_DISC = 24;
    /** 1 = Spirit Bomb projectile (360° homing, distinct render). */
    private static final int DW_SPIRIT = 25;

    private int ownerId = -1;
    private int targetId = -1;
    private float damage = 5.0F;
    private float speed = 1.0F;
    private float knockback = 0.4F;
    private boolean beam = false;
    // Server-only. A full volley can have eight overlapping impact tails.
    private boolean barrage;
    void markBarrage() { barrage = true; }
    /** 连发气功允许修正两次方向；普通弹幕仍只修正一次。 */
    private static final int TURN_TICK = 3;
    private static final int TURN_INTERVAL = 4;
    private static final int TURN_WINDOW = 12;
    private static final float MAX_TURN_PER_TICK = 3.5F;
    private static final float MAX_TOTAL_BEND = 90.0F;
    private int homingTurns = 1;
    private int turnsLeft = 1;
    private int nextTurnTick = TURN_TICK;
    private int turnWindowTicks;
    private float turnedDeg;
    private int maxLifetime = 200;
    private double maxDistance = 96.0D;
    private Vec3 launchOrigin;
    private double startX;
    private double startY;
    private double startZ;
    private int ticksInAir;

    public DbeKiBlast(World world) {
        super(world);
        this.setSize(0.5F, 0.5F);
        this.noClip = false;
        // isInRangeToRenderDist = 包围盒平均边长(0.5) × 64 × renderDistanceWeight = 只有 32 格：
        // 技能射程到 48 格，玩家会看到"球飞到 32 格外凭空消失"。球自己的位置就是画面位置，
        // 所以不需要 ignoreFrustumCheck（离屏被剔掉是对的），只要把可视距离放大到 ~128 格。
        this.renderDistanceWeight = 4.0D;
    }

    @Override
    protected void entityInit() {
        // 注意：直接继承 Entity 时不要调 super.entityInit()（Entity 里是抽象方法）
        this.dataWatcher.addObject(DW_SIZE, Integer.valueOf(90));       // 视觉大小 × 100
        this.dataWatcher.addObject(DW_OUTER, Integer.valueOf(0x4FC3FF)); // 外圈颜色
        this.dataWatcher.addObject(DW_INNER, Integer.valueOf(0xFFFFFF)); // 边缘/光晕颜色（DMZ 的 border color）
        this.dataWatcher.addObject(DW_BEAM, Byte.valueOf((byte) 0)); // 1 = 光束/气功波
        this.dataWatcher.addObject(DW_DISC, Byte.valueOf((byte) 0)); // 1 = 气元斩圆盘（客户端按 drawDisk 渲染）
        this.dataWatcher.addObject(DW_SPIRIT, Byte.valueOf((byte) 0)); // 1 = 元气弹
    }

    /** 由技能系统在 spawn 之前调用：定位、锁目标、给初速（不在这里 spawn）。 */
    public void setup(EntityLivingBase owner, EntityLivingBase target, double x, double y, double z,
                      float size, int outerRgb, int innerRgb, float damage, float speed,
                      float knockback, boolean beam) {
        setup(owner, target, x, y, z, size, outerRgb, innerRgb, damage, speed, knockback, beam, 1, 0.0F);
    }

    public void setup(EntityLivingBase owner, EntityLivingBase target, double x, double y, double z,
                      float size, int outerRgb, int innerRgb, float damage, float speed,
                      float knockback, boolean beam, int homingTurns, float spreadRadians) {
        setup(owner, target, x, y, z, size, outerRgb, innerRgb, damage, speed, knockback, beam, homingTurns, spreadRadians, null);
    }

    void setup(EntityLivingBase owner, EntityLivingBase target, double x, double y, double z,
               float size, int outerRgb, int innerRgb, float damage, float speed, float knockback,
               boolean beam, int homingTurns, float spreadRadians, Vec3 aim) {
        this.homingTurns = Math.max(0, Math.min(2, homingTurns));
        this.turnsLeft = this.homingTurns;
        this.nextTurnTick = TURN_TICK;
        this.turnedDeg = 0.0F;
        this.ownerId = owner == null ? -1 : owner.getEntityId();
        this.targetId = target == null || aim != null ? -1 : target.getEntityId();
        if (owner != null) launchOrigin = Vec3.createVectorHelper(owner.posX, owner.posY + owner.height * .55, owner.posZ);
        this.setPosition(x, y, z);
        this.startX = x;
        this.startY = y;
        this.startZ = z;
        this.damage = damage;
        this.speed = speed;
        this.knockback = knockback;
        this.beam = beam;
        this.setBeam(beam);
        this.setSize100(size);
        this.setOuterRgb(outerRgb);
        this.setInnerRgb(innerRgb);
        // 出膛时**只瞄一次**（对移动目标加一点提前量），之后不再修正方向
        if (target != null) {
            double dx = (aim == null ? target.posX + target.motionX * 5.0D : aim.xCoord) - posX;
            // 只取眼睛高度，不跟随目标 vertical motion，避免飞行时被预测到脚下。
            double dy = (aim == null ? target.posY + target.getEyeHeight() : aim.yCoord) - posY;
            double dz = (aim == null ? target.posZ + target.motionZ * 5.0D : aim.zCoord) - posZ;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len > 1.0E-4D) {
                double mx = dx / len;
                double my = dy / len;
                double mz = dz / len;
                if (spreadRadians > 0.0F) {
                    // Shotgun pattern: uniform random point inside a circular cone,
                    // not a left-to-right fan.
                    double ux, uy, uz;
                    if (Math.abs(my) > 0.9D) {
                        ux = 1.0D; uy = 0.0D; uz = 0.0D;
                    } else {
                        ux = 0.0D; uy = 1.0D; uz = 0.0D;
                    }
                    // side = normalize(cross(base, up))
                    double sx = uy * mz - uz * my;
                    double sy = uz * mx - ux * mz;
                    double sz = ux * my - uy * mx;
                    double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
                    if (sl < 1.0E-5D) sl = 1.0D;
                    sx /= sl; sy /= sl; sz /= sl;
                    // up2 = normalize(cross(base, side))
                    double vx = my * sz - mz * sy;
                    double vy = mz * sx - mx * sz;
                    double vz = mx * sy - my * sx;
                    double vl = Math.sqrt(vx * vx + vy * vy + vz * vz);
                    if (vl < 1.0E-5D) vl = 1.0D;
                    vx /= vl; vy /= vl; vz /= vl;

                    double theta = rand.nextDouble() * Math.PI * 2.0D;
                    double mag = Math.sqrt(rand.nextDouble()) * spreadRadians;
                    double ca = Math.cos(theta) * mag;
                    double sa = Math.sin(theta) * mag;
                    mx += sx * ca + vx * sa;
                    my += sy * ca + vy * sa;
                    mz += sz * ca + vz * sa;
                    double nl = Math.sqrt(mx * mx + my * my + mz * mz);
                    if (nl > 1.0E-5D) {
                        mx /= nl; my /= nl; mz /= nl;
                    }
                }
                // Shotgun pellets need a little upward bias or they dig into the ground.
                if (spreadRadians > 0.0F && aim == null) {
                    my += 0.10D;
                    double nl = Math.sqrt(mx * mx + my * my + mz * mz);
                    if (nl > 1.0E-5D) { mx /= nl; my /= nl; mz /= nl; }
                }
                this.motionX = mx * speed;
                this.motionY = my * speed;
                this.motionZ = mz * speed;
            }
        }
        if (owner != null && motionX == 0.0D && motionY == 0.0D && motionZ == 0.0D) {
            Vec3 look = owner.getLook(1.0F);
            this.motionX = look.xCoord * speed;
            this.motionY = look.yCoord * speed;
            this.motionZ = look.zCoord * speed;
        }
    }

    private Vec3 aimAt(EntityLivingBase target) {
        double dx = target.posX - posX;
        double dy = (target.posY + target.getEyeHeight()) - posY;
        double dz = target.posZ - posZ;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-4D) {
            return null;
        }
        return Vec3.createVectorHelper(dx / len, dy / len, dz / len);
    }

    // ---------------------------------------------------------------- tick

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (worldObj.isRemote) {
            // 客户端：按同步来的速度外推（和原版箭一个套路），服务端的校正包会随时拉回来。
            // 只做位移，不做碰撞/伤害。
            setPosition(posX + motionX, posY + motionY, posZ + motionZ);
            return;
        }
        ticksInAir++;

        if (isSpirit()) {
            // CN: 元气弹 360° 持续追踪，每 tick 最多转 3°。 EN: Spirit Bomb: continuous 360° homing, max 3°/tick.
            EntityLivingBase t = targetLiving();
            if (t != null && t.isEntityAlive()) {
                double dx = t.posX + t.motionX * 3.0D - posX;
                double dy = (t.posY + t.getEyeHeight()) - posY;
                double dz = t.posZ + t.motionZ * 3.0D - posZ;
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len > 1.0E-4D) {
                    double cs = Math.sqrt(motionX * motionX + motionY * motionY + motionZ * motionZ);
                    if (cs < 1.0E-5D) cs = speed;
                    double cy = Math.toDegrees(Math.atan2(motionX, motionZ));
                    double cp = Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, motionY / cs))));
                    double dyaw = Math.toDegrees(Math.atan2(dx, dz));
                    double dpit = Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, dy / len))));
                    double ty = MathHelper.clamp_float((float) MathHelper.wrapAngleTo180_float((float) (dyaw - cy)), -3.0F, 3.0F);
                    double tp = MathHelper.clamp_float((float) (dpit - cp), -2.0F, 2.0F);
                    double yaw = Math.toRadians(cy + ty);
                    double pitch = Math.toRadians(cp + tp);
                    double cos = Math.cos(pitch);
                    motionX = Math.sin(yaw) * cos * speed;
                    motionY = Math.sin(pitch) * speed;
                    motionZ = Math.cos(yaw) * cos * speed;
                }
            }
        } else {
        // 连发最多拐两次弯，普通弹幕拐一次；每次修正后直线飞到下一次修正点。
        // Two short homing windows, but steer gradually (like a fast car),
        // not an instant snap at one tick.
        if (turnsLeft > 0 && turnWindowTicks == 0 && ticksInAir >= nextTurnTick) {
            turnsLeft--;
            turnWindowTicks = TURN_WINDOW;
            nextTurnTick = ticksInAir + TURN_WINDOW + 6;
        }
        if (turnWindowTicks > 0) {
            turnWindowTicks--;
            EntityLivingBase t = targetLiving();
            if (t != null && t.isEntityAlive()) {
                double dx = t.posX + t.motionX * 3.0D - posX;
                double dy = (t.posY + t.getEyeHeight()) - posY;
                double dz = t.posZ + t.motionZ * 3.0D - posZ;
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len > 1.0E-4D) {
                    double cs = Math.sqrt(motionX * motionX + motionY * motionY + motionZ * motionZ);
                    if (cs < 1.0E-5D) cs = speed;
                    double cy = Math.toDegrees(Math.atan2(motionX, motionZ));
                    double cp = Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, motionY / cs))));
                    double dyaw = Math.toDegrees(Math.atan2(dx, dz));
                    double dpit = Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, dy / len))));
                    double ty = MathHelper.clamp_float((float) MathHelper.wrapAngleTo180_float((float) (dyaw - cy)),
                        -MAX_TURN_PER_TICK, MAX_TURN_PER_TICK);
                    double tp = MathHelper.clamp_float((float) (dpit - cp), -MAX_TURN_PER_TICK * 0.6F, MAX_TURN_PER_TICK * 0.6F);
                    float remaining = MAX_TOTAL_BEND - turnedDeg;
                    if (remaining <= 0.0F) {
                        turnWindowTicks = 0;
                        turnsLeft = 0;
                    } else {
                        float step = (float) (Math.abs(ty) + Math.abs(tp) * 0.5D);
                        if (step > remaining) {
                            ty *= remaining / step;
                            tp *= remaining / step;
                        }
                        turnedDeg += (float) (Math.abs(ty) + Math.abs(tp) * 0.5D);
                    }
                    double yaw = Math.toRadians(cy + ty);
                    double pitch = Math.toRadians(cp + tp);
                    double cos = Math.cos(pitch);
                    motionX = Math.sin(yaw) * cos * speed;
                    motionY = Math.sin(pitch) * speed;
                    motionZ = Math.cos(yaw) * cos * speed;
                }
            }
        }
        }

        if (ticksInAir > maxLifetime
            || getDistanceSq(startX, startY, startZ) > maxDistance * maxDistance) {
            setDead();
            return;
        }

        Vec3 from = Vec3.createVectorHelper(posX, posY, posZ);
        Vec3 to = Vec3.createVectorHelper(posX + motionX, posY + motionY, posZ + motionZ);
        EntityLivingBase owner = ownerLiving();
        if (owner == null || !owner.isEntityAlive()) {
            setDead();
            return;
        }
        double radius = isSpirit() ? Math.min(3.5, visualSize() * .70) : Math.min(.8, visualSize() * .55);
        // A raised hand or an overhead Spirit Bomb can be on the far side of cover.
        KiContact hit = launchOrigin == null ? null : KiContact.trace(this, owner, launchOrigin, from, .1);
        launchOrigin = null;
        if (hit == null) hit = KiContact.trace(this, owner, from, to, radius);
        if (hit == null) {
            setPosition(to.xCoord, to.yCoord, to.zCoord);
            return;
        }
        setPosition(hit.point.xCoord, hit.point.yCoord, hit.point.zCoord);
        if (hit.victim != null && hit.victim.attackEntityFrom(new EntityDamageSourceIndirect("mob", this, owner).setProjectile(), damage)
                && !(hit.victim instanceof DbeMobEntity)) {
            double speed = Math.max(.001, Math.sqrt(motionX * motionX + motionZ * motionZ));
            hit.victim.addVelocity(motionX / speed * knockback, knockback * .35, motionZ / speed * knockback);
        }
        DbeKiImpact.spawn(worldObj, hit.point, Math.max(.55F, visualSize() * (isSpirit() ? 1.65F : 1.15F)), outerRgb());
        worldObj.playSoundAtEntity(this, "jinryuudragonbc:DBC3.force", barrage ? .08F : .8F, 1.05F + rand.nextFloat() * .15F);
        setDead();
    }

    public EntityLivingBase ownerLiving() {
        Entity e = ownerId < 0 ? null : worldObj.getEntityByID(ownerId);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    public EntityLivingBase targetLiving() {
        Entity e = targetId < 0 ? null : worldObj.getEntityByID(targetId);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    // ---------------------------------------------------------------- 视觉参数

    public float visualSize() {
        return dataWatcher.getWatchableObjectInt(DW_SIZE) / 100.0F;
    }

    public void setSize100(float size) {
        dataWatcher.updateObject(DW_SIZE, Integer.valueOf(MathHelper.clamp_int((int)(size * 100.0F), 10, 1000)));
    }

    public int outerRgb() {
        return dataWatcher.getWatchableObjectInt(DW_OUTER);
    }

    public void setOuterRgb(int rgb) {
        dataWatcher.updateObject(DW_OUTER, Integer.valueOf(rgb & 0xFFFFFF));
    }

    public boolean isBeam() {
        return dataWatcher.getWatchableObjectByte(DW_BEAM) != 0;
    }

    public boolean isDisc() {
        return dataWatcher.getWatchableObjectByte(DW_DISC) != 0;
    }

    public void setDisc(boolean disc) {
        dataWatcher.updateObject(DW_DISC, Byte.valueOf((byte) (disc ? 1 : 0)));
    }

    public boolean isSpirit() {
        return dataWatcher.getWatchableObjectByte(DW_SPIRIT) != 0;
    }

    public void setSpirit(boolean spirit) {
        dataWatcher.updateObject(DW_SPIRIT, Byte.valueOf((byte) (spirit ? 1 : 0)));
    }

    public void setBeam(boolean beam) {
        dataWatcher.updateObject(DW_BEAM, Byte.valueOf((byte) (beam ? 1 : 0)));
    }

    public int innerRgb() {
        return dataWatcher.getWatchableObjectInt(DW_INNER);
    }

    public void setInnerRgb(int rgb) {
        dataWatcher.updateObject(DW_INNER, Integer.valueOf(rgb & 0xFFFFFF));
    }

    // ---------------------------------------------------------------- 存档 / 生成包

    @Override
    public boolean writeToNBTOptional(NBTTagCompound tag) { return false; }

    @Override
    protected void writeEntityToNBT(NBTTagCompound tag) {
        tag.setInteger("Owner", ownerId);
        tag.setInteger("Target", targetId);
        tag.setFloat("Damage", damage);
        tag.setFloat("Speed", speed);
        tag.setFloat("Size", visualSize());
        tag.setInteger("Outer", outerRgb());
        tag.setInteger("Inner", innerRgb());
        tag.setBoolean("Beam", isBeam());
        tag.setBoolean("Barrage", barrage);
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound tag) {
        ownerId = tag.getInteger("Owner");
        targetId = tag.getInteger("Target");
        damage = tag.hasKey("Damage") ? tag.getFloat("Damage") : damage;
        speed = tag.hasKey("Speed") ? tag.getFloat("Speed") : speed;
        setSize100(tag.hasKey("Size") ? tag.getFloat("Size") : visualSize());
        setOuterRgb(tag.getInteger("Outer"));
        setInnerRgb(tag.getInteger("Inner"));
        setBeam(tag.getBoolean("Beam"));
        barrage = tag.getBoolean("Barrage");
    }

    @Override
    public void writeSpawnData(ByteBuf buf) {
        buf.writeInt(ownerId);
        buf.writeFloat(visualSize());
        buf.writeInt(outerRgb());
        buf.writeInt(innerRgb());
        buf.writeBoolean(isBeam());
    }

    @Override
    public void readSpawnData(ByteBuf buf) {
        ownerId = buf.readInt();
        setSize100(buf.readFloat());
        setOuterRgb(buf.readInt());
        setInnerRgb(buf.readInt());
        setBeam(buf.readBoolean());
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
