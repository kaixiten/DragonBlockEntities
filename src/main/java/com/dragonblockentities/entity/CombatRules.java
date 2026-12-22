package com.dragonblockentities.entity;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;

/** One target policy for acquisition, retaliation, melee, beams and flying shots. */
final class CombatRules {
    private CombatRules() {}

    static int stat(EntityPlayer player, String key) {
        NBTTagCompound data = player.getEntityData();
        if (data.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) {
            NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
            if (saved.hasKey(key, 99)) return saved.getInteger(key);
        }
        return data.hasKey(key, 99) ? data.getInteger(key) : -1;
    }

    static int bodyOf(EntityPlayer player) { return stat(player, "jrmcBdy"); }

    static float vitality(EntityPlayer player) {
        return player.getHealth() + player.getAbsorptionAmount() + Math.max(0, bodyOf(player));
    }

    static boolean canHit(EntityLivingBase owner, EntityLivingBase other) {
        if (owner == null || other == null || owner == other || owner.worldObj != other.worldObj
                || !other.isEntityAlive() || other instanceof DbeTestEntity
                || DbeMobEntity.isProtectedPlayer(other) || owner.isOnSameTeam(other)) return false;
        if (!(owner instanceof DbeMobEntity)) return true;
        DbeMobEntity attacker = (DbeMobEntity) owner;
        if (attacker.companion.bound()) return attacker.companion.hostile(other);
        String team = attacker.combatTeam();
        String opponent = other instanceof DbeMobEntity ? ((DbeMobEntity) other).combatTeam() : "";
        // A named team is an isolated DBE match. Untagged mobs keep their normal player aggro.
        return team.isEmpty() ? opponent.isEmpty() : !opponent.isEmpty() && !team.equals(opponent);
    }

    static boolean canAcquire(DbeMobEntity mob, EntityLivingBase other) {
        if (other instanceof DbeMobEntity) {
            DbeMobEntity fighter = (DbeMobEntity) other;
            if (!fighter.getProfile().aggressive || fighter.getProfile().trainer || fighter.isAiFrozenForTest()) return false;
            // Wild fighters may retaliate against an assisting companion, but do not hunt idle helpers.
            if (fighter.companion.bound()) return false;
        } else if (!(other instanceof EntityPlayer) && !mob.companion.bound()) {
            return false;
        }
        return canHit(mob, other);
    }
}
