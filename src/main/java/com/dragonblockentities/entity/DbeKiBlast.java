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
    // Relative movement plus projectile prediction can leave the two sides a full step apart.
    private static final int DW_PUSH_X = 26, DW_PUSH_Y = 27, DW_PUSH_Z = 28;
    private static final int DW_CONTACT_TARGET = 29;
    private static final int FREE = Integer.MIN_VALUE;
    private Vec3 lastPush, currentPush;
    private int fullSize;
    private float previousShell, currentShell;
    private int settleTicks;

    private int ownerId = -1;
    private int targetId = -1;
    private float damage = 5.0F;
    private float speed = 1.0F;
    private float knockback = 0.4F;
    private static final byte RAIN = 2;
    private KiRain.Lane lane;
    private KiRain.Trace rainTrace;
    private float rainLimit = 1;
    private int rainContactTick = Integer.MAX_VALUE;

    public KiRain.Trace rainTrace() { return ticksInAir > rainContactTick ? null : rainTrace; }
    public float rainPartial(float partial) { return Math.min(partial, rainLimit); }

    void advanceRainVisual() {
        rainLimit = 1;
        if (rainTrace == null) rainTrace = new KiRain.Trace();
        if (lane == null) {
            // Older servers and rays released from a clash send ordinary motion.
            rainContactTick = Integer.MAX_VALUE;
            rainTrace.observe(posX, posY, posZ);
            setPosition(posX + motionX, posY + motionY, posZ + motionZ);
            return;
        }
        lane.sample(this, ticksInAir++, startX, startY, startZ);
        rainTrace.observe(lastTickPosX, lastTickPosY, lastTickPosZ);
        setPosition(lastTickPosX + motionX, lastTickPosY + motionY, lastTickPosZ + motionZ);
        Entity target = worldObj.getEntityByID(lane.target);
        if (target instanceof DbeMobEntity && KiBarrier.remaining((DbeMobEntity)target) > 0) {
            // The server's removal can arrive later than this contact. Once
            // the tip has hit the shell, do not draw its next predicted step.
            if (ticksInAir > rainContactTick) return;
            // Clip only the rendered tip on entry. A newly raised guard must
            // not pull a passing shot back or modify its tick history.
            Vec3 from = Vec3.createVectorHelper(lastTickPosX, lastTickPosY, lastTickPosZ);
            Vec3 end = Vec3.createVectorHelper(posX, posY, posZ);
            Vec3 rim = KiBarrier.intersection((DbeMobEntity)target, from, end, 0);
            if (rim != null && rim != from) {
                rainContactTick = ticksInAir;
                double step = from.squareDistanceTo(end);
                if (step > 1.e-12) rainLimit = (float)Math.sqrt(from.squareDistanceTo(rim)/step);
            }
        } else rainContactTick = Integer.MAX_VALUE;
    }

    void scatter(KiRain.Lane path) {
        lane = path;
        barrage = true;
        maxLifetime = path.ticks + 4;
        dataWatcher.updateObject(DW_BEAM, RAIN);
        path.velocity(this);
    }

    public boolean isRain() {
        return dataWatcher.getWatchableObjectByte(DW_BEAM) == RAIN;
    }
    // Server-only. A full volley can have eight overlapping impact tails.
    private boolean barrage, quickShot;
    void markBarrage() { barrage = true; }
    void markQuickShot() { quickShot = true; }
    // A terminal ray normally applies its own impulse after attackEntityFrom.
    // The defender already resolved this contact as a non-stopping hit.
    void suppressRainImpulse() { if (isRain()) knockback = 0; }

    private boolean harassment() {
        return (barrage || quickShot) && !isRain() && !isDisc() && !isSpirit() && !heavy;
    }

    // The damage of one rain contact is spread across the channel. It is not
    // the clash power of the technique. Only actual hostile intersections from
    // KiRival qualify, independent of which entity the world ticks first.
    private boolean interceptPellet(KiRival other, Vec3 from, Vec3 travel) {
        if (!(other.shot instanceof DbeKiBlast)) return false;
        DbeKiBlast shot = (DbeKiBlast)other.shot;
        DbeKiBlast pellet;
        if (isRain() && shot.harassment()) pellet = shot;
        else if (shot.isRain() && harassment()) pellet = this;
        else return false;
        double length = travel.lengthVector();
        double t = length > 0 ? Math.max(0, Math.min(1, other.along/length)) : 0;
        Vec3 point = from.addVector(travel.xCoord*t, travel.yCoord*t, travel.zCoord*t);
        pellet.setDead();
        DbeKiImpact.rain(worldObj, point, travel, DbeKiImpact.RAIN_INTERCEPT);
        return true;
    }
    // Server only. A converted DBC player projectile can share the visual
    // spirit flag without inheriting Goku's targeting or transformation rules.
    private boolean gatheredSpirit;
    void markGatheredSpirit() {
        setSpirit(true);
        gatheredSpirit = true;
    }
    boolean gatheredSpirit() { return gatheredSpirit; }
    static boolean permits(Entity shot, EntityLivingBase target) {
        return !(shot instanceof DbeKiBlast) || !((DbeKiBlast)shot).gatheredSpirit || SpiritBomb.allows(target);
    }
    private boolean heavy, held, released;
    boolean available() { return !held && !released; }
    float power() { return damage; }
    void markHeavy() { heavy = true; }

    // While pushing, Clash owns the centre. Do not home, consume lifetime, or deal damage.
    void holdForClash() {
        if (!held) fullSize = dataWatcher.getWatchableObjectInt(DW_SIZE);
        held = true;
        launchOrigin = null;
        motionX = motionY = motionZ = 0;
        velocityChanged = true;
    }

    // Reuse the visual-size watcher while collision and homing are suspended.
    // Return the quantized radius so that the beam ends exactly on the drawn rim.
    double setClashRadius(double radius) {
        double scale = isSpirit() ? .88 : .60;
        int size = MathHelper.clamp_int((int)Math.round(radius * 100 / scale), 10, fullSize);
        dataWatcher.updateObject(DW_SIZE, size);
        return size * scale / 100;
    }

    public float shellRadius(float partial) {
        float size = currentShell == 0 ? visualSize() : previousShell + (currentShell - previousShell) * partial;
        return isSpirit() ? size * .88F : Math.max(.12F, size * .60F);
    }

    void pushTo(double x, double y, double z) {
        setPosition(x, y, z);
        dataWatcher.updateObject(DW_PUSH_X, (int)Math.round(x * 64));
        dataWatcher.updateObject(DW_PUSH_Y, (int)Math.round(y * 64));
        dataWatcher.updateObject(DW_PUSH_Z, (int)Math.round(z * 64));
    }

    public boolean inClash() { return dataWatcher.getWatchableObjectInt(DW_PUSH_X) != FREE; }

    void showContact(EntityLivingBase opponent) {
        dataWatcher.updateObject(DW_CONTACT_TARGET, opponent.getEntityId());
    }

    public Vec3 contactAxis() {
        int id = dataWatcher.getWatchableObjectInt(DW_CONTACT_TARGET);
        if (id < 0 || !inClash()) return null;
        Entity other = worldObj.getEntityByID(id);
        Entity source = ownerLiving();
        if (other == null || source == null) return null;
        return Vec3.createVectorHelper(other.posX - source.posX,
            other.boundingBox.minY - source.boundingBox.minY + .65 * (other.height - source.height),
            other.posZ - source.posZ).normalize();
    }

    public Vec3 pushPosition(float partial) {
        if (!inClash()) return null;
        if (currentPush == null) return readPush();
        return between(lastPush, currentPush, partial);
    }

    private static Vec3 between(Vec3 from, Vec3 to, double fraction) {
        return from.addVector((to.xCoord - from.xCoord) * fraction, (to.yCoord - from.yCoord) * fraction,
                (to.zCoord - from.zCoord) * fraction);
    }

    private Vec3 readPush() {
        return Vec3.createVectorHelper(dataWatcher.getWatchableObjectInt(DW_PUSH_X) / 64D,
            dataWatcher.getWatchableObjectInt(DW_PUSH_Y) / 64D, dataWatcher.getWatchableObjectInt(DW_PUSH_Z) / 64D);
    }

    void releaseFromClash(EntityLivingBase target) {
        held = false;
        released = true;
        dataWatcher.updateObject(DW_SIZE, fullSize);
        dataWatcher.updateObject(DW_PUSH_X, FREE);
        targetId = target.getEntityId();
        Vec3 aim = aimAt(target);
        if (aim == null) { setDead(); return; }
        motionX = aim.xCoord * speed;
        motionY = aim.yCoord * speed;
        motionZ = aim.zCoord * speed;
        velocityChanged = true;
    }
    private KiGuidance guidance;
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
        dataWatcher.addObject(DW_PUSH_X, FREE);
        dataWatcher.addObject(DW_PUSH_Y, 0);
        dataWatcher.addObject(DW_PUSH_Z, 0);
        dataWatcher.addObject(DW_CONTACT_TARGET, -1);
        // 注意：直接继承 Entity 时不要调 super.entityInit()（Entity 里是抽象方法）
        this.dataWatcher.addObject(DW_SIZE, Integer.valueOf(90));       // 视觉大小 × 100
        this.dataWatcher.addObject(DW_OUTER, Integer.valueOf(0x4FC3FF)); // 外圈颜色
        this.dataWatcher.addObject(DW_INNER, Integer.valueOf(0xFFFFFF)); // 边缘/光晕颜色（DMZ 的 border color）
        this.dataWatcher.addObject(DW_BEAM, Byte.valueOf((byte) 0)); // 0 气弹，1 光束，2 分散气功
        this.dataWatcher.addObject(DW_DISC, Byte.valueOf((byte) 0)); // 1 = 气元斩圆盘（客户端按 drawDisk 渲染）
        this.dataWatcher.addObject(DW_SPIRIT, Byte.valueOf((byte) 0)); // 1 = 元气弹
    }

    /** 由技能系统在 spawn 之前调用：定位、锁目标、给初速（不在这里 spawn）。 */
    public void setup(EntityLivingBase owner, EntityLivingBase target, double x, double y, double z,
                      float size, int outerRgb, int innerRgb, float damage, float speed,
                      float knockback, boolean beam) {
        setup(owner, target, x, y, z, size, outerRgb, innerRgb, damage, speed, knockback, beam, KiGuidance.LIMIT, 0.0F);
    }

    public void setup(EntityLivingBase owner, EntityLivingBase target, double x, double y, double z,
                      float size, int outerRgb, int innerRgb, float damage, float speed,
                      float knockback, boolean beam, int homingTurns, float spreadRadians) {
        setup(owner, target, x, y, z, size, outerRgb, innerRgb, damage, speed, knockback, beam, homingTurns, spreadRadians, null);
    }

    void setup(EntityLivingBase owner, EntityLivingBase target, double x, double y, double z,
               float size, int outerRgb, int innerRgb, float damage, float speed, float knockback,
               boolean beam, int homingTurns, float spreadRadians, Vec3 aim) {
        guidance = homingTurns > 0 ? new KiGuidance(homingTurns) : null;
        this.ownerId = owner == null ? -1 : owner.getEntityId();
        // A telegraphed initial aim is not the identity of the target. In
        // particular a Spirit Bomb aimed during a cast must retain its lock.
        this.targetId = target == null || aim != null && guidance == null ? -1 : target.getEntityId();
        if (owner != null) launchOrigin = Vec3.createVectorHelper(owner.posX, owner.posY + owner.height * .55, owner.posZ);
        this.setPosition(x, y, z);
        this.startX = x;
        this.startY = y;
        this.startZ = z;
        this.damage = damage;
        this.speed = speed;
        this.knockback = knockback;
        this.setBeam(beam);
        this.setSize100(size);
        this.setOuterRgb(outerRgb);
        this.setInnerRgb(innerRgb);
        // Launch along the telegraphed direction. Subsequent bends are server-owned.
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
            if (inClash()) {
                rainTrace = null;
                lane = null;
                Vec3 next = readPush();
                lastPush = currentPush == null ? next : currentPush;
                previousShell = currentShell == 0 ? visualSize() : currentShell;
                // A descending Spirit Bomb can cross several blocks before the lock
                // packet arrives. Ease the drawn centre and radius onto the live
                // target together. Late trackers start directly at the contact.
                if (settleTicks > 0) {
                    float step = 1f / settleTicks--;
                    currentPush = between(lastPush, next, step);
                    currentShell = previousShell + (visualSize() - previousShell) * step;
                } else {
                    currentPush = next;
                    currentShell = visualSize();
                }
                setPosition(next.xCoord, next.yCoord, next.zCoord);
                return;
            }
            lastPush = currentPush = null;
            if (isRain()) {
                // A bright tail can still be visible when the tip leaves the frame.
                ignoreFrustumCheck = true;
                advanceRainVisual();
                return;
            }
            // 客户端：按同步来的速度外推（和原版箭一个套路），服务端的校正包会随时拉回来。
            // 只做位移，不做碰撞/伤害。
            setPosition(posX + motionX, posY + motionY, posZ + motionZ);
            if (isSpirit()) {
                lastPush = currentPush = Vec3.createVectorHelper(posX, posY, posZ);
                settleTicks = 3;
            }
            if (isSpirit() || currentShell > 0) {
                // Collision size is restored immediately on release. Ease the shell back out.
                previousShell = currentShell == 0 ? visualSize() : currentShell;
                currentShell = Math.min(visualSize(), previousShell * 1.15f);
            }
            return;
        }
        if (held) return;
        ticksInAir++;

        EntityLivingBase owner = ownerLiving();
        if (owner == null || !owner.isEntityAlive()) { setDead(); return; }
        EntityLivingBase target = targetLiving();
        if (gatheredSpirit && targetId >= 0 && !permits(this, target)) { setDead(); return; }
        if (target != null && (guidance != null || gatheredSpirit) && (!released || gatheredSpirit)) {
            if (KiGuidance.valid(owner, target)) {
                Vec3 heading = Vec3.createVectorHelper(motionX, motionY, motionZ).normalize();
                Vec3 desired = KiGuidance.aim(Vec3.createVectorHelper(posX,posY,posZ), target, speed, gatheredSpirit ? null : heading);
                Vec3 next = gatheredSpirit ? KiGuidance.toward(heading,desired,Math.toRadians(6))
                        : guidance.steer(heading,desired);
                if (next.squareDistanceTo(heading) > 1.e-10) {
                    motionX = next.xCoord * speed;
                    motionY = next.yCoord * speed;
                    motionZ = next.zCoord * speed;
                    velocityChanged = true;
                }
            } else stopTracking();
        }

        if (ticksInAir > maxLifetime
            || getDistanceSq(startX, startY, startZ) > maxDistance * maxDistance) {
            setDead();
            return;
        }

        Vec3 from = Vec3.createVectorHelper(posX, posY, posZ);
        Vec3 to = Vec3.createVectorHelper(posX + motionX, posY + motionY, posZ + motionZ);
        double radius = isSpirit() ? Math.min(3.5, visualSize() * .70) : Math.min(.8, visualSize() * .55);
        // A raised hand or an overhead Spirit Bomb can be on the far side of cover.
        KiContact hit = launchOrigin == null ? null : KiContact.trace(this, owner, launchOrigin, from, .1);
        launchOrigin = null;
        if (hit == null) hit = KiContact.trace(this, owner, from, to, radius);
        if (!released) {
            Vec3 travel = Vec3.createVectorHelper(motionX, motionY, motionZ);
            KiRival other = KiRival.first(this, owner, from, travel.normalize(), travel.lengthVector(), radius, hit);
            if (other != null) {
                if (interceptPellet(other, from, travel)) {
                    if (isDead) return;
                } else if (Clash.tryBall(this, owner, damage, other) || other.collide(this, damage, visualSize())) {
                    return;
                }
            }
        }
        if (hit == null) {
            KiAbsorption.warn(this,owner,to,Vec3.createVectorHelper(motionX,motionY,motionZ),radius);
            setPosition(to.xCoord, to.yCoord, to.zCoord);
            return;
        }
        setPosition(hit.point.xCoord, hit.point.yCoord, hit.point.zCoord);
        boolean repeated = hit.victim != null && lane != null && !released && !lane.fan.firstContact(hit.victim);
        if (repeated && KiBarrier.glint(hit.victim, hit.point, Vec3.createVectorHelper(motionX, motionY, motionZ))) {
            setDead();
            return;
        }
        if (hit.victim != null && !repeated) {
            if (KiAbsorption.take(this,owner,hit.victim,Vec3.createVectorHelper(motionX,motionY,motionZ),
                    damage,outerRgb(),visualSize(),false,isDisc())) return;
            double before=KiImpulse.life(hit.victim);
            Vec3 direction=KiImpulse.direction(this,owner,hit.victim);
            TitanBattle.hit(hit.victim, new EntityDamageSourceIndirect("mob", this, owner).setProjectile(), damage);
            if (KiImpulse.life(hit.victim)<before && knockback>0) {
                boolean large=heavy || isSpirit() || released;
                double speed=barrage || isDisc() ? Math.min(.24,knockback)
                        : Math.min(1.45,Math.max(large?1.2:.72,knockback));
                KiImpulse.apply(hit.victim,direction,speed,speed*.24,false);
            }
        }
        if (isRain()) DbeKiImpact.rain(worldObj, hit.point, Vec3.createVectorHelper(-motionX, -motionY, -motionZ),
                hit.victim != null && !repeated ? DbeKiImpact.RAIN_BODY : KiRain.BLUE);
        else DbeKiImpact.spawn(worldObj, hit.point, Math.max(.55F, visualSize() * (isSpirit() ? 1.65F : 1.15F)), outerRgb(),
                isDisc() ? DbeKiImpact.CUT : barrage ? DbeKiImpact.VOLLEY
                        : isSpirit() || heavy ? DbeKiImpact.NOVA : DbeKiImpact.KI);
        worldObj.playSoundAtEntity(this, "jinryuudragonbc:DBC3.force", barrage ? .08F : .8F, 1.05F + rand.nextFloat() * .15F);
        setDead();
    }

    public EntityLivingBase ownerLiving() {
        Entity e = ownerId < 0 ? null : worldObj.getEntityByID(ownerId);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    void stopTracking() {
        targetId = -1;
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
        return dataWatcher.getWatchableObjectByte(DW_BEAM) == 1;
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
        if (quickShot) tag.setBoolean("QuickShot", true);
        if (isRain()) tag.setBoolean("Rain", true);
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
        quickShot = tag.getBoolean("QuickShot");
        if (tag.getBoolean("Rain")) dataWatcher.updateObject(DW_BEAM, RAIN);
    }

    @Override
    public void writeSpawnData(ByteBuf buf) {
        buf.writeInt(ownerId);
        buf.writeFloat(visualSize());
        buf.writeInt(outerRgb());
        buf.writeInt(innerRgb());
        // Keep the existing one-byte visual discriminator (0 orb, 1 beam, 2 rain).
        buf.writeByte(dataWatcher.getWatchableObjectByte(DW_BEAM));
        if (lane != null && !released && !inClash()) {
            buf.writeDouble(startX).writeDouble(startY).writeDouble(startZ).writeByte(ticksInAir);
            lane.write(buf);
        }
    }

    @Override
    public void readSpawnData(ByteBuf buf) {
        ownerId = buf.readInt();
        setSize100(buf.readFloat());
        setOuterRgb(buf.readInt());
        setInnerRgb(buf.readInt());
        dataWatcher.updateObject(DW_BEAM, buf.readByte());
        if (isRain() && buf.readableBytes() >= 3*8 + 1 + KiRain.Lane.WIRE_BYTES) {
            startX = buf.readDouble(); startY = buf.readDouble(); startZ = buf.readDouble();
            ticksInAir = buf.readUnsignedByte();
            lane = new KiRain.Lane(buf);
        }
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
