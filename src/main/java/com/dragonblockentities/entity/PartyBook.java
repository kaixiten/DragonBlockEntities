package com.dragonblockentities.entity;

import com.dragonblockentities.party.PartyStorage;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

/** Overworld party index and pending returns. Active members keep progress on the entity. Withdrawn members keep it in their slot. */
public final class PartyBook extends WorldSavedData {
    private static final String NAME="DBEParties";
    static final int SIZE=PartyStorage.SLOTS;
    private final PartyStorage storage = new PartyStorage();

    public PartyBook(String id) { super(id); }
    @Override public void readFromNBT(NBTTagCompound nbt) { storage.read(nbt); }
    @Override public void writeToNBT(NBTTagCompound nbt) { storage.write(nbt); }

    static PartyBook get() {
        WorldServer world=DimensionManager.getWorld(0);
        if(world==null) return null;
        PartyBook book=(PartyBook)world.perWorldStorage.loadData(PartyBook.class,NAME);
        if(book==null) {
            book=new PartyBook(NAME);
            world.perWorldStorage.setData(NAME,book);
        }
        return book;
    }

    NBTTagCompound row(UUID leader) { return storage.row(leader); }

    static int free(NBTTagCompound row) {
        for(int i=1;i<=SIZE;i++) if(!row.hasKey(""+i)) return i;
        return 0;
    }

    void withdraw(DbeMobEntity mob,int slot) {
        NBTTagCompound data=row(mob.companion.ownerId());
        NBTTagCompound entry=new NBTTagCompound();
        // A new token invalidates stale GUI clicks. Never respawn the old entity UUID.
        entry.setString("id",UUID.randomUUID().toString());
        entry.setString("key",mob.currentModelKey());
        entry.setBoolean("pending",true);
        mob.companion.party.save(entry);
        mob.forms.save(entry);
        entry.setFloat("ratio",mob.getHealth()/mob.getMaxHealth());
        entry.setByte("wear",(byte)mob.outfitWear());
        if(!entry.getBoolean("DbeStoryPartner")) {
            // These are unmodified attributes at spawn, not at the current costume.
            entry.setString("DbeSpawnKey",mob.getProfile().registryName);
            entry.setDouble("baseHp",mob.getEntityAttribute(net.minecraft.entity.SharedMonsterAttributes.maxHealth).getBaseValue());
            entry.setDouble("baseAtk",mob.getEntityAttribute(net.minecraft.entity.SharedMonsterAttributes.attackDamage).getBaseValue());
        }
        mob.companion.setWaiting(true);
        data.setTag(""+slot,entry);
        markDirty();
        mob.setDead();
    }

    void reserve(UUID owner,String key) {
        NBTTagCompound data=row(owner);
        int slot=free(data);
        if(slot==0) throw new IllegalStateException("No free party slot");
        NBTTagCompound entry=new NBTTagCompound();
        // A fresh token also rejects a delayed click after dismissal and re-recruitment.
        entry.setString("id",UUID.randomUUID().toString());
        entry.setString("key",key);
        entry.setBoolean("pending",true);
        data.setTag(""+slot,entry);
        storage.put(owner,data);
        markDirty();
    }

    void dismissPending(UUID owner,int slot) {
        NBTTagCompound data=row(owner);
        if(data.getCompoundTag(""+slot).getBoolean("pending")) {
            data.removeTag(""+slot);
            markDirty();
        }
    }

    void record(DbeMobEntity m) { record(m,null); }

    // Only a successful, explicit spawn may replace its own reserved slot.
    void record(DbeMobEntity m,NBTTagCompound reservation) {
        PartyMember p=m.companion.party;
        if(p.legacySlots!=0) collectLegacyArmor(m);
        UUID owner=m.companion.ownerId();
        NBTTagCompound data=row(owner);
        String uuid=m.getUniqueID().toString();
        NBTTagCompound entry=data.getCompoundTag(""+p.slot);
        if(entry==reservation && entry.getBoolean("pending")) {
            entry=new NBTTagCompound();
        } else if(!uuid.equals(entry.getString("id"))) {
            int slot=free(data);
            for(int i=1;i<=SIZE;i++)
                if(uuid.equals(data.getCompoundTag(""+i).getString("id"))) slot=i;
            // Old single-companion saves can contain several partners in separate dimensions.
            if(slot==0) return;
            p.slot=slot;
            entry=data.getCompoundTag(""+slot);
        }
        int x=net.minecraft.util.MathHelper.floor_double(m.posX)>>4;
        int z=net.minecraft.util.MathHelper.floor_double(m.posZ)>>4;
        String key=m.currentModelKey();
        if(entry.hasKey("live") && entry.getInteger("dim")==m.dimension && entry.getInteger("x")==x && entry.getInteger("z")==z
                && entry.getInteger("live")==m.getEntityId() && key.equals(entry.getString("key"))
                && entry.getByte("wear")==m.outfitWear()
                && entry.getBoolean("stay")==m.companion.holdingPosition()) return;
        entry.setString("id",uuid);
        entry.setString("key",key);
        entry.setByte("wear",(byte)m.outfitWear());
        entry.setInteger("live",m.getEntityId());
        entry.setInteger("x",x); entry.setInteger("z",z);
        entry.setInteger("dim",m.dimension);
        entry.setBoolean("stay",m.companion.holdingPosition());
        data.setTag(""+p.slot,entry);
        storage.put(owner,data);
        markDirty();
    }

