package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

/** One target policy for acquisition, retaliation, melee, beams and flying shots. */
final class CombatRules {
    private CombatRules() {}

    // Vanilla picking also hits the selectable outlines of flowers and tall grass.
    // Combat needs physical cover. Keep actual block shapes (slabs, fences, glass)
    // and preserve the start vector: World mutates it while crossing voxel boundaries.
    static MovingObjectPosition obstruction(World world, Vec3 from, Vec3 to) {
        return world.func_147447_a(from.addVector(0, 0, 0), to, false, true, false);
    }

    static int stat(EntityPlayer player, String key) {
        NBTTagCompound data = player.getEntityData();
        if (data.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) {
            NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
            if (saved.hasKey(key, 99)) return saved.getInteger(key);
        }
        return data.hasKey(key, 99) ? data.getInteger(key) : -1;
    }

    static int bodyOf(EntityPlayer player) { return stat(player, "jrmcBdy"); }

    static double vitality(EntityPlayer player) {
        return (double)player.getHealth() + player.getAbsorptionAmount() + Math.max(0, bodyOf(player));
    }

    static boolean canHit(EntityLivingBase owner, EntityLivingBase other) {
        if (owner == null || other == null || owner == other || owner.worldObj != other.worldObj
                || !other.isEntityAlive() || other instanceof DbeTestEntity
                || DbeMobEntity.isProtectedPlayer(other) || owner.isOnSameTeam(other)) return false;
        if (other instanceof DbeMobEntity && ((DbeMobEntity)other).companion.party.downed()) return false;
        if (!(owner instanceof DbeMobEntity)) return true;
        DbeMobEntity attacker = (DbeMobEntity) owner;
        if (attacker.combatHost != null)
            return other != attacker.combatHost && other == attacker.combatHost.getAttackTarget();
        if (attacker.companion.bound()) return attacker.companion.hostile(other);
        if (attacker.squad.active()) return other instanceof EntityPlayer
            || other instanceof DbeMobEntity && ((DbeMobEntity)other).companion.bound();
        String team = attacker.combatTeam();
        String opponent = other instanceof DbeMobEntity ? ((DbeMobEntity) other).combatTeam() : "";
        // A named team is an isolated DBE match. Untagged mobs keep their normal player aggro.
        return team.isEmpty() ? opponent.isEmpty() : !opponent.isEmpty() && !team.equals(opponent);
    }

    static boolean canAcquire(DbeMobEntity mob, EntityLivingBase other) {
        if (other instanceof DbeMobEntity) {
            DbeMobEntity fighter = (DbeMobEntity) other;
            if (fighter.getProfile().trainer) return false;
            if (fighter.companion.bound()) {
                // Only a rampage, or defence against an active rampage, may target a helper.
                if (!mob.companion.berserk() && !(mob.companion.bound() && fighter.companion.berserk())) return false;
            } else if (!fighter.getProfile().aggressive) return false;
        } else if (!(other instanceof EntityPlayer) && !mob.companion.bound()) {
            return false;
        }
        return canHit(mob, other);
    }
}
