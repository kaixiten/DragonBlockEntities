package com.dragonblockentities.entity;

import com.dragonblockentities.presentation.FighterEffects;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.*;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EntityDamageSource;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S2APacketParticles;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

/** Single-target server verdict. A client may opt out of the shot, never of the hit. */
public final class Hakai {
    public static final int TICKS = 32;
    private static final int COOLDOWN = 200;
    static final int HOLD_TICKS = TICKS + 3;
    private static final int[] FRONT_ANGLES = {0, 25, -25, 50, -50, 80, -80};
    private static final Map<EntityLivingBase, Mark> MARKS = new IdentityHashMap<>();
    private static final Map<DbeMobEntity, Integer> NEXT = new WeakHashMap<>();
    private static SimpleNetworkWrapper channel;

    static void register(SimpleNetworkWrapper network) {
        channel = network;
        network.registerMessage(Handler.class, Shot.class, 2, Side.CLIENT);
        network.registerMessage(TitanBattle.EraseHandler.class, TitanBattle.Erase.class, 3, Side.CLIENT);
        Hakai listener = new Hakai();
        FMLCommonHandler.instance().bus().register(listener);
        MinecraftForge.EVENT_BUS.register(listener);
    }

    static boolean isMarked(EntityLivingBase target) {
        return !target.worldObj.isRemote && MARKS.containsKey(target);
    }

    static void finishTitan(EntityLivingBase target) {
        if (channel != null && target.worldObj instanceof WorldServer
                && target.worldObj.getEntityByID(target.getEntityId()) == target)
            channel.sendToDimension(new TitanBattle.Erase(target), target.dimension);
    }

