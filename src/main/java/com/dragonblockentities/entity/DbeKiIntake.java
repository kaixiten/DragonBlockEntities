package com.dragonblockentities.entity;

import cpw.mods.fml.common.registry.IEntityAdditionalSpawnData;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/**
 * After contact the kinetic shot is spent. A visual continuation of its actual
 * path drains into one target, without a second hitbox, owner or damage timer.
 */
public final class DbeKiIntake extends Entity implements IEntityAdditionalSpawnData {
    private int receiver;
    private boolean palm;
    private int tint;
    private float radius;
    private boolean disc, spirit;
    private int core, sourceAge;
    private float approach;
    private int duration;
    private long firstUpdateNanos;
    private Vec3 out;
    private Vec3[] trail = new Vec3[0];

    public DbeKiIntake(World world) {
        super(world);
        noClip = true;
        ignoreFrustumCheck = true;
        renderDistanceWeight = 10;
        setSize(.2f,.2f);
    }

    static int begin(Entity shot, EntityLivingBase caster, EntityLivingBase target, boolean palm,
                      Vec3 incoming, int tint, float size, boolean beam, boolean disc) {
        DbeKiIntake effect = new DbeKiIntake(target.worldObj);
        effect.receiver = target.getEntityId();
        effect.palm = palm;
        effect.tint = tint & 0xffffff;
        effect.radius = Math.max(.22f, Math.min(3.5f, size));
        effect.disc = disc;
        effect.core=0xffffff;
        effect.sourceAge=shot.ticksExisted;
        effect.approach=(float)Math.min(2.1,Math.max(.58,incoming.lengthVector()*.72));
        Vec3 muzzle=null;
        if (shot instanceof DbeKiBlast) {
            DbeKiBlast b=(DbeKiBlast)shot;
            effect.core=b.innerRgb();
            effect.spirit=b.isSpirit();
            effect.radius=b.shellRadius(1);
        } else if (shot instanceof DbeKiWave) {
            DbeKiWave w=(DbeKiWave)shot;
            effect.core=w.borderRgb();
            effect.radius=Math.max(.095f,(w.isSpiral() || w.isThunderShock()
                    || w.visualSkillId()==com.dragonblockentities.skill.SkillRegistry.FINGER_BEAM.id?.19f:.62f)*w.waveWidth());
        } else {
            KiRival original=KiRival.read(shot,cpw.mods.fml.common.Loader.isModLoaded("customnpcs"));
            if (original!=null) {
                effect.spirit=original.spirit;
                muzzle=original.rayOrigin;
            }
        }
        effect.duration = beam ? 12 : size > 1.3f ? 16 : 10;
        effect.out = Vec3.createVectorHelper(-incoming.xCoord,-incoming.yCoord,-incoming.zCoord).normalize();
        effect.setPosition(target.posX, target.posY + target.height * .6, target.posZ);
        if (beam && shot instanceof DbeKiWave) {
            DbeKiWave wave=(DbeKiWave)shot;
            Vec3 origin=wave.beamOrigin(1);
            int count=wave.bent() ? (int)Math.ceil(wave.waveLength()/wave.pathStep()) : 1;
            effect.trail = new Vec3[Math.min(15,Math.max(1,count))];
            for(int i=0;i<effect.trail.length;i++) {
                Vec3 delta=wave.offset(i*wave.pathStep());
                effect.trail[i]=origin.addVector(delta.xCoord,delta.yCoord,delta.zCoord);
            }
        } else if (beam) {
            effect.trail = new Vec3[]{ muzzle!=null ? muzzle : Vec3.createVectorHelper(caster.posX,caster.posY+caster.height*.67,caster.posZ) };
        }
        target.worldObj.spawnEntityInWorld(effect);
        return effect.duration;
    }

