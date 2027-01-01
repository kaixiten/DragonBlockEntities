package com.dragonblockentities.entity;

import java.util.UUID;

import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

/** Server-only owner and orders. A companion never becomes a free-roaming enemy when its owner leaves. */
public final class Companion {
    private final DbeMobEntity mob;
    final CompanionRescue rescue;
    public final PartyMember party;
    private UUID ownerId;
    private boolean waiting;
    private int nextCheck;

    Companion(DbeMobEntity mob) {
        this.mob = mob;
        rescue = new CompanionRescue(mob);
        party = new PartyMember(mob);
    }

    public void bind(EntityPlayer player) {
        mob.powers.clearBonus();
        ownerId = player.getUniqueID();
        mob.setCombatTeam("");
        mob.aggressive = false;
        mob.brain().stopCombat();
        mob.setRevengeTarget(null);
        mob.setTarget(null);
        mob.func_110163_bv(); // persistent, like a tamed animal
        mob.setCustomNameTag("\u00a7b" + player.getCommandSenderName() + " \u00b7 " + mob.getCommandSenderName());
        mob.setAlwaysRenderNameTag(true);
        rescue.observe(player);
    }

    public boolean belongsTo(EntityPlayer player) {
        return ownerId != null && ownerId.equals(player.getUniqueID());
    }

    boolean bound() { return ownerId != null; }

    boolean berserk() { return bound() && RecruitTerms.berserk(mob.forms.key()); }

    EntityPlayer owner() {
        if (ownerId == null) return null;
        EntityPlayer player = mob.worldObj.func_152378_a(ownerId);
        return player != null && player.isEntityAlive() && player.worldObj == mob.worldObj ? player : null;
    }

    public void setWaiting(boolean wait) {
        waiting = wait;
        rescue.reset();
        nextCheck = 0;
        mob.brain().stopCombat();
        if (!wait) rescue.observe(owner());
    }

    boolean waiting() { return waiting || party.downed(); }
    boolean holdingPosition() { return waiting; }
    UUID ownerId() { return ownerId; }

    void save(NBTTagCompound tag) {
        if (!bound()) return;
        tag.setLong("DbeOwnerMost", ownerId.getMostSignificantBits());
        tag.setLong("DbeOwnerLeast", ownerId.getLeastSignificantBits());
        tag.setBoolean("DbeWaiting", waiting);
        party.save(tag);
    }

    void load(NBTTagCompound tag) {
        if (tag.hasKey("DbeOwnerMost") && tag.hasKey("DbeOwnerLeast")) {
            ownerId = new UUID(tag.getLong("DbeOwnerMost"), tag.getLong("DbeOwnerLeast"));
            waiting = tag.getBoolean("DbeWaiting");
            party.load(tag);
            mob.aggressive = false;
        }
    }

    boolean hostile(EntityLivingBase other) {
        EntityPlayer leader = owner();
        if (waiting() || leader == null) return false;
        if (berserk()) {
            if (other instanceof EntityPlayer) return other == leader ||
                net.minecraft.server.MinecraftServer.getServer().isPVPEnabled() && leader.canAttackPlayer((EntityPlayer)other);
            if (other instanceof DbeMobEntity) {
                DbeMobEntity target=(DbeMobEntity)other;
                return target.combatTeam().isEmpty() && !target.getProfile().trainer
                    && (target.companion.bound() || target.getProfile().aggressive);
            }
            return other instanceof IMob;
        }
        if (other instanceof EntityPlayer || leader.isOnSameTeam(other)) return false;
        if (other instanceof DbeMobEntity) {
            DbeMobEntity enemy = (DbeMobEntity) other;
            if (enemy.companion.berserk() && enemy.companion.belongsTo(leader))
                return !enemy.companion.waiting() && enemy.getAttackTarget()!=null;
            return !enemy.companion.bound() && enemy.combatTeam().isEmpty()
                && enemy.getProfile().aggressive && !enemy.getProfile().trainer;
        }
        return other instanceof IMob || TitanBattle.isTitan(other);
    }