    static boolean outmatched(DbeMobEntity caster, EntityLivingBase target) {
        double health = target.getMaxHealth();
        double attack;
        if (target instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer)target;
            int body = CombatRules.bodyOf(p);
            if (CombatRules.stat(p, "jrmcPwrtyp") == 1 && CombatRules.stat(p, "jrmcAccept") > 0) {
                NBTTagCompound data = p.getEntityData();
                NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
                int cap = CombatMind.bodyLimit(p, saved.hasKey("jrmcCnsI", 99) ? saved : data);
                // Never mistake an incomplete character or a nearly empty Body for a weak one.
                if (body <= 0 || cap <= 0) return false;
                health = Math.max(health, Math.max(body, cap));
            } else if (body > 0) return false;
            attack = Math.max(CombatMind.activePower(p), CombatMind.fallbackPower(p));
        } else if (target instanceof DbeMobEntity) {
            DbeMobEntity fighter = (DbeMobEntity)target;
            if (fighter.getProfile().trainer) return false;
            health = CombatMind.health(fighter);
            attack = CombatMind.attack(fighter);
        } else {
            IAttributeInstance attribute = target.getEntityAttribute(SharedMonsterAttributes.attackDamage);
            if (attribute == null) return false;
            attack = attribute.getAttributeValue();
        }
        return health > 0 && attack >= 0 && health * 4 <= CombatMind.health(caster)
                && attack * 4 <= CombatMind.attack(caster);
    }

    static boolean tryStart(DbeMobEntity caster, EntityLivingBase target) {
        if (TitanBattle.match(caster, target)) return titan(caster, target, false);
        if (caster.getProfile().role != CombatRole.DESTROYER || caster.worldObj.isRemote
                || caster.combatHost != null || caster.contest != null
                || caster.isSkillSuppressed() || caster.isActionLocked() || caster.isCasting()
                || caster.skillExecutor().isBusy() || caster.skillExecutor().isWaveActive()
                || caster.reaction.occupied() || caster.ki.charging() || caster.strikeCommitted()
                || !caster.isEntityAlive() || caster.getAttackTarget() != target
                || !CombatRules.canHit(caster, target) || caster.getDistanceSqToEntity(target) > 25
                || isMarked(target) || isMarked(caster)) return false;
        Integer next = NEXT.get(caster);
        if (next != null && caster.ticksExisted < next) return false;
        if (!caster.canEntityBeSeen(target) || !outmatched(caster, target)
                || caster.gripPartner() != null || caster.scriptedMode() != 0
                || !free(caster) || !free(target) || SpinThrow.alreadyHeld(target)
                || target instanceof DbeMobEntity && ((DbeMobEntity)target).gripPartner() != null) return false;

        Vec3 place = gripPosition(caster, target);
        if (place == null || !caster.startAction("ki_press_single", HOLD_TICKS)) return false;
        if (!caster.grab.capture(target, "stagger", TICKS)) {
            caster.cancelAction();
            return false;
        }
        caster.stopForImpact();
        caster.blinkTo(place.xCoord, place.yCoord, place.zCoord);
        caster.faceEntity(target, 180, 90);
        caster.renderYawOffset = caster.rotationYawHead = caster.rotationYaw;
        Mark mark = new Mark(caster, target);
        mark.aim();
        NEXT.put(caster, caster.ticksExisted + COOLDOWN);
        MARKS.put(target, mark);
        caster.playSound("jinryuudragonbc:DBC3.teleport", .7F, 1);
        return true;
    }

    // Titans are larger than the two-body throw rig. Keep the press, timing and
    // destruction particles, with a line of sight to the giant instead of a grab.
    static boolean titan(DbeMobEntity caster, EntityLivingBase target, boolean contact) {
        if (!TitanBattle.match(caster, target) || caster.getProfile().role != CombatRole.DESTROYER
                || caster.worldObj.isRemote || !caster.isEntityAlive() || !CombatRules.canHit(caster, target)
                || isMarked(caster) || isMarked(target) || caster.gripPartner() != null || !free(caster)) return false;
        if (!contact && (caster.isSkillSuppressed() || caster.isActionLocked()
                || caster.isCasting() || caster.skillExecutor().isBusy() || caster.skillExecutor().isWaveActive()
                || caster.reaction.occupied() || caster.ki.charging() || caster.strikeCommitted()
                || caster.getAttackTarget() != target || caster.getDistanceSqToEntity(target) > 48 * 48
                || !caster.canEntityBeSeen(target))) return false;
        Integer next = NEXT.get(caster);
        if (next != null && caster.ticksExisted < next) return false;
        if (contact && caster.isActionLocked()) caster.cancelAction();
        if (!caster.startAction("ki_press_single", HOLD_TICKS)) return false;
        caster.stopForImpact();
        caster.grip(target);
        Mark mark = new Mark(caster, target);
        mark.aim();
        MARKS.put(target, mark);
        NEXT.put(caster, caster.ticksExisted + COOLDOWN);
        return true;
    }

    private static boolean free(EntityLivingBase actor) {
        return actor.ridingEntity == null && actor.riddenByEntity == null && !actor.noClip
                && !actor.isPlayerSleeping() && !Clash.locked(actor);
    }

    // Reach is measured to the extended right hand. The collision box alone
    // underestimates the arms of the two long-limbed rigs.
    private static Vec3 gripPosition(DbeMobEntity mob, EntityLivingBase target) {
        String key = mob.getProfile().registryName;
        // Mosco reaches down at a much steeper angle, shortening the horizontal reach.
        double reach = "dbc_godmosco".equals(key) ? .61 : "dbc_godsidra".equals(key) ? .71 : .50;
        double gap = Math.max((mob.width + target.width) * .5 + .04, mob.height * reach + target.width * .155);
        World world = mob.worldObj;
        double y = target.boundingBox.minY;
        for (int offset : FRONT_ANGLES) {
            double yaw = Math.toRadians(target.rotationYaw + offset);
            double x = target.posX - Math.sin(yaw) * gap;
            double z = target.posZ + Math.cos(yaw) * gap;
            AxisAlignedBB box = mob.boundingBox.getOffsetBoundingBox(x - mob.posX, y - mob.boundingBox.minY, z - mob.posZ);
            if (!world.checkChunksExist((int)Math.floor(box.minX), (int)Math.floor(y), (int)Math.floor(box.minZ),
                    (int)Math.floor(box.maxX), (int)Math.floor(box.maxY), (int)Math.floor(box.maxZ))
                    || !world.checkNoEntityCollision(box, mob) || !world.getCollidingBoundingBoxes(mob, box).isEmpty()
                    || world.isAnyLiquid(box) || world.func_147470_e(box) || target.onGround && !mob.hasLandingSupport(box)) continue;
            if (world.rayTraceBlocks(Vec3.createVectorHelper(x, y + mob.height * .74, z),
                    Vec3.createVectorHelper(target.posX, y + target.height * .65, target.posZ)) == null)
                return Vec3.createVectorHelper(x, y, z);
        }
        return null;
    }

    // Both renderers use the action clock. Raise the collar only after the reach
    // has finished. The target's physical feet stay on safe ground.
    static double lift(DbeMobEntity caster, net.minecraft.entity.Entity victim, float age) {
        double t = Math.max(0, Math.min(1, (age - 5) / 6.0));
        double room = caster.height * 1.04 - victim.height * .65;
        return Math.max(0, Math.min(.24, room)) * t * t * (3 - 2 * t);
    }

    private static final class Mark {
        final DbeMobEntity caster;
        final EntityLivingBase target;
        final World world;
        final boolean giant;
        final double x, y, z, handX, handY, handZ;
        boolean gripping = true;
        int age;

        Mark(DbeMobEntity caster, EntityLivingBase target) {
            this.caster = caster;
            this.target = target;
            giant = TitanBattle.match(caster, target);
            this.world = caster.worldObj;
            x = target.posX;
            y = target.posY;
            z = target.posZ;
            handX = caster.posX;
            handY = caster.posY;
            handZ = caster.posZ;
        }

        void aim() {
            if (giant) {
                caster.faceEntity(target, 180, 90);
                caster.renderYawOffset = caster.rotationYawHead = caster.rotationYaw;
                caster.setPressPose(caster.rotationPitch, 0);
                return;
            }
            double drop = caster.height * .74 - target.height * .65 - lift(caster, target, age);
            caster.setPressPose(Math.toDegrees(Math.atan2(drop, .33 * caster.height)), 0);
        }

        // Correct ordinary walking and knockback, but never drag a teleported
        // actor back through a wall. Breaking contact does not undo the mark.
        boolean canHold(EntityLivingBase actor, double px, double py, double pz) {
            if (!free(actor) || actor.getDistanceSq(px, py, pz) > 2.25) return false;
            AxisAlignedBB swept = actor.boundingBox.addCoord(px-actor.posX, py-actor.posY, pz-actor.posZ);
            return world.getCollidingBoundingBoxes(actor, swept).isEmpty();
        }

        void hold() {
            if (!gripping) return;
            if (giant) {
                caster.stopForImpact();
                aim();
                return;
            }
            if (!caster.isEntityAlive() || caster.worldObj != world || world.getEntityByID(caster.getEntityId()) != caster
                    || !caster.holdingForHakai() || caster.gripPartner() != target
                    || !canHold(caster, handX, handY, handZ) || !canHold(target, x, y, z)) {
                release();
                send(caster, target, 0);
                return;
            }
            caster.motionX = caster.motionY = caster.motionZ = caster.fallDistance = 0;
            if (caster.getDistanceSq(handX, handY, handZ) > .0001) caster.setPosition(handX, handY, handZ);
            caster.grab.refresh();
            aim();
            target.motionX = target.motionY = target.motionZ = target.fallDistance = 0;
            target.moveForward = target.moveStrafing = 0;
            if (target instanceof EntityPlayerMP) {
                EntityPlayerMP player = (EntityPlayerMP)target;
                if (player.playerNetServerHandler != null && player.getDistanceSq(x,y,z) > .0036)
                    player.playerNetServerHandler.setPlayerLocation(x,y,z,player.rotationYaw,player.rotationPitch);
                player.velocityChanged = true;
            } else {
                if (target.getDistanceSq(x,y,z) > .0001) target.setPosition(x,y,z);
                target.rotationYaw = target.renderYawOffset = target.rotationYawHead = caster.rotationYaw + 180;
            }
        }

        void release() {
            if (!gripping) return;
            gripping = false;
            if (giant) {
                caster.grip(null);
                return;
            }
            caster.grab.endHakai(target, age <= TICKS);
        }

        boolean advance() {
            // Never re-resolve by id after respawn, a dimension change or a disconnect.
            if (target.worldObj != world || world.getEntityByID(target.getEntityId()) != target
                    || !CombatRules.canHit(caster, target) || giant && (!caster.isEntityAlive()
                    || caster.worldObj != world || world.getEntityByID(caster.getEntityId()) != caster
                    || caster.gripPartner() != target || !caster.holdingForHakai())) {
                release();
                if (target.worldObj == world && target.isEntityAlive()) send(caster, target, 0);
                return true;
            }
            hold();
            double x = target.posX, y = target.boundingBox.minY, z = target.posZ;
            double rise = gripping ? lift(caster, target, age) : 0;
            if (age == 0 && gripping) {
                // A 1.7.10 tracker advances its baseline without sending a movement
                // packet on its first tick. Sync the landing once after that pass,
                // before the camera opens, including for nearby spectators.
                if (world instanceof WorldServer)
                    ((WorldServer)world).getEntityTracker().func_151247_a(caster, new S18PacketEntityTeleport(caster));
                send(caster, target, TICKS);
            }
            if (age == 5 && gripping) caster.playSound("dragonblockentities:combat.hook", .66F, .8F);
            // A direct erasure has no projectile impact, fireball or shock rings.
            if (age == 13) target.playSound("random.fizz", .65F, .62F);
            if (age >= 14 && age <= 30 && (age & 1) == 0) {
                // Spectators see the contact spread across the collar, then two
                // fronts reach the crown at tick 24 and the feet at tick 30.
                S2APacketParticles down = null, up = null;
                for (Object observer : world.playerEntities) {
                    if (observer == target || !(observer instanceof EntityPlayerMP)) continue;
                    EntityPlayerMP player = (EntityPlayerMP)observer;
                    if (player.playerNetServerHandler == null || player.getDistanceSqToEntity(target) > (giant ? 4096 : 256)) continue;
                    if (down == null) {
                        int elapsed = age - 14;
                        float spread = Math.min(1F, elapsed / 6F);
                        double reach = gripping && spread < 1 ? target.width * .32 * (1 - spread)
                                / Math.max(.1, Math.hypot(handX - x, handZ - z)) : 0;
                        float cx = (float)(x + (handX - x) * reach);
                        float cz = (float)(z + (handZ - z) * reach);
                        float width = target.width * (.06F + .23F * spread);
                        float band = target.height * .035F;
                        down = new S2APacketParticles("witchMagic", cx,
                                (float)(y + rise + target.height * .65 * (1 - elapsed / 16.0)), cz,
                                width, band, width, .025F, age == 14 ? 5 : 3);
                        if (age > 14 && age <= 24)
                            up = new S2APacketParticles("witchMagic", cx,
                                    (float)(y + rise + target.height * (.65 + .35 * elapsed / 10.0)), cz,
                                    width, band, width, .025F, 3);
                    }
                    player.playerNetServerHandler.sendPacket(down);
                    if (up != null) player.playerNetServerHandler.sendPacket(up);
                }
            }
            if (age++ < TICKS) return false;
            release();
            if (giant) {
                TitanBattle.erase(target);
                return true;
            }
            // Unblockable excludes melee dodges, parries and counters. Keep Forge's
            // damage vetoes, DBC Body calculation, death callbacks and revival rules.
            // JRMCore multiplies damage by penetration in a signed int.
            EntityDamageSource damage = new EntityDamageSource("mob", caster) {
                @Override public boolean isDifficultyScaled() { return false; }
            };
            damage.setDamageBypassesArmor().setDamageIsAbsolute().setMagicDamage();
            target.attackEntityFrom(damage, 1_000_000F);
            return true;
        }
    }

    @SubscribeEvent public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || MARKS.isEmpty()) return;
        Iterator<Mark> pending = MARKS.values().iterator();
        while (pending.hasNext()) if (pending.next().advance()) pending.remove();
    }

    @SubscribeEvent public void onUnload(WorldEvent.Unload event) {
        if (event.world.isRemote) return;
        MARKS.values().removeIf(mark -> {
            if (mark.world != event.world) return false;
            mark.release();
            return true;
        });
        NEXT.keySet().removeIf(mob -> mob.worldObj == event.world);
    }

    private static void send(DbeMobEntity caster, EntityLivingBase target, int ticks) {
        if (!(target instanceof EntityPlayerMP)) return;
        EntityPlayerMP victim = (EntityPlayerMP)target;
        if (victim.playerNetServerHandler == null) return;
        Shot shot = new Shot();
        shot.id = target.getEntityId();
        shot.casterId = caster.getEntityId();
        shot.dimension = target.dimension;
        shot.ticks = ticks;
        channel.sendTo(shot, victim);
    }

    public static final class Shot implements IMessage {
        int id, dimension, ticks, casterId;
        @Override public void toBytes(ByteBuf out) {
            out.writeInt(id).writeInt(dimension).writeByte(ticks).writeInt(casterId);
        }
        @Override public void fromBytes(ByteBuf in) {
            id = in.readInt();
            dimension = in.readInt();
            ticks = in.readUnsignedByte();
            // An older server has no caster id. Do not guess from nearby mobs.
            casterId = in.readableBytes() >= 4 ? in.readInt() : -1;
        }
    }

    public static final class Handler implements IMessageHandler<Shot, IMessage> {
        @Override public IMessage onMessage(Shot shot, MessageContext ctx) {
            FighterEffects.current().camera(shot.id, shot.casterId, shot.dimension, shot.ticks);
            return null;
        }
    }
}
