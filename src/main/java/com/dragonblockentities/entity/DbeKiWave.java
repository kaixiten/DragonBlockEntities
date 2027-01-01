package com.dragonblockentities.entity;

import com.dragonblockentities.skill.SkillRegistry;
import cpw.mods.fml.common.registry.IEntityAdditionalSpawnData;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EntityDamageSourceIndirect;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** Server-authoritative channel. Late viewers reconstruct every bend from its launch direction. */
public class DbeKiWave extends Entity implements IEntityAdditionalSpawnData {
    private static final int DW_LENGTH = 20, DW_WIDTH = 21, DW_MAIN = 22, DW_BORDER = 23;
    private static final int DW_YAW = 24, DW_PITCH = 25, DW_OWNER = 26, DW_SPIRAL = 29;
    public static final float MAX_RANGE = 64;
    double muzzleHeight() { return isSpiral() ? .765 : .65; }
    double muzzleForward() {
        return isSpiral() || ownerLiving() instanceof net.minecraft.entity.player.EntityPlayer ? .64 : 1.1;
    }
    private int ownerId = -1, targetId = -1, life = 23;
    private int visualSkillId;
    private static final int DW_BEND = 12;
    private WavePath path;
    private boolean trackingStopped;

    private void guide(EntityLivingBase owner, Vec3 from, Vec3 launch) {
        if (!available() || trackingStopped
                || owner instanceof net.minecraft.entity.player.EntityPlayer) return;
        EntityLivingBase target = targetLiving();
        if (target == null || !KiGuidance.valid(owner,target)) return;
        float at = waveLength();
        if (at >= MAX_RANGE || path != null && !path.available(at)) return;
        Vec3 tip = tip(from,at);
        Vec3 direction = headDirection();
        Vec3 desired = KiGuidance.aim(tip,target,pathStep(),direction);
        if (!KiGuidance.needsTurn(direction,desired)) return;
        if (path == null) path = new WavePath(launch,pathStep());
        int command = path.encode(at,desired);
        dataWatcher.updateObject(DW_BEND + path.size(),command);
        path.append(command);
    }

    private void receiveBends() {
        if (dataWatcher.getWatchableObjectInt(DW_CLASH)!=0) { path=null; return; }
        for (int i=path==null?0:path.size();i<KiGuidance.LIMIT;i++) {
            int command=dataWatcher.getWatchableObjectInt(DW_BEND+i);
            if (command==0) break;
            if (path==null) path=new WavePath(beamDir(),pathStep());
            path.append(command);
        }
    }
    public boolean bent() { return path!=null; }
    public Vec3 offset(double distance) {
        if (path!=null) return path.offset(distance);
        Vec3 d=beamDir();
        return Vec3.createVectorHelper(d.xCoord*distance,d.yCoord*distance,d.zCoord*distance);
    }
    private Vec3 tip(Vec3 from,double distance) {
        Vec3 delta=offset(distance);
        return from.addVector(delta.xCoord,delta.yCoord,delta.zCoord);
    }
    Vec3 headDirection() {
        return path==null?beamDir():path.direction(path.index(Math.max(0,waveLength()-.005)));
    }
    Vec3 head() { return tip(beamOrigin(1),waveLength()); }
    public float pathStep() { return isSpiral()?6F:WavePath.STEP; }
    public Vec3 tangent(double distance) { return path==null?beamDir():path.direction(path.index(distance)); }


    void setVisualSkillId(int id) { visualSkillId = id; }
    public int visualSkillId() { return visualSkillId; }
    public boolean isThunderShock() { return visualSkillId == SkillRegistry.THUNDER_SHOCK.id; }
    private float damage, previousLength = -1, clientLength = -1;
    private double startX, startY, startZ;
    private EntityLivingBase blocker;
    private int nextHit;
    private boolean hitWall, shockSpent;
    Clash clash;
    private static final int DW_CLASH = 27, DW_CLASH_ORB = 28;
    private boolean released;

    boolean available() { return !released && clash == null && !hitWall && blocker == null; }
    float power() { return damage; }

    public boolean drawsContact() { return dataWatcher.getWatchableObjectInt(DW_CLASH) == 1; }

    void channel(Clash duel, boolean contact, int orbId) {
        path = null;
        trackingStopped = true;
        clash = duel;
        dataWatcher.updateObject(DW_CLASH_ORB, orbId);
        dataWatcher.updateObject(DW_CLASH, duel == null ? 2 : contact ? 1 : 3);
        if (duel == null) {
            released = true;
            life = ticksExisted + 18;
        }
    }