    private boolean eligible(EntityPlayer player, EntityLivingBase candidate) {
        return CombatRules.canAcquire(mob, candidate) && player.getDistanceSqToEntity(candidate) <= 24 * 24
            && mob.canEntityBeSeen(candidate);
    }

    private EntityLivingBase nearestThreat(EntityPlayer leader) {
        EntityLivingBase best=null;
        double nearest=18*18;
        for(Object obj:mob.worldObj.getEntitiesWithinAABB(EntityLivingBase.class,mob.boundingBox.expand(18,18,18))) {
            EntityLivingBase candidate=(EntityLivingBase)obj;
            double distance=mob.getDistanceSqToEntity(candidate);
            if(distance<nearest && eligible(leader,candidate)) {
                best=candidate;
                nearest=distance;
            }
        }
        return best;
    }

    // Minecraft 1.7.10 calls the player's most recent victim "lastAttacker".
    // Prioritize defending the player, then focus their target. Do not start unrelated fights.
    EntityLivingBase assist(EntityPlayer leader, EntityLivingBase current) {
        if (mob.ticksExisted < nextCheck || mob.isActionLocked() || mob.skillExecutor().isBusy()
                || mob.skillExecutor().isWaveActive()) return current;
        nextCheck = mob.ticksExisted + 6;
        if (berserk()) return nearestThreat(leader);
        if (leader.ticksExisted - leader.func_142015_aE() <= 60 && eligible(leader, leader.getAITarget()))
            return leader.getAITarget();
        if (leader.ticksExisted - leader.getLastAttackerTime() <= 60 && eligible(leader, leader.getLastAttacker()))
            return leader.getLastAttacker();
        if (current != null) return current;
        EntityLivingBase best = null;
        double nearest = 18 * 18;
        for (Object item : mob.worldObj.getEntitiesWithinAABB(EntityLiving.class, leader.boundingBox.expand(18, 18, 18))) {
            EntityLiving enemy = (EntityLiving) item;
            if (enemy.getAttackTarget() != leader && !(enemy instanceof EntityCreature
                    && ((EntityCreature)enemy).getEntityToAttack() == leader)) continue;
            double distance = leader.getDistanceSqToEntity(enemy);
            if (distance < nearest && eligible(leader, enemy)) {
                best = enemy;
                nearest = distance;
            }
        }
        return best;
    }

    /** Find a dry, supported, empty spot without loading chunks or pushing the player. */
    public boolean placeNear(EntityPlayer player) {
        World world = mob.worldObj;
        int cx = MathHelper.floor_double(player.posX), cy = MathHelper.floor_double(player.boundingBox.minY);
        int cz = MathHelper.floor_double(player.posZ);
        for (int dy : new int[]{0, 1, -1, 2, -2}) {
            for (int i = -1; i < 8; i++) {
                double angle = Math.toRadians(player.rotationYaw + 45 * i);
                int x = i < 0 ? MathHelper.floor_double(party.x(player)) : cx + (int)Math.round(Math.sin(angle) * 2.5);
                int z = i < 0 ? MathHelper.floor_double(party.z(player)) : cz - (int)Math.round(Math.cos(angle) * 2.5);
                int y = cy + dy;
                if (!world.blockExists(x, y, z) || !World.doesBlockHaveSolidTopSurface(world, x, y - 1, z)) continue;
                AxisAlignedBB box = mob.boundingBox.getOffsetBoundingBox(x + .5 - mob.posX, y - mob.posY, z + .5 - mob.posZ);
                if (!world.checkNoEntityCollision(box, mob) || !world.getCollidingBoundingBoxes(mob, box).isEmpty()
                        || world.isAnyLiquid(box) || world.func_147470_e(box)) continue;
                mob.getNavigator().clearPathEntity();
                mob.blinkTo(x + .5, y, z + .5);
                mob.motionX = mob.motionY = mob.motionZ = mob.fallDistance = 0;
                return true;
            }
        }
        return false;
    }
}
