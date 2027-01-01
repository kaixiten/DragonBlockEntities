package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LookCatalog;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;

/** Server-side checks for the DBC player group and local DBE companion roster. */
final class PartyAccess {
    private PartyAccess() {}

    static boolean enabled=true;
    static final String DISABLED="dbe.party.disabled";
    static final String LEADER="dbe.party.leader_only";
    static final String DUPLICATE="dbe.party.duplicate";
    private static final double RANGE=64;

    // JRMCorePacHanS stores a leader name, not a UUID. JRMCGIDis is just an invitation.
    static boolean canLead(EntityPlayer player) {
        NBTTagCompound n=player.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        return n.getInteger("JRMCGID")==0 ||
                player.getCommandSenderName().equalsIgnoreCase(n.getString("JRMCGLIDs").trim());
    }

    static String permission(EntityPlayer player) {
        if(!enabled) return DISABLED;
        return canLead(player)?null:LEADER;
    }

    static String person(String key) {
        LookCatalog.Look look=LookCatalog.get(key);
        return look == null ? key : look.fighter.partyId;
    }

    static boolean nearby(EntityPlayer a,EntityPlayer b) {
        return a.worldObj==b.worldObj && a.getDistanceSqToEntity(b)<=RANGE*RANGE;
    }

    // Query loaded entities only. An unbound quest enemy or trainer never reserves a character.
    static boolean occupied(net.minecraft.entity.Entity center,String name,DbeMobEntity except,boolean merging) {
        for(Object obj:center.worldObj.getEntitiesWithinAABB(DbeMobEntity.class,center.boundingBox.expand(RANGE,RANGE,RANGE))) {
            DbeMobEntity other=(DbeMobEntity)obj;
            if(other==except || !other.companion.bound() || !other.isEntityAlive()
                    || center.getDistanceSqToEntity(other)>RANGE*RANGE) continue;
            if(merging && other.getEntityId()>except.getEntityId()) continue;
            if(!name.equals(person(other.currentModelKey()))) continue;
            EntityPlayer owner=other.companion.owner();
            if(owner!=null && !canLead(owner)) continue;
            return true;
        }
        return false;
    }

    // Joining a group after deploying or walking two parties together must not bypass the gate.
    // A stable winner prevents both sides withdrawing in the same tick. Keep the normal save path.
    static boolean reconcile(DbeMobEntity mob) {
        EntityPlayer player=mob.companion.owner();
        if(player==null || !mob.isEntityAlive() || mob.ridingEntity!=null || mob.riddenByEntity!=null) return false;
        boolean member=!canLead(player);
        if(!member && !occupied(mob,person(mob.currentModelKey()),mob,true)) return false;
        PartyBook book=PartyBook.get();
        int slot=mob.companion.party.slot;
        if(book==null || slot<1 || !mob.getUniqueID().toString().equals(
                book.row(player.getUniqueID()).getCompoundTag(""+slot).getString("id"))) return false;
        book.withdraw(mob,slot);
        player.addChatMessage(new ChatComponentTranslation(member?"dbe.party.stored_member":"dbe.party.stored_duplicate",
                com.dragonblockentities.DbeText.fighter(mob.currentModelKey())));
        return true;
    }
}
