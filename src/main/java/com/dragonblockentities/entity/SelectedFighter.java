package com.dragonblockentities.entity;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.registry.IEntityAdditionalSpawnData;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/** All additional costumes share a registered entity type. The named look is immutable after spawn. */
public final class SelectedFighter extends DbeMobEntity implements IEntityAdditionalSpawnData {
    private static final String TAG = "DbeLook";
    private SelectedRoster.Look look;

    public SelectedFighter(World world) {
        super(world);
    }

    SelectedFighter(World world, SelectedRoster.Look selected) {
        this(world);
        bind(selected);
        setAuraStyle(selected.aura);
        setHealth(getMaxHealth());
    }

    @Override public MobProfile getProfile() {
        // The superclass asks for a profile before Forge delivers the spawn data.
        return look==null ? com.dragonblockentities.entity.roster.DbeGoku.PROFILE
            : look.variant ? look.profile : MobProfiles.byName().get(look.key);
    }

    private void bind(SelectedRoster.Look selected) {
        // A saved variant can now use a base rig. Its entity type stays registered as SelectedFighter.
        if (selected==null || !selected.variant && !MobProfiles.byName().containsKey(selected.key))
            throw new IllegalArgumentException("Unknown DBE variant");
        look = selected;
        MobProfile p = getProfile();
        experienceValue = p.experienceValue;
        aggressive = p.aggressive;
        texture = p.textureKey;
        setSize(p.width,p.height);
        getEntityAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(p.maxHealth);
        getEntityAttribute(SharedMonsterAttributes.attackDamage).setBaseValue(p.attackDamage);
        getEntityAttribute(SharedMonsterAttributes.movementSpeed).setBaseValue(p.movementSpeed);
    }

    @Override public String getCommandSenderName() {
        if (look==null || hasCustomNameTag()) return super.getCommandSenderName();
        return worldObj!=null && worldObj.isRemote ? com.dragonblockentities.DbeText.look(currentModelKey()) : look.label;
    }
    @Override public void writeSpawnData(ByteBuf data) {
        ByteBufUtils.writeUTF8String(data,look==null ? "" : look.key);
    }
    @Override public void readSpawnData(ByteBuf data) {
        String key = ByteBufUtils.readUTF8String(data);
        if (!key.isEmpty()) bind(SelectedRoster.get(key));
    }
    @Override public void writeEntityToNBT(NBTTagCompound nbt) {
        super.writeEntityToNBT(nbt);
        if (look!=null) nbt.setString(TAG,look.key);
    }
    @Override public void readEntityFromNBT(NBTTagCompound nbt) {
        // Apply the base stats first so vanilla can restore saved combat damage and modifiers.
        if (nbt.hasKey(TAG)) bind(SelectedRoster.restoredLook(nbt.getString(TAG)));
        super.readEntityFromNBT(nbt);
    }
}