    void forget(DbeMobEntity mob) {
        if(mob.companion.party.legacySlots!=0) collectLegacyArmor(mob);
        NBTTagCompound data=row(mob.companion.ownerId());
        String slot=""+mob.companion.party.slot;
        if(mob.getUniqueID().toString().equals(data.getCompoundTag(slot).getString("id"))) {
            data.removeTag(slot);
            markDirty();
        }
    }

    // Only migrate a live, registered companion, never a temporary copy being deserialized.
    // Returns belong to the owner even if the companion dies or is dismissed with a full inventory.
    private void collectLegacyArmor(DbeMobEntity mob) {
        PartyMember member=mob.companion.party;
        UUID owner=mob.companion.ownerId();
        NBTTagCompound data=row(owner);
        NBTTagList pending=data.getTagList("returns",10);
        for(int i=1;i<=4;i++) {
            if((member.legacySlots & (1<<i))==0) continue;
            ItemStack item=mob.getEquipmentInSlot(i);
            if(item==null || !(item.getItem() instanceof ItemArmor)) continue;
            pending.appendTag(item.writeToNBT(new NBTTagCompound()));
            mob.setCurrentItemOrArmor(i,null);
            mob.setEquipmentDropChance(i,0.085F);
        }
        member.legacySlots=0;
        if(pending.tagCount()==0) return;
        data.setTag("returns",pending);
        storage.put(owner,data);
        markDirty();
    }

    void refundLegacyArmor(EntityPlayer owner) {
        NBTTagCompound data=row(owner.getUniqueID());
        if(!data.hasKey("returns",9)) return;
        NBTTagList pending=data.getTagList("returns",10);
        int count=0;
        for(int i=pending.tagCount()-1;i>=0;i--) {
            int free=owner.inventory.getFirstEmptyStack();
            if(free<0) break;
            ItemStack item=ItemStack.loadItemStackFromNBT(pending.getCompoundTagAt(i));
            if(item==null) continue;
            owner.inventory.setInventorySlotContents(free,item);
            pending.removeTag(i);
            count++;
        }
        if(count==0) return;
        if(pending.tagCount()==0) data.removeTag("returns");
        markDirty();
        owner.inventory.markDirty();
        owner.addChatMessage(new ChatComponentTranslation("dbe.party.returned",count));
    }

    static DbeMobEntity resolve(UUID owner,NBTTagCompound entry,boolean loadChunk) {
        if(!entry.hasKey("id") || entry.getBoolean("pending")) return null;
        int dim=entry.getInteger("dim");
        WorldServer world=DimensionManager.getWorld(dim);
        if(world==null && loadChunk && DimensionManager.isDimensionRegistered(dim)) {
            DimensionManager.initDimension(dim);
            world=DimensionManager.getWorld(dim);
        }
        if(world==null) return null;
        Entity found=world.getEntityByID(entry.getInteger("live"));
        if(matches(found,entry,owner)) return (DbeMobEntity)found;
        if(loadChunk) world.getChunkFromChunkCoords(entry.getInteger("x"),entry.getInteger("z"));
        for(Object obj:world.loadedEntityList)
            if(obj instanceof DbeMobEntity && matches((Entity)obj,entry,owner)) return (DbeMobEntity)obj;
        return null;
    }

    private static boolean matches(Entity e,NBTTagCompound entry,UUID owner) {
        return e instanceof DbeMobEntity && e.isEntityAlive() && owner.equals(((DbeMobEntity)e).companion.ownerId())
            && e.getUniqueID().toString().equals(entry.getString("id"));
    }
}