    // Share a single contact point while both channels push against each other.
    void aimAt(Vec3 point) {
        EntityLivingBase caster = ownerLiving();
        if (caster == null) return;
        Vec3 d = Vec3.createVectorHelper(point.xCoord - caster.posX,
                point.yCoord - caster.posY - caster.height * muzzleHeight(), point.zCoord - caster.posZ);
        double dist = d.lengthVector();
        dataWatcher.updateObject(DW_YAW, (int)Math.round(Math.toDegrees(Math.atan2(d.xCoord, d.zCoord)) * 100));
        dataWatcher.updateObject(DW_PITCH, (int)Math.round(Math.toDegrees(Math.asin(
                MathHelper.clamp_double(-d.yCoord / Math.max(.01, dist), -1, 1))) * 100));
        setLength100((float)Math.max(0, dist - muzzleForward()));
    }
    private boolean pushing;
    private List<EntityLivingBase> pierced;

    public DbeKiWave(World world) {
        super(world);
        setSize(.6F, .6F);
        noClip = true;
        ignoreFrustumCheck = true;
        renderDistanceWeight = 4;
    }

    @Override
    protected void entityInit() {
        for (int i=0;i<KiGuidance.LIMIT;i++) dataWatcher.addObject(DW_BEND+i,0);
        dataWatcher.addObject(DW_LENGTH, 0);
        dataWatcher.addObject(DW_WIDTH, 90);
        dataWatcher.addObject(DW_MAIN, 0x4FC3FF);
        dataWatcher.addObject(DW_BORDER, 0xffffff);
        dataWatcher.addObject(DW_YAW, 0);
        dataWatcher.addObject(DW_PITCH, 0);
        dataWatcher.addObject(DW_OWNER, -1);
        dataWatcher.addObject(DW_SPIRAL, 0);
        dataWatcher.addObject(DW_CLASH, 0);
        dataWatcher.addObject(DW_CLASH_ORB, -1);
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
            receiveBends();
            previousLength = clientLength < 0 ? 0 : clientLength;
            clientLength = waveLength();
            return;
        }
        EntityLivingBase owner = ownerLiving();
        if (clash != null) return;
        if (owner == null || !owner.isEntityAlive() || ticksExisted > life) {
            setDead();
            return;
        }
        Vec3 from = beamOrigin(1);
        setPosition(from.xCoord, from.yCoord, from.zCoord);
        Vec3 dir = beamDir();
        guide(owner,from,dir);
        boolean piercing=isSpiral();
        float speed=owner instanceof net.minecraft.entity.player.EntityPlayer?(piercing?5F:3.6F):pathStep();
        float reach=Math.min(MAX_RANGE,waveLength()+speed);
        double radius=piercing?.14:waveWidth()*.62;
        if(piercing && pierced==null) pierced=new ArrayList<>();
        // Include the gap between the chest and the visible muzzle. Beyond it
        // solids, clashes and piercing hits all follow the same polyline.
        Vec3 chest=Vec3.createVectorHelper(owner.posX,owner.posY+owner.height*muzzleHeight(),owner.posZ);
        KiContact hit=null;
        float reached=reach;
        Vec3 cursor=from;
        int last=path==null?0:path.index(reach-.005);
        for(int i=0;i<=last;i++) {
            float base=i*speed;
            Vec3 end=tip(from,i==last?reach:(i+1)*speed);
            if(path!=null)dir=path.direction(i);
            Vec3 start=i==0?chest:cursor;
            boolean checked=false;
            while(true) {
                hit=KiContact.trace(this,owner,start,end,radius,piercing?pierced:null);
                if(!checked && available() && Clash.tryBeam(this,owner,cursor,dir,(float)cursor.distanceTo(end),hit)) return;
                checked=true;
                if(hit==null)break;
                reached=i==0?(float)Math.max(0,chest.distanceTo(hit.point)-muzzleForward())
                        :base+(float)cursor.distanceTo(hit.point);
                if(!piercing || hit.victim==null)break;
                EntityLivingBase victim=hit.victim;
                setLength100(reached);
                if(KiAbsorption.take(this,owner,victim,dir,damage,mainRgb(),waveWidth(),true,false))return;
                pierced.add(victim);
                double vx=victim.motionX, vy=victim.motionY, vz=victim.motionZ;
                TitanBattle.hit(victim, new EntityDamageSourceIndirect("mob",this,owner).setProjectile(),damage);
                // The piercing channel has no push, even on vanilla targets.
                if(victim.isEntityAlive() && !(victim instanceof DbeMobEntity)) {
                    victim.motionX=vx;
                    victim.motionY=vy;
                    victim.motionZ=vz;
                }
            }
            if(hit!=null)break;
            cursor=end;
        }
        if (hit == null) {
            setLength100(reach);
            if (reach < MAX_RANGE) warnAhead(owner,dir,speed,radius);
            pushing = false;
            blocker = null;
            hitWall = false;
            return;
        }
        trackingStopped=true;
        setLength100(reached);
        if(piercing) { hitWall=true;return; }
        boolean first = hit.victim == null ? !hitWall : hit.victim != blocker;
        if (first && KiAbsorption.take(this,owner,hit.victim,dir,damage,mainRgb(),waveWidth(),true,false)) return;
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
        if (first || blocker == null) pushing = false;
        if (blocker == null) return;
        if (first || ticksExisted >= nextHit) {
            nextHit = ticksExisted + 5;
            double before = KiImpulse.life(blocker);
            TitanBattle.hit(blocker, new EntityDamageSourceIndirect("mob", this, owner).setProjectile(), first ? damage : damage * .4F);
            if (KiImpulse.life(blocker) < before) {
                if (isThunderShock()) shockOnce(blocker);
                else if (KiImpulse.movable(blocker)) pushing = true;
            }
        }
        if (pushing) {
            // Push only while the beam is actually touching a player. Replace
            // the previous velocity instead of adding to it each channel tick.
            double pushSpeed = released ? .69 : .46;
            double lift = first ? .09 : .012;
            if (blocker instanceof EntityPlayer && !(owner instanceof EntityPlayer)) {
                // DBC flight coasts after contact ends. Compensate for the
                // extra glide without changing the player's flight state.
                boolean flying = AerialCombat.playerFlying((EntityPlayer)blocker);
                pushSpeed = (flying ? .72 : .92) * (released ? 4.0 / 3.0 : 1);
                lift = first ? .15 : .045;
            }
            KiImpulse.apply(blocker, dir, pushSpeed, lift, true);
        }
    }

    private void warnAhead(EntityLivingBase owner,Vec3 dir,double speed,double radius) {
        speed=Math.min(speed,(MAX_RANGE-waveLength())*.25);
        if (speed>0) KiAbsorption.warn(this,owner,head(),
                Vec3.createVectorHelper(dir.xCoord*speed,dir.yCoord*speed,dir.zCoord*speed),radius);
    }

    // One pulse for the whole channel, even if the target steps out and back in.
    // Leave existing effects and the defender's movement input alone.
    private void shockOnce(EntityLivingBase victim) {
        if (shockSpent) return;
        shockSpent = true;
        if (!KiImpulse.movable(victim) || victim.isPotionActive(Potion.moveSlowdown)
                || victim instanceof DbeMobEntity && ((DbeMobEntity) victim).companion.bound()) return;
        victim.addPotionEffect(new PotionEffect(Potion.moveSlowdown.id, 12, 0));
    }

    public EntityLivingBase ownerLiving() {
        int id = ownerId >= 0 ? ownerId : dataWatcher.getWatchableObjectInt(DW_OWNER);
        Entity e = id < 0 || worldObj == null ? null : worldObj.getEntityByID(id);
        return e instanceof EntityLivingBase ? (EntityLivingBase) e : null;
    }

    boolean aimedAt(Entity target) {
        return targetId >= 0 && target.getEntityId() == targetId && target.worldObj == worldObj;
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
        dataWatcher.updateObject(DW_LENGTH, Integer.valueOf(MathHelper.clamp_int(Math.round(v*100F), 0, (int)(MAX_RANGE * 100.0F))));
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
        // A local player's posY is at eye height. The remote player and server use feet.
        double root = owner.boundingBox.minY + (owner.lastTickPosY - owner.posY) * (1 - partial);
        double forward = muzzleForward();
        return Vec3.createVectorHelper(
            owner.lastTickPosX + (owner.posX - owner.lastTickPosX) * partial + d.xCoord * forward,
            root + owner.height * muzzleHeight() + d.yCoord * forward,
            owner.lastTickPosZ + (owner.posZ - owner.lastTickPosZ) * partial + d.zCoord * forward);
    }

    public float renderLength(float partial) {
        return renderLength(partial, beamOrigin(partial), beamDir());
    }

    public float renderLength(float partial, Vec3 origin, Vec3 dir) {
        // During the catch the shell is still settling onto the firing line. End
        // the visible beam at its near surface, without rotating the shot.
        int id = dataWatcher.getWatchableObjectInt(DW_CLASH_ORB);
        Entity other = id < 0 ? null : worldObj.getEntityByID(id);
        if (other instanceof DbeKiBlast) {
            DbeKiBlast orb = (DbeKiBlast)other;
            Vec3 center = orb.pushPosition(partial);
            if (center != null) {
                Vec3 toCenter = Vec3.createVectorHelper(center.xCoord - origin.xCoord,
                        center.yCoord - origin.yCoord, center.zCoord - origin.zCoord);
                double along = toCenter.dotProduct(dir);
                double radius = orb.shellRadius(partial);
                double chord = radius * radius - (toCenter.dotProduct(toCenter) - along * along);
                if (along > 0 && chord >= 0) return (float)Math.max(0, along - Math.sqrt(chord));
            }
        }
        return clientLength < 0 ? waveLength() : previousLength + (clientLength - previousLength) * partial;
    }

    public float remainingTicks(float partial) {
        return dataWatcher.getWatchableObjectInt(DW_CLASH) != 0 ? 12 : Math.max(0, life - ticksExisted - partial);
    }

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