    public EntityLivingBase receiver() {
        Entity e=worldObj.getEntityByID(receiver);
        return e instanceof EntityLivingBase ? (EntityLivingBase)e : null;
    }
    public boolean palm() { return palm; }
    public Vec3 anchor(EntityLivingBase body, float partial, Vec3 hand) {
        if (body==null) return Vec3.createVectorHelper(posX,posY,posZ);
        EntityLivingBase living=body;
        double x=body.lastTickPosX+(body.posX-body.lastTickPosX)*partial;
        double y=body.lastTickPosY+(body.posY-body.lastTickPosY)*partial;
        double z=body.lastTickPosZ+(body.posZ-body.lastTickPosZ)*partial;
        if (palm) {
            if (hand!=null) return Vec3.createVectorHelper(x+hand.xCoord,y+hand.yCoord,z+hand.zCoord);
            double yaw=Math.toRadians(living.prevRenderYawOffset+net.minecraft.util.MathHelper.wrapAngleTo180_float(
                    living.renderYawOffset-living.prevRenderYawOffset)*partial);
            double f=body.height*.405, r=body.height*.125;
            return Vec3.createVectorHelper(x-Math.sin(yaw)*f-Math.cos(yaw)*r,y+body.height*.765,
                    z+Math.cos(yaw)*f-Math.sin(yaw)*r);
        }
        // Keep the focus just outside the chest on the side the attack came from.
        double scale=Math.min(.41,body.width*.38);
        return Vec3.createVectorHelper(x+out.xCoord*scale,y+body.height*.59+out.yCoord*scale,z+out.zCoord*scale);
    }
    public int tint() { return tint; }
    public float radius() { return radius; }
    public boolean disc() { return disc; }
    public boolean spirit() { return spirit; }
    public int core() { return core; }
    public float age(float partial) { return sourceAge+ticksExisted+partial; }
    public float approach() { return approach; }
    public Vec3 out() { return out; }
    public Vec3[] trail() { return trail; }
    public float progress(float partial) { return Math.min(1,(ticksExisted+partial)/Math.max(1,duration)); }

    @Override protected void entityInit() {}
    @Override public void onUpdate() {
        super.onUpdate();
        if (!worldObj.isRemote && ticksExisted == 1) firstUpdateNanos = System.nanoTime();
        Entity target = worldObj.getEntityByID(receiver);
        if ((target != null && !target.isEntityAlive()) || (ticksExisted >= duration && playbackAge() >= duration)) {
            setDead();
        }
    }

    private int playbackAge() {
        boolean client = worldObj.isRemote;
        long elapsed = client || ticksExisted <= 1 ? 0 : System.nanoTime() - firstUpdateNanos;
        return playbackAge(ticksExisted, client, elapsed);
    }

    // A server can run dozens of catch-up ticks before the next client frame.
    // Use the same bounded visual age for removal and late tracking. At low TPS
    // the normal tick count wins. Clients still play at their own tick rate.
    static int playbackAge(int age, boolean client, long elapsedNanos) {
        if (client || age <= 1) return age;
        return (int) Math.min(age, 1L + Math.max(0L, elapsedNanos) / 50_000_000L);
    }

    @Override public boolean writeToNBTOptional(NBTTagCompound n) { return false; }
    @Override protected void writeEntityToNBT(NBTTagCompound n) {}
    @Override protected void readEntityFromNBT(NBTTagCompound n) { setDead(); }
    private static void writeVector(ByteBuf buf,Vec3 v) {
        buf.writeDouble(v.xCoord).writeDouble(v.yCoord).writeDouble(v.zCoord);
    }
    private static Vec3 readVector(ByteBuf buf) {
        return Vec3.createVectorHelper(buf.readDouble(),buf.readDouble(),buf.readDouble());
    }
    @Override public void writeSpawnData(ByteBuf buf) {
        buf.writeInt(receiver).writeBoolean(palm).writeInt(tint).writeFloat(radius)
                .writeBoolean(disc).writeByte(duration).writeByte(playbackAge());
        buf.writeBoolean(spirit).writeInt(core).writeInt(sourceAge).writeFloat(approach);
        writeVector(buf,out);
        buf.writeByte(trail.length);
        for(Vec3 point:trail) writeVector(buf,point);
    }
    @Override public void readSpawnData(ByteBuf buf) {
        receiver=buf.readInt(); palm=buf.readBoolean(); tint=buf.readInt(); radius=buf.readFloat();
        disc=buf.readBoolean(); duration=buf.readUnsignedByte(); ticksExisted=buf.readUnsignedByte();
        spirit=buf.readBoolean();core=buf.readInt();sourceAge=buf.readInt();approach=buf.readFloat();
        out=readVector(buf);
        trail=new Vec3[Math.min(15,buf.readUnsignedByte())];
        for(int i=0;i<trail.length;i++) trail[i]=readVector(buf);
    }
}
